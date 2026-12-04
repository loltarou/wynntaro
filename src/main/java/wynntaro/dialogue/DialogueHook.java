package wynntaro.dialogue;

import com.wynntils.core.WynntilsMod;
import com.wynntils.core.components.Models;
import com.wynntils.mc.event.SystemMessageEvent;
import com.wynntils.models.activities.type.ActivityType;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.resources.Identifier;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import wynntaro.Place;
import wynntaro.Settings;
import wynntaro.Translations;
import wynntaro.collect.Collector;
import wynntaro.collect.PlayerNames;
import wynntaro.machine.Engine;
import wynntaro.machine.Machine;
import wynntaro.machine.Shared;
import wynntaro.match.Template;
import wynntaro.mixin.GuiAccess;
import wynntaro.text.McText;
import wynntaro.text.TipText.Seg;
import wynntaro.text.Wrap;

import wynntaro.text.Names;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * NPC の会話の枠（段 3）。Wynntils のアクションバー受信（SystemMessageEvent.GameInfoReceivedEvent）を一番低い優先度で受け、
 * 本文の行と選択肢だけを日本語にする（Wynntils の会話の機能が英語を読んだあとで書き換える）。枠・名札・顔はそのまま。
 *
 * 本文: 訳ファイルの会話（dialogue.json）から、話し手＋書き出しの前方一致で文を当て（DialogueBook）、英語が出た割合だけ日本語を出す。
 *   当たらない文は、打ち終わったら機械翻訳（文の場所の口）を頼み、届くまでは英語のまま。原文は受け口に集める（ふつう版）。
 *   受け口から DeepL の訳が届いたら（Shared）、出ている機械翻訳を置き換える。
 * 見せ方: 日本語を M PLUS 1p の行に折り、新しい行が下に出て古い行は上へ押し出される。見返しのキーを押しながらホイールで戻して読める。
 * 描けない字が入るとき・読めない言葉の字（わざと別の字にしてある言葉）のときは原文のまま。
 * 原文を見るキー（左 Shift）では戻さない（Wynncraft は会話を進めるのに Shift を使う）。原文は履歴の画面で見る。
 * 途中で例外が出たら原文のまま出す。
 */
public final class DialogueHook {
    private static final Logger LOG = LoggerFactory.getLogger("wynntaro");
    private static final DialogueHook INSTANCE = new DialogueHook();
    private static final DialogueState STATE = new DialogueState();
    private static final Style SPACE = Style.EMPTY.withFont(new FontDescription.Resource(Identifier.withDefaultNamespace("space")));
    /** 見返しの印（下にまだ新しい行がある） */
    private static final String MORE_BELOW = " ▼";
    /** 会話が出ているとみなす長さ（最後に受けてから） */
    private static final long VISIBLE_MS = 2500;
    private static final int CHOICE_ASKED_MAX = 500;

    static final ActionBar.Env<Style> ENV = new ActionBar.Env<>() {
        @Override
        public String font(Style s) {
            return s != null && s.getFont() instanceof FontDescription.Resource r ? r.id().getPath() : "";
        }

        @Override
        public float width(String text, Style s) {
            return Minecraft.getInstance().font.getSplitter().stringWidth(FormattedText.of(text, s == null ? Style.EMPTY : s));
        }

        @Override
        public Style shiftStyle() {
            return SPACE;
        }
    };

