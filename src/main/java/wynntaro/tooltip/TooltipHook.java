package wynntaro.tooltip;

import com.wynntils.core.WynntilsMod;
import com.wynntils.mc.event.ItemTooltipRenderEvent;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import wynntaro.Original;
import wynntaro.Place;
import wynntaro.Settings;
import wynntaro.Translations;
import wynntaro.collect.Collector;
import wynntaro.collect.PlayerNames;
import wynntaro.text.McText;
import wynntaro.text.Shapes;
import wynntaro.text.TipText;
import wynntaro.text.Names;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * アイテムの説明（段 4）。Wynntils の ItemTooltipRenderEvent.Pre を一番低い優先度で受け、行を差し替える
 * （Wynntils とほかの機能が英語の行を作り終えたあと）。
 *
 * - 名前の行はアイテム名の表（item_name）でカタカナに。設定「アイテム名は原文のまま」なら訳さない
 * - ほかの行は TipText で行の形ごとに（説明の文は元の幅で折り直す。ステータスの行は言葉だけ訳し、数値はそのまま）
 * - 原文を見るキー（既定 左 Shift）を押している間は何もしない（原文のまま）。文字を打っている間の Shift は見ない
 * - 名前をコピーするキー（既定 C）を押したら、名前の原文（英語）をクリップボードへ
 * - 訳の無い行は集める（説明 tooltip・名前 item_name）。名前の入った説明・クラフトした品の説明は送らない
 * 同じ説明は毎フレーム来るので、結果を小さく覚える（訳ファイルを読み直したら捨てる）。
 */
public final class TooltipHook {
    private static final Logger LOG = LoggerFactory.getLogger("wynntaro");
    private static final TooltipHook INSTANCE = new TooltipHook();
    private static final int CACHE = 64;
    private static final Pattern CRAFTED = Pattern.compile("(?i)crafted by|soulbound|bound to");

