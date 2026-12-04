package wynntaro.match;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 訳ファイルの 1 件の「鍵」（原文を穴あきにした形）を読んだもの。
 *
 * 穴の書き方（鍵の中）:
 *   {~} 数字（1,000 や 12.5 のようなカンマ・小数点も込み。符号や % は穴に入らないので鍵にそのまま書く）
 *   {#} アイコン（Wynncraft の独自フォントの記号。私用領域の文字が続いたひとかたまり）
 *   {u} プレイヤー名（英数字と _ の 1〜16 文字）
 *   {p} 地名・人名など（何が入っていてもよい。訳では用語表で日本語にする）
 *   {c1}…{/} のような色の指名は、鍵の中にあっても照合には使わない（訳文の側で使う）
 */
public final class Template {
    /** 穴の種類。文字は鍵に書く印 */
    public enum Hole {
        NUMBER('~'), ICON('#'), USER('u'), PLACE('p');

        public final char mark;

        Hole(char mark) {
            this.mark = mark;
        }

        static Hole of(char c) {
            for (Hole h : values()) if (h.mark == c) return h;
            return null;
        }
    }

    /** 数字のひとかたまり */
    static final String NUMBER_RE = "\\d+(?:[.,]\\d+)*";
    /** アイコンのひとかたまり（私用領域の文字） */
    static final String ICON_RE = "[\\x{E000}-\\x{F8FF}\\x{F0000}-\\x{10FFFF}]+";
    static final String USER_RE = "[A-Za-z0-9_]{1,16}";
    static final Pattern NUMBER = Pattern.compile(NUMBER_RE);
    static final Pattern ICON = Pattern.compile(ICON_RE);
    /** 鍵や訳文の中の穴（{~} {~2} {#} {u} {p1} など） */
    static final Pattern HOLE = Pattern.compile("\\{([~#up])(\\d*)\\}");
    /** 色の指名（{c1} {c:#RRGGBB} {/}） */
    static final Pattern COLOR = Pattern.compile("\\{c\\d+\\}|\\{c:#[0-9A-Fa-f]{6}\\}|\\{/\\}");

    public final String key;
    /** 穴の並び（鍵に出てきた順） */
    final List<Hole> holes;
    /** 鍵の文字だけの部分（穴の間） */
    final List<String> literals;
    /**
     * 数字とアイコンの穴しかなく、文字の部分に数字もアイコンも無い鍵か。
     * そういう鍵は、入ってきた文の数字・アイコンを穴に置き換えた形（骨組み）で表を引くだけで当たる。
     */
    final boolean simple;
    /** 骨組み（simple のときだけ意味がある） */
    final String skeleton;
    /** simple でない鍵の照合に使う形 */
    final Pattern regex;
    /** 最初の穴より前の文字の部分 */
    final String head;

    private Template(String key, List<Hole> holes, List<String> literals) {
        this.key = key;
        this.holes = List.copyOf(holes);
        this.literals = List.copyOf(literals);
        boolean s = true;
        for (Hole h : holes) if (h == Hole.USER || h == Hole.PLACE) s = false;
        for (String l : literals) if (NUMBER.matcher(l).find() || ICON.matcher(l).find()) s = false;
        this.simple = s;
        StringBuilder sk = new StringBuilder();
        StringBuilder re = new StringBuilder();
        for (int i = 0; i < literals.size(); i++) {
            sk.append(literals.get(i));
            if (!literals.get(i).isEmpty()) re.append(Pattern.quote(literals.get(i)));
            if (i < holes.size()) {
                sk.append('{').append(holes.get(i).mark).append('}');
                re.append(switch (holes.get(i)) {
                    case NUMBER -> "(" + NUMBER_RE + ")";
                    case ICON -> "(" + ICON_RE + ")";
                    case USER -> "(" + USER_RE + ")";
                    case PLACE -> "(.+?)";
                });
            }
        }
        this.skeleton = sk.toString();
        this.regex = s ? null : Pattern.compile(re.toString(), Pattern.DOTALL);
        this.head = literals.get(0);
    }

    /** 鍵を読む。 */
    public static Template parse(String key) {
        String k = COLOR.matcher(key).replaceAll("");
        List<Hole> holes = new ArrayList<>();
        List<String> literals = new ArrayList<>();
        Matcher m = HOLE.matcher(k);
        int last = 0;
        while (m.find()) {
            literals.add(k.substring(last, m.start()));
            holes.add(Hole.of(m.group(1).charAt(0)));
            last = m.end();
        }
        literals.add(k.substring(last));
        return new Template(k, holes, literals);
    }

    public int count(Hole h) {
        int n = 0;
        for (Hole x : holes) if (x == h) n++;
        return n;
    }

    public boolean hasHoles() {
        return !holes.isEmpty();
    }

    /**
     * 訳文の穴の数がこの鍵と合うか。
     * {~} {#} {p} は鍵と同じ数、{u} は鍵より少ないのはよい（「あなた」などにしてよい）。番号付き（{~2}）は鍵にある数までの番号だけ。
     * 合わなければ理由、合えば null を返す。
     */
    public String checkTranslation(String ja) {
        int[] n = new int[Hole.values().length];
        Matcher m = HOLE.matcher(ja);
        while (m.find()) {
            Hole h = Hole.of(m.group(1).charAt(0));
            n[h.ordinal()]++;
            if (!m.group(2).isEmpty()) {
                int i = Integer.parseInt(m.group(2));
                if (i < 1 || i > count(h)) return "訳の {" + h.mark + i + "} に当たる穴が原文にありません";
            }
        }
        for (Hole h : Hole.values()) {
            int want = count(h), got = n[h.ordinal()];
            if (h == Hole.USER ? got > want : got != want)
                return "{" + h.mark + "} の数が合いません（原文 " + want + "、訳 " + got + "）";
        }
        return null;
    }

    /** 文の数字とアイコンを穴に置き換えた形（骨組み）を作る。出てきた数字・アイコンは順に out に入れる。 */
    public static String skeleton(String text, List<String> numbers, List<String> icons) {
        StringBuilder sb = new StringBuilder();
        int i = 0, n = text.length();
        while (i < n) {
            int cp = text.codePointAt(i);
            int len = Character.charCount(cp);
            if (Character.isDigit(cp) && cp < 128) {
                Matcher m = NUMBER.matcher(text);
                m.region(i, n);
                m.lookingAt();
                if (numbers != null) numbers.add(m.group());
                sb.append("{~}");
                i = m.end();
            } else if (isIcon(cp)) {
                int j = i;
                while (j < n && isIcon(text.codePointAt(j))) j += Character.charCount(text.codePointAt(j));
                if (icons != null) icons.add(text.substring(i, j));
                sb.append("{#}");
                i = j;
            } else {
                sb.appendCodePoint(cp);
                i += len;
            }
        }
        return sb.toString();
    }

    static boolean isIcon(int cp) {
        return (cp >= 0xE000 && cp <= 0xF8FF) || cp >= 0xF0000;
    }

    /** 色の指名を取り除く（色を付けずに文字だけ使うとき）。 */
    public static String stripColors(String s) {
        return COLOR.matcher(s).replaceAll("");
    }

    @Override
    public String toString() {
        return key;
    }
}
