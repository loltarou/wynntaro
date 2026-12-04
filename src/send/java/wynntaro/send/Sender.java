package wynntaro.send;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import wynntaro.Place;
import wynntaro.Settings;
import wynntaro.collect.Collector;
import wynntaro.collect.MissingSink;
import wynntaro.collect.MissingText;
import wynntaro.machine.Shared;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * 訳のなかった文を受け口（Cloudflare）に送る。ふつう版の jar にだけ入る（送らない版の jar からはビルドのときに外す）。
 *
 * 送るもの: 文（名前は {u}・数字は {~}・アイコンは {#} にしたもの）、場所、クエスト名と何番目か、話し手、見た回数、
 *          インストール番号（入れたときに作るでたらめな番号。名前・UUID とは関係ない）、mod の版。
 * 送らないもの: 名前、UUID、いる場所の座標、プレイヤーの発言。
 * 30 秒ごとに、たまった分をまとめて 1 回送る（会話の文は 3 秒後に急いで送る）。同じ文はゲームを起動している間に 1 回だけ送る。
 * 200 が返ってから「送った」にし、失敗した分は待ちに戻して次に送り直す（3 回まで）。受け口の流量の上限（1 分 20 回）を
 * 超えないよう、受け口に頼む間は 4 秒より詰めない。
 * 受け口の 1 日の件数（1 人 1000 件）に入らなかった文は返事の later で返ってくるので、手元（config/wynntaro/send-wait.json、
 * 30000 件まで）にためて、次の日（返事の retry の秒数のあと）に少しずつ送る。「送る」をオフにするとためた文も消す。
 *
 * 受け口が DeepL で訳して配っている訳（GET /v2/machine?since=番号）も、ここで取りに行く（送らない版には入らない）:
 * 会話の文を送った数秒後と、そのあと数分ごと。取るのは「送る」と「訳の無い文を機械翻訳」が両方オンのときだけ。
 * 送るのは前回までに取った番号だけ（名前・UUID などは何も送らない）。届かなくてもエラーにしない。
 */
public final class Sender implements MissingSink {
    private static final Logger LOG = LoggerFactory.getLogger("wynntaro");
    static final String BASE = "https://wynnja.wynncollect-receiver.workers.dev";
    static final String ENDPOINT = BASE + "/v2/missing";
    static final String MACHINE = BASE + "/v2/machine?since=";
    /** 受け口の DeepL の訳を取りに行く間（秒） */
    private static final int POLL_SECONDS = 180;
    /** 会話の文を送ってから取りに行くまで（秒。受け口が DeepL で訳し終えるのを待つ） */
    private static final int AFTER_SEND_SECONDS = 6;
    /** 会話の文を急いで送るまで（秒） */
    private static final int DIALOGUE_FLUSH_SECONDS = 3;
    /** 1 回で取れる数（受け口の上限）。これだけ来たら続きをすぐ取る */
    private static final int MACHINE_PAGE = 1000;
    private static final int PERIOD_SECONDS = 30;
    private static final int MAX_PER_POST = 100;
    private static final int MAX_PENDING = 2000;
    /** 1 つの文を送ってみる回数の上限（これだけ失敗したら、ゲームを起動している間はもう送らない） */
    static final int MAX_TRIES = 3;
    /**
     * 受け口に頼む間の最短（ミリ秒）。受け口は 1 分に 20 回までなので、送る・取るを合わせて 1 分に 15 回までにする
     * （会話の文を急いで送るときも、これより詰めない）。
     */
    static final long MIN_GAP_MS = 4000;

    private static final class Pending {
        final MissingText text;
        int seen;
        /** 送るのに失敗した回数 */
        int tries;

        Pending(MissingText text) {
            this.text = text;
        }
    }

    /**
     * 受け口の 1 日の件数に入らなかった文（返事の later）。手元のファイル（config/wynntaro/send-wait.json）にためておき、
     * 受け口が言う時刻（次の日）を過ぎたら、新しく見た文のあとに少しずつ送る。送るのは「送る」がオンでゲームを起動している間だけ。
     */
    static final int MAX_WAITING = 30000;
    private final Map<String, Pending> waiting = new LinkedHashMap<>();
    /** この時刻（ミリ秒）までは受け口に送らず、見た文は waiting にためる */
    private long waitUntil;
    private boolean waitLoaded, waitDirty;

    private final Map<String, Pending> pending = new LinkedHashMap<>();
    private final Set<String> sent = ConcurrentHashMap.newKeySet();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private ScheduledExecutorService timer;
    private String installId;
    private boolean quickFlush, polling, pollSoon;
    /** 最後に受け口に頼んだ時刻（送る処理のスレッドだけが触る） */
    private long lastRequest;

    public Sender() {}

    @Override
    public void offer(MissingText t) {
        String k = key(t);
        if (sent.contains(k)) return;
        synchronized (pending) {
            Pending w = waiting.get(k);
            if (w != null) {
                w.seen++;
                waitDirty = true;
                if (timer == null) start();
                return;
            }
            Pending p = pending.get(k);
            if (p == null) {
                if (pending.size() >= MAX_PENDING) return;
                p = new Pending(t);
                pending.put(k, p);
            }
            p.seen++;
            if (timer == null) start();
            // 会話の文は急いで送る（受け口が DeepL で訳して、すぐ置き換えられるように）
            if (t.place() == Place.DIALOGUE && !quickFlush) {
                quickFlush = true;
                timer.schedule(() -> {
                    synchronized (pending) {
                        quickFlush = false;
                    }
                    flush();
                }, DIALOGUE_FLUSH_SECONDS, TimeUnit.SECONDS);
            }
        }
    }

    @Override
    public void startShared() {
        synchronized (pending) {
            if (timer == null) start();
            if (polling) return;
            polling = true;
            timer.scheduleWithFixedDelay(this::poll, 20, POLL_SECONDS, TimeUnit.SECONDS);
        }
    }

    /**
     * 受け口に頼む前に、前に頼んでから MIN_GAP_MS たつまで待つ（送る処理のスレッドは 1 本なので、ここで待てば詰まらない）。
     */
    private void waitTurn() throws InterruptedException {
        long wait = waitMillis(lastRequest, System.currentTimeMillis());
        if (wait > 0) Thread.sleep(wait);
        lastRequest = System.currentTimeMillis();
    }

    /** 前に頼んだ時刻 last から、いま now に頼むまでに待つ長さ（ミリ秒） */
    static long waitMillis(long last, long now) {
        if (last <= 0) return 0;
        long wait = last + MIN_GAP_MS - now;
        return Math.max(0, Math.min(wait, MIN_GAP_MS));
    }

    /** 受け口が DeepL で訳して配っている訳のうち、前回より新しい分を取る */
    private void poll() {
        synchronized (pending) {
            pollSoon = false;
        }
        try {
            if (!Collector.enabled() || !Settings.get().machineText()) return;
            for (int page = 0; page < 5; page++) {
                waitTurn();
                HttpRequest req = HttpRequest.newBuilder(URI.create(MACHINE + Shared.last()))
                        .timeout(Duration.ofSeconds(15))
                        .header("User-Agent", "wynntaro/" + modVersion())
                        .GET()
                        .build();
                HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                if (res.statusCode() != 200) return;
                long last = Shared.last();
                Shared.acceptJson(res.body());
                // 1 回分いっぱい（1000 行）届いたら続きがある（番号が進まなければ、同じ所を取り続けないように止める）
                if (!morePages(rowCount(res.body()), last, Shared.last())) return;
            }
        } catch (Throwable e) {
            // まだ受け口に無い・つながらない: 遊ぶのには関係ないので、ログに 1 行だけ
            LOG.debug("[wynntaro] 受け口の DeepL の訳を取れませんでした: {}", e.toString());
        }
    }

    /** 受け口の返事の行の数（届いた行。使えたかどうかに関係なく数える） */
    static int rowCount(String body) {
        try {
            JsonObject o = JsonParser.parseString(body).getAsJsonObject();
            return o.has("rows") && o.get("rows").isJsonArray() ? o.getAsJsonArray("rows").size() : 0;
        } catch (Exception e) {
            return 0;
        }
    }

    /** 続きを取るか: 届いた行が 1 回分いっぱいで、番号が進んだとき */
    static boolean morePages(int rows, long lastBefore, long lastAfter) {
        return rows >= MACHINE_PAGE && lastAfter > lastBefore;
    }

    /** 「送る」をオフにした: 待っている文も、手元にためた文も捨てる */
    @Override
    public void clear() {
        synchronized (pending) {
            pending.clear();
            waiting.clear();
            waitUntil = 0;
            waitDirty = false;
            waitLoaded = true;
        }
        try {
            Files.deleteIfExists(waitFile());
        } catch (Exception ignored) {
        }
    }

    private static Path waitFile() {
        return FabricLoader.getInstance().getConfigDir().resolve("wynntaro").resolve("send-wait.json");
    }

    /** 手元にためた文を読む（初めて送るときに 1 回だけ） */
    private void loadWaiting() {
        synchronized (pending) {
            if (waitLoaded) return;
            waitLoaded = true;
        }
        Path f = waitFile();
        if (!Files.exists(f)) return;
        try {
            JsonObject o = JsonParser.parseString(Files.readString(f, StandardCharsets.UTF_8)).getAsJsonObject();
            synchronized (pending) {
                waitUntil = o.has("until") ? o.get("until").getAsLong() : 0;
                for (var el : o.getAsJsonArray("items")) {
                    JsonObject it = el.getAsJsonObject();
                    Place place = Place.ofId(str(it, "place"));
                    String text = str(it, "text");
                    if (place == null || text.isEmpty() || waiting.size() >= MAX_WAITING) continue;
                    MissingText t = new MissingText(place, text, str(it, "quest"),
                            it.has("index") ? it.get("index").getAsInt() : -1, str(it, "speaker"));
                    Pending p = new Pending(t);
                    p.seen = it.has("seen") ? Math.max(1, it.get("seen").getAsInt()) : 1;
                    waiting.put(key(t), p);
                }
            }
        } catch (Exception e) {
            LOG.debug("[wynntaro] 手元にためた送る文を読めませんでした: {}", e.toString());
        }
    }

    private static String str(JsonObject o, String k) {
        return o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsString() : "";
    }

    /** 手元にためた文を書き出す（変わったときだけ。送る処理のスレッドから呼ぶ） */
    private void saveWaiting() {
        String text;
        synchronized (pending) {
            if (!waitDirty) return;
            waitDirty = false;
            if (waiting.isEmpty()) text = null;
            else {
                JsonObject o = new JsonObject();
                o.addProperty("until", waitUntil);
                JsonArray items = new JsonArray();
                for (Pending p : waiting.values()) items.add(itemJson(p));
                o.add("items", items);
                text = o.toString();
            }
        }
        Path f = waitFile();
        try {
            if (text == null) {
                Files.deleteIfExists(f);
                return;
            }
            Files.createDirectories(f.getParent());
            Path tmp = f.resolveSibling("send-wait.json.tmp");
            Files.writeString(tmp, text, StandardCharsets.UTF_8);
            Files.move(tmp, f, java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
        } catch (Exception e) {
            LOG.debug("[wynntaro] 送る文を手元にためられませんでした: {}", e.toString());
        }
    }

    static String key(MissingText t) {
        return t.place().id + "\n" + t.text() + "\n" + t.quest() + "\n" + t.speaker();
    }

    private static JsonObject itemJson(Pending p) {
        MissingText t = p.text;
        JsonObject o = new JsonObject();
        o.addProperty("place", t.place().id);
        o.addProperty("text", t.text());
        if (!t.quest().isEmpty()) o.addProperty("quest", t.quest());
        if (t.index() >= 0) o.addProperty("index", t.index());
        if (!t.speaker().isEmpty()) o.addProperty("speaker", t.speaker());
        o.addProperty("seen", p.seen);
        return o;
    }

    /** 文を手元にためる（いっぱいなら捨てる）。pending の鍵をかけて呼ぶ */
    private void putWaiting(String k, Pending p) {
        Pending now = waiting.get(k);
        if (now != null) now.seen += p.seen;
        else if (waiting.size() < MAX_WAITING) waiting.put(k, p);
        else return;
        waitDirty = true;
    }

    /** 受け口の返事から、1 日の件数に入らなかった文の番号（later）。無ければ空 */
    static java.util.Set<Integer> laterOf(String body) {
        java.util.Set<Integer> out = new java.util.HashSet<>();
        try {
            JsonObject o = JsonParser.parseString(body).getAsJsonObject();
            if (o.has("later") && o.get("later").isJsonArray()) for (var el : o.getAsJsonArray("later")) out.add(el.getAsInt());
        } catch (Exception ignored) {
        }
        return out;
    }

    /** 受け口の返事から、次に送ってよいまでの秒数（retry）。無ければ 0 */
    static long retryOf(String body) {
        try {
            JsonObject o = JsonParser.parseString(body).getAsJsonObject();
            return o.has("retry") ? Math.max(0, o.get("retry").getAsLong()) : 0;
        } catch (Exception e) {
            return 0;
        }
    }

    private void start() {
        timer = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread th = new Thread(r, "wynntaro-send");
            th.setDaemon(true);
            return th;
        });
        timer.scheduleWithFixedDelay(this::flush, PERIOD_SECONDS, PERIOD_SECONDS, TimeUnit.SECONDS);
    }

    private void flush() {
        List<Map.Entry<String, Pending>> batch = new ArrayList<>();
        boolean ok = false;
        try {
            if (!Collector.enabled()) {
                clear();
                return;
            }
            loadWaiting();
            synchronized (pending) {
                if (System.currentTimeMillis() < waitUntil) {
                    // まだ次の日になっていない: 見た文は送らずに手元にためる
                    for (Map.Entry<String, Pending> e : pending.entrySet()) putWaiting(e.getKey(), e.getValue());
                    pending.clear();
                } else {
                    // 新しく見た文を先に、空きがあれば手元にためた文を送る
                    for (Map<String, Pending> from : List.of(pending, waiting)) {
                        Iterator<Map.Entry<String, Pending>> it = from.entrySet().iterator();
                        while (it.hasNext() && batch.size() < MAX_PER_POST) {
                            Map.Entry<String, Pending> e = it.next();
                            batch.add(Map.entry(e.getKey(), e.getValue()));
                            it.remove();
                            if (from == waiting) waitDirty = true;
                        }
                    }
                }
            }
            if (batch.isEmpty()) return;
            boolean dialogue = false;
            JsonArray items = new JsonArray();
            for (Map.Entry<String, Pending> e : batch) {
                dialogue |= e.getValue().text.place() == Place.DIALOGUE;
                items.add(itemJson(e.getValue()));
            }
            JsonObject body = new JsonObject();
            body.addProperty("v", 2);
            body.addProperty("install", installId());
            body.addProperty("mod", modVersion());
            body.add("items", items);
            HttpRequest req = HttpRequest.newBuilder(URI.create(ENDPOINT))
                    .timeout(Duration.ofSeconds(15))
                    .header("Content-Type", "application/json; charset=utf-8")
                    .header("User-Agent", "wynntaro/" + modVersion())
                    .POST(HttpRequest.BodyPublishers.ofString(body.toString(), StandardCharsets.UTF_8))
                    .build();
            waitTurn();
            HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (res.statusCode() != 200) {
                LOG.debug("[wynntaro] 訳のない文の送信で {} が返りました（あとで送り直します）", res.statusCode());
                return;
            }
            ok = true;
            // 200 が返ってから「送った」にする。1 日の件数に入らなかった文（later）は手元にためて、次の日に送る
            java.util.Set<Integer> later = laterOf(res.body());
            synchronized (pending) {
                for (int i = 0; i < batch.size(); i++) {
                    Map.Entry<String, Pending> e = batch.get(i);
                    if (later.contains(i)) putWaiting(e.getKey(), e.getValue());
                    else sent.add(e.getKey());
                }
                if (!later.isEmpty()) {
                    // 次の日になってから、少し間をあけて（みんなが 0 時ちょうどに送らないように）
                    long retry = retryOf(res.body());
                    if (retry <= 0) retry = 3600;
                    waitUntil = System.currentTimeMillis() + retry * 1000L + (long) (Math.random() * 600_000);
                    waitDirty = true;
                }
            }
            // 会話の文を送ったら、受け口が DeepL で訳し終えるころに取りに行く（もう頼んであれば重ねない）
            if (dialogue && Settings.get().machineText()) {
                synchronized (pending) {
                    if (!pollSoon) {
                        pollSoon = true;
                        timer.schedule(this::poll, AFTER_SEND_SECONDS, TimeUnit.SECONDS);
                    }
                }
            }
        } catch (Throwable e) {
            // つながらなくても遊ぶのには関係ないので、ログに 1 行だけ
            LOG.debug("[wynntaro] 訳のない文を送れませんでした（あとで送り直します）: {}", e.toString());
        } finally {
            if (!ok && !batch.isEmpty()) requeue(batch);
            saveWaiting();
        }
    }

    /** 送るのに失敗した分を待ちに戻す（上限の回数を超えたものは捨てて、もう送らない） */
    private void requeue(List<Map.Entry<String, Pending>> batch) {
        if (!Collector.enabled()) return;
        synchronized (pending) {
            for (Map.Entry<String, Pending> e : batch) {
                Pending p = e.getValue();
                p.tries++;
                if (p.tries >= MAX_TRIES) {
                    sent.add(e.getKey());
                    continue;
                }
                Pending now = pending.get(e.getKey());
                if (now != null) {
                    // 待っている間にまた見た: 数をまとめる
                    now.seen += p.seen;
                    now.tries = Math.max(now.tries, p.tries);
                } else if (pending.size() < MAX_PENDING) {
                    pending.put(e.getKey(), p);
                }
            }
        }
    }

    /** インストール番号。初めて送るときに作り、config/wynntaro/install-id に置く。 */
    private synchronized String installId() {
        if (installId != null) return installId;
        Path f = FabricLoader.getInstance().getConfigDir().resolve("wynntaro").resolve("install-id");
        try {
            if (Files.exists(f)) {
                String s = Files.readString(f, StandardCharsets.UTF_8).strip();
                if (s.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")) return installId = s;
            }
            String s = UUID.randomUUID().toString();
            Files.createDirectories(f.getParent());
            Files.writeString(f, s, StandardCharsets.UTF_8);
            return installId = s;
        } catch (Exception e) {
            return installId = UUID.randomUUID().toString();
        }
    }

    private static String modVersion() {
        return FabricLoader.getInstance().getModContainer("wynntaro")
                .map(m -> m.getMetadata().getVersion().getFriendlyString()).orElse("?");
    }
}
