package wynntaro.menu;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import wynntaro.Place;
import wynntaro.Settings;
import wynntaro.dialogue.DialogueKeys;
import wynntaro.dialogue.Layout;

import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * 会話の枠の設定: 訳す・訳さない、字の大きさ・行の間・上下の位置・1 行の幅（どれも仮の値。ゲームで見て合わせる）と、キーの説明。
 * 字の大きさ・行の間・上下の位置を変えたら、閉じるときにフォントを作り直す（リソースの読み直し。少し待つ）。
 */
public final class DialogueScreen extends Screen {
    private static final int WHITE = 0xFFFFFFFF;
    private static final int GRAY = 0xFFA0A0A0;
    private static final int H = 20;
    private static final int ROW = 24;

    private final Screen parent;
    private final float startSize, startShift;
    private final int startGap;
    private int top;

    public DialogueScreen(Screen parent) {
        super(Component.literal("会話の枠の設定"));
        this.parent = parent;
        Settings s = Settings.get();
        startSize = s.dialogueFontSize;
        startShift = s.dialogueShift;
        startGap = s.dialogueLineGap;
    }

    @Override
    protected void init() {
        Settings s = Settings.get();
        int w = Math.min(300, width - 20);
        int x = (width - w) / 2;
        top = 34;
        int y = top;
        addRenderableWidget(CycleButton.onOffBuilder(s.place(Place.DIALOGUE))
                .withTooltip(v -> Tooltip.create(Component.literal("NPC の会話の枠と選択肢を日本語にします。")))
                .create(x, y, w, H, Component.literal("会話を訳す"), (b, v) -> s.places.put(Place.DIALOGUE.id, v)));
        y += ROW;
        stepper(x, y, w, "字の大きさ", () -> fmt(s.dialogueFontSize), d -> s.dialogueFontSize = clamp(s.dialogueFontSize + d * 0.5f, Settings.FONT_MIN, Settings.FONT_MAX),
                "日本語の字の大きさ（Minecraft の字の高さの単位）。変えたら閉じるときにフォントを作り直します。");
        y += ROW;
        stepper(x, y, w, "行の間", () -> s.dialogueLineGap + "（" + Layout.get().lineCount(s.dialogueLineGap) + " 行）",
                d -> s.dialogueLineGap = Math.max(Settings.GAP_MIN, Math.min(Settings.GAP_MAX, s.dialogueLineGap + d)),
                "行の頭から次の行の頭まで。詰めると枠に入る行が増えます。Wynncraft の英語は 12。");
        y += ROW;
        stepper(x, y, w, "上下の位置", () -> fmt(s.dialogueShift), d -> s.dialogueShift = clamp(s.dialogueShift + d * 0.5f, Settings.SHIFT_MIN, Settings.SHIFT_MAX),
                "日本語の行を全体に上下へずらします（下へ正）。");
        y += ROW;
        stepper(x, y, w, "1 行の幅", () -> String.valueOf(s.dialogueWidth), d -> s.dialogueWidth = Math.max(Settings.WIDTH_MIN, Math.min(Settings.WIDTH_MAX, s.dialogueWidth + d * 10)),
                "日本語を折り返す幅。英語の行がこれより広いときは英語の幅に合わせます。");
        y += ROW;
        addRenderableWidget(Button.builder(Component.literal("既定に戻す"), b -> {
            Layout l = Layout.get();
            s.dialogueFontSize = l.defaultSize;
            s.dialogueLineGap = l.defaultGap;
            s.dialogueShift = l.defaultBase;
            s.dialogueWidth = 200;
            rebuildWidgets();
        }).bounds(x, y, w, H).build());
        addRenderableWidget(Button.builder(Component.literal("完了"), b -> onClose())
                .bounds(width / 2 - 100, height - 26, 200, H).build());
    }

    private void stepper(int x, int y, int w, String label, Supplier<String> value, Consumer<Integer> step, String help) {
        int bw = 24;
        Button minus = Button.builder(Component.literal("−"), b -> {
            step.accept(-1);
            rebuildWidgets();
        }).bounds(x + w - bw * 2 - 4, y, bw, H).build();
        Button plus = Button.builder(Component.literal("＋"), b -> {
            step.accept(1);
            rebuildWidgets();
        }).bounds(x + w - bw, y, bw, H).build();
        Button show = Button.builder(Component.literal(label + ": " + value.get()), b -> {}).bounds(x, y, w - bw * 2 - 8, H)
                .tooltip(Tooltip.create(Component.literal(help))).build();
        show.active = false;
        addRenderableWidget(show);
        addRenderableWidget(minus);
        addRenderableWidget(plus);
    }

    private static String fmt(float v) {
        return String.format(Locale.ROOT, v == Math.rint(v) ? "%.0f" : "%.1f", v);
    }

    private static float clamp(float v, float min, float max) {
        return Math.max(min, Math.min(max, Math.round(v * 2f) / 2f));
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
        super.render(g, mouseX, mouseY, delta);
        g.drawCenteredString(font, title, width / 2, 10, WHITE);
        g.drawCenteredString(font, Component.literal("どれも仮の値です。会話を出しながら合わせてください"), width / 2, 21, GRAY);
        int y = top + ROW * 6 + 6;
        String[] help = {
                "見返し: 「" + DialogueKeys.SCROLL.getTranslatedKeyMessage().getString() + "」を押しながらホイールで、会話の枠の中を上下に戻して読めます",
                "（押している間はホットバーが回りません。離すか次の文が来るといちばん下に戻ります）",
                "履歴: 「" + DialogueKeys.HISTORY.getTranslatedKeyMessage().getString() + "」で、これまでの会話の文の一覧（最後の 200 文）を開きます",
                "キーは Minecraft の「設定 → 操作設定 → キー割り当て」の wynntaro で変えられます",
        };
        for (String h : help) {
            g.drawCenteredString(font, Component.literal(h), width / 2, y, GRAY);
            y += 11;
        }
    }

    @Override
    public void onClose() {
        Settings.save();
        Settings s = Settings.get();
        boolean fonts = s.dialogueFontSize != startSize || s.dialogueShift != startShift || s.dialogueLineGap != startGap;
        minecraft.setScreen(parent);
        // フォントの大きさ・ずらしはフォントを読むときに決まるので、変えたら読み直す
        if (fonts) minecraft.reloadResourcePacks();
    }
}
