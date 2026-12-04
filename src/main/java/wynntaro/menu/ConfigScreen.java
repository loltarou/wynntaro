package wynntaro.menu;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;
import wynntaro.Place;
import wynntaro.Settings;
import wynntaro.Translations;
import wynntaro.Updater;
import wynntaro.collect.Collector;
import wynntaro.lang.LangTable;
import wynntaro.text.Names;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * 設定画面（Mod Menu から開く）。閉じるときに config/wynntaro.json に書く。
 * 上: 場所ごとのオン・オフ（3 列。段 5 の場所は「そのほかの場所…」の画面）。下: そのほか（2 列）。
 */
public final class ConfigScreen extends Screen {
    private static final int ROW = 22;
    private static final int H = 20;
    private static final int WHITE = 0xFFFFFFFF;
    private static final int GRAY = 0xFFA0A0A0;

    private final Screen parent;
    private String status = "";
    /** いまキーの入力を待っているボタン（null なら待っていない） */
    private Consumer<String> listening;
    private int placesTop, othersTop;
    /** 開いたときの「Wynntils の画面」のオン・オフ（閉じるときに変わっていれば言語表を作り直す） */
    private final boolean guiBefore = Settings.get().place(Place.GUI);
    private final boolean smoothBefore = Settings.get().smoothJapanese;
    private final String namesBefore = Settings.get().properNames;
    private final String itemNamesBefore = Settings.get().itemNames;

