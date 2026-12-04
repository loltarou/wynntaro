package wynntaro.hud;

import com.wynntils.core.components.Models;
import com.wynntils.handlers.labels.event.TextDisplayChangedEvent;
import com.wynntils.handlers.labels.type.LabelInfo;
import com.wynntils.mc.event.SetEntityDataEvent;
import com.wynntils.models.combat.label.DamageLabelInfo;
import com.wynntils.models.combat.label.KillLabelInfo;
import com.wynntils.models.combat.label.MobDebuffsLabelInfo;
import com.wynntils.models.guild.label.GuildSeasonLeaderboardLabelInfo;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import wynntaro.Place;
import wynntaro.Settings;
import wynntaro.Translations;
import wynntaro.mixin.EntityAccess;
import wynntaro.mixin.TextDisplayAccess;
import wynntaro.text.McText;
import wynntaro.text.TipText.Seg;

import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 空中の文字（TextDisplay）・NPC の名札・防具立てなどの名前（段 5）。届いた文そのものを日本語に書き換える。
 *
 * - Wynntils がエンティティのデータの受信（SetEntityDataEvent）を一番高い優先度で読み（名札の見分け・TextDisplayChangedEvent）、
 *   そのあと、こちらが一番低い優先度で、届いたデータの文字の欄（TextDisplay の文字・エンティティの名前）を訳に替える。
 *   Wynntils は先に英語を読むので、英語で判定する機能は壊れない。
 * - 訳さないもの: プレイヤー（NPC でない人）とその名札、プレイヤーの名前の入った文、戦闘の数字（ダメージ・経験値など。
 *   Wynntils が戦闘の文字と見分けたものも）、ギルドの順位表（名前が並ぶ）。
 * - 原文と訳は RewriteBook に控える。サーバーは変わらない名札を送り直さないので、場所をオフにしたとき・原文を見るキーを押したときは、
 *   控えた原文から自分で書き戻し、戻したら訳を出し直す。訳ファイルを読み直したら、控えた原文から訳を作り直す。
 * - 訳した結果は覚える（同じ名札は何度も訳さない）。途中で例外が出たら原文のまま。
 */
public final class WorldNames {
    static final WorldNames INSTANCE = new WorldNames();
    private static final RewriteBook<Component> BOOK = new RewriteBook<>(4096);
    private static final Map<Integer, WeakReference<Entity>> ENTITIES = new HashMap<>();
    /** Wynntils が戦闘の文字・順位表と見分けた TextDisplay の番号 */
    private static final Set<Integer> SKIP = ConcurrentHashMap.newKeySet();
    private static final Memo<Component, Component> MEMO = new Memo<>(1024);
    /** 訳の無い文の印（Memo には null を入れられないので） */
    private static final Component NONE = Component.literal("\u0000wynntaro:none");

    private static ClientLevel level;
    private static int generation = -1;
    private static int ticks;
    private static List<String> names = List.of();
    private static long namesAt;

    private WorldNames() {}

    // ---- Wynntils の出来事 ----

    /** Wynntils が名札を見分けた結果を見て、戦闘の文字・名前の並ぶ順位表を覚える（訳さない） */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onLabel(TextDisplayChangedEvent.Text e) {
        try {
            int id = e.getTextDisplay().getId();
            Optional<LabelInfo> info = e.getLabelInfo();
            LabelInfo i = info == null ? null : info.orElse(null);
            boolean skip = i instanceof DamageLabelInfo || i instanceof KillLabelInfo || i instanceof MobDebuffsLabelInfo
                    || i instanceof GuildSeasonLeaderboardLabelInfo;
            if (skip) {
                SKIP.add(id);
                BOOK.remove(id);
            } else {
                SKIP.remove(id);
            }
        } catch (Throwable ignored) {
        }
    }

    /** エンティティのデータが届いた（Wynntils が読み終えたあと）。文字の欄を訳に替える */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onData(SetEntityDataEvent e) {
        try {
            Minecraft mc = Minecraft.getInstance();
            if (mc.level == null) return;
            Entity ent = mc.level.getEntity(e.getId());
            if (ent == null || ent instanceof Player) return;
            int textId = TextDisplayAccess.wynntaro$textId().id();
            int nameId = EntityAccess.wynntaro$customNameId().id();
            for (SynchedEntityData.DataValue<?> v : List.copyOf(e.getPackedItems())) {
                if (ent instanceof Display.TextDisplay && v.id() == textId && v.value() instanceof Component orig) {
                    Component show = rewrite(ent, orig);
                    if (show != orig) {
                        e.removePackedItem(v);
                        e.addPackedItem(new SynchedEntityData.DataValue<>(textId, EntityDataSerializers.COMPONENT, show));
                    }
                } else if (v.id() == nameId && v.value() instanceof Optional<?> o) {
                    if (o.isEmpty() || !(o.get() instanceof Component orig)) {
                        BOOK.remove(ent.getId());
                        continue;
                    }
                    Component show = rewrite(ent, orig);
                    if (show != orig) {
                        e.removePackedItem(v);
                        e.addPackedItem(new SynchedEntityData.DataValue<>(nameId, EntityDataSerializers.OPTIONAL_COMPONENT, Optional.of(show)));
                    }
                }
            }
        } catch (Throwable ex) {
            // 書き換えに失敗したら原文のまま（届いたデータには触らない）
            Hud.warn("空中の文字・名札", ex);
        }
    }

