package wynntaro.machine;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * プレイヤーの発言を本人の鍵の訳し先（DeepL など）に送る前に、個人の情報になりそうな所を {n1} {n2}… に置き換え、
 * 訳が返ってきたら元に戻す。元の文字は手元に持っているだけで、どこにも送らない。
 *
 * 置き換えるもの（この順）: メールの形、URL・ドメインの形、Discord の古い名前の形（name#1234）、@ 付きの呼びかけ、
 * 長い数字（5 けた以上、電話番号のような区切り入りも）、名前の一覧（タブの一覧のプレイヤー・自分）。
 * 形で見分けるだけなので、消しきれないことがある（設定画面にもそう書く）。
 */
public final class Masker {
    /** 置き換えた結果。text を送り、返ってきた訳を restore に通す。 */
    public record Masked(String text, List<String> originals) {
        public boolean changed() {
            return !originals.isEmpty();
        }

        /** 訳の中の {nK} を元に戻す。訳で消えてしまったものは、最後にかっこで添える（なくさない）。 */
        public String restore(String translated) {
            if (originals.isEmpty() || translated == null) return translated;
            boolean[] used = new boolean[originals.size()];
            Matcher m = TOKEN.matcher(translated);
            StringBuilder sb = new StringBuilder();
            while (m.find()) {
                int i = Integer.parseInt(m.group(1)) - 1;
                String v = i >= 0 && i < originals.size() ? originals.get(i) : m.group();
                if (i >= 0 && i < used.length) used[i] = true;
                m.appendReplacement(sb, Matcher.quoteReplacement(v));
            }
            m.appendTail(sb);
            List<String> lost = new ArrayList<>();
            for (int i = 0; i < used.length; i++) if (!used[i]) lost.add(originals.get(i));
            if (!lost.isEmpty()) sb.append("（").append(String.join(" ", lost)).append("）");
            return sb.toString();
        }
    }

    static final Pattern TOKEN = Pattern.compile("\\{\\s*n\\s*(\\d+)\\s*\\}");

    private static final List<Pattern> SHAPES = List.of(
            // メール
            Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9-]+(?:\\.[A-Za-z0-9-]+)+"),
            // URL
            Pattern.compile("(?i)\\b(?:https?://|www\\.)\\S+"),
            // ドメインの形（discord.gg/xxx、example.com など）
            Pattern.compile("(?i)\\b[a-z0-9-]+(?:\\.[a-z0-9-]+)*\\.(?:com|net|org|gg|io|me|jp|co|tv|xyz|app|dev|link|info|ly|be|to)\\b(?:/\\S*)?"),
            // Discord の古い名前の形
            Pattern.compile("[A-Za-z0-9_.]{2,32}#\\d{4}\\b"),
            // @ 付きの呼びかけ
            Pattern.compile("@[A-Za-z0-9_.]{2,32}"),
            // 長い数字（電話番号のように区切りが入るものも）
            Pattern.compile("\\d(?:[\\d\\s().+-]{3,}\\d)"));

    private static final Pattern LONG_DIGITS = Pattern.compile("\\d");

    private Masker() {}

    public static Masked mask(String text, Collection<String> names) {
        List<String> originals = new ArrayList<>();
        String s = text;
        for (int i = 0; i < SHAPES.size(); i++) {
            Pattern p = SHAPES.get(i);
            boolean digits = i == SHAPES.size() - 1;
            s = replace(s, p, originals, digits);
        }
        if (names != null) {
            List<String> sorted = new ArrayList<>();
            for (String n : names) if (n != null && n.length() >= 3) sorted.add(n);
            sorted.sort(Comparator.comparingInt(String::length).reversed());   // 長い名前から
            for (String n : sorted) {
                Pattern p = Pattern.compile("(?<![A-Za-z0-9_])" + Pattern.quote(n) + "(?![A-Za-z0-9_])", Pattern.CASE_INSENSITIVE);
                s = replace(s, p, originals, false);
            }
        }
        return new Masked(s, List.copyOf(originals));
    }

    private static String replace(String s, Pattern p, List<String> originals, boolean digitsOnly) {
        Matcher m = p.matcher(s);
        StringBuilder sb = new StringBuilder();
        boolean any = false;
        while (m.find()) {
            String hit = m.group();
            // すでに置き換えた印の中は触らない
            if (TOKEN.matcher(hit).find() || insideToken(s, m.start())) {
                m.appendReplacement(sb, Matcher.quoteReplacement(hit));
                continue;
            }
            if (digitsOnly && LONG_DIGITS.matcher(hit).results().count() < 5) {
                m.appendReplacement(sb, Matcher.quoteReplacement(hit));
                continue;
            }
            originals.add(hit);
            m.appendReplacement(sb, Matcher.quoteReplacement("{n" + originals.size() + "}"));
            any = true;
        }
        if (!any) return s;
        m.appendTail(sb);
        return sb.toString();
    }

    private static boolean insideToken(String s, int at) {
        int open = s.lastIndexOf("{n", at);
        if (open < 0) return false;
        int close = s.indexOf('}', open);
        return close >= at;
    }
}
