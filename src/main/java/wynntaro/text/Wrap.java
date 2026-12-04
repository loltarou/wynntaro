package wynntaro.text;

import java.util.ArrayList;
import java.util.List;
import java.util.function.ToIntFunction;

/**
 * 日本語の折り返し（幅は呼ぶ側の測り方で）。Minecraft の折り返しは空白でしか切らず、日本語では字の途中のどこでも切るので、
 * 禁則（行の頭に来てはいけない句読点・行の終わりに来てはいけない開き括弧）を守って自分で切る。
 *
 * - 英数字のひと続き（12,000・Lv.・{~} など）は途中で切らない
 * - 行の頭に来てはいけない字は、前の行にぶら下げる（はみ出しは 1 字まで許す）
 * - 行の終わりの開き括弧は次の行へ送る
 * - 最後の行が 1〜2 字だけにならないよう、前の行から字を回す
 */
public final class Wrap {
    /** 行の頭に来てはいけない字 */
    static final String NO_START = "、。，．・：；？！ー）」』】〕〉》’”…‥ゃゅょっャュョッァィゥェォぁぃぅぇぉゎヮヵヶ々〜～!?,.)]}:;%";
    /** 行の終わりに来てはいけない字 */
    static final String NO_END = "（「『【〔〈《‘“([{";

    private Wrap() {}

    /** 1 つの塊（英数字のひと続き・空白のひと続き・それ以外の 1 字） */
    static List<String> units(String s) {
        List<String> out = new ArrayList<>();
        int i = 0, n = s.length();
        while (i < n) {
            int cp = s.codePointAt(i);
            int j = i + Character.charCount(cp);
            if (cp == '{') {
                int close = s.indexOf('}', i);
                if (close > i && close - i <= 8) j = close + 1;   // {~1} などの穴はひとかたまり
            } else if (word(cp)) {
                while (j < n) {
                    int c = s.codePointAt(j);
                    if (word(c)) j += Character.charCount(c);
                    else if ((c == '.' || c == ',' || c == '\'' || c == '-' || c == '/' || c == '%' || c == '+')
                            && j + 1 < n && word(s.codePointAt(j + 1))) j += 1;
                    else if (c == '%') j += 1;
                    else break;
                }
            } else if (Character.isWhitespace(cp)) {
                while (j < n && Character.isWhitespace(s.codePointAt(j)) && s.charAt(j) != '\n') j++;
            }
            out.add(s.substring(i, j));
            i = j;
        }
        return out;
    }

    private static boolean word(int cp) {
        return cp < 128 && (Character.isLetterOrDigit(cp) || cp == '_');
    }

    private static boolean noStart(String u) {
        return u.length() == 1 && NO_START.indexOf(u.charAt(0)) >= 0;
    }

    private static boolean noEnd(char c) {
        return NO_END.indexOf(c) >= 0;
    }

    /** s を幅 width に収まるように折る。改行（\n）はそのまま行の区切りにする。 */
    public static List<String> wrap(String s, int width, ToIntFunction<String> measure) {
        List<String> out = new ArrayList<>();
        if (s == null || s.isEmpty()) return out;
        for (String para : s.split("\n", -1)) out.addAll(wrapOne(para, width, measure));
        return out;
    }

    private static List<String> wrapOne(String s, int width, ToIntFunction<String> measure) {
        List<String> lines = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        for (String u : units(s)) {
            boolean space = u.isBlank();
            if (space && cur.length() == 0) continue;
            String cand = cur + u;
            if (cur.length() == 0 || measure.applyAsInt(cand.stripTrailing()) <= width) {
                cur.append(u);
                continue;
            }
            if (space) {
                // 空白で行が終わる: 空白は捨てて次の行へ
                lines.add(cur.toString().strip());
                cur.setLength(0);
                continue;
            }
            if (noStart(u)) {
                // 行の頭に来てはいけない字は、前の行にぶら下げる
                cur.append(u);
                continue;
            }
            String carry = "";
            String line = cur.toString();
            if (line.length() > 1 && noEnd(line.charAt(line.length() - 1))) {
                carry = line.substring(line.length() - 1);
                line = line.substring(0, line.length() - 1);
            }
            lines.add(line.strip());
            cur.setLength(0);
            cur.append(carry).append(u);
        }
        if (cur.length() > 0 || lines.isEmpty()) lines.add(cur.toString().strip());
        balanceLast(lines, width, measure);
        return lines;
    }

    /** 最後の行が 1〜2 字だけなら、前の行の終わりの字を回す（英数字の途中・禁則は崩さない） */
    private static void balanceLast(List<String> lines, int width, ToIntFunction<String> measure) {
        int n = lines.size();
        if (n < 2) return;
        String last = lines.get(n - 1), prev = lines.get(n - 2);
        if (last.codePointCount(0, last.length()) > 2 || prev.codePointCount(0, prev.length()) < 6) return;
        while (last.codePointCount(0, last.length()) < 3 && prev.length() > 4) {
            int cp = prev.codePointBefore(prev.length());
            if (word(cp) || Character.isWhitespace(cp)) break;
            String c = new String(Character.toChars(cp));
            // 回した字が新しい行の頭に来てはいけない字なら、もう 1 字いっしょに回す
            String moved = c + last;
            prev = prev.substring(0, prev.length() - c.length());
            last = moved;
            if (measure.applyAsInt(last) > width) break;
            if (noStart(c) && prev.length() > 4) continue;
        }
        if (!last.isEmpty() && noStart(last.substring(0, 1)) && prev.length() > 1) {
            // 行の頭が禁則の字になったら、もう 1 字回す
            int cp = prev.codePointBefore(prev.length());
            if (!word(cp)) {
                String c = new String(Character.toChars(cp));
                prev = prev.substring(0, prev.length() - c.length());
                last = c + last;
            }
        }
        lines.set(n - 2, prev);
        lines.set(n - 1, last);
    }
}
