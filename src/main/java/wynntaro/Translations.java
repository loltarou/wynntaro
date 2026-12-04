package wynntaro;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import wynntaro.match.Dictionary;
import wynntaro.match.Template;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;

/**
 * 手元の訳ファイル（config/wynntaro/ja_jp/ の場所ごとの JSON）を読んで、場所ごとの表にする。
 * 読み直すときは全部を新しく作ってから入れ替えるので、読んでいる途中でも照合は前の表で続けられる。
 * 照合の結果は場所ごとの小さなキャッシュに覚え、読み直すと捨てる（キャッシュは表と一緒に入れ替わる）。
 */
public final class Translations {
    private static final Logger LOG = LoggerFactory.getLogger("wynntaro");
    private static final int CACHE_SIZE = 1024;

    /** 会話の 1 文（クエストの中の順に並ぶ） */
    public record DialogueLine(String speaker, Template template, String ja, String quest, int order) {}

    private static final class Snapshot {
        final Map<Place, Dictionary> dictionaries;
        final Map<Place, Map<String, Object>> caches = new EnumMap<>(Place.class);
        final Map<String, String> terms;
        final Map<String, String> termsLower;
        final List<DialogueLine> dialogue;
        /** 固有名詞（terms-names.json。英語 → 日本語）。設定「固有名詞の出し方」で使う */
        final Map<String, String> names;
        final int generation;

        Snapshot(Map<Place, Dictionary> d, Map<String, String> terms, Map<String, String> names, List<DialogueLine> dialogue,
                 int generation) {
            this.dictionaries = d;
            this.terms = terms;
            this.names = names;
            Map<String, String> lower = new HashMap<>();
            terms.forEach((k, v) -> lower.putIfAbsent(k.toLowerCase(Locale.ROOT), v));
            this.termsLower = lower;
            this.dialogue = List.copyOf(dialogue);
            this.generation = generation;
            for (Place p : Place.values()) {
                caches.put(p, new LinkedHashMap<>(64, 0.75f, true) {
                    @Override
                    protected boolean removeEldestEntry(Map.Entry<String, Object> e) {
                        return size() > CACHE_SIZE;
                    }
                });
            }
        }
    }

    private static final Object MISS = new Object();
    private static volatile Path dir;
    private static volatile Snapshot current = new Snapshot(new EnumMap<>(Place.class), Map.of(), Map.of(), List.of(), 0);

    private Translations() {}

    public static void setDir(Path d) {
        dir = d;
    }

    public static Path dir() {
        return dir;
    }

    /** 表を読み直した回数。各所で独自に覚えているものは、これが変わったら捨てる。 */
    public static int generation() {
        return current.generation;
    }

    public static int size(Place p) {
        Dictionary d = current.dictionaries.get(p);
        return d == null ? 0 : d.size();
    }

    public static List<DialogueLine> dialogueLines() {
        return current.dialogue;
    }

    /** 固有名詞の表（英語 → 日本語） */
    public static Map<String, String> names() {
        return current.names;
    }

    /** 表はそのままで、各所で覚えている訳だけを捨てさせる（設定で出し方を変えたとき） */
    public static synchronized void refresh() {
        Snapshot s = current;
        current = new Snapshot(s.dictionaries, s.terms, s.names, s.dialogue, s.generation + 1);
    }

    /** 文の訳を探す。無ければ null。どのスレッドから呼んでもよい。 */
    public static Dictionary.Hit lookup(Place place, String text) {
        if (place == null || text == null || text.isEmpty()) return null;
        Snapshot s = current;
        Dictionary d = s.dictionaries.get(place);
        if (d == null) return null;
        Map<String, Object> cache = s.caches.get(place);
        synchronized (cache) {
            Object c = cache.get(text);
            if (c != null) return c == MISS ? null : (Dictionary.Hit) c;
        }
        Dictionary.Hit h = d.lookup(text, n -> nameFor(s, place, n));
        synchronized (cache) {
            cache.put(text, h == null ? MISS : h);
        }
        return h;
    }

    /** 地名・人名などの訳（用語表）。無ければ null。 */
    public static String term(String en) {
        return term(current, en);
    }

    /**
     * {p} に入った名前の訳。用語表 → （説明・画面・通知では）同じ場所の表のぴったり → アイテム名。無ければ null（原文のまま）。
     * 「{p} [Quest]」のクエスト名や「Unidentified {p}」の装備の種類を、同じ表の言葉で訳せるように。
     */
    private static String nameFor(Snapshot s, Place place, String en) {
        String t = term(s, en);
        if (t != null || (place != Place.TOOLTIP && place != Place.GUI && place != Place.NOTIFICATION)) return t;
        Dictionary same = s.dictionaries.get(place);
        Dictionary.Hit h = same == null ? null : same.exactOnly(en);
        if (h == null) {
            Dictionary names = s.dictionaries.get(Place.ITEM_NAME);
            h = names == null ? null : names.exactOnly(en);
        }
        return h == null ? null : h.plain();
    }

    private static String term(Snapshot s, String en) {
        String t = s.terms.get(en);
        if (t == null) t = s.termsLower.get(en.toLowerCase(Locale.ROOT));
        if (t == null && en.regionMatches(true, 0, "the ", 0, 4)) t = term(s, en.substring(4));
        return t;
    }

