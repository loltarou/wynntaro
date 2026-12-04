package wynntaro.hud;

import wynntaro.text.Shapes;

import java.util.Collection;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 段 5 の場所で「訳さない・集めない」文を見分ける小物（Minecraft は使わない）。
 *
 * - プレイヤーの名前が入った文（自分・まわりのプレイヤーの名前）: 訳さない・集めない
 * - 名前らしい言葉（英数字と _ の 3〜16 文字で、数字か _ が混ざる・途中に大文字がある）の入った文: 集めない
 *   （一覧に出ていない人の名前を受け口に送らないため。訳すのはかまわない）
 * - 戦闘の数字（ダメージ・経験値など）: 訳さない・集めない
 */
public final class Guard {
    private static final Pattern WORD = Pattern.compile("[A-Za-z0-9_]+");
    /** 戦闘の数字の行に出てくる言葉（これだけしか英語が無い行は戦闘の数字とみなす） */
    private static final Set<String> COMBAT_WORDS = Set.of("xp", "combat", "dmg", "damage", "crit", "critical", "hit", "hits", "x", "k", "m");

    private Guard() {}

    /** 文の中に、names（小文字にした名前）のどれかが言葉としてそのまま入っているか */
    public static boolean hasName(String text, Collection<String> namesLower) {
        if (text == null || namesLower == null || namesLower.isEmpty()) return false;
        Matcher m = WORD.matcher(text);
        while (m.find()) {
            String w = m.group();
            if (w.length() >= 3 && namesLower.contains(w.toLowerCase(Locale.ROOT))) return true;
        }
        return false;
    }

    /** 名前らしい言葉か（英数字と _ の 3〜16 文字で、数字か _ が混ざる、または 2 文字目より後ろに大文字がある） */
    public static boolean nameLikeWord(String w) {
        if (w == null || w.length() < 3 || w.length() > 16 || !w.matches("[A-Za-z0-9_]+")) return false;
        if (!w.matches(".*[A-Za-z].*")) return false;   // 数字だけは名前ではない
        if (w.indexOf('_') >= 0) return true;
        if (w.matches(".*[A-Za-z].*") && w.matches(".*\\d.*")) return true;
        for (int i = 1; i < w.length(); i++) {
            if (Character.isUpperCase(w.charAt(i)) && Character.isLowerCase(w.charAt(i - 1))) return true;
        }
        return false;
    }

    /** 名前らしい言葉が入っているか */
    public static boolean hasNameLike(String text) {
        if (text == null) return false;
        Matcher m = WORD.matcher(text);
        while (m.find()) if (nameLikeWord(m.group())) return true;
        return false;
    }

    /** 受け口に送ってよい文か（名前・名前らしい言葉・戦闘の数字が無く、英語がある） */
    public static boolean sendable(String text, Collection<String> namesLower) {
        return text != null && Shapes.hasEnglish(text) && !hasName(text, namesLower) && !hasNameLike(text) && !combat(text);
    }

    /**
     * 戦闘の数字の行か: 数字があり、英字が 2 文字に満たないか、英語の言葉が戦闘の言葉（XP・Combat・x など）だけ。
     * 例: 「-1,234 ❤」「+120 Combat XP」「x3」。「Ragni Guard」「[Lv. 5] Wolf」は違う。
     */
    public static boolean combat(String text) {
        if (text == null) return false;
        boolean digit = false;
        for (int i = 0; i < text.length(); i++) if (Character.isDigit(text.charAt(i))) digit = true;
        if (!digit) return false;
        if (!Shapes.hasEnglish(text)) return true;
        Matcher m = Pattern.compile("[A-Za-z]+").matcher(text);
        while (m.find()) if (!COMBAT_WORDS.contains(m.group().toLowerCase(Locale.ROOT))) return false;
        return true;
    }

    /** 空中の文字・名札をどうするか */
    public enum World { TRANSLATE, PLAYER, COMBAT, NOTHING }

    /**
     * 空中の文字・名札の見分け。ridingPlayer はプレイヤー（NPC でない人）に乗っている文字（プレイヤーの名札）か。
     * 英語の無い文は NOTHING。
     */
    public static World world(String text, boolean ridingPlayer, Collection<String> namesLower) {
        if (text == null || Shapes.hasJapanese(text)) return World.NOTHING;
        if (combat(text)) return World.COMBAT;
        if (!Shapes.hasEnglish(text)) return World.NOTHING;
        if (ridingPlayer || hasName(text, namesLower)) return World.PLAYER;
        return World.TRANSLATE;
    }
}
