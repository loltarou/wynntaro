package wynntaro.dialogue;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GlyphSource;
import net.minecraft.client.gui.font.glyphs.BakedGlyph;
import net.minecraft.client.gui.font.providers.TrueTypeGlyphProviderDefinition;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.resources.Identifier;
import wynntaro.Settings;
import wynntaro.mixin.FontAccess;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 会話の枠の日本語のフォント（M PLUS 1p）。
 *   wynntaro:dialogue/line_K   … 日本語の行 K（設定の行の間で並ぶ）
 *   wynntaro:dialogue/choice_N … 選択肢の行 N（Wynncraft の choice_N と同じ高さ）
 *   wynntaro:dialogue/plain    … ふつうの高さ（会話の履歴の画面）
 * 定義は jar の中（tools/会話のフォントを作る.cjs が作る）。読むときに設定の値で作り直す（FontManagerMixin）。
 */
public final class DialogueFonts {
    private static final Pattern LINE = Pattern.compile("dialogue/line_(\\d+)");
    private static final Pattern CHOICE = Pattern.compile("dialogue/choice_(\\d+)");
    private static final FontDescription[] LINES = new FontDescription[16];
    private static final FontDescription[] CHOICES = new FontDescription[16];
    public static final FontDescription PLAIN = font("dialogue/plain");

    private DialogueFonts() {}

    private static FontDescription font(String path) {
        return new FontDescription.Resource(Identifier.fromNamespaceAndPath("wynntaro", path));
    }

    public static FontDescription line(int k) {
        int i = Math.max(0, Math.min(LINES.length - 1, k));
        if (LINES[i] == null) LINES[i] = font("dialogue/line_" + i);
        return LINES[i];
    }

    public static FontDescription choice(int n) {
        int i = Math.max(0, Math.min(CHOICES.length - 1, n));
        if (CHOICES[i] == null) CHOICES[i] = font("dialogue/choice_" + i);
        return CHOICES[i];
    }

    /** いまの設定での日本語の行の数 */
    public static int lineCount() {
        return Layout.get().lineCount(Settings.get().dialogueLineGap);
    }

    /** 設定の値で作り直したフォントの定義（FontManagerMixin から） */
    public static TrueTypeGlyphProviderDefinition adjust(String path, TrueTypeGlyphProviderDefinition t) {
        Settings s = Settings.get();
        Layout l = Layout.get();
        float y;
        Matcher m;
        if ((m = LINE.matcher(path)).matches()) y = l.lineShift(Integer.parseInt(m.group(1)), s.dialogueShift, s.dialogueLineGap);
        else if ((m = CHOICE.matcher(path)).matches()) y = l.choiceShift(Integer.parseInt(m.group(1)), s.dialogueShift);
        else if (path.equals("dialogue/plain")) y = l.plainShift(s.dialogueShift);
        else return t;
        return new TrueTypeGlyphProviderDefinition(t.location(), s.dialogueFontSize, t.oversample(),
                new TrueTypeGlyphProviderDefinition.Shift(t.shift().x(), y), t.skip());
    }

    /** 文の字がすべてこのフォントで描けるか（描けない字があれば原文のままにする） */
    public static boolean drawable(String text, FontDescription font) {
        if (text == null || text.isEmpty()) return true;
        try {
            Font f = Minecraft.getInstance().font;
            GlyphSource g = ((FontAccess) f).wynntaro$provider().glyphs(font);
            BakedGlyph missing = g.getGlyph(0x10FFFD);
            for (int i = 0; i < text.length(); ) {
                int cp = text.codePointAt(i);
                i += Character.charCount(cp);
                if (Character.isWhitespace(cp)) continue;
                if (g.getGlyph(cp) == missing) return false;
            }
            return true;
        } catch (Throwable e) {
            return false;
        }
    }
}
