package wynntaro.dialogue;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 会話の英文と話し手の「ならした形」（受け口の normText・normSpeaker と同じ）。
 * 空白を抜き、小文字に、数字は #、名前の穴（{p} {u}）は ¤、アイコン・色の印は外す。
 * 訳ファイルの鍵（{~} {p} の入った形）にも、ゲームに出た英文にも同じように使える。
 */
public final class DialogueNorm {
    private static final Pattern TAGS = Pattern.compile("<[^>]*>");
    private static final Pattern MARKS = Pattern.compile("\\{c\\d+\\}|\\{c:#[0-9A-Fa-f]{6}\\}|\\{/\\}|\\{#\\d*\\}");
    private static final Pattern NAMES = Pattern.compile("(?i)\\{p\\d*\\}|\\{u\\d*\\}|\\{playername\\}|_Player_");
    private static final Pattern NUMBER_HOLES = Pattern.compile("\\{~\\d*\\}|\\{\\d+\\}");
    static final Pattern NUMBER = Pattern.compile("\\d+(?:[.,]\\d+)*");
    private static final Pattern ICONS = Pattern.compile("[\\x{E000}-\\x{F8FF}\\x{F0000}-\\x{10FFFF}]");

    private DialogueNorm() {}

    /** 英文（または訳ファイルの鍵）をならす */
    public static String text(String s) {
        if (s == null) return "";
        String t = TAGS.matcher(s).replaceAll("");
        t = MARKS.matcher(t).replaceAll("");
        t = NAMES.matcher(t).replaceAll("¤");
        t = NUMBER_HOLES.matcher(t).replaceAll("#");
        t = NUMBER.matcher(t).replaceAll("#");
        t = t.replaceAll("[‘’ʼ]", "'").replaceAll("[“”]", "\"").replace("…", "...");
        t = ICONS.matcher(t).replaceAll("");
        StringBuilder sb = new StringBuilder(t.length());
        t.codePoints().forEach(cp -> {
            if (!Character.isWhitespace(cp) && cp != 0x200C) sb.appendCodePoint(cp);
        });
        return sb.toString().toLowerCase(Locale.ROOT);
    }

    /** 話し手をならす */
    public static String speaker(String s) {
        if (s == null) return "";
        String t = ICONS.matcher(TAGS.matcher(s).replaceAll("")).replaceAll("");
        StringBuilder sb = new StringBuilder(t.length());
        t.codePoints().forEach(cp -> {
            if (!Character.isWhitespace(cp) && cp != 0x200C) sb.appendCodePoint(cp);
        });
        return sb.toString().toLowerCase(Locale.ROOT);
    }

    /** 文に出てきた数字（出てきた順） */
    public static List<String> numbers(String s) {
        List<String> out = new ArrayList<>();
        if (s == null) return out;
        Matcher m = NUMBER.matcher(s);
        while (m.find()) out.add(m.group());
        return out;
    }

    /**
     * ならした名前（小文字・空白なし）を、元の文の中の元の書き方に戻す。見つからなければならした形のまま。
     */
    public static String recover(String normalized, String original) {
        if (normalized == null || normalized.isEmpty() || original == null) return normalized;
        StringBuilder re = new StringBuilder();
        normalized.codePoints().forEach(cp -> {
            if (re.length() > 0) re.append("\\s*");
            String c = new String(Character.toChars(cp));
            re.append(switch (c) {
                case "'" -> "['‘’ʼ]";
                case "#" -> "\\d+(?:[.,]\\d+)*";   // ならした形では数字は #
                default -> Pattern.quote(c);
            });
        });
        try {
            Matcher m = Pattern.compile(re.toString(), Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE).matcher(original);
            return m.find() ? m.group() : normalized;
        } catch (Exception e) {
            return normalized;
        }
    }
}
