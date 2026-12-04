package wynntaro.compat;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.contents.TranslatableContents;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import wynntaro.Original;
import wynntaro.Place;
import wynntaro.Settings;
import wynntaro.Translations;
import wynntaro.collect.Collector;
import wynntaro.match.Dictionary;
import wynntaro.tooltip.TooltipHook;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Wynnventory への手当て（段 6）。Wynnventory の mixin（wynntaro.compat.mixin.wynnventory）から呼ぶ。
 *
 * 翻訳キーで出る言葉は言語表（LangTable の lang-wynnventory.json）で訳す。ここで扱うのは英語が焼き込まれた所:
 * - ボタンの文字（絞り込みのボタンの説明など）・文字部品（報酬の画面の見出し・箱の名前）: 画面の言葉の表（gui.json・gui-wynnventory.json）と用語表
 * - お気に入りの通知の本文: アイテム名の表と用語表
 * - 価格の窓: 横に置くアイテムの説明を、wynntaro が訳した形にしてから位置を決めさせる（英語の幅で置くと重なるため）。
 *   価格の窓の焼き込みの文（No data yet. など）も画面の言葉の表で訳す
 * 訳の無い焼き込みの文は、画面の言葉（gui）として集める。翻訳キーの言葉は集めない（tools/ の一覧から訳す）。
 * どこも、原文を見るキーを押している間・設定で手当てをオフにしているときは英語のまま。失敗したら英語のまま。
 */
public final class WynnventoryText {
    private static final Logger LOG = LoggerFactory.getLogger("wynntaro");
    private static final Set<String> NOTED = ConcurrentHashMap.newKeySet();
    private static final int NOTED_MAX = 2000;
    private static int failures;

    private WynnventoryText() {}

    private static boolean active() {
        return OtherMod.WYNNVENTORY.on() && !Original.showing();
    }

    // ---- 部品 ----

    /** ボタンの文字（getLabel の戻り値） */
    public static String label(String en) {
        try {
            if (en == null || en.isEmpty() || !active()) return en;
            String ja = lookup(en);
            if (ja == null) {
                missing(en);
                return en;
            }
            return ja;
        } catch (Throwable e) {
            warn("ボタンの文字", e);
            return en;
        }
    }

    /** 文字部品の文字（描く直前） */
    public static Component text(Component c) {
        try {
            if (c == null || !active() || fromLang(c)) return c;
            Component out = replace(c);
            return out == null ? c : out;
        } catch (Throwable e) {
            warn("文字部品", e);
            return c;
        }
    }

    /**
     * お気に入りの通知の本文（通知を作るときに 1 回）。Wynnventory は報酬の一覧を裏のスレッドで受け取って、そのまま
     * ここに来る（FavouriteNotifyFeature.showToasts は CompletableFuture の続きで呼ばれる。jar で確かめた）。
     * キーの状態はゲームのスレッドからしか見ないので、ほかのスレッドで作る通知は原文を見るキーにかかわらず訳す。
     */
    public static Component toast(Component c) {
        try {
            if (c == null || !OtherMod.WYNNVENTORY.on() || BakedText.showingOriginal()) return c;
            boolean keepName = Settings.get().itemNamesOriginal;
            String ja = WynnventoryWords.toast(c.getString(),
                    n -> keepName ? null : plain(Place.ITEM_NAME, n),
                    p -> {
                        String t = Translations.term(p);
                        return t != null ? t : plain(Place.GUI, p);
                    });
            return ja == null ? c : Component.literal(ja).setStyle(c.getStyle());
        } catch (Throwable e) {
            warn("お気に入りの通知", e);
            return c;
        }
    }

    // ---- 価格の窓 ----

    /**
     * 価格の窓の横に置くアイテムの説明: wynntaro が画面に出す形（訳した形）にする。
     * 説明は wynntaro が訳して出すので、手当てをオフにしていても位置はこちらに合わせる（重ならないように）。
     */
    public static List<Component> items(List<Component> lines) {
        try {
            if (lines == null) return lines;
            // 毎フレーム呼ばれるので、直前と同じ行・同じ状態なら前の結果を返す（説明の訳の鍵を毎回作らない）
            ItemsMemo m = itemsMemo;
            int g = Translations.generation();
            boolean original = Original.showing();
            boolean keepName = Settings.get().itemNamesOriginal;
            boolean place = Settings.get().place(Place.TOOLTIP);
            if (m != null && m.generation == g && m.original == original && m.keepName == keepName && m.place == place
                    && sameLines(m.in, lines)) {
                // 訳さなかった（渡された list のまま返した）ときは、今回渡された list を返す（前の list は相手が使い回して書き換えるかもしれない）
                return m.out == null ? lines : m.out;
            }
            List<Component> out = TooltipHook.shown(lines);
            // 覚えるのは写し（相手が同じ list を書き換えて使い回しても、前の行と比べられるように）
            itemsMemo = new ItemsMemo(new ArrayList<>(lines), out == lines ? null : out, g, original, keepName, place);
            return out;
        } catch (Throwable e) {
            warn("価格の窓の位置", e);
            return lines;
        }
    }

