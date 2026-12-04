package wynntaro.compat;

import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Wynnventory に英語で焼き込まれた文の置き換え（Minecraft を使わない部分。確かめから直接呼ぶ）。
 *
 * - お気に入りの通知の本文: 「色+アイテム名+色 in 報酬の箱の短い名前」→「アイテム名（箱の名前）」
 * - 通知の「N more...」→「ほか N 件…」
 * - 集めてよい文か（数字だけ・記号だけ・長すぎるものは集めない）
 */
public final class WynnventoryWords {
    private static final Pattern FOUND = Pattern.compile("^((?:§.)*)(.+?)((?:§.)*) in ((?:§.)*)(.+)$");
    private static final Pattern MORE = Pattern.compile("^((?:§.)*)(\\d+) more\\.\\.\\.$");
    private static final Pattern WORD = Pattern.compile("[A-Za-z]{2,}");
    private static final int MAX = 80;

    private WynnventoryWords() {}

    /**
     * 通知の本文を訳す。name はアイテム名の訳、place は箱の名前の訳（どちらも無ければ null を返す関数）。
     * 置き換えられないとき（形が違う・どちらの訳も無い）は null。
     */
    public static String toast(String body, Function<String, String> name, Function<String, String> place) {
        if (body == null || body.isEmpty()) return null;
        Matcher more = MORE.matcher(body);
        if (more.matches()) return more.group(1) + "ほか " + more.group(2) + " 件…";
        Matcher m = FOUND.matcher(body);
        if (!m.matches()) return null;
        String item = m.group(2).strip(), pool = m.group(5).strip();
        String itemJa = name == null ? null : name.apply(item);
        String poolJa = place == null ? null : place.apply(pool);
        if (itemJa == null && poolJa == null) return null;
        String color = m.group(3);
        return m.group(1) + (itemJa == null ? item : itemJa) + color + "（" + m.group(4) + (poolJa == null ? pool : poolJa)
                + color + "）";
    }

    /** 訳が無いとき集めてよい文か: 英字の言葉があり、長すぎない */
    public static boolean collectable(String en) {
        if (en == null) return false;
        String s = en.strip();
        return !s.isEmpty() && s.length() <= MAX && WORD.matcher(s).find() && s.indexOf('§') < 0;
    }
}