    private static boolean registered;
    private static int failures;
    private static boolean copyWasDown;
    private static int generation = -1;
    private static final Map<String, List<Component>> CACHED = new LinkedHashMap<>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, List<Component>> e) {
            return size() > CACHE;
        }
    };

    private TooltipHook() {}

    /** 毎ティック（MinecraftMixin から）: Wynntils の準備ができたら登録する */
    public static void tick() {
        if (registered) return;
        try {
            WynntilsMod.registerEventListener(INSTANCE);
            registered = true;
            LOG.info("[wynntaro] アイテムの説明を訳す準備ができました");
        } catch (Throwable ignored) {
            // Wynntils がまだ起きていない
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onTooltip(ItemTooltipRenderEvent.Pre e) {
        try {
            if (e.isCanceled()) return;
            List<Component> lines = e.getTooltips();
            if (lines == null || lines.isEmpty()) return;
            copyName(lines);
            if (!Settings.get().place(Place.TOOLTIP) || Original.viewing()) return;
            List<Component> out = translate(lines);
            if (out != lines) e.setTooltips(out);
        } catch (Throwable ex) {
            // 失敗したら原文のまま（相手の表示を巻き込まない）
            if (failures++ < 5) LOG.warn("[wynntaro] アイテムの説明を訳せませんでした: {}", ex.toString());
        }
    }

    /**
     * ほかの mod（WynnMod・Wynnventory）から: いま画面に出る形の説明の行。場所がオフ・原文を見るキーを押している間・
     * 訳せなかったときは、渡されたものをそのまま返す。
     */
    public static List<Component> shown(List<Component> lines) {
        try {
            if (lines == null || lines.isEmpty() || !Settings.get().place(Place.TOOLTIP) || Original.viewing()) return lines;
            return translate(lines);
        } catch (Throwable ex) {
            if (failures++ < 5) LOG.warn("[wynntaro] アイテムの説明を訳せませんでした: {}", ex.toString());
            return lines;
        }
    }

    private static String key(List<Component> lines, Names.Mode nameMode) {
        StringBuilder key = new StringBuilder(nameMode.id);
        for (Component c : lines) key.append('\n').append(c.getString());
        return key.toString();
    }

    /**
     * 説明の行を訳す（覚えていればそれを返す）。変わらなければ同じ list。
     * 訳した結果も鍵にして覚えるので、訳した行がもう一度来ても（WynnMod が作り直した行を先に訳し、あとで Wynntils の出来事でも
     * 来るなど）二重には訳さない。
     */
    static List<Component> translate(List<Component> lines) {
        Names.Mode nameMode = Names.itemMode();
        String k = key(lines, nameMode);
        int g = Translations.generation();
        synchronized (CACHED) {
            if (g != generation) {
                CACHED.clear();
                generation = g;
            }
            List<Component> hit = CACHED.get(k);
            if (hit != null) return hit;
        }
        boolean collect = Collector.enabled() && !CRAFTED.matcher(k).find();
        List<String> names = collect ? names() : List.of();
        List<List<TipText.Seg<Style>>> segs = new ArrayList<>(lines.size());
        for (Component c : lines) segs.add(McText.segs(c));
        List<List<TipText.Seg<Style>>> res = TipText.translate(segs, new Env(nameMode, collect, names), true);
        List<Component> out;
        if (res == segs) {
            out = lines;
        } else {
            out = new ArrayList<>(res.size());
            for (List<TipText.Seg<Style>> l : res) out.add(McText.join(l));
        }
        synchronized (CACHED) {
            CACHED.put(k, out);
            if (out != lines) CACHED.put(key(out, nameMode), out);
        }
        return out;
    }

    private static List<String> names() {
        List<String> out = new ArrayList<>();
        for (String n : PlayerNames.current()) if (n != null && n.length() >= 3) out.add(n.toLowerCase(Locale.ROOT));
        return out;
    }

    /** 説明の訳し方: 説明の表 → 画面の表。名前はアイテム名の表 */
    private static final class Env extends McText.Env {
        private final Names.Mode nameMode;
        private final boolean collect;
        private final List<String> names;

        Env(Names.Mode nameMode, boolean collect, List<String> names) {
            this.nameMode = nameMode;
            this.collect = collect;
            this.names = names;
        }

        @Override
        public String line(String en) {
            return McText.lookup(en, Place.TOOLTIP, Place.GUI);
        }

        @Override
        public String name(String en) {
            return McText.lookup(en, Place.ITEM_NAME);
        }

        @Override
        public Names.Mode nameMode() {
            return nameMode;
        }

        /** 説明では、併記の英語の名前を日本語の名前の下の行に出す */
        @Override
        public boolean nameBelow() {
            return true;
        }

        @Override
        public void missing(String en, boolean isName) {
            if (!collect || en == null) return;
            // 名前（自分・まわりのプレイヤー）の入った説明は送らない
            String low = en.toLowerCase(Locale.ROOT);
            for (String n : names) if (low.contains(n)) return;
            Collector.note(isName ? Place.ITEM_NAME : Place.TOOLTIP, en, null, -1, null, null);
        }
    }

    // ---- 名前をコピーするキー ----

    /** 押した瞬間だけ、名前の行の原文（後ろの [95%] などを外したもの）をクリップボードへ */
    private static void copyName(List<Component> lines) {
        boolean down = Original.copyNameKeyDown();
        boolean pressed = down && !copyWasDown;
        copyWasDown = down;
        if (!pressed) return;
        Minecraft mc = Minecraft.getInstance();
        // 文字を打っているところ（検索欄など）では C は文字なので、コピーしない
        if (Original.typing()) return;
        String name = Shapes.nameCore(lines.get(0).getString());
        if (name.isEmpty()) return;
        mc.keyboardHandler.setClipboard(name);
        mc.gui.setOverlayMessage(Component.literal("名前の原文をコピーしました: " + name), false);
    }
}
