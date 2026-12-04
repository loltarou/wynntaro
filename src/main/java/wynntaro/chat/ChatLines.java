package wynntaro.chat;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * チャットの 1 行の文字だけを見て分ける道具（Minecraft の型を使わないので、確かめのときにも動く）。
 *
 * - プレイヤーの発言か: 「名前: 本文」「名前 shouts: 本文」「名前 ➤ 相手: 本文」の形。頭の [ギルド] などの札と、
 *   Wynncraft の独自フォントの記号（私用領域の文字）は飛ばして見る。
 * - ゲーム側の文: 頭の記号を飛ばした所から。NPC のせりふ「[1/5] 話し手: 本文」は本文だけでも探す。
 */
public final class ChatLines {
    /** 発言 1 件。bodyStart は元の文字列の中で本文が始まる位置 */
    public record Talk(String sender, int bodyStart, String body) {}

    /** ゲーム側の文の探す所。start は元の文字列での位置。npc なら話し手と、本文の位置も */
    public record Game(int start, String text, String speaker, int bodyStart, String body, int index) {
        public boolean npc() {
            return speaker != null;
        }
    }

    private static final Pattern PRIVATE = Pattern.compile(
            "^\\s*(?:\\[[^\\]]{1,24}\\]\\s*)*([A-Za-z0-9_]{3,16})\\s*[➤→»>]+\\s*([A-Za-z0-9_]{3,16})\\s*:\\s+(\\S.*)$", Pattern.DOTALL);
    private static final Pattern SHOUT = Pattern.compile(
            "^\\s*(?:\\[[^\\]]{1,24}\\]\\s*)*([A-Za-z0-9_]{3,16})\\s*(?:\\[[^\\]]{1,12}\\]\\s*)?shouts:\\s+(\\S.*)$", Pattern.DOTALL);
    private static final Pattern LINE = Pattern.compile(
            "^\\s*(?:\\[[^\\]]{1,24}\\]\\s*)*([A-Za-z0-9_ ]{3,20}?)\\s*:\\s+(\\S.*)$", Pattern.DOTALL);
    private static final Pattern NPC = Pattern.compile("^\\[(\\d+)/\\d+\\]\\s*([^:\\n]{1,40}?)\\s*:\\s*(\\S.*)$", Pattern.DOTALL);
    private static final Pattern WORD = Pattern.compile("[A-Za-z]{2,}");
    private static final Pattern LETTER = Pattern.compile("[A-Za-z]");
    private static final Pattern JAPANESE = Pattern.compile("[\\u3040-\\u30FF\\u4E00-\\u9FFF]");

    private ChatLines() {}

    /** À（Wynncraft が空白に使う字）を空白に。長さは変えない */
    public static String clean(String s) {
        return s.replace('À', ' ');
    }

    static boolean isGlyph(int cp) {
        return (cp >= 0xE000 && cp <= 0xF8FF) || cp >= 0xF0000;
    }

