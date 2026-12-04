package wynntaro.text;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 行の形を見分ける小物（Minecraft は使わない）。
 * Wynncraft の字は、見た目のための空き（À や私用領域の字）が混ざるので、探す前にそろえる。
 */
public final class Shapes {
    private static final Pattern ENGLISH = Pattern.compile("[A-Za-z]{2,}");
    /** 名前の後ろに付く飾り: [95.3%]・(+3)・★ など */
    private static final Pattern NAME_TAIL = Pattern.compile(
            "\\s*(?:\\[[^\\[\\]]*\\]|\\([^()]*\\)|[^\\p{L}\\p{N}'\\-\\s.!?:]+)$");
    /** 数値の頭（+12%・-3/3s・1,200・+5 など） */
    private static final Pattern NUM_HEAD = Pattern.compile("^[+\\-]?\\d[\\d,.]*(?:%|/[35]s|/s|s|x)?\\s+");
    /** 数値の後ろ（ +12%・: 5・ [87%] など） */
    private static final Pattern NUM_TAIL = Pattern.compile(
            "(\\s*[:：]?\\s*[+\\-]?\\d[\\d,.]*(?:%|/[35]s|/s|s|x)?)?(\\s*\\[[^\\]]*\\])?$");

    private Shapes() {}

    public static boolean hasEnglish(String s) {
        return s != null && ENGLISH.matcher(s).find();
    }

    /** ひらがな・カタカナ・漢字が入っているか（もう訳した文か） */
    public static boolean hasJapanese(String s) {
        if (s == null) return false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if ((c >= 0x3040 && c <= 0x30FF) || (c >= 0x4E00 && c <= 0x9FFF)) return true;
        }
        return false;
    }

    public static boolean isIcon(int cp) {
        return (cp >= 0xE000 && cp <= 0xF8FF) || cp >= 0xF0000;
    }

    /** 見た目のためだけの字（空白・À・アイコン）しか無いか */
    public static boolean decorOnly(String s) {
        if (s == null) return true;
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            if (!(Character.isWhitespace(cp) || cp == 0xC0 || isIcon(cp) || cp == 0x200B)) return false;
            i += Character.charCount(cp);
        }
        return true;
    }

    /** 探すときの形: アイコンを外し、À を空白に、空白のひと続きを 1 つに（改行は残す） */
    public static String lookupForm(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            i += Character.charCount(cp);
            if (isIcon(cp) || cp == 0x200B) continue;
            sb.appendCodePoint(cp == 0xC0 ? ' ' : cp);
        }
        String[] lines = sb.toString().split("\n", -1);
        StringBuilder out = new StringBuilder();
        for (int k = 0; k < lines.length; k++) {
            if (k > 0) out.append('\n');
            out.append(lines[k].replaceAll("[ \\t\\u00A0]+", " ").strip());
        }
        return out.toString().strip();
    }

    /** 長さを変えずにそろえた形（位置を元の文に戻すため）: À とアイコンを空白に */
    public static String sameLength(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            boolean icon = (c >= 0xE000 && c <= 0xF8FF) || Character.isSurrogate(c);
            sb.append(c == 0xC0 || icon ? ' ' : c);
        }
        return sb.toString();
    }

    /** アイテム名の行から、名前だけを取り出す（後ろの [95%]・★ などを外す） */
    public static String nameCore(String plain) {
        String s = lookupForm(plain);
        for (int k = 0; k < 6; k++) {
            Matcher m = NAME_TAIL.matcher(s);
            if (!m.find() || m.start() == 0) break;
            s = s.substring(0, m.start()).strip();
        }
        return s;
    }

    /**
     * 数値の付いた言葉の行を「頭の数値・言葉・後ろの数値」に分ける。言葉が取れなければ null。
     * 例: 「+12% Walk Speed」→ [「+12% 」, 「Walk Speed」, 「」]、「Strength: +5」→ [「」, 「Strength」, 「: +5」]
     */
    public static String[] splitStat(String core) {
        String pre = "", rest = core;
        Matcher h = NUM_HEAD.matcher(rest);
        if (h.find()) {
            pre = h.group();
            rest = rest.substring(h.end());
        }
        Matcher t = NUM_TAIL.matcher(rest);
        String suf = "";
        if (t.find() && t.start() < rest.length()) {
            suf = rest.substring(t.start());
            rest = rest.substring(0, t.start());
        }
        String label = rest.strip();
        if (!hasEnglish(label) || (pre.isEmpty() && suf.isEmpty())) return null;
        return new String[]{pre, label, suf};
    }

    /** 文らしい行か（説明の文のまとまりとしてつないでみる行） */
    public static boolean prose(String plain) {
        if (plain == null || plain.length() < 12) return false;
        int letters = 0;
        for (int i = 0; i < plain.length(); i++) if (Character.isLetter(plain.charAt(i))) letters++;
        if (letters < 8 || letters * 10 < plain.length() * 6) return false;
        return !plain.matches(".*[+\\-]\\d.*") && !plain.strip().endsWith(":");
    }
}
