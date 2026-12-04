package wynntaro.gui;

import com.wynntils.core.text.StyledText;
import com.wynntils.utils.render.TextRenderTask;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import wynntaro.Original;
import wynntaro.Place;
import wynntaro.Settings;
import wynntaro.Translations;
import wynntaro.collect.Collector;
import wynntaro.machine.Machine;
import wynntaro.text.McText;
import wynntaro.text.Shapes;
import wynntaro.text.TipText;
import wynntaro.text.Names;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Wynntils の画面（地図・コンテンツブック・ガイドなど）と通知（段 4）。
 *
 * 画面の文字: Wynntils の文字描画の入口（FontRenderer。FontRendererMixin）で、1 行ずつ差し替える。
 *   Wynntils の画面を描いている間（ScreenMixin が知らせる）だけ訳し、HUD の重ね表示はここでは訳さない（段 5 の場所として wynntaro.hud が扱う）。
 *   訳してはいけない所（文字の入力欄・プレイヤーの名前の一覧・地図の領地名とプレイヤー・人が付けた名前（ロードアウト・
 *   ウェイポイント・ルートラン）・地図の領地のギルド名）は、描く前後で「原文のまま」の囲いを作るか、訳さない文として覚える。
 *   プレイヤーの名前を並べる画面（プレイヤーの詳しい情報・ギルドの記録・パーティー・チャットのタブ）はまるごと訳さない。
 * コンテンツブックの項目の説明: 項目の説明の行（ContentBookWidget.getTooltipLines）を TipText で訳す。
 *   訳ファイルに無いクエストの説明などの文は、設定がオンなら機械翻訳（文の場所の口）で出す（届くまでは英語）。
 * 通知: Wynntils の NotificationManager に入る前に訳す。原文を見るキーの間は、描くときに原文へ戻す（後ろの回数の印も保つ）。
 * 結果は小さく覚え、訳ファイルを読み直したら捨てる。描く途中で失敗したら原文のまま。
 */
public final class GuiText {
    private static final Logger LOG = LoggerFactory.getLogger("wynntaro");
    private static final int CACHE = 512;
    /** まるごと訳さない画面（プレイヤーの名前・発言が並ぶもの） */
    private static final List<String> RAW_SCREENS = List.of(
            "com.wynntils.screens.playerviewer.", "com.wynntils.screens.guildlog.",
            "com.wynntils.screens.partymanagement.", "com.wynntils.screens.chattabs.",
            "com.wynntils.screens.itemsharing.", "com.wynntils.screens.transcription.");

    private static boolean inScreen;
    private static int guard;
    private static int failures;
    private static int generation = -1;
    private static final Object MISS = new Object();
    private static final Map<String, Object> SCREEN_CACHE = lru(CACHE);
    private static final Map<String, List<Component>> BOOK_CACHE = lru(64);
    /** 通知: 訳した文字 → 原文（原文を見るキーの間に戻すため） */
    private static final Map<String, StyledText> NOTIFIED = lru(64);
    /** 通知: 訳した文字（書式の印を外したもの）→ 原文。回数が後ろに付いた通知を引くため（NOTIFIED の鍵でまとめて守る） */
    private static final Map<String, StyledText> NOTIFIED_PLAIN = lru(64);
    /** 訳さない文（人が付けた名前など。keepRaw で入れる） */
    private static final Map<String, Boolean> RAW_TEXTS = lru(32);
    /** 機械翻訳を待っている説明（届いたらコンテンツブックの覚えを捨てる） */
    private static final Set<String> WAITING = ConcurrentHashMap.newKeySet();
    /** 機械翻訳で訳せなかった説明を覚えておく長さ（そのあいだ頼み直さない） */
    static final long GAVE_UP_MS = 10 * 60_000L;
    /** 機械翻訳で訳せなかった説明 → もう一度頼んでよい時刻 */
    private static final Map<String, Long> GAVE_UP = lru(512);

    private GuiText() {}

    static boolean gaveUpRecently(String en) {
        synchronized (GAVE_UP) {
            Long until = GAVE_UP.get(en);
            if (until == null) return false;
            if (System.currentTimeMillis() < until) return true;
            GAVE_UP.remove(en);
            return false;
        }
    }