    /**
     * 届いた文を控え、いま出すもの（訳か原文）を返す。訳してよい文は、訳が無くても控える
     * （あとで訳が足されたら、読み直しのときに出す。サーバーは変わらない名札を送り直さないため）。
     */
    private static Component rewrite(Entity ent, Component orig) {
        int id = ent.getId();
        boolean ok = allowed(ent, orig);
        Component ja = ok ? translateText(orig) : null;
        synchronized (ENTITIES) {
            if (!ok) ENTITIES.remove(id);
            else ENTITIES.put(id, new WeakReference<>(ent));
        }
        return BOOK.put(id, orig, ja, ok);
    }

    /** 訳してよい名札か（プレイヤーの名札・名前の入った文・戦闘の文字・順位表は訳さない） */
    private static boolean allowed(Entity ent, Component orig) {
        if (SKIP.contains(ent.getId())) return false;
        return Guard.world(orig.getString(), ridingPlayer(ent), names()) == Guard.World.TRANSLATE;
    }

    /** 文だけで訳す（覚えを使う）。無ければ null */
    private static Component translateText(Component orig) {
        Component out = MEMO.get(orig, Translations.generation(), k -> {
            Place collect = Settings.get().place(Place.WORLD) ? Place.WORLD : null;
            List<Seg<Style>> r = Lines.translate(McText.segs(k), new HudEnv(collect, true, Place.WORLD));
            return r == null ? NONE : McText.join(r);
        });
        return out == null || out == NONE ? null : out;
    }

    /** プレイヤー（NPC でない人）に乗っている文字か（プレイヤーの名札） */
    private static boolean ridingPlayer(Entity ent) {
        Entity v = ent.getVehicle();
        if (!(v instanceof Player p)) return false;
        try {
            return !Models.Player.isNpc(p) && !Models.Player.isDisplayPlayer(p);
        } catch (Throwable e) {
            return true;   // 分からなければプレイヤーとみなして訳さない
        }
    }

    private static List<String> names() {
        long now = System.currentTimeMillis();
        if (now - namesAt > 2000) {
            names = HudEnv.namesLower();
            namesAt = now;
        }
        return names;
    }

    // ---- 毎ティック ----

    /** 毎ティック（HudHook から）: 場所のオン・オフと原文を見るキーの切り替え、訳ファイルの読み直し、消えたエンティティの片付け */
    public static void tick() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != level) {
            level = mc.level;
            BOOK.clear();
            SKIP.clear();
            synchronized (ENTITIES) {
                ENTITIES.clear();
            }
        }
        if (level == null) return;
        int g = Translations.generation();
        if (g != generation) {
            generation = g;
            apply(BOOK.retranslate(WorldNames::translateText, WorldNames::current));
        }
        boolean active = Hud.active(Place.WORLD);
        if (active != BOOK.applied()) apply(BOOK.switchTo(active, WorldNames::current));
        if (++ticks % 200 == 0) {
            BOOK.prune(id -> current(id) != null);
            synchronized (ENTITIES) {
                ENTITIES.keySet().removeIf(id -> BOOK.get(id) == null);
            }
            SKIP.removeIf(id -> level.getEntity(id) == null);
        }
    }

    /** 番号のエンティティにいま出ている文。エンティティが無ければ null */
    private static Component current(int id) {
        Entity e = entity(id);
        if (e == null) return null;
        if (e instanceof Display.TextDisplay) return ((TextDisplayAccess) e).wynntaro$getText();
        return e.getCustomName();
    }

    private static Entity entity(int id) {
        WeakReference<Entity> ref;
        synchronized (ENTITIES) {
            ref = ENTITIES.get(id);
        }
        Entity e = ref == null ? null : ref.get();
        if (e == null || e.isRemoved() || level == null || level.getEntity(id) != e) return null;
        return e;
    }

    /** 控えから決めた文を書き込む（こちらの手元だけ。サーバーには何も送らない） */
    private static void apply(Map<Integer, Component> changes) {
        for (Map.Entry<Integer, Component> c : changes.entrySet()) {
            try {
                Entity e = entity(c.getKey());
                if (e == null) continue;
                if (e instanceof Display.TextDisplay) ((TextDisplayAccess) e).wynntaro$setText(c.getValue());
                else e.setCustomName(c.getValue());
            } catch (Throwable ex) {
                Hud.warn("空中の文字・名札の書き戻し", ex);
            }
        }
    }

    /** 確かめ用・設定画面用: いま控えている名札の数 */
    public static int tracked() {
        return BOOK.size();
    }
}
