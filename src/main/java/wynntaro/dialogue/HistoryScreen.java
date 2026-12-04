package wynntaro.dialogue;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import org.lwjgl.glfw.GLFW;
import wynntaro.Original;
import wynntaro.machine.Engine;
import wynntaro.text.Wrap;

import wynntaro.text.Names;
import java.util.ArrayList;
import java.util.List;

/**
 * 会話の履歴（H で開く小さな画面）。これまでに出た文（最後の 200 文まで）を古い順に並べ、新しいものが下。
 * 原文を見るキー（既定 左 Shift）を押している間は英語。機械翻訳の文には訳し先（DeepL など）の名前を添え、
 * マウスを乗せると「機械翻訳です」と原文を出す。ホイールで上下、H か Esc で閉じる。
 */
public final class HistoryScreen extends Screen {
    private static final int BG = 0xE0101418;
    private static final int EDGE = 0xFF4A6FA5;
    private static final int TEXT = 0xFFF2F2F2;
    private static final int SPEAKER = 0xFFFFB347;   // だいだい色（赤と緑の区別に頼らない）
    private static final int MACHINE = 0xFF8EC5FF;   // 青
    private static final int HINT = 0xFFA8A8A8;
    private static final int PAD = 8;

    private record Row(String text, int color, boolean speaker, DialogueState.Sentence sentence, String label) {}

    private int scroll = -1;   // 下から何 px 戻したか（-1 は初めて開いたとき）
    private int lineH = 11;

    public HistoryScreen() {
        super(Component.literal("会話の履歴"));
    }

    private int boxW() {
        return Math.min(380, width - 32);
    }

    private int boxH() {
        return height - 48;
    }

    private Style textStyle() {
        return Style.EMPTY.withFont(DialogueFonts.PLAIN);
    }

    /** 折った行の覚え（毎フレーム全部を折り直さない）。rowsKey が同じなら rowsCache をそのまま使う */
    private Object[] rowsKey;
    private List<Row> rowsCache = List.of();

    private List<Row> rows() {
        boolean original = Original.showing();
        int w = boxW() - PAD * 2;
        List<DialogueState.Sentence> history = DialogueHook.state().history();
        Object[] key = DialogueState.historyKey(history, w, original);
        if (DialogueState.sameKey(key, rowsKey)) return rowsCache;
        rowsCache = build(history, w, original);
        rowsKey = key;
        return rowsCache;
    }

    private List<Row> build(List<DialogueState.Sentence> history, int w, boolean original) {
        List<Row> out = new ArrayList<>();
        String lastSpeaker = null;
        for (DialogueState.Sentence s : history) {
            String label = s.engine == null || original ? null : s.engine.label;
            if (!s.speaker.equals(lastSpeaker) || label != null) {
                out.add(new Row(s.speaker.isEmpty() ? "（話し手なし）" : s.speaker, SPEAKER, true, s, label));
                lastSpeaker = s.speaker;
            }
            boolean ja = !original && s.ja != null && DialogueFonts.drawable(s.ja, DialogueFonts.PLAIN);
            String body = ja ? Names.apply(s.en, s.ja) : s.en;
            Style st = ja ? textStyle() : Style.EMPTY;
            for (String l : Wrap.wrap(body, w, t -> font.width(FormattedText.of(t, st)))) {
                out.add(new Row(l, ja ? TEXT : HINT, false, s, null));
            }
        }
        return out;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
        super.render(g, mouseX, mouseY, delta);
        int bw = boxW(), bh = boxH();
        int x0 = (width - bw) / 2, y0 = 28;
        g.fill(x0 - 1, y0 - 1, x0 + bw + 1, y0 + bh + 1, EDGE);
        g.fill(x0, y0, x0 + bw, y0 + bh, BG);
        g.drawCenteredString(font, Component.literal("会話の履歴"), width / 2, 8, TEXT);
        g.drawCenteredString(font, Component.literal("新しい文が下・ホイールで上下・Shift で原文・H か Esc で閉じる"), width / 2, 18, HINT);

        List<Row> rows = rows();
        int inner = bh - PAD * 2;
        int total = rows.size() * lineH;
        int max = Math.max(0, total - inner);
        if (scroll < 0) scroll = 0;
        scroll = Math.min(scroll, max);
        int top = y0 + PAD - (max - scroll);   // いちばん下を出すのが既定
        g.enableScissor(x0, y0 + PAD, x0 + bw, y0 + bh - PAD);
        Row hover = null;
        for (int i = 0; i < rows.size(); i++) {
            int y = top + i * lineH;
            if (y + lineH < y0 || y > y0 + bh) continue;
            Row r = rows.get(i);
            Style st = r.speaker() || r.color() == HINT ? Style.EMPTY : textStyle();
            g.drawString(font, Component.literal(r.text()).withStyle(st), x0 + PAD, y, r.color(), false);
            if (r.label() != null) {
                Component lab = Component.literal("機械翻訳: " + r.label());
                g.drawString(font, lab, x0 + bw - PAD - font.width(lab), y, MACHINE, false);
            }
            if (mouseX >= x0 && mouseX < x0 + bw && mouseY >= y && mouseY < y + lineH && mouseY >= y0 + PAD && mouseY < y0 + bh - PAD) hover = r;
        }
        g.disableScissor();
        if (rows.isEmpty()) g.drawCenteredString(font, Component.literal("まだ会話がありません"), width / 2, y0 + bh / 2, HINT);
        if (hover != null && hover.sentence().engine != null) {
            List<Component> tip = new ArrayList<>();
            Engine e = hover.sentence().engine;
            tip.add(Component.literal("この訳は " + e.label + " の機械翻訳です").withColor(MACHINE));
            tip.add(Component.literal(hover.sentence().en));
            g.setComponentTooltipForNextFrame(font, tip, mouseX, mouseY);
        } else if (hover != null && hover.sentence().ja != null && !Original.showing()) {
            g.setComponentTooltipForNextFrame(font, List.of(Component.literal(hover.sentence().en)), mouseX, mouseY);
        }
    }

    @Override
    public boolean mouseScrolled(double x, double y, double dx, double dy) {
        scroll = Math.max(0, scroll + (int) Math.signum(dy) * lineH * 3);
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent e) {
        if (DialogueKeys.HISTORY.matches(e) && e.key() != GLFW.GLFW_KEY_ESCAPE) {
            onClose();
            return true;
        }
        return super.keyPressed(e);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