    /** 訳ファイルを全部読み直す。読めたものの数を返す。 */
    public static synchronized String reload() {
        Path d = dir;
        if (d == null) return "訳ファイルの場所が決まっていません";
        Map<Place, List<Dictionary.Entry>> entries = new EnumMap<>(Place.class);
        Map<String, String> terms = new LinkedHashMap<>();
        Map<String, String> names = new LinkedHashMap<>();
        List<DialogueLine> dialogue = new ArrayList<>();
        int[] rejected = {0};
        List<Path> files = new ArrayList<>();
        try {
            if (Files.isDirectory(d)) {
                try (Stream<Path> st = Files.list(d)) {
                    st.filter(p -> {
                        String n = p.getFileName().toString();
                        // lang-*.json は Minecraft の言語表に足すもの（LangTable が読む）
                        return n.endsWith(".json") && !n.startsWith("_") && !n.equals("version.json")
                                && !n.startsWith("lang-") && !n.equals("lang.json");
                    }).sorted().forEach(files::add);
                }
            }
        } catch (IOException e) {
            LOG.warn("[wynntaro] 訳ファイルの場所が読めません: {}", e.toString());
        }
        for (Path f : files) {
            String name = f.getFileName().toString();
            String stem = name.substring(0, name.length() - 5);
            try {
                JsonElement root = JsonParser.parseString(Files.readString(f, StandardCharsets.UTF_8));
                if (stem.equals("terms") || stem.startsWith("terms-")) {
                    for (JsonObject o : entryObjects(root)) {
                        String en = str(o, "en"), ja = str(o, "ja");
                        if (!en.isEmpty() && !ja.isEmpty()) {
                            terms.put(en, ja);
                            if (stem.equals("terms-names")) names.put(en, ja);
                        }
                    }
                    continue;
                }
                Place place = Place.ofFile(stem);
                if (place == null) {
                    LOG.warn("[wynntaro] どの場所の訳か分からないファイルです（名前を chat.json などにしてください）: {}", name);
                    continue;
                }
                List<Dictionary.Entry> list = entries.computeIfAbsent(place, k -> new ArrayList<>());
                if (place == Place.DIALOGUE && root.isJsonObject() && root.getAsJsonObject().has("lines")) {
                    for (JsonElement el : root.getAsJsonObject().getAsJsonArray("lines")) {
                        if (!el.isJsonArray()) continue;
                        JsonArray a = el.getAsJsonArray();
                        if (a.size() < 3) continue;
                        String speaker = at(a, 0), key = at(a, 1), ja = at(a, 2), quest = at(a, 3);
                        Dictionary.Entry e = entry(key, ja, name, rejected);
                        if (e == null) continue;
                        list.add(e);
                        dialogue.add(new DialogueLine(speaker, e.template(), ja, quest, dialogue.size()));
                    }
                    continue;
                }
                for (JsonObject o : entryObjects(root)) {
                    Dictionary.Entry e = entry(str(o, "en"), str(o, "ja"), name, rejected);
                    if (e != null) list.add(e);
                }
            } catch (Exception e) {
                LOG.warn("[wynntaro] 訳ファイルが読めません（飛ばします）: {}: {}", name, e.toString());
            }
        }
        Map<Place, Dictionary> dicts = new EnumMap<>(Place.class);
        int total = 0;
        for (Map.Entry<Place, List<Dictionary.Entry>> e : entries.entrySet()) {
            Dictionary dict = Dictionary.of(e.getValue());
            dicts.put(e.getKey(), dict);
            total += dict.size();
        }
        current = new Snapshot(dicts, terms, names, dialogue, current.generation + 1);
        String msg = "訳 " + total + " 件・用語 " + terms.size() + " 件を読みました（ファイル " + files.size() + " 個"
                + (rejected[0] > 0 ? "、穴の数が合わず使わない訳 " + rejected[0] + " 件" : "") + "）";
        LOG.info("[wynntaro] {}", msg);
        for (Runnable r : RELOAD_LISTENERS) {
            try {
                r.run();
            } catch (Throwable e) {
                LOG.warn("[wynntaro] 読み直しのあとの処理に失敗しました: {}", e.toString());
            }
        }
        return msg;
    }

    /** 読み直しのたびに（読み直したスレッドで）呼ぶもの。重い処理は入れず、ほかのスレッドに頼むだけにする */
    private static final List<Runnable> RELOAD_LISTENERS = new java.util.concurrent.CopyOnWriteArrayList<>();

    /** 読み直しのたびに呼ぶものを足す（言語表の作り直しなど） */
    public static void onReload(Runnable r) {
        RELOAD_LISTENERS.add(r);
    }

    private static Dictionary.Entry entry(String key, String ja, String file, int[] rejected) {
        if (key.isEmpty() || ja.isEmpty()) return null;   // まだ訳の無いもの
        Template t = Template.parse(key);
        String bad = t.checkTranslation(ja);
        if (bad != null) {
            if (rejected[0]++ < 20) LOG.warn("[wynntaro] {}: 「{}」の訳を使いません: {}", file, key, bad);
            return null;
        }
        return new Dictionary.Entry(t, ja);
    }

    /** { "entries": [ {...} ] } でも、[ {...} ] でも読む */
    private static List<JsonObject> entryObjects(JsonElement root) {
        JsonArray arr = null;
        if (root.isJsonArray()) arr = root.getAsJsonArray();
        else if (root.isJsonObject() && root.getAsJsonObject().has("entries")) arr = root.getAsJsonObject().getAsJsonArray("entries");
        List<JsonObject> out = new ArrayList<>();
        if (arr == null) return out;
        for (JsonElement el : arr) if (el.isJsonObject()) out.add(el.getAsJsonObject());
        return out;
    }

    private static String str(JsonObject o, String k) {
        JsonElement e = o.get(k);
        return e != null && e.isJsonPrimitive() ? e.getAsString() : "";
    }

    private static String at(JsonArray a, int i) {
        return i < a.size() && a.get(i).isJsonPrimitive() ? a.get(i).getAsString() : "";
    }
}
