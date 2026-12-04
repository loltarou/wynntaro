package wynntaro.chat;

import com.wynntils.core.WynntilsMod;
import com.wynntils.core.text.StyledText;
import com.wynntils.handlers.chat.event.ChatMessageEvent;
import com.wynntils.handlers.chat.type.RecipientType;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import wynntaro.Place;
import wynntaro.compat.WynnModKeep;
import wynntaro.Settings;
import wynntaro.collect.PlayerNames;
import wynntaro.lang.LangTable;
import wynntaro.machine.Engine;
import wynntaro.machine.Machine;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/**
 * チャット（段 2）。Wynntils の ChatMessageEvent を一番低い優先度で受ける（Wynntils とほかの機能が英語を読んだあとで書き換える）。
 *
 * ゲーム側の文（お知らせ・NPC のせりふ）: Edit で訳ファイル chat.json の訳に差し替える。訳が無ければ集める。
 * プレイヤーの発言: 機械翻訳（既定 Google）。訳を覚えていればその場で日本語に。覚えていなければ
 *   Match で一度止め（取り消し）、訳が届いたら日本語だけを出す。1.5 秒で届かなければ英語のまま出す。
 *   止めている間に来た行は、訳の要らない行も後ろに並べて、来た順のまま出す（Ordered）。
 *   止めた行にも、ほかの機能の書き換え（Edit）は通す（自分で Edit を出し直す）。
 * 私信・パーティー・ギルドのチャットも訳すが、受け口には送らない（集めるのは INFO と GAME_MESSAGE の、発言でない行だけ）。
 *   「名前: 本文」の形の行は種類に関係なく集めない。マウスを乗せる・押す仕掛けの付いた所の名前らしい語は {u} にしてから集める。
 * 原文は ChatView が覚えておき、左 Shift の間だけ見せる。
 */
public final class ChatHook {
    private static final Logger LOG = LoggerFactory.getLogger("wynntaro");
    /** 発言の訳を待つ長さ */
    static final long WAIT_MS = 1500;
    /** 発言が来る受け手の種類 */
    private static final Set<RecipientType> TALK_TYPES = EnumSet.of(RecipientType.GLOBAL, RecipientType.LOCAL,
            RecipientType.GUILD, RecipientType.PARTY, RecipientType.PRIVATE, RecipientType.SHOUT);
    /** 訳のない文を集めてよい受け手の種類 */
    private static final Set<RecipientType> COLLECT_TYPES = EnumSet.of(RecipientType.INFO, RecipientType.GAME_MESSAGE);

    private static final ChatHook INSTANCE = new ChatHook();
    private static final Ordered<Component> QUEUE = new Ordered<>();
    private static boolean registered;
    private static int failures;

    private ChatHook() {}

    /** 毎ティック（MinecraftMixin から、ゲームのいちばん元のスレッドで）。 */
    public static void tick() {
        Minecraft mc = Minecraft.getInstance();
        if (!registered) register();
        flush();
        LangTable.tick();
        try {
            ChatView.tick(mc);
        } catch (Throwable e) {
            if (failures++ < 5) LOG.warn("[wynntaro] チャットの原文の切り替えに失敗しました: {}", e.toString());
        }
    }

    /** Wynntils に受け口を登録する。Wynntils の準備がまだなら、次のティックでもう一度。 */
    public static void register() {
        if (registered) return;
        try {
            WynntilsMod.registerEventListener(INSTANCE);
            registered = true;
            LOG.info("[wynntaro] チャットを訳す準備ができました");
        } catch (Throwable ignored) {
            // Wynntils がまだ起きていない
        }
    }