    private static boolean registered;
    private static int failures;
    /** いちばん新しく受けた枠（ほかの機能が書き換えたあと、こちらが書き換える前）と、こちらが出したもの */
    private static Component lastIn, lastOut;
    private static long lastAt;
    /** いまの文の日本語の行の数（見返しの上限に使う） */
    private static int lastTotal, lastSlots;
    /** 折り返しの覚え（同じ文を何度も折らない） */
    private static String wrapKey;
    private static List<String> wrapLines = List.of();
    /** 機械翻訳を頼んだ選択肢 */
    private static final Map<String, Boolean> CHOICE_ASKED = new LinkedHashMap<>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Boolean> e) {
            return size() > CHOICE_ASKED_MAX;
        }
    };

    private DialogueHook() {}

    /** Wynntils に受け口を登録する。Wynntils の準備がまだなら、次のティックでもう一度。 */
    public static void register() {
        if (registered) return;
        try {
            WynntilsMod.registerEventListener(INSTANCE);
            registered = true;
            Shared.listen(() -> Minecraft.getInstance().execute(DialogueHook::onShared));
            LOG.info("[wynntaro] 会話の枠を訳す準備ができました");
        } catch (Throwable ignored) {
            // Wynntils がまだ起きていない
        }
    }

    public static DialogueState state() {
        return STATE;
    }

    // ---- Wynntils の出来事 ----

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onGameInfo(SystemMessageEvent.GameInfoReceivedEvent e) {
        if (!Settings.get().place(Place.DIALOGUE)) return;
        Component in = e.getMessage();
        try {
            Component out = process(in, true);
            lastOut = out != null ? out : in;
            if (out != null) e.setMessage(out);
        } catch (Throwable ex) {
            // 書き換えに失敗したら原文のまま（相手の表示を巻き込まない）
            lastOut = in;
            if (failures++ < 5) LOG.warn("[wynntaro] 会話の枠を訳せませんでした: {}", ex.toString());
        }
    }

    // ---- 毎ティック・キー ----

    /** 毎ティック（MinecraftMixin から）: 登録・履歴のキー・見返しの戻し・打ち終わりの見分け */
    public static void tick() {
        if (!registered) register();
        Minecraft mc = Minecraft.getInstance();
        while (DialogueKeys.HISTORY.consumeClick()) {
            if (mc.screen == null) mc.setScreen(new HistoryScreen());
        }
        boolean changed = false;
        if (STATE.offset() > 0 && (!DialogueKeys.SCROLL.isDown() || mc.screen != null)) changed |= STATE.resetScroll();
        changed |= STATE.settle(System.currentTimeMillis());
        if (changed) refresh();
    }

    /** ホイール（MouseHandlerMixin から）。会話の枠を動かしてホットバーを回さないなら true。 */
    public static boolean onScroll(double y) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen != null || y == 0 || !DialogueKeys.SCROLL.isDown()) return false;
        if (!Settings.get().place(Place.DIALOGUE) || System.currentTimeMillis() - lastAt > VISIBLE_MS || lastIn == null) return false;
        if (STATE.scroll(y > 0, Math.max(0, lastTotal - lastSlots))) refresh();
        return true;
    }

    /** 受け口から DeepL の訳が届いた: 機械翻訳で出している文を置き換え、覚えにも入れる */
    static void onShared() {
        try {
            List<DialogueState.Sentence> done = STATE.replaceMachine(en -> {
                Shared.Row r = Shared.lookup(Place.DIALOGUE, en);
                return r == null ? null : r.ja();
            });
            for (DialogueState.Sentence s : done) Machine.remember(Engine.DEEPL, s.en, s.ja);
            refresh();
        } catch (Throwable e) {
            if (failures++ < 5) LOG.warn("[wynntaro] DeepL の訳に置き換えられませんでした: {}", e.toString());
        }
    }

    /** 次の受信を待たずに、いちばん新しい枠を組み直して出し直す（いま出ているのがこちらの出したものなら） */
    static void refresh() {
        try {
            Minecraft mc = Minecraft.getInstance();
            if (lastIn == null || System.currentTimeMillis() - lastAt > VISIBLE_MS || mc.gui == null) return;
            GuiAccess gui = (GuiAccess) mc.gui;
            Component now = gui.wynntaro$overlay();
            if (now != lastOut || gui.wynntaro$overlayTime() <= 0) return;
            Component out = Settings.get().place(Place.DIALOGUE) ? process(lastIn, false) : null;
            Component show = out != null ? out : lastIn;
            lastOut = show;
            gui.wynntaro$setOverlay(show);
        } catch (Throwable e) {
            if (failures++ < 5) LOG.warn("[wynntaro] 会話の枠を出し直せませんでした: {}", e.toString());
        }
    }

    // ---- 組み直し ----

    /** 会話の枠なら日本語にしたもの。変えないなら null。fromPacket はサーバーから届いたもの（いまの文を進める） */
    private static Component process(Component in, boolean fromPacket) {
        List<Seg<Style>> segs = McText.segs(in);
        ActionBar.Frame<Style> f = ActionBar.read(segs, ENV);
        if (f == null) return null;
        long now = System.currentTimeMillis();
        if (fromPacket) {
            lastIn = in;
            lastAt = now;
        }
        String en = f.bodyText();
        if (en.isEmpty() && f.choices().isEmpty()) return null;
        DialogueState.Sentence s = null;
        if (!en.isEmpty()) {
            boolean done = f.control() || !f.choices().isEmpty();
            s = fromPacket ? STATE.update(f.speaker(), en, done, now) : STATE.current();
        }
        if (f.cipher()) return null;

        // 本文の訳
        String full = null, shown = null;
        if (s != null) {
            DialogueBook.Hit hit = DialogueBook.get().find(f.speaker(), s.en, Translations::term);
            if (hit != null) {
                full = hit.full();
                // 打ち終わった文は全部出す（英語の数え方と訳の長さが合わず、割合が 1 に届かないことがある）
                shown = s.finished ? full : hit.shown();
                s.ja = full;
                s.engine = null;
                STATE.hit(s, hit.entry().quest(), hit.entry().indexInQuest());
            } else if (s.ja != null && (s.machine() || s.finished)) {
                full = shown = s.ja;
            } else if (s.finished) {
                Machine.Result r = Machine.now(Place.DIALOGUE, s.en);
                if (r != null) {
                    s.ja = Template.stripColors(r.ja());
                    s.engine = r.fromFile() ? null : r.engine();
                    full = shown = s.ja;
                } else {
                    missing(s, f.speaker());
                }
            }
        }
        // 固有名詞の出し方（併記・原文）。覚えておく訳（s.ja）は変えず、出す分だけ直す
        if (s != null && full != null) {
            full = Names.apply(s.en, full);
            shown = Names.apply(s.en, shown);
        }
        // 会話の枠では原文を見るキー（左 Shift）で英語に戻さない。Wynncraft は会話を進めるのに Shift を使うため。
        // 原文は履歴の画面で見られる。

        // 本文の日本語の行
        List<ActionBar.Line<Style>> lines = null;
        Style base = colorOf(f.bodyStyle());
        if (full != null && !full.isEmpty() && DialogueFonts.drawable(full + MORE_BELOW, DialogueFonts.line(0))) {
            // 幅は文の中で変えない（打ち進むたびに英語の行が広がっても、日本語の折り返しを組み替えない）
            int width = DialogueState.lineWidth(s, Settings.get().dialogueWidth, f.widestBody(ENV));
            List<String> all = wrap(full, width, base.withFont(DialogueFonts.line(0)));
            List<String> cur = DialogueState.reveal(all, shown.codePointCount(0, shown.length()));
            int slots = DialogueFonts.lineCount();
            int[] w = DialogueState.window(cur.size(), slots, STATE.offset());
            lastTotal = cur.size();
            lastSlots = slots;
            lines = new ArrayList<>();
            for (int i = w[0]; i < w[1]; i++) {
                String t = cur.get(i);
                if (i == w[1] - 1 && w[1] < cur.size()) t = t + MORE_BELOW;
                lines.add(new ActionBar.Line<>(t, base.withFont(DialogueFonts.line(i - w[0]))));
            }
        } else {
            lastTotal = 0;
        }

        // 選択肢
        boolean[] changed = {lines != null};
        String speaker = f.speaker();
        ActionBar.Choices<Style> choices = (text, style, slot) -> {
            String ja = Names.apply(text, choice(text, speaker));
            if (ja == null || !DialogueFonts.drawable(ja, DialogueFonts.choice(slot))) return null;
            changed[0] = true;
            return new ActionBar.Line<>(ja, colorOf(style).withFont(DialogueFonts.choice(slot)));
        };
        List<Seg<Style>> out = ActionBar.rebuild(f, lines, choices, ENV);
        if (!changed[0]) return null;
        return McText.join(out);
    }

    /** 色だけを写した形（太字・斜体・元のフォントは外す） */
    private static Style colorOf(Style s) {
        TextColor c = s == null ? null : s.getColor();
        return Style.EMPTY.withColor(c);
    }

    private static List<String> wrap(String full, int width, Style style) {
        String key = full + "\n" + width + "\n" + Settings.get().dialogueFontSize + "\n" + Objects.hashCode(style);
        if (!key.equals(wrapKey)) {
            wrapLines = Wrap.wrap(full, width, t -> (int) Math.ceil(ENV.width(t, style)));
            wrapKey = key;
        }
        return wrapLines;
    }

    /**
     * 訳の無い文: 受け口に集め（ふつう版で送るとき）、機械翻訳を頼む（設定がオンのとき）。
     * どちらも同じ英文では 1 回。止まったあとに続きが出て英文が変わったら頼み直す（1 文で ASK_MAX 回まで）。
     */
    private static void missing(DialogueState.Sentence s, String speaker) {
        if (s.needCollect()) {
            s.collectedEn = s.en;
            s.collects++;
            STATE.guessQuest(s, trackedQuest());
            Collector.note(Place.DIALOGUE, s.en, s.quest, s.index, speakerForSend(speaker), null);
        }
        if (s.needAsk() && Settings.get().machineText()) {
            s.askedEn = s.en;
            s.asks++;
            String en = s.en;
            Machine.forText(Place.DIALOGUE, en).thenAccept(r -> Minecraft.getInstance().execute(() -> {
                if (r == null || s.ja != null || !en.equals(s.en)) return;
                s.ja = Template.stripColors(r.ja());
                s.engine = r.fromFile() ? null : r.engine();
                refresh();
            }));
        }
    }

    /** 選択肢の訳。訳ファイル → 受け口の DeepL の訳 → 覚え。無ければ集めて機械翻訳を頼み、いまは null（英語のまま） */
    private static String choice(String en, String speaker) {
        if (en.isBlank()) return null;
        Machine.Result r = Machine.now(Place.DIALOGUE, en);
        if (r != null) return Template.stripColors(r.ja());
        if (CHOICE_ASKED.containsKey(en)) return null;
        CHOICE_ASKED.put(en, true);
        DialogueState.Sentence cur = STATE.current();
        Collector.note(Place.DIALOGUE, en, cur == null ? trackedQuest() : cur.quest, -1, speakerForSend(speaker), null);
        if (Settings.get().machineText()) {
            Machine.forText(Place.DIALOGUE, en).thenAccept(res -> {
                if (res != null) Minecraft.getInstance().execute(DialogueHook::refresh);
            });
        }
        return null;
    }

    /** 送る話し手の名前（自分やほかのプレイヤーの名前なら {u}） */
    private static String speakerForSend(String speaker) {
        if (speaker == null) return "";
        for (String n : PlayerNames.current()) if (n != null && n.equalsIgnoreCase(speaker.strip())) return "{u}";
        return speaker;
    }

    /** Wynntils で追跡しているクエストの名前（分からなければ null） */
    private static String trackedQuest() {
        try {
            if (!Models.Activity.isTracking()) return null;
            ActivityType t = Models.Activity.getTrackedType();
            if (t != ActivityType.QUEST && t != ActivityType.STORYLINE_QUEST) return null;
            String n = Models.Activity.getTrackedName();
            return n == null || n.isBlank() ? null : n.strip();
        } catch (Throwable e) {
            return null;
        }
    }

    /** 履歴の画面で出す、訳し先の名前（訳ファイルなら null） */
    public static String engineLabel(DialogueState.Sentence s) {
        return s.engine == null ? null : s.engine.label;
    }
}
