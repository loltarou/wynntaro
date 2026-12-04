package wynntaro.gui;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Wynntils の通知で、同じ知らせが重なったときに後ろへ付く回数（MessageContainer が付ける「 §7[x2]」）。
 * 書式の印を外した文から、回数の前の文と回数を分ける。Minecraft は使わない。
 */
public final class NoticeCount {
    /** 回数の印の形（Wynntils 4.2.20 の MessageContainer.updateRenderTask と同じ。書式の印は外した形で見る） */
    private static final Pattern COUNT = Pattern.compile("^(.*\\S) \\[x(\\d+)\\]$", Pattern.DOTALL);

    /** 回数の前の文と、回数 */
    public record Split(String base, int count) {}

    private NoticeCount() {}

    /** 後ろに回数の付いた文なら分ける。付いていなければ null */
    public static Split split(String plain) {
        if (plain == null) return null;
        Matcher m = COUNT.matcher(plain);
        if (!m.matches()) return null;
        try {
            return new Split(m.group(1), Integer.parseInt(m.group(2)));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** Wynntils が後ろに付けるのと同じ回数の印（書式の印つき） */
    public static String suffix(int count) {
        return " §7[x" + count + "]";
    }
}
