package wynntaro.menu;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;
import wynntaro.Settings;
import wynntaro.machine.Engine;
import wynntaro.machine.Keys;

import java.util.List;
import java.util.function.Consumer;

/**
 * 機械翻訳の設定（設定画面の「機械翻訳の設定…」から開く）。
 * 訳し先の選択、プレイヤーの発言を DeepL にするか、本人の鍵の欄（伏せ字）。閉じるときに設定と鍵を書く。
 * 鍵は config/wynntaro/keys.json にだけ置く。
 */
public final class MachineScreen extends Screen {
    private static final int ROW = 24;
    private static final int H = 20;
    private static final int WHITE = 0xFFFFFFFF;
    private static final int GRAY = 0xFFA0A0A0;
    private static final List<String> ENGINES = List.of("auto", "google", "deepl", "microsoft", "claude", "gemini");

    private final Screen parent;
    private CycleButton<Boolean> talkDeepl;
    private int top, noteTop, labelX;

    public MachineScreen(Screen parent) {
        super(Component.literal("wynntaro の機械翻訳"));
        this.parent = parent;
    }

    private static Component engineName(String id) {
        if ("auto".equals(id)) return Component.literal("自動（DeepL の鍵があれば DeepL、なければ Google）");
        Engine e = Engine.ofId(id);
        return Component.literal(e == null ? id : e.label);
    }

    @Override
    protected void init() {
        labels.clear();
        Settings s = Settings.get();
        Keys k = Keys.get();
        int w = Math.min(320, width - 20);
        int left = (width - w) / 2;
        int labelW = 110;
        labelX = left;
        int fieldX = left + labelW, fieldW = w - labelW;
        top = 30;
        int y = top;

        addRenderableWidget(CycleButton.builder(MachineScreen::engineName, s.machineEngine)
                .withValues(ENGINES)
                .withTooltip(v -> Tooltip.create(Component.literal(
                        "訳ファイルにまだ訳の無い文（会話・選択肢・チャットのお知らせなど。段 3 から）をその場で訳す相手。"
                                + "鍵の無い相手を選んだときは Google で訳します。")))
                .create(left, y, w, H, Component.literal("文の訳し先"), (b, v) -> s.machineEngine = v));
        y += ROW;

        addRenderableWidget(CycleButton.onOffBuilder(s.machineText())
                .withTooltip(v -> Tooltip.create(Component.literal(
                        "訳ファイルにまだ訳の無い文（コンテンツブックのクエストの説明など。段 3 からは会話も）を、上の訳し先でその場で訳します。"
                                + "オンにすると、その文が訳し先に送られます。アイテムの説明・名前・短い言葉は機械翻訳しません。")))
                .create(left, y, w, H, Component.literal("訳の無い文を機械翻訳"), (b, v) -> s.machineText = v));
        y += ROW;

        talkDeepl = CycleButton.onOffBuilder(s.playerChatDeepl)
                .withTooltip(v -> Tooltip.create(Component.literal(
                        "ほかのプレイヤーの発言を、Google ではなく自分の DeepL の鍵で訳します（DeepL の鍵を入れた人だけ）。"
                                + "送る前に、名前・@付きの呼びかけ・メール・URL・長い数字・Discord の名前の形を消しますが、"
                                + "形で見分けるだけなので消しきれないことがあります。")))
                .create(left, y, w, H, Component.literal("発言も DeepL で訳す"), (b, v) -> s.playerChatDeepl = v);
        addRenderableWidget(talkDeepl);
        y += ROW + 6;

        keyBox(fieldX, y, fieldW, "DeepL の鍵", k.deepl, v -> {
            k.deepl = v;
            updateTalkDeepl();
        });
        y += ROW;
        int half = (fieldW - 4) * 2 / 3;
        keyBox(fieldX, y, half, "Microsoft の鍵", k.microsoft, v -> k.microsoft = v);
        EditBox region = new EditBox(font, fieldX + half + 4, y, fieldW - half - 4, H, Component.literal("地域"));
        region.setMaxLength(40);
        region.setValue(k.microsoftRegion);
        region.setHint(Component.literal("地域（任意）"));
        region.setResponder(v -> k.microsoftRegion = v.strip());
        addRenderableWidget(region);
        y += ROW;
        keyBox(fieldX, y, fieldW, "Claude の鍵", k.claude, v -> k.claude = v);
        y += ROW;
        keyBox(fieldX, y, fieldW, "Gemini の鍵", k.gemini, v -> k.gemini = v);
        y += ROW;
        noteTop = y + 4;
        updateTalkDeepl();

        addRenderableWidget(Button.builder(Component.literal("完了"), b -> onClose())
                .bounds(width / 2 - 100, height - 26, 200, H).build());
    }

    /** 伏せ字の鍵の欄。見出しは左に描く */
    private void keyBox(int x, int y, int w, String label, String value, Consumer<String> set) {
        EditBox box = new EditBox(font, x, y, w, H, Component.literal(label));
        box.setMaxLength(300);
        box.setValue(value == null ? "" : value);
        box.addFormatter((text, pos) -> FormattedCharSequence.forward("*".repeat(text.length()), Style.EMPTY));
        box.setHint(Component.literal("入れていない"));
        box.setResponder(v -> set.accept(v.strip()));
        addRenderableWidget(box);
        labels.add(new Label(label, y));
    }

    private record Label(String text, int y) {}

    private final List<Label> labels = new java.util.ArrayList<>();

    private void updateTalkDeepl() {
        if (talkDeepl == null) return;
        boolean has = !Keys.get().key(Engine.DEEPL).isEmpty();
        talkDeepl.active = has;
        if (!has && talkDeepl.getValue()) talkDeepl.setValue(false);
        if (!has) Settings.get().playerChatDeepl = false;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
        super.render(g, mouseX, mouseY, delta);
        g.drawCenteredString(font, title, width / 2, 10, WHITE);
        for (Label l : labels) g.drawString(font, l.text(), labelX, l.y() + 6, GRAY);
        int w = Math.min(320, width - 20);
        String note = "鍵はこのパソコンの config/wynntaro/keys.json にだけ置き、訳す相手にだけ付けて送ります（受け口には送りません）。"
                + "発言の機械翻訳をオンにすると、発言の本文が Google（または DeepL）に送られます。"
                + "DeepL へ送る前に名前などを消しますが、消しきれないことがあります。";
        g.drawWordWrap(font, Component.literal(note), (width - w) / 2, noteTop, w, GRAY);
    }

    @Override
    public void onClose() {
        Settings.save();
        Keys.save();
        minecraft.setScreen(parent);
    }
}
