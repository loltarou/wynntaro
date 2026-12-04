package wynntaro.compat;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import wynntaro.Original;
import wynntaro.Place;
import wynntaro.Settings;
import wynntaro.Translations;
import wynntaro.gui.SearchText;
import wynntaro.match.Dictionary;
import wynntaro.text.Names;

import java.util.HashMap;
import java.util.Map;
import java.util.function.ToIntFunction;

/**
 * WynnMarketSearch への手当て（段 6）。WynnMarketSearch の mixin（wynntaro.compat.mixin.wms）から呼ぶ。
 *
 * - 検索: WynnMarketSearch の比べ方で外れて、探す言葉に日本語が入っているときだけ、アイテム名の訳で比べ直す（SearchText と同じ考え）。
 *   アイテムの数だけ何度も呼ばれるので、名前ごとの訳（比べる形）を覚えておく（訳ファイルを読み直したら捨てる）
 * - 一覧の行: 英語の名前の右に、入りきる分だけ訳した名前を薄い色で添える。入りきらなければ「…」で切る。場所が足りなければ添えない
 * 取引所に送る名前は WynnMarketSearch のまま（英語）。原文を見るキーを押している間は添えない。
 */
public final class WmsText {
    private static final Logger LOG = LoggerFactory.getLogger("wynntaro");
    /** 添える名前の色（灰色。赤・緑は使わない） */
    private static final int COLOR = 0xFF9A9A9A;
    /** 行の右の端に WynnMarketSearch が描く印（お気に入りの星）の分 */
    private static final int RIGHT_RESERVED = 16;
    private static final int GAP = 6;
    private static final int MIN_ROOM = 24;
    private static final String NONE = "";

    private static final Map<String, String> NORMS = new HashMap<>();
    private static int generation = -1;
    private static int failures;

    private WmsText() {}

    // ---- 検索 ----

    /** query（日本語入り）がアイテム名 en の訳に入っているか */
    public static boolean matches(String en, String query) {
        try {
            if (en == null || query == null || !OtherMod.WMS.on() || SearchText.ascii(query)) return false;
            String q = SearchText.norm(query);
            if (q.isEmpty()) return false;
            String ja = norm(en);
            return !ja.isEmpty() && ja.contains(q);
        } catch (Throwable e) {
            warn("検索", e);
            return false;
        }
    }

    private static String norm(String en) {
        int g = Translations.generation();
        synchronized (NORMS) {
            if (g != generation) {
                NORMS.clear();
                generation = g;
            }
            String hit = NORMS.get(en);
            if (hit != null) return hit;
        }
        String ja = name(en);
        String n = ja == null ? NONE : SearchText.norm(ja);
        synchronized (NORMS) {
            if (NORMS.size() > 20000) NORMS.clear();
            NORMS.put(en, n);
        }
        return n;
    }

    private static String name(String en) {
        Dictionary.Hit h = Translations.lookup(Place.ITEM_NAME, en);
        if (h != null) return h.plain();
        String t = Translations.term(en);
        if (t != null) return t;
        h = Translations.lookup(Place.GUI, en);
        return h == null ? null : h.plain();
    }

    // ---- 一覧の行 ----

    /** 一覧の行を描いた最後に: 英語の名前（x+24 から描かれる）の右に訳した名前を添える */
    public static void drawName(GuiGraphics g, String en, int x, int y, int width, int height) {
        try {
            if (g == null || en == null || en.isEmpty() || !OtherMod.WMS.on() || Original.showing()
                    || Names.itemMode() == Names.Mode.ORIGINAL) return;
            String ja = name(en);
            if (ja == null || ja.equals(en)) return;
            Font font = Minecraft.getInstance().font;
            int nameX = x + 24;
            int start = nameX + font.width(en) + GAP;
            int room = x + width - RIGHT_RESERVED - start;
            String shown = fitMemo(ja, room, font::width);
            if (shown == null) return;
            g.drawString(font, shown, start, y + (height - 8) / 2, COLOR, false);
        } catch (Throwable e) {
            warn("一覧の行", e);
        }
    }

    /** fit の結果の覚え（（訳した名前, 幅）ごと）。一覧の行は毎フレーム描くので、字の幅を何度も測り直さない */
    private static final Map<String, String> FITS = new HashMap<>();
    static final int FITS_MAX = 2000;

    /** fit と同じ。同じ（名前, 幅）の組なら覚えた結果を返す。覚えが上限を超えたら全部捨てて覚え直す */
    static String fitMemo(String ja, int room, ToIntFunction<String> width) {
        if (ja == null) return null;
        String key = room + "\n" + ja;
        synchronized (FITS) {
            String hit = FITS.get(key);
            if (hit != null) return hit.isEmpty() ? null : hit;
        }
        String shown = fit(ja, room, width);
        synchronized (FITS) {
            if (FITS.size() >= FITS_MAX) FITS.clear();
            FITS.put(key, shown == null ? NONE : shown);
        }
        return shown;
    }

    /** 確かめ用: 覚えている数 */
    static int fitsSize() {
        synchronized (FITS) {
            return FITS.size();
        }
    }

    /** room の幅に入る形: そのまま入ればそのまま、入らなければ後ろを「…」に。場所が狭すぎれば null */
    public static String fit(String ja, int room, ToIntFunction<String> width) {
        if (ja == null || ja.isEmpty() || room < MIN_ROOM) return null;
        if (width.applyAsInt(ja) <= room) return ja;
        String dots = "…";
        int limit = room - width.applyAsInt(dots);
        int end = ja.length();
        while (end > 0 && width.applyAsInt(ja.substring(0, end)) > limit) end--;
        if (end < 2) return null;
        return ja.substring(0, end) + dots;
    }

    private static void warn(String what, Throwable e) {
        if (failures++ < 5) LOG.warn("[wynntaro] WynnMarketSearch の{}に失敗しました（元のまま出します）: {}", what, e.toString());
    }
}
