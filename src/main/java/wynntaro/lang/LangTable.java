package wynntaro.lang;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.Minecraft;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import wynntaro.Place;
import wynntaro.Settings;
import wynntaro.Translations;
import wynntaro.compat.OtherMod;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Wynntils 自体の言葉（設定画面・機能の名前など）の日本語訳を、Minecraft の言語表に足す（段 4）。
 *
 * Minecraft は、ゲームの言語を読み込むたびに（起動時・言語の切り替え・F3+T）、全部のリソースパックの言語ファイルを
 * 1 つの表にまとめる（ClientLanguage.loadFrom）。ClientLanguageMixin がその表ができた直後に、ここの訳を上から重ねた
 * 新しい表に取り替える。重ねるのは表ができ上がったあとなので、Wynntils 自身の ja_jp.json やほかのリソースパックの訳より
 * いつもこちらが勝つ。読み込む言語に日本語（ja_jp）が入っていないときは何もしない。
 *
 * 段 6 から、Wynnventory が入っていて設定で手当てをオンにしていれば lang-wynnventory.json（Wynnventory の言葉）も重ねる。
 * WynnMarketSearch（lang-wms.json）・WynnMod（lang-wynnmod.json）も同じ。
 *
 * 訳は訳ファイルの場所の lang-wynntils.json（GitHub から更新できる）を、無ければ jar に入れた同じファイルを使う。
 * 形は Minecraft の言語ファイルと同じ「鍵 → 訳」の平らな JSON。
 */
public final class LangTable {
    private static final Logger LOG = LoggerFactory.getLogger("wynntaro");
    static final String FILE = "lang-wynntils.json";
    /** Wynnventory の言葉の訳（段 6。Wynnventory が入っていて、設定で手当てをオンにしているときだけ重ねる） */
    static final String WYNNVENTORY = "lang-wynnventory.json";
    /** WynnMarketSearch の言葉の訳（設定画面。WynnMarketSearch が入っていて、手当てをオンにしているときだけ） */
    static final String WMS = "lang-wms.json";
    /** WynnMod の言葉の訳（キー設定の名前など。WynnMod が入っていて、手当てをオンにしているときだけ） */
    static final String WYNNMOD = "lang-wynnmod.json";

    private LangTable() {}

    /** 読み込む言語の並び（en_us, ja_jp など）に日本語が入っているか */
    public static boolean wanted(List<String> languages) {
        if (languages == null) return false;
        for (String l : languages) if (l != null && l.toLowerCase(Locale.ROOT).equals("ja_jp")) return true;
        return false;
    }

    /** base（Minecraft がまとめた表）に ours を上から重ねた表（同じ鍵は ours が勝つ） */
    public static Map<String, String> merge(Map<String, String> base, Map<String, String> ours) {
        Map<String, String> out = new HashMap<>(base.size() + ours.size() * 2);
        out.putAll(base);
        out.putAll(ours);
        return out;
    }

    /** 重ねる言葉の訳ファイルの名前（Wynntils の言葉と、Wynnventory の手当てがオンなら Wynnventory の言葉） */
    public static List<String> files(boolean wynnventory) {
        return files(wynnventory, false, false);
    }

    /** 重ねる言葉の訳ファイルの名前（Wynntils の言葉と、手当てがオンの mod の言葉） */
    public static List<String> files(boolean wynnventory, boolean wms, boolean wynnmod) {
        List<String> out = new ArrayList<>(4);
        out.add(FILE);
        if (wynnventory) out.add(WYNNVENTORY);
        if (wms) out.add(WMS);
        if (wynnmod) out.add(WYNNMOD);
        return List.copyOf(out);
    }

    /** Wynntils の言葉の訳を読む（手元の訳ファイル → jar）。読めなければ空 */
    public static Map<String, String> load() {
        return load(FILE);
    }

    /** 言葉の訳ファイルを 1 つ読む（手元の訳ファイル → jar）。読めなければ空。訳の空の鍵（まだ訳していないもの）は入れない */
    public static Map<String, String> load(String file) {
        Map<String, String> m = new HashMap<>();
        Path dir = Translations.dir();
        Path f = dir == null ? null : dir.resolve(file);
        if (f != null && Files.isRegularFile(f)) {
            try {
                read(Files.readString(f, StandardCharsets.UTF_8), m);
                return m;
            } catch (Exception e) {
                // 手元のファイルが壊れている: jar に入れて配った分を使う
                LOG.warn("[wynntaro] 言葉の訳 {} が読めないので、jar に入っている分を使います: {}", file, e.toString());
                m.clear();
            }
        }
        try (InputStream in = LangTable.class.getClassLoader().getResourceAsStream("wynntaro/ja_jp/" + file)) {
            if (in != null) read(new String(in.readAllBytes(), StandardCharsets.UTF_8), m);
        } catch (Exception e) {
            LOG.warn("[wynntaro] 言葉の訳 {} が読めません（元の言葉のまま）: {}", file, e.toString());
            m.clear();
        }
        return m;
    }

    static void read(String json, Map<String, String> into) {
        JsonObject o = JsonParser.parseString(json).getAsJsonObject();
        for (Map.Entry<String, JsonElement> e : o.entrySet()) {
            if (e.getKey().startsWith("_") || !e.getValue().isJsonPrimitive()) continue;
            String v = e.getValue().getAsString();
            if (!v.isEmpty()) into.put(e.getKey(), v);
        }
    }

    /** 言語表ができた直後に呼ぶ。足したものを返す（足さないときは null）。設定で「Wynntils の画面」がオフなら重ねない */
    public static Map<String, String> apply(List<String> languages, Map<String, String> base) {
        if (!wanted(languages) || base == null) return null;
        if (!Settings.get().place(Place.GUI)) {
            LOG.info("[wynntaro] 「{}」がオフなので、言葉の訳は言語表に重ねません", Place.GUI.label);
            return null;
        }
        Map<String, String> ours = new HashMap<>();
        for (String f : files(OtherMod.WYNNVENTORY.on(), OtherMod.WMS.on(), OtherMod.WYNNMOD.on())) {
            Map<String, String> one = load(f);
            ours.putAll(one);
            if (!one.isEmpty()) LOG.info("[wynntaro] 言葉の訳 {} から {} 件を言語表に重ねました", f, one.size());
        }
        if (ours.isEmpty()) return null;
        return merge(base, ours);
    }

    // ---- 言語表の作り直し ----

    /** 作り直しを頼まれているか（どのスレッドからでも立てる。毎ティックゲームのスレッドで見る） */
    private static final AtomicBoolean WANTED = new AtomicBoolean(false);

    /**
     * 言語表を作り直すよう頼む（訳ファイルを読み直したとき・「Wynntils の画面」を切り替えたとき）。
     * 実際に作り直すのは次のティックに、ゲームのスレッドで（tick）。どのスレッドから呼んでもよい。
     * 左 Shift（原文を見るキー）では作り直さない（言語表は原文に戻さない）。
     */
    public static void requestRebuild() {
        WANTED.set(true);
    }

    /** 毎ティック（ChatHook.tick から、ゲームのスレッドで）。頼まれていて、リソースの読み込み中でなければ言語表を作り直す */
    public static void tick() {
        if (!WANTED.get()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.getOverlay() != null) return;   // 読み込みの画面が出ている間は待つ
        WANTED.set(false);
        try {
            mc.getLanguageManager().onResourceManagerReload(mc.getResourceManager());
        } catch (Throwable e) {
            LOG.warn("[wynntaro] 言語表を作り直せませんでした: {}", e.toString());
        }
    }
}
