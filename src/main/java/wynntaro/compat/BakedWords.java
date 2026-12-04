package wynntaro.compat;

import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 焼き込みの英語の文 1 つを訳す決まり（Minecraft を使わない部分。確かめから直接呼ぶ）。
 *
 * - 頭の色の印（§a など）と空白、終わりの空白は外して表を引き、訳の前後に同じものを戻す
 * - 英字の無い文（記号・数字・空白だけ）は引かない
 * - 表を引くのは lookup（画面の言葉の表 → 用語表）。訳が無ければ null
 */
public final class BakedWords {
    private static final Pattern EDGES = Pattern.compile("^((?:§.|\\s)*)(.*?)(\\s*)$", Pattern.DOTALL);
    private static final Pattern WORD = Pattern.compile("[A-Za-z]");

    private BakedWords() {}

    /** 文を訳す。訳が無いとき・引かない文のときは null */
    public static String translate(String en, Function<String, String> lookup) {
        if (en == null || en.isEmpty() || lookup == null || !WORD.matcher(en).find()) return null;
        Matcher m = EDGES.matcher(en);
        if (!m.matches()) return null;
        String core = m.group(2);
        if (core.isEmpty()) return null;
        String ja = lookup.apply(core);
        if (ja == null || ja.isEmpty() || ja.equals(core)) return null;
        return m.group(1) + ja + m.group(3);
    }

    /** 表を引く形（頭の色の印と前後の空白を外したもの）。道具の一覧と同じ形。引かない文は null */
    public static String key(String en) {
        if (en == null || !WORD.matcher(en).find()) return null;
        Matcher m = EDGES.matcher(en);
        if (!m.matches() || m.group(2).isEmpty()) return null;
        return m.group(2);
    }

    /** 文の表（[行][列]）を訳した写し。どれも訳が無ければ元の表をそのまま返す */
    public static String[][] lines(String[][] table, Function<String, String> lookup) {
        if (table == null) return null;
        String[][] out = null;
        for (int i = 0; i < table.length; i++) {
            String[] row = table[i];
            if (row == null) continue;
            for (int j = 0; j < row.length; j++) {
                String ja = translate(row[j], lookup);
                if (ja == null) continue;
                if (out == null) {
                    out = new String[table.length][];
                    for (int k = 0; k < table.length; k++) out[k] = table[k] == null ? null : table[k].clone();
                }
                out[i][j] = ja;
            }
        }
        return out == null ? table : out;
    }
}
