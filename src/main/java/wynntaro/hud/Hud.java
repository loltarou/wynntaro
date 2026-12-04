package wynntaro.hud;

import wynntaro.compat.WynnModKeep;
import com.wynntils.core.text.StyledText;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import wynntaro.Original;
import wynntaro.Place;
import wynntaro.Settings;
import wynntaro.Translations;
import wynntaro.text.McText;
import wynntaro.text.TipText;
import wynntaro.text.TipText.Seg;
import wynntaro.text.Names;

import java.util.List;
import java.util.function.Supplier;

/**
 * 段 5 の、描く直前に差し替える場所: タイトル・サブタイトル、ボスバー、アクションバー（会話以外）、持っているアイテムの名前、地図の目印の文字。
 *
 * どれも Minecraft・Wynntils が文字を描く直前（幅を測る前）に呼ばれ、訳した文字を返す（もとの文字は書き換えないので、
 * Wynntils が英語で判定する機能は壊れない）。場所がオフ・原文を見るキーを押している間は原文のまま。
 * 結果は場所ごとに覚え（Memo）、訳ファイルを読み直したら捨てる。途中で例外が出たら原文を返す。
 */
public final class Hud {
    private static final Logger LOG = LoggerFactory.getLogger("wynntaro");
    private static int failures;

    private static final Memo<Component, Component> TITLE = new Memo<>(32);
    private static final Memo<Component, Component> SUBTITLE = new Memo<>(32);
    private static final Memo<Component, Component> BOSSBAR = new Memo<>(64);
    private static final Memo<Component, Component> ACTIONBAR = new Memo<>(128);
    private static final Memo<Component, Component> HELD = new Memo<>(64);
    private static final Memo<StyledText, StyledText> HELD_WYNNTILS = new Memo<>(64);
    private static final Memo<String, String> WAYPOINT = new Memo<>(128);

    private Hud() {}

    /** 場所がオンで、原文を見るキーを押していないか */
    public static boolean active(Place p) {
        return Settings.get().place(p) && !original();
    }

    /** 原文を見せるときか（チャット欄・文字の入力欄で打っている間は、大文字を打つための Shift で切り替えない） */
    public static boolean original() {
        return Original.viewing();
    }

    static int stamp() {
        return Translations.generation();
    }

    static void warn(String what, Throwable e) {
        if (failures++ < 10) LOG.warn("[wynntaro] {}を訳せませんでした（原文のまま出します）: {}", what, e.toString());
    }

    // ---- タイトル・サブタイトル ----

    // タイトルとサブタイトルは毎フレーム交互に来るので、覚えを分ける（同じものが続けば表を引かずに返せるように）。
    // WynnMod が英語で見分ける討伐戦の終わりのタイトルは、WynnMod が入っている間は英語のまま（判定も覚えの中で 1 回だけ）

    public static Component title(Component c) {
        return simple(Place.TITLE, c, TITLE, () -> new HudEnv(Place.TITLE, true, Place.TITLE), true, "タイトル");
    }

    public static Component subtitle(Component c) {
        return simple(Place.TITLE, c, SUBTITLE, () -> new HudEnv(Place.TITLE, true, Place.TITLE), true, "サブタイトル");
    }

    // ---- ボスバー ----

    public static Component bossbar(Component c) {
        return simple(Place.BOSSBAR, c, BOSSBAR, () -> new HudEnv(Place.BOSSBAR, true, Place.BOSSBAR), false, "ボスバー");
    }

    private static Component simple(Place p, Component c, Memo<Component, Component> memo, Supplier<HudEnv> env,
                                    boolean wynnModKeep, String what) {
        if (c == null) return null;
        try {
            if (!active(p)) return c;
            return memo.get(c, stamp(), k -> {
                if (wynnModKeep && WynnModKeep.keep(k.getString())) return k;
                // 位置を焼き込んだ字（英字がふつうでないフォント）は訳さない（アクションバーと同じ見分け）
                List<Seg<Style>> out = BarRuns.lines(McText.segs(k), env.get());
                return out == null ? k : McText.join(out);
            });
        } catch (Throwable e) {
            warn(what, e);
            return c;
        }
    }

    // ---- アクションバー（会話以外） ----

    /** アクションバーの文字を描く直前。会話の枠（段 3 で組み直したもの）は何もしない */
    public static Component actionBar(Component c) {
        if (c == null) return null;
        try {
            if (!active(Place.ACTIONBAR)) return c;
            return ACTIONBAR.get(c, stamp(), k -> {
                List<Seg<Style>> segs = McText.segs(k);
                HudEnv env = new HudEnv(Place.ACTIONBAR, false, Place.ACTIONBAR);
                for (Seg<Style> s : segs) {
                    String f = env.font(s.style());
                    // 会話の枠（hud/dialogue/…）と、wynntaro が組み直した会話の字（wynntaro:dialogue/…）は段 3 の受け持ち
                    if (f.startsWith("hud/dialogue/") || f.startsWith("dialogue/")) return k;
                }
                List<Seg<Style>> out = BarRuns.translate(segs, env);
                return out == null ? k : McText.join(out);
            });
        } catch (Throwable e) {
            warn("アクションバー", e);
            return c;
        }
    }

    // ---- 持っているアイテムの名前（ホットバーの上） ----

    private static int heldStamp() {
        return stamp() * 3 + Names.itemMode().ordinal();   // アイテム名の出し方（3 つ）も合わせた印
    }

    /** バニラの表示（Gui の持っているアイテムの名前） */
    public static Component heldName(Component c) {
        if (c == null) return null;
        try {
            if (!active(Place.ITEM_NAME) || Names.itemMode() == Names.Mode.ORIGINAL) return c;
            return HELD.get(c, heldStamp(), Hud::heldNameNow);
        } catch (Throwable e) {
            warn("持っているアイテムの名前", e);
            return c;
        }
    }

    /** Wynntils の表示（HeldItemNameOverlay） */
    public static StyledText heldName(StyledText t) {
        if (t == null) return null;
        try {
            if (!active(Place.ITEM_NAME) || Names.itemMode() == Names.Mode.ORIGINAL) return t;
            return HELD_WYNNTILS.get(t, heldStamp(), k -> {
                Component in = k.getComponent();
                Component out = heldNameNow(in);
                return out == in ? k : StyledText.fromComponent(out);
            });
        } catch (Throwable e) {
            warn("持っているアイテムの名前", e);
            return t;
        }
    }

    private static Component heldNameNow(Component c) {
        List<List<Seg<Style>>> in = List.of(McText.segs(c));
        List<List<Seg<Style>>> out = TipText.translate(in, new HudEnv(Place.ITEM_NAME, false, Place.ITEM_NAME), true);
        return out == in ? c : McText.join(out.get(0));
    }

    // ---- 地図の目印の文字（ウェイポイントの説明） ----

    /** Wynntils が空中に出す目印の説明（書式の印 § の入った文字列）。訳の表は waypoint → world → tracker → gui */
    public static String waypoint(String s) {
        if (s == null || s.isEmpty()) return s;
        try {
            if (!active(Place.WAYPOINT)) return s;
            return WAYPOINT.get(s, stamp(), k -> {
                StyledText st = StyledText.fromString(k);
                List<Seg<Style>> out = Lines.translate(McText.segs(st.getComponent()),
                        new HudEnv(Place.WORLD, true, Place.WAYPOINT, Place.WORLD, Place.TRACKER, Place.GUI));
                return out == null ? k : StyledText.fromComponent(McText.join(out)).getString();
            });
        } catch (Throwable e) {
            warn("地図の目印の文字", e);
            return s;
        }
    }
}