    /** 発言の形なら Talk、違えば null。改行を含む文は発言として扱わない。 */
    public static Talk parseTalk(String original) {
        if (original == null || original.indexOf('\n') >= 0) return null;
        // 独自フォントの記号を抜いた文字列と、元の位置への対応を作る
        String s = clean(original);
        StringBuilder t = new StringBuilder(s.length());
        int[] map = new int[s.length() + 1];
        int n = 0;
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            int len = Character.charCount(cp);
            if (!isGlyph(cp)) {
                for (int k = 0; k < len; k++) map[n + k] = i + k;
                t.appendCodePoint(cp);
                n += len;
            }
            i += len;
        }
        map[n] = s.length();
        String stripped = t.toString();
        Matcher m = PRIVATE.matcher(stripped);
        if (m.matches()) return new Talk(m.group(1), map[m.start(3)], stripped.substring(m.start(3)).strip());
        m = SHOUT.matcher(stripped);
        if (m.matches()) return new Talk(m.group(1), map[m.start(2)], stripped.substring(m.start(2)).strip());
        m = LINE.matcher(stripped);
        if (m.matches()) return new Talk(m.group(1).strip(), map[m.start(2)], stripped.substring(m.start(2)).strip());
        return null;
    }

    /**
     * 集めてよい行か: 英字があり、「名前: 本文」の形でない（種類に関係なく。見分けに失敗したプレイヤーの発言を送らないため）。
     * NPC のせりふ「[1/5] 話し手: 本文」は集める（プレイヤーの発言はこの形にならない）。
     */
    public static boolean mayCollect(String line) {
        Game g = gameText(line);
        if (g == null) return false;
        return g.npc() || parseTalk(line) == null;
    }

    /** 1 行のかけら 1 つ（文字と、マウスを乗せる・押す仕掛けが付いているか） */
    public record Bit(String text, boolean interactive) {}

    /** 名前に使える文字（Minecraft の名前は英数字と _ の 3〜16 文字） */
    private static boolean nameChar(char c) {
        return (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '_';
    }

    /**
     * 仕掛けの付いたかけらにかかる、名前らしい語（英数字と _ の 3〜16 文字。前後のかけらにまたがる分も 1 語として見る）。
     * 仕掛けの付いた所に 17 文字以上の語があって名前かどうか決められない（伏せきれない）ときは null。
     * Wynncraft はプレイヤーの名前にマウスを乗せる・押す仕掛けを付けるので、送る前にこれを {u} にする。
     * ただし、仕掛けの付いたかけらが 3 語以上の文（ワールドイベントの「押すと飛べる」知らせなど）なら、文の言葉は名前とみなさず、
     * 名前にしか無い形の語（数字・_ が入る、小文字のあとに大文字が来る）だけを拾う。
     */
    public static java.util.List<String> interactiveNames(java.util.List<Bit> bits) {
        StringBuilder sb = new StringBuilder();
        for (Bit b : bits) sb.append(b.text());
        String s = sb.toString();
        java.util.List<String> out = new java.util.ArrayList<>();
        int pos = 0;
        for (Bit b : bits) {
            int a = pos, end = pos + b.text().length();
            pos = end;
            if (!b.interactive()) continue;
            boolean sentence = words(b.text()) >= 3;
            for (int i = a; i < end; i++) {
                if (!nameChar(s.charAt(i))) continue;
                int l = i, r = i;
                while (l > 0 && nameChar(s.charAt(l - 1))) l--;
                while (r < s.length() && nameChar(s.charAt(r))) r++;
                int len = r - l;
                if (len > 16) return null;
                String w = s.substring(l, r);
                if (len >= 3 && (!sentence || nameOnlyShape(w))) {
                    if (!out.contains(w)) out.add(w);
                }
                i = r - 1;
            }
        }
        return out;
    }

    /** 英字の入った 2 文字以上の語の数 */
    private static int words(String t) {
        int n = 0;
        for (String w : t.split("[^A-Za-z0-9_']+")) if (w.length() >= 2 && w.chars().anyMatch(Character::isLetter)) n++;
        return n;
    }

    /** ふつうの英語の語には無く、名前にだけある形（数字・_ が入る、小文字のあとに大文字が来る） */
    static boolean nameOnlyShape(String w) {
        for (int i = 0; i < w.length(); i++) {
            char c = w.charAt(i);
            if (c == '_' || (c >= '0' && c <= '9')) return true;
            if (i > 0 && Character.isUpperCase(c) && Character.isLowerCase(w.charAt(i - 1))) return true;
        }
        return false;
    }

    /** 訳す値打ちのある発言か:日本語が入っていない・短すぎない（gg・ok などは訳さない）。 */
    public static boolean worthTranslating(String body) {
        if (body == null || body.isBlank()) return false;
        if (JAPANESE.matcher(body).find()) return false;
        if (!LETTER.matcher(body).find()) return false;
        long words = WORD.matcher(body).results().count();
        int len = body.strip().length();
        return len >= 6 && !(words < 2 && len < 8);
    }

    /** ゲーム側の文として探す所。英字が無ければ null。 */
    public static Game gameText(String original) {
        String s = clean(original);
        int a = 0;
        while (a < s.length()) {
            int cp = s.codePointAt(a);
            if (Character.isLetterOrDigit(cp) && !isGlyph(cp)) break;
            if ("[(\"'«“‘<".indexOf(cp) >= 0) break;
            a += Character.charCount(cp);
        }
        String text = s.substring(a).stripTrailing();
        if (!LETTER.matcher(text).find()) return null;
        Matcher m = NPC.matcher(text);
        if (m.matches()) {
            int index;
            try {
                index = Integer.parseInt(m.group(1));
            } catch (NumberFormatException e) {
                index = -1;
            }
            return new Game(a, text, m.group(2).strip(), a + m.start(3), m.group(3), index);
        }
        return new Game(a, text, null, -1, null, -1);
    }
}