    public ConfigScreen(Screen parent) {
        super(Component.literal("wynntaro の設定"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        Settings s = Settings.get();
        int gap = 4;

        // ---- 場所ごと（段 5 の場所は「そのほかの場所…」の中）----
        List<Place> places = new ArrayList<>();
        for (Place p : Place.values()) if (!p.hud) places.add(p);
        int cols = 3;
        int w3 = Math.min(130, (width - 20 - gap * (cols - 1)) / cols);
        int left3 = (width - (w3 * cols + gap * (cols - 1))) / 2;
        placesTop = 34;
        for (int i = 0; i < places.size(); i++) {
            Place p = places.get(i);
            int x = left3 + (i % cols) * (w3 + gap), y = placesTop + (i / cols) * ROW;
            addRenderableWidget(CycleButton.onOffBuilder(s.place(p))
                    .create(x, y, w3, H, Component.literal(p.label), (b, v) -> s.places.put(p.id, v)));
        }
        int hudAt = places.size();
        addRenderableWidget(Button.builder(Component.literal("そのほかの場所…"), b -> minecraft.setScreen(new PlacesScreen(this)))
                .bounds(left3 + (hudAt % cols) * (w3 + gap), placesTop + (hudAt / cols) * ROW, w3, H)
                .tooltip(Tooltip.create(Component.literal("空中の文字・名札、スコアボード、ボスバー、タイトル、アクションバー、クエストの追跡、持っているアイテム名、地図の目印のオン・オフ。")))
                .build());
        int placeRows = (places.size() + 1 + cols - 1) / cols;

        // ---- そのほか ----
        int w2 = Math.min(200, (width - 20 - gap) / 2);
        int left2 = (width - (w2 * 2 + gap)) / 2;
        othersTop = placesTop + placeRows * ROW + 14;
        List<Object> cells = new ArrayList<>();

        cells.add(CycleButton.onOffBuilder(s.googleChat())
                .withTooltip(v -> Tooltip.create(Component.literal(
                        "ほかのプレイヤーの発言を機械翻訳（ふつうは Google 翻訳）で日本語にします。"
                                + "オンにすると、発言の本文が Google など訳す相手に送られます（名前は送りません）。受け口には送りません。")))
                .create(0, 0, w2, H, Component.literal("発言を機械翻訳"), (b, v) -> s.playerChatGoogle = v));
        cells.add(Button.builder(Component.literal("機械翻訳の設定…"), b -> minecraft.setScreen(new MachineScreen(this))).size(w2, H)
                .tooltip(Tooltip.create(Component.literal("訳し先（Google・DeepL など）と、本人の鍵を決めます。")))
                .build());
        cells.add(Button.builder(Component.literal("会話の枠…"), b -> minecraft.setScreen(new DialogueScreen(this))).size(w2, H)
                .tooltip(Tooltip.create(Component.literal("会話の日本語の字の大きさ・行の間と、見返し・履歴のキーの説明。")))
                .build());
        cells.add(CycleButton.onOffBuilder(s.smoothJapanese)
                .withTooltip(v -> Tooltip.create(Component.literal(
                        "チャット・アイテムの説明・画面の日本語を、Minecraft の粗い点の字の代わりに、見やすいドットの字（DotGothic16）で描きます。切り替えると閉じるときに字を読み直します。")))
                .create(0, 0, w2, H, Component.literal("ドットの日本語の字"), (b, v) -> s.smoothJapanese = v));
        cells.add(CycleButton.builder((Names.Mode m) -> Component.literal(m.label), Names.itemMode())
                .withValues(Names.Mode.values())
                .withTooltip(v -> Tooltip.create(Component.literal(
                        "アイテム名の出し方。日本語: ウィザーヘッドの弓　原文: Witherhead's Bow（取引所や wiki で探すとき用）　"
                                + "併記: 説明では日本語の名前の下に英語の名前を薄い色で、手に持ったときの名前などは「日本語（English）」")))
                .create(0, 0, w2, H, Component.literal("アイテム名"), (b, v) -> {
                    s.itemNames = v.id;
                    s.itemNamesOriginal = v == Names.Mode.ORIGINAL;
                }));
        cells.add(CycleButton.builder((Names.Mode m) -> Component.literal(m.label), Names.mode())
                .withValues(Names.Mode.values())
                .withTooltip(v -> Tooltip.create(Component.literal(
                        "会話・選択肢・チャット・クエストの説明・追跡・名札に出る人名・地名などの出し方。"
                                + "日本語: マクシー　原文: Maxie　併記: マクシー（Maxie）（併記は 1 つの文で最初の 1 回だけ）")))
                .create(0, 0, w2, H, Component.literal("固有名詞"), (b, v) -> s.properNames = v.id));
        cells.add(CycleButton.onOffBuilder(s.autoUpdate)
                .withTooltip(v -> Tooltip.create(Component.literal("起動するたびに GitHub から新しい訳ファイルを取ります。")))
                .create(0, 0, w2, H, Component.literal("起動時に訳を自動更新"), (b, v) -> s.autoUpdate = v));
        cells.add(Button.builder(Component.literal("訳を今すぐ更新"), b -> updateNow(b)).size(w2, H)
                .tooltip(Tooltip.create(Component.literal("GitHub から変わった訳ファイルだけ取ります。手で直したファイルは上書きしません。")))
                .build());
        if (Collector.available()) {
            cells.add(CycleButton.onOffBuilder(Collector.enabled())
                    .withTooltip(v -> Tooltip.create(Component.literal(
                            "訳のなかった文（名前は {u} にしたもの）と、出た場所・クエスト・話し手を受け口に送り、訳づくりに使います。"
                                    + "名前・UUID・座標・プレイヤーの発言は送りません。")))
                    .create(0, 0, w2, H, Component.literal("訳のない文を送る"), (b, v) -> Collector.setConsent(v)));
        }
        cells.add(Button.builder(Component.literal("訳ファイルを読み直す"), this::reloadNow).size(w2, H)
                .tooltip(Tooltip.create(Component.literal("config/wynntaro/ja_jp/ の訳ファイルを読み直します（手で直したあとに）。")))
                .build());
        cells.add(keyButton(w2, "原文を見るキー", () -> s.originalKey, v -> s.originalKey = v,
                "押している間、チャット・説明・画面の文を原文（英語）で出します。"));
        cells.add(keyButton(w2, "名前をコピーするキー", () -> s.copyNameKey, v -> s.copyNameKey = v,
                "マウスを乗せているアイテムの原文の名前をクリップボードにコピーします。"));

        for (int i = 0; i < cells.size(); i++) {
            int x = left2 + (i % 2) * (w2 + gap), y = othersTop + (i / 2) * ROW;
            Object c = cells.get(i);
            if (c instanceof CycleButton<?> cb) {
                cb.setPosition(x, y);
                addRenderableWidget(cb);
            } else if (c instanceof Button b) {
                b.setPosition(x, y);
                addRenderableWidget(b);
            }
        }

        addRenderableWidget(Button.builder(Component.literal("完了"), b -> onClose())
                .bounds(width / 2 - 100, height - 26, 200, H).build());
    }

    private Button keyButton(int w, String label, java.util.function.Supplier<String> get, Consumer<String> set, String help) {
        return Button.builder(keyLabel(label, get.get()), b -> {
                    b.setMessage(Component.literal(label + ": > キーを押す <"));
                    listening = v -> {
                        set.accept(v);
                        b.setMessage(keyLabel(label, v));
                    };
                }).size(w, H)
                .tooltip(Tooltip.create(Component.literal(help + "（押してからキーを押すと変わります。Esc でやめる）")))
                .build();
    }

    private static Component keyLabel(String label, String keyName) {
        Component k;
        try {
            k = InputConstants.getKey(keyName).getDisplayName();
        } catch (Exception e) {
            k = Component.literal("なし");
        }
        return Component.literal(label + ": ").append(k);
    }

    /** 訳ファイルを裏で読み直す（十数万件あるので、ゲームのスレッドでは読まない）。終わったら結果を出す */
    private void reloadNow(Button b) {
        b.active = false;
        status = "読み直しています…";
        Thread t = new Thread(() -> {
            String msg;
            try {
                msg = Translations.reload();
            } catch (Throwable e) {
                msg = "読み直せませんでした: " + e;
            }
            String m = msg;
            minecraft.execute(() -> {
                status = m;
                b.active = true;
            });
        }, "wynntaro-reload");
        t.setDaemon(true);
        t.start();
    }

    private void updateNow(Button b) {
        b.active = false;
        status = "更新しています…";
        Updater.updateAsync().thenAccept(r -> minecraft.execute(() -> {
            status = r.message();
            b.active = true;
        }));
    }

    @Override
    public boolean keyPressed(KeyEvent e) {
        if (listening != null) {
            Consumer<String> l = listening;
            listening = null;
            if (e.key() == GLFW.GLFW_KEY_ESCAPE) {
                // やめる: 元の表示に戻すため作り直す
                rebuildWidgets();
            } else {
                l.accept(InputConstants.getKey(e).getName());
            }
            return true;
        }
        return super.keyPressed(e);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
        super.render(g, mouseX, mouseY, delta);
        g.drawCenteredString(font, title, width / 2, 10, WHITE);
        g.drawCenteredString(font, Component.literal("訳す場所"), width / 2, placesTop - 11, GRAY);
        g.drawCenteredString(font, Component.literal("そのほか"), width / 2, othersTop - 11, GRAY);
        if (!status.isEmpty()) g.drawCenteredString(font, Component.literal(status), width / 2, height - 40, WHITE);
    }

    @Override
    public void onClose() {
        Settings.save();
        // 固有名詞の出し方を変えたら、各所で覚えている訳を捨てさせる
        if (!Settings.get().properNames.equals(namesBefore) || !Settings.get().itemNames.equals(itemNamesBefore)) Translations.refresh();
        // 「Wynntils の画面」を切り替えたら、言葉の訳を言語表に重ねる・外すために作り直す
        if (Settings.get().place(Place.GUI) != guiBefore) LangTable.requestRebuild();
        minecraft.setScreen(parent);
        // なめらかな字は字を読むときに差し込むので、切り替えたら読み直す
        if (Settings.get().smoothJapanese != smoothBefore) minecraft.reloadResourcePacks();
    }
}