    /** 価格の窓の横の説明の、直前の結果 */
    private record ItemsMemo(List<Component> in, List<Component> out, int generation, boolean original, boolean keepName, boolean place) {}

    private static volatile ItemsMemo itemsMemo;

    /** 前と同じ行か（同じ部品なら中を見ない。違う部品なら中身で比べる） */
    static boolean sameLines(List<Component> a, List<Component> b) {
        if (a == b) return true;
        if (a == null || b == null || a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); i++) {
            Component x = a.get(i), y = b.get(i);
            if (x != y && (x == null || !x.equals(y))) return false;
        }
        return true;
    }

    /**
     * 文字部品の幅を測るときの文字（TextWidget のコンストラクタが幅を決めるところ）。描くときに訳した字になるので、幅も
     * 訳した字で測る。原文を見るキーで英語に戻ることもあるので、英語と訳の広いほうにする（どちらでもはみ出さない）。
     */
    public static FormattedText widthText(FormattedText t) {
        try {
            if (!(t instanceof Component c) || !OtherMod.WYNNVENTORY.on() || fromLang(c)) return t;
            Component ja = replace(c);
            if (ja == null) return t;
            var font = net.minecraft.client.Minecraft.getInstance().font;
            return font.width(ja) > font.width(c) ? ja : t;
        } catch (Throwable e) {
            warn("文字部品の幅", e);
            return t;
        }
    }

    /** 価格の窓の行: 翻訳キーの行はそのまま（言語表で訳す）、焼き込みの行は画面の言葉の表で */
    public static List<Component> price(List<Component> lines) {
        try {
            if (lines == null || lines.isEmpty() || !active()) return lines;
            List<Component> out = null;
            for (int i = 0; i < lines.size(); i++) {
                Component c = lines.get(i);
                Component r = c == null || fromLang(c) ? null : replace(c);
                if (r != null) {
                    if (out == null) out = new ArrayList<>(lines);
                    out.set(i, r);
                }
            }
            return out == null ? lines : out;
        } catch (Throwable e) {
            warn("価格の窓", e);
            return lines;
        }
    }

    // ---- 中身 ----

    /** まるごとの訳があれば、最初のかけらの形（色）で置き換えたもの。無ければ null（集める） */
    private static Component replace(Component c) {
        String en = c.getString();
        if (en.isBlank()) return null;
        String lead = en.substring(0, en.length() - en.stripLeading().length());
        String ja = lookup(en.strip());
        if (ja == null) {
            missing(en.strip());
            return null;
        }
        MutableComponent out = Component.literal(lead + ja);
        return out.setStyle(firstStyle(c));
    }

    private static Style firstStyle(Component c) {
        Style[] first = {null};
        c.visit((style, text) -> {
            if (!text.isEmpty()) {
                first[0] = style;
                return Optional.of(Boolean.TRUE);
            }
            return Optional.empty();
        }, Style.EMPTY);
        return first[0] == null ? c.getStyle() : first[0];
    }

    /** 画面の言葉の表 → 用語表 */
    private static String lookup(String en) {
        String ja = plain(Place.GUI, en);
        return ja != null ? ja : Translations.term(en);
    }

    private static String plain(Place p, String en) {
        Dictionary.Hit h = Translations.lookup(p, en);
        return h == null ? null : h.plain();
    }

    /** 翻訳キーで出る言葉か（中のどこかに翻訳キーがあれば、言語表に任せる） */
    static boolean fromLang(Component c) {
        if (c.getContents() instanceof TranslatableContents) return true;
        for (Component s : c.getSiblings()) if (fromLang(s)) return true;
        return false;
    }

    private static void missing(String en) {
        if (!Collector.enabled() || !WynnventoryWords.collectable(en)) return;
        if (NOTED.size() > NOTED_MAX) NOTED.clear();
        if (NOTED.add(en)) Collector.note(Place.GUI, en, null, -1, null, null);
    }

    private static void warn(String what, Throwable e) {
        if (failures++ < 5) LOG.warn("[wynntaro] Wynnventory の{}を訳せませんでした（英語のまま出します）: {}", what, e.toString());
    }
}