    // ---- Wynntils の出来事 ----

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onMatch(ChatMessageEvent.Match e) {
        if (e.isChatCanceled() || !Settings.get().place(Place.CHAT)) return;
        try {
            Component msg = e.getMessage().getComponent();
            RecipientType type = e.getRecipientType();
            ChatLines.Talk talk = talkToTranslate(msg, type);
            boolean wait = talk != null && Machine.talkNow(talk.body()) == null;
            if (!wait && QUEUE.isEmpty()) return;   // ふつうはここ（止めない）

            // 止める: Wynntils には取り消しを伝え、Edit（ほかの機能の書き換えと、ゲーム側の文の訳）は自分で出し直す
            e.cancelChat();
            ChatMessageEvent.Edit edit = new ChatMessageEvent.Edit(e.getMessage(), type);
            WynntilsMod.postEvent(edit);
            Component edited = edit.getMessage().getComponent();
            if (!wait) {
                QUEUE.add(new Ready(edited), System.currentTimeMillis());
                return;
            }
            List<String> names = new ArrayList<>(PlayerNames.current());
            names.add(talk.sender());
            CompletableFuture<Machine.Result> f = Machine.forTalk(talk.body(), names);
            QUEUE.add(new Waiting(edited, talk.body(), f), System.currentTimeMillis() + WAIT_MS);
            Minecraft mc = Minecraft.getInstance();
            f.thenRun(() -> mc.execute(ChatHook::flush));
        } catch (Throwable ex) {
            if (failures++ < 5) LOG.warn("[wynntaro] チャットを止められませんでした: {}", ex.toString());
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onEdit(ChatMessageEvent.Edit e) {
        if (!Settings.get().place(Place.CHAT)) return;
        try {
            Component msg = e.getMessage().getComponent();
            Component out = translateNow(msg, e.getRecipientType());
            if (out != null) {
                ChatView.remember(out, msg);
                e.setMessage(StyledText.fromComponent(out));
            }
        } catch (Throwable ex) {
            // 書き換えに失敗したら原文のまま（相手の表示を巻き込まない）
            if (failures++ < 5) LOG.warn("[wynntaro] チャットを訳せませんでした: {}", ex.toString());
        }
    }

    // ---- 中身 ----

    /** いますぐ訳せるなら訳した Component、そうでなければ null。 */
    private static Component translateNow(Component msg, RecipientType type) {
        if (type == RecipientType.CLIENTSIDE || type == RecipientType.PETS) return null;
        // WynnMod が英語で見分ける討伐戦の終わりの文は、WynnMod が入っている間は英語のまま
        if (WynnModKeep.keep(msg.getString())) return null;
        ChatLines.Talk talk = talk(msg, type);
        if (talk != null) {
            if (!wantTalk(talk)) return null;
            Machine.Result r = Machine.talkNow(talk.body());
            return r == null ? null : talkComponent(msg, talk, r);
        }
        // 発言の形でない行。発言が来る種類（ギルド・パーティー・私信など）の行は集めない
        return ChatText.translateGame(msg, COLLECT_TYPES.contains(type));
    }

    /** 発言の形の行なら Talk。発言の種類の行か、名前に仕掛け（マウスを乗せる・押す）が付いている行だけ。 */
    private static ChatLines.Talk talk(Component msg, RecipientType type) {
        String s = msg.getString();
        ChatLines.Talk t = ChatLines.parseTalk(s);
        if (t == null) return null;
        if (TALK_TYPES.contains(type) || nameIsInteractive(msg, t.sender())) return t;
        return null;
    }

    private static ChatLines.Talk talkToTranslate(Component msg, RecipientType type) {
        if (type == RecipientType.CLIENTSIDE || type == RecipientType.PETS) return null;
        ChatLines.Talk t = talk(msg, type);
        return t != null && wantTalk(t) ? t : null;
    }

    /** 訳す発言か: 設定がオン・自分の発言でない・日本語でない・短すぎない */
    private static boolean wantTalk(ChatLines.Talk t) {
        if (!Settings.get().googleChat()) return false;
        Minecraft mc = Minecraft.getInstance();
        String me = mc.getUser() == null ? null : mc.getUser().getName();
        if (me != null && t.sender().equalsIgnoreCase(me)) return false;
        return ChatLines.worthTranslating(t.body());
    }

    /** 発言の本文を日本語にした行。本文にマウスを乗せると原文と訳し先が出る。 */
    private static Component talkComponent(Component msg, ChatLines.Talk talk, Machine.Result r) {
        Engine e = r.engine() == null ? Engine.GOOGLE : r.engine();
        Component hover = Component.literal(talk.body() + "\n").append(Component.literal("（" + e.label + " で訳しました。"
                + "原文を見るキーで英語）").withStyle(Style.EMPTY.withItalic(true)));
        return ChatText.replaceFrom(ChatText.flatten(msg), talk.bodyStart(), r.ja(), hover);
    }

    /** 名前の文字を含むかけらに、マウスを乗せる・押す仕掛けが付いているか */
    private static boolean nameIsInteractive(Component msg, String name) {
        boolean[] yes = {false};
        String head = name.length() > 3 ? name.substring(0, 3) : name;
        msg.visit((style, text) -> {
            if ((style.getHoverEvent() != null || style.getClickEvent() != null) && text.contains(head)) yes[0] = true;
            return Optional.empty();
        }, Style.EMPTY);
        return yes[0];
    }

    /** 出せる行をチャット欄に出す（ゲームのいちばん元のスレッドで） */
    static void flush() {
        if (QUEUE.isEmpty()) return;
        Minecraft mc = Minecraft.getInstance();
        for (Component c : QUEUE.drain(System.currentTimeMillis())) {
            try {
                mc.gui.getChat().addMessage(c);
            } catch (Throwable ex) {
                if (failures++ < 5) LOG.warn("[wynntaro] 止めたチャットを出せませんでした: {}", ex.toString());
            }
        }
    }

    // ---- 列の 1 行 ----

    /** 待たない行（前に止めた行があるので後ろに並んだだけ） */
    private record Ready(Component c) implements Ordered.Slot<Component> {
        public boolean ready() {
            return true;
        }

        public Component done() {
            return c;
        }

        public Component timedOut() {
            return c;
        }
    }

    /** 発言の訳を待つ行 */
    private record Waiting(Component edited, String body, CompletableFuture<Machine.Result> f) implements Ordered.Slot<Component> {
        public boolean ready() {
            return f.isDone();
        }

        public Component done() {
            Machine.Result r = f.getNow(null);
            if (r == null || r.ja() == null) return edited;   // 訳せなかった: 英語のまま
            try {
                // ほかの機能の書き換えで本文が変わっていたら、組み直さない
                ChatLines.Talk t = ChatLines.parseTalk(edited.getString());
                if (t == null || !t.body().equals(body)) return edited;
                Component out = talkComponent(edited, t, r);
                ChatView.remember(out, edited);
                return out;
            } catch (Throwable ex) {
                return edited;
            }
        }

        public Component timedOut() {
            return edited;
        }
    }
}
