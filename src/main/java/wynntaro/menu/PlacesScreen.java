package wynntaro.menu;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import wynntaro.Place;
import wynntaro.Settings;
import wynntaro.compat.OtherMod;
import wynntaro.lang.LangTable;

import java.util.ArrayList;
import java.util.List;

/**
 * そのほかの場所（段 5）のオン・オフ: 空中の文字・名札、スコアボード、ボスバー、タイトル、アクションバー、クエストの追跡、
 * 持っているアイテム名、地図の目印。どれも左 Shift（原文を見るキー）の間は原文。閉じるときに設定ファイルに書く。
 * 空中の文字・名札はオフにすると、次のティックで覚えておいた原文に書き戻す。
 *
 * 下の段に、ほかの mod（WynnMod・Wynnventory・WynnMarketSearch）への手当てのオン・オフ（段 6。既定オン）。
 * 入っていない mod のボタンは押せない灰色にして「入っていません」と書く。Wynnventory を切り替えたら、閉じるときに言語表を読み直す。
 */
public final class PlacesScreen extends Screen {
    private static final int WHITE = 0xFFFFFFFF;
    private static final int GRAY = 0xFFA0A0A0;
    private static final int H = 20;
    private static final int ROW = 22;

    private final Screen parent;
    private int top, bottom, modsTop;
    /** 開いたときの手当てのオン・オフ（言葉の訳を重ねる mod の分。閉じるときに変わっていれば言語表を読み直す） */
    private final java.util.Map<OtherMod, Boolean> modsBefore = new java.util.EnumMap<>(OtherMod.class);

    public PlacesScreen(Screen parent) {
        super(Component.literal("そのほかの場所"));
        this.parent = parent;
    }

    private static String help(Place p) {
        return switch (p) {
            case WORLD -> "空中の文字・NPC の名札・防具立ての名前を日本語に書き換えます。プレイヤーの名前・ダメージなどの数字は訳しません。"
                    + "オフにすると覚えておいた原文に書き戻します。";
            case SCOREBOARD -> "右側のスコアボード（Wynntils の表示でもバニラでも）。隊の仲間の名前の行は訳しません。";
            case BOSSBAR -> "画面の上のボスバーの名前。";
            case TITLE -> "画面の真ん中に出るタイトルとサブタイトル。";
            case ACTIONBAR -> "ホットバーの上の文字（会話の枠は「会話」の設定）。/class の選択画面のように位置が決まっている画面は訳しません。";
            case TRACKER -> "Wynntils のクエストの追跡の表示と、デイリー・ギルドの目標の文。訳ファイルに無い文は、"
                    + "「訳の無い文を機械翻訳」がオンなら機械翻訳します。";
            case ITEM_NAME -> "ホットバーの上に出る、持っているアイテムの名前（バニラと Wynntils の表示）。カタカナにします。"
                    + "「アイテム名は原文のまま」がオンなら英語のまま。";
            case WAYPOINT -> "Wynntils が空中に出す目印（ウェイポイント）の説明の文。";
            default -> p.label;
        };
    }

    @Override
    protected void init() {
        Settings s = Settings.get();
        List<Place> places = new ArrayList<>();
        for (Place p : Place.values()) if (p.hud) places.add(p);
        int gap = 4;
        int w = Math.min(200, (width - 20 - gap) / 2);
        int left = (width - (w * 2 + gap)) / 2;
        top = 34;
        for (int i = 0; i < places.size(); i++) {
            Place p = places.get(i);
            int x = left + (i % 2) * (w + gap), y = top + (i / 2) * ROW;
            addRenderableWidget(CycleButton.onOffBuilder(s.place(p))
                    .withTooltip(v -> Tooltip.create(Component.literal(help(p))))
                    .create(x, y, w, H, Component.literal(p.label), (b, v) -> s.places.put(p.id, v)));
        }
        modsTop = top + ((places.size() + 1) / 2) * ROW + 16;
        OtherMod[] mods = OtherMod.values();
        int full = w * 2 + gap;
        int mw = (full - gap * (mods.length - 1)) / mods.length;
        // 最初に開いたときだけ覚える（窓の大きさを変えると init がまた呼ばれるが、そこで上書きすると切り替えを見落とす）
        for (OtherMod m : mods) modsBefore.putIfAbsent(m, s.mod(m));
        for (int i = 0; i < mods.length; i++) {
            OtherMod m = mods[i];
            int x = left + i * (mw + gap);
            if (m.present()) {
                addRenderableWidget(CycleButton.onOffBuilder(s.mod(m))
                        .withTooltip(v -> Tooltip.create(Component.literal(m.help)))
                        .create(x, modsTop, mw, H, Component.literal(m.label), (b, v) -> s.mods.put(m.id, v)));
            } else {
                Button b = Button.builder(Component.literal(m.label + ": 入っていません"), x0 -> {})
                        .tooltip(Tooltip.create(Component.literal(m.label + " は入っていません。入れると、ここで手当てをオン・オフできます。")))
                        .bounds(x, modsTop, mw, H).build();
                b.active = false;
                addRenderableWidget(b);
            }
        }
        bottom = modsTop + ROW + 6;
        addRenderableWidget(Button.builder(Component.literal("完了"), b -> onClose())
                .bounds(width / 2 - 100, height - 26, 200, H).build());
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
        super.render(g, mouseX, mouseY, delta);
        g.drawCenteredString(font, title, width / 2, 10, WHITE);
        g.drawCenteredString(font, Component.literal("訳す場所（原文を見るキーを押している間は、どれも原文）"), width / 2, top - 11, GRAY);
        g.drawCenteredString(font, Component.literal("ほかの mod への手当て（入っているときだけ動きます）"), width / 2, modsTop - 11, GRAY);
        g.drawCenteredString(font, Component.literal("訳の無い文は、ふつう版で「送る」がオンなら集めます（名前の入った文は送りません）"),
                width / 2, bottom, GRAY);
    }

    @Override
    public void onClose() {
        Settings.save();
        boolean changed = false;
        for (OtherMod m : OtherMod.values()) {
            Boolean before = modsBefore.get(m);
            if (m.present() && before != null && Settings.get().mod(m) != before) changed = true;
        }
        if (changed) {
            // ほかの mod の言葉の訳（lang-wynnventory.json・lang-wms.json・lang-wynnmod.json）を重ねる・外すために、言語表だけ読み直す
            try {
                LangTable.requestRebuild();
            } catch (Throwable ignored) {
            }
        }
        minecraft.setScreen(parent);
    }
}
