package wynntaro.machine;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import wynntaro.Place;
import wynntaro.match.Dictionary;
import wynntaro.match.Template;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 受け口が DeepL で訳して配っている訳（GET /v2/machine の一覧）の手元の写し。
 *
 * 取りに行く処理は送る処理と一緒にふつう版にだけ入っている（wynntaro.send.Sender）。ここは届いた一覧を覚えて引くだけなので、
 * 送らない版では何も届かず、空のまま。文の形は受け口に集めたときと同じ（名前は {u}、数字は {~}、アイコンは {#}）なので、
 * 訳ファイルの鍵と同じように照合して、名前・数字を戻す。
 * config/wynntaro/machine-shared.json に残す（次に起動したときは続きの番号から取る）。
 */
public final class Shared {
    private static final Logger LOG = LoggerFactory.getLogger("wynntaro");
    /** 手元に残す数の上限（古いものから捨てる） */
    public static final int LIMIT = 20000;

    /** 1 件 */
    public record Row(long id, Place place, String text, String quest, String speaker, String ja, Engine engine) {}

    private static final Map<String, Row> ROWS = new LinkedHashMap<>();
    private static final List<Runnable> LISTENERS = new CopyOnWriteArrayList<>();
    private static long last;
    private static Map<Place, Dictionary> dictionaries = new EnumMap<>(Place.class);
    private static Path file;

    private Shared() {}

    /** 起動時に 1 回: 手元の写しを読む */
    public static synchronized void setup(Path f) {
        file = f;
        try {
            if (f != null && Files.exists(f)) {
                JsonObject o = JsonParser.parseString(Files.readString(f, StandardCharsets.UTF_8)).getAsJsonObject();
                List<Row> rows = parseRows(o.getAsJsonArray("rows"));
                long l = o.has("last") ? o.get("last").getAsLong() : 0;
                add(rows);
                last = Math.max(last, l);
            }
        } catch (Exception e) {
            LOG.warn("[wynntaro] DeepL の訳の写しが読めないので、空から始めます: {}", e.toString());
        }
    }

    /** 次に取りに行くときの番号（これより後の分を取る） */
    public static synchronized long last() {
        return last;
    }

    public static synchronized int size() {
        return ROWS.size();
    }

    /** 届いたら呼ぶもの（会話の枠の置き換え） */
    public static void listen(Runnable r) {
        LISTENERS.add(r);
    }

    /** 受け口の返事（{rows:[{id,place,text,quest,speaker,ja,engine}], last}）を受け取る。足した数を返す。 */
    public static int acceptJson(String body) {
        JsonObject o = JsonParser.parseString(body).getAsJsonObject();
        List<Row> rows = o.has("rows") && o.get("rows").isJsonArray() ? parseRows(o.getAsJsonArray("rows")) : List.of();
        long l = o.has("last") && o.get("last").isJsonPrimitive() ? o.get("last").getAsLong() : 0;
        return accept(rows, l);
    }

    /** 届いた分を足す。足した数を返す。 */
    public static int accept(List<Row> rows, long newLast) {
        int added;
        synchronized (Shared.class) {
            added = add(rows);
            last = Math.max(last, newLast);
            for (Row r : rows) last = Math.max(last, r.id());
        }
        if (added > 0) {
            save();
            for (Runnable r : LISTENERS) {
                try {
                    r.run();
                } catch (Throwable e) {
                    LOG.debug("[wynntaro] DeepL の訳の置き換えに失敗しました: {}", e.toString());
                }
            }
        }
        return added;
    }

    private static int add(List<Row> rows) {
        int n = 0;
        for (Row r : rows) {
            if (r.place() == null || r.text().isBlank() || r.ja().isBlank()) continue;
            if (Template.parse(r.text()).checkTranslation(r.ja()) != null) continue;   // 穴の数が合わない
            String k = r.place().id + "\n" + r.text();
            ROWS.remove(k);
            ROWS.put(k, r);
            n++;
        }
        while (ROWS.size() > LIMIT) ROWS.remove(ROWS.keySet().iterator().next());
        if (n > 0) rebuild();
        return n;
    }

    private static void rebuild() {
        Map<Place, List<Dictionary.Entry>> by = new EnumMap<>(Place.class);
        for (Row r : ROWS.values()) by.computeIfAbsent(r.place(), k -> new ArrayList<>()).add(new Dictionary.Entry(Template.parse(r.text()), r.ja()));
        Map<Place, Dictionary> d = new EnumMap<>(Place.class);
        by.forEach((p, list) -> d.put(p, Dictionary.of(list)));
        dictionaries = d;
    }

    /** 文の訳（名前・数字を戻したもの）。無ければ null。 */
    public static Row lookup(Place place, String text) {
        Map<Place, Dictionary> d;
        synchronized (Shared.class) {
            d = dictionaries;
        }
        Dictionary dict = d.get(place);
        if (dict == null || text == null) return null;
        Dictionary.Hit h = dict.lookup(text.strip(), null);
        if (h == null) return null;
        Row base;
        synchronized (Shared.class) {
            base = ROWS.get(place.id + "\n" + h.entry().template().key);
        }
        Engine e = base == null ? Engine.DEEPL : base.engine();
        return new Row(base == null ? 0 : base.id(), place, text, base == null ? "" : base.quest(),
                base == null ? "" : base.speaker(), Template.stripColors(h.ja()), e);
    }

    static List<Row> parseRows(JsonArray a) {
        List<Row> out = new ArrayList<>();
        if (a == null) return out;
        for (JsonElement el : a) {
            if (!el.isJsonObject()) continue;
            JsonObject o = el.getAsJsonObject();
            Place p = Place.ofId(str(o, "place"));
            Engine e = Engine.ofId(str(o, "engine"));
            out.add(new Row(o.has("id") && o.get("id").isJsonPrimitive() ? o.get("id").getAsLong() : 0, p, str(o, "text"),
                    str(o, "quest"), str(o, "speaker"), str(o, "ja"), e == null ? Engine.DEEPL : e));
        }
        return out;
    }

    private static String str(JsonObject o, String k) {
        JsonElement e = o.get(k);
        return e != null && e.isJsonPrimitive() ? e.getAsString() : "";
    }

    private static void save() {
        Path f;
        List<Row> rows;
        long l;
        synchronized (Shared.class) {
            f = file;
            rows = new ArrayList<>(ROWS.values());
            l = last;
        }
        if (f == null) return;
        try {
            JsonArray a = new JsonArray();
            for (Row r : rows) {
                JsonObject o = new JsonObject();
                o.addProperty("id", r.id());
                o.addProperty("place", r.place().id);
                o.addProperty("text", r.text());
                if (!r.quest().isEmpty()) o.addProperty("quest", r.quest());
                if (!r.speaker().isEmpty()) o.addProperty("speaker", r.speaker());
                o.addProperty("ja", r.ja());
                o.addProperty("engine", r.engine().id);
                a.add(o);
            }
            JsonObject root = new JsonObject();
            root.addProperty("format", 1);
            root.addProperty("note", "受け口が DeepL で訳して配っている訳の写し。消しても困りません（また取りに行くだけ）");
            root.addProperty("last", l);
            root.add("rows", a);
            Files.createDirectories(f.getParent());
            Path tmp = f.resolveSibling(f.getFileName() + ".tmp");
            Files.writeString(tmp, root.toString(), StandardCharsets.UTF_8);
            Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception e) {
            LOG.warn("[wynntaro] DeepL の訳の写しを書けませんでした: {}", e.toString());
        }
    }

    /** 確かめ用: 空にする */
    static synchronized void clearForCheck() {
        ROWS.clear();
        LISTENERS.clear();
        last = 0;
        dictionaries = new EnumMap<>(Place.class);
        file = null;
    }
}