    static void gaveUp(String en) {
        synchronized (GAVE_UP) {
            GAVE_UP.put(en, System.currentTimeMillis() + GAVE_UP_MS);
        }
    }

    private static <V> Map<String, V> lru(int max) {
        return new LinkedHashMap<>(64, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, V> e) {
                return size() > max;
            }
        };
    }

    private static void checkGeneration() {
        int g = Translations.generation();
        if (g == generation) return;
        generation = g;
        synchronized (SCREEN_CACHE) {
            SCREEN_CACHE.clear();
        }
        synchronized (BOOK_CACHE) {
            BOOK_CACHE.clear();
        }
        synchronized (TIP_CACHE) {
            TIP_CACHE.clear();
        }
    }

    // ---- 画面を描いている間か ----

    /** 画面を描き始めるとき（ScreenMixin から） */
    public static void beginScreen(Object screen) {
        guard = 0;
        String n = screen == null ? "" : screen.getClass().getName();
        boolean ok = n.startsWith("com.wynntils.");
        for (String p : RAW_SCREENS) if (n.startsWith(p)) ok = false;
        inScreen = ok;
    }

    public static void endScreen() {
        inScreen = false;
        guard = 0;
    }

    /** 「原文のまま」の囲いに入る・出る（入力欄・名前の一覧などを描く前後） */
    public static void enterRaw() {
        guard++;
    }

    public static void exitRaw() {
        if (guard > 0) guard--;
    }

    /**
     * この文は訳さない（人が付けた名前など。地図の領地にマウスを乗せたときのギルド名を作る所から）。
     * 描く入口に来たときに、同じ文字なら原文のまま出す。
     */
    public static StyledText keepRaw(StyledText text) {
        try {
            if (text != null) {
                synchronized (RAW_TEXTS) {
                    RAW_TEXTS.put(text.getString(), Boolean.TRUE);
                }
            }
        } catch (Throwable ignored) {
        }
        return text;
    }

    // ---- 文字描画の入口 ----

    /** Wynntils が 1 つの文を描く直前。差し替えた文（変えなければ同じもの）を返す。 */
    public static StyledText render(StyledText text) {
        if (text == null) return null;
        try {
            if (Original.viewing()) {
                StyledText o = notifiedOriginal(text);
                return o != null ? o : text;
            }
            if (!inScreen || guard > 0 || !Settings.get().place(Place.GUI)) return text;
            String key = text.getString();
            if (key.isEmpty() || !Shapes.hasEnglish(key) || key.indexOf('\n') >= 0) return text;
            synchronized (RAW_TEXTS) {
                if (RAW_TEXTS.containsKey(key)) return text;
            }
            checkGeneration();
            Object c;
            synchronized (SCREEN_CACHE) {
                c = SCREEN_CACHE.get(key);
            }
            if (c == null) {
                List<TipText.Seg<Style>> out = TipText.translateLine(McText.segs(text.getComponent()), new ScreenEnv());
                c = out == null ? MISS : StyledText.fromComponent(McText.join(out));
                synchronized (SCREEN_CACHE) {
                    SCREEN_CACHE.put(key, c);
                }
            }
            return c == MISS ? text : (StyledText) c;
        } catch (Throwable e) {
            if (failures++ < 5) LOG.warn("[wynntaro] Wynntils の画面の文字を訳せませんでした: {}", e.toString());
            return text;
        }
    }

    /** 画面の文字の訳し方: 画面の表 → 説明の表 */
    private static final class ScreenEnv extends McText.Env {
        @Override
        public String line(String en) {
            return McText.lookup(en, Place.GUI, Place.TOOLTIP);
        }
    }

    // ---- Wynntils の画面のボタンなどの説明（TooltipProvider） ----

    private static final Map<String, List<Component>> TIP_CACHE = lru(128);

    /**
     * Wynntils の画面がボタン・項目にマウスを乗せたときに出す説明の行（TooltipProvider.getTooltipLines。WynntilsTooltipMixin から）。
     * 説明の表と画面の表で訳す。機械翻訳はしない。collect が true なら訳の無い文を集める（プレイヤーの名前が並ばない画面だけ）。
     */
    public static List<Component> tooltipLines(List<Component> lines, boolean collect) {
        if (lines == null || lines.isEmpty() || Original.viewing() || !Settings.get().place(Place.GUI)) return lines;
        try {
            checkGeneration();
            StringBuilder key = new StringBuilder(collect ? "1\n" : "0\n");
            for (Component c : lines) key.append(c.getString()).append('\n');
            String k = key.toString();
            synchronized (TIP_CACHE) {
                List<Component> hit = TIP_CACHE.get(k);
                if (hit != null) return hit;
            }
            List<List<TipText.Seg<Style>>> segs = new ArrayList<>(lines.size());
            for (Component c : lines) segs.add(McText.segs(c));
            List<List<TipText.Seg<Style>>> res = TipText.translate(segs, collect ? new TipCollectEnv() : new ScreenEnv(), false);
            List<Component> out = lines;
            if (res != segs) {
                out = new ArrayList<>(res.size());
                for (List<TipText.Seg<Style>> l : res) out.add(McText.join(l));
            }
            synchronized (TIP_CACHE) {
                TIP_CACHE.put(k, out);
            }
            return out;
        } catch (Throwable e) {
            if (failures++ < 5) LOG.warn("[wynntaro] Wynntils の画面の説明を訳せませんでした: {}", e.toString());
            return lines;
        }
    }

    /** 画面の説明の訳し方（訳の無い文を集める）。プレイヤーの名前が入らない画面だけで使う */
    private static final class TipCollectEnv extends McText.Env {
        @Override
        public String line(String en) {
            return McText.lookup(en, Place.GUI, Place.TOOLTIP);
        }

        @Override
        public void missing(String en, boolean isName) {
            Collector.note(Place.GUI, en, null, -1, null, null);
        }
    }

    // ---- コンテンツブックの項目の説明 ----

    public static List<Component> contentBook(List<Component> lines) {
        return contentBook(lines, null);
    }

    /** 集め終えた項目（同じ項目を、一覧を作り直すたびに調べ直さない） */
    private static final Map<String, Boolean> BOOK_COLLECTED = lru(4096);

    /**
     * コンテンツブックの一覧ができたとき（項目ごと。ContentBookWidgetMixin から）、マウスを乗せる前に訳の無い文を集める。
     * 説明は折り返す前の 1 つの文（whole）のまま集める。機械翻訳はしない。
     */
    public static void collectBook(List<Component> lines, String whole) {
        if (lines == null || lines.isEmpty() || !Collector.enabled()) return;
        try {
            checkGeneration();
            StringBuilder key = new StringBuilder();
            for (Component c : lines) key.append(c.getString()).append('\n');
            String k = key.toString();
            synchronized (BOOK_COLLECTED) {
                if (BOOK_COLLECTED.put(k, Boolean.TRUE) != null) return;
            }
            List<List<TipText.Seg<Style>>> segs = new ArrayList<>(lines.size());
            for (Component c : lines) segs.add(McText.segs(c));
            TipText.translate(segs, new TipCollectEnv(), false, whole);
        } catch (Throwable e) {
            if (failures++ < 5) LOG.warn("[wynntaro] コンテンツブックの文を集められませんでした: {}", e.toString());
        }
    }

    /** whole: 項目の説明（折り返す前の 1 つの文）。分かっていれば、説明は切らずにまるごと訳す・集める */
    public static List<Component> contentBook(List<Component> lines, String whole) {
        if (lines == null || lines.isEmpty() || Original.viewing() || !Settings.get().place(Place.GUI)) return lines;
        try {
            checkGeneration();
            // 設定「訳の無い文を機械翻訳」を切り替えたら、見たことのある説明も出し直す（覚えの鍵に混ぜる）
            StringBuilder key = new StringBuilder(Settings.get().machineText() ? "1\n" : "0\n");
            for (Component c : lines) key.append(c.getString()).append('\n');
            String k = key.toString();
            synchronized (BOOK_CACHE) {
                List<Component> hit = BOOK_CACHE.get(k);
                if (hit != null) return hit;
            }
            BookEnv env = new BookEnv();
            List<List<TipText.Seg<Style>>> segs = new ArrayList<>(lines.size());
            for (Component c : lines) segs.add(McText.segs(c));
            List<List<TipText.Seg<Style>>> res = TipText.translate(segs, env, false, whole);
            List<Component> out = lines;
            if (res != segs) {
                out = new ArrayList<>(res.size());
                for (List<TipText.Seg<Style>> l : res) out.add(McText.join(l));
            }
            // 機械翻訳を待っている間は覚えない（届いたら訳を出すため）
            if (!env.pending) {
                synchronized (BOOK_CACHE) {
                    BOOK_CACHE.put(k, out);
                }
            }
            return out;
        } catch (Throwable e) {
            if (failures++ < 5) LOG.warn("[wynntaro] コンテンツブックの説明を訳せませんでした: {}", e.toString());
            return lines;
        }
    }

    /** コンテンツブックの訳し方: 画面の表 → 説明の表。無い文は機械翻訳（設定がオンのとき）。訳の無い文は集める */
    private static final class BookEnv extends McText.Env {
        boolean pending;

        @Override
        public String line(String en) {
            return Names.applyMarked(en, McText.lookup(en, Place.GUI, Place.TOOLTIP));
        }

        @Override
        public String machine(String en) {
            Machine.Result r = Machine.now(Place.GUI, en);
            if (r != null) return Names.applyMarked(en, r.ja());
            if (!Settings.get().machineText()) return null;
            // 覚えないでおき、届いたら（訳せなかった文はしばらくたってから）出し直す
            pending = true;
            // 訳し中（返事まで）・さっき訳せなかった文（GAVE_UP_MS の間）は頼まない（毎フレーム頼まない）
            if (WAITING.contains(en) || gaveUpRecently(en)) return null;
            if (WAITING.add(en)) {
                Machine.forText(Place.GUI, en).whenComplete((res, ex) -> {
                    if (res == null) gaveUp(en);
                    WAITING.remove(en);
                });
            }
            return null;
        }

        @Override
        public void missing(String en, boolean isName) {
            // コンテンツブックの文は Wynncraft の一覧から作るもので、プレイヤーの名前は入らない
            Collector.note(Place.GUI, en, null, -1, null, null);
        }
    }

    // ---- 通知 ----

    /** 通知に入る前の文を訳す（NotificationManagerMixin から） */
    public static void notification(TextRenderTask task) {
        if (task == null) return;
        StyledText t = task.getText();
        StyledText out = notification(t);
        if (out != t) task.setText(out);
    }

    public static StyledText notification(StyledText text) {
        if (text == null || !Settings.get().place(Place.NOTIFICATION)) return text;
        try {
            String s = text.getString();
            if (!Shapes.hasEnglish(s)) return text;
            List<TipText.Seg<Style>> out = TipText.translateLine(McText.segs(text.getComponent()), new NoticeEnv());
            if (out == null) return text;
            StyledText t = StyledText.fromComponent(McText.join(out));
            synchronized (NOTIFIED) {
                NOTIFIED.put(t.getString(), text);
                NOTIFIED_PLAIN.put(t.getStringWithoutFormatting(), text);
            }
            return t;
        } catch (Throwable e) {
            if (failures++ < 5) LOG.warn("[wynntaro] 通知を訳せませんでした: {}", e.toString());
            return text;
        }
    }

    /**
     * 原文を見るキーの間: 訳した通知なら原文を返す（通知でなければ null）。
     * 同じ通知が重なって後ろに回数（「 [x2]」）が付いたものは、回数を外して引き、原文に同じ回数を付けて返す。
     */
    private static StyledText notifiedOriginal(StyledText text) {
        if (NOTIFIED.isEmpty()) return null;
        synchronized (NOTIFIED) {
            StyledText o = NOTIFIED.get(text.getString());
            if (o != null) return o;
        }
        NoticeCount.Split s = NoticeCount.split(text.getStringWithoutFormatting());
        if (s == null) return null;
        StyledText o;
        synchronized (NOTIFIED) {
            o = NOTIFIED_PLAIN.get(s.base());
        }
        return o == null ? null : o.append(StyledText.fromString(NoticeCount.suffix(s.count())));
    }

    /** 通知の訳し方: 通知の表 → チャットの表（チャットから回ってきた知らせが多い）→ 画面の表 */
    private static final class NoticeEnv extends McText.Env {
        @Override
        public String line(String en) {
            return McText.lookup(en, Place.NOTIFICATION, Place.CHAT, Place.GUI);
        }
    }

    /** 確かめ用・設定画面用: いま Wynntils の画面を描いているか */
    public static boolean inScreen() {
        return inScreen && Minecraft.getInstance().screen != null;
    }
}
