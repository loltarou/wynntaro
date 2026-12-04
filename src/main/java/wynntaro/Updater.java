package wynntaro;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;

/**
 * 訳ファイルを GitHub（loltarou/wynntaro）から取ってくる。
 *
 * 1. version.json（版番号と各ファイルの SHA-256）だけを取る。
 * 2. 手元のファイルの SHA-256 が version.json と同じなら取らない。
 * 3. 手元のファイルが「前回取ったときの SHA-256」（config/wynntaro/update-state.json に記録）と違えば、
 *    だれかが手で直したものなので上書きしない。記録の無いファイル（自分で置いたもの）も上書きしない。
 * 4. 取ったファイルは SHA-256 と JSON として読めるかを確かめ、一時ファイルに書いてから入れ替える。
 * 5. version.json から消えたファイルは、手で直していなければ消す。
 * 6. version.json にファイルの一覧が無い・空のときと、消えるファイルが前回取った数の半分を超えるときは、何も変えずに失敗として返す。
 * 7. ファイルごとに失敗を数えて続ける。記録は入れ替えるたびに書き、1 つでも入れ替えたら最後に読み直す。
 * つながらないときは手元の分をそのまま使う（落ちない）。
 */
public final class Updater {
    private static final Logger LOG = LoggerFactory.getLogger("wynntaro");
    public static final String BASE = "https://raw.githubusercontent.com/loltarou/wynntaro/main/translations/ja_jp/";
    private static final Pattern SAFE_NAME = Pattern.compile("[A-Za-z0-9_][A-Za-z0-9_.-]{0,100}\\.json");
    private static final long MAX_FILE = 64L * 1024 * 1024;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    /** 更新の結果（画面に出す文つき） */
    public record Result(boolean ok, int updated, int kept, int removed, String message) {}

    private static final AtomicBoolean RUNNING = new AtomicBoolean(false);
    private static Path stateFile;
    private static String userAgent = "wynntaro";
    private static String base = BASE;
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    private Updater() {}

    public static void setup(Path state, String modVersion) {
        stateFile = state;
        userAgent = "wynntaro/" + modVersion;
    }

    /** 確かめ用に取りに行く先を変える */
    static void setBase(String b) {
        base = b;
    }

    public static boolean running() {
        return RUNNING.get();
    }

    /** 裏で更新する（「今すぐ更新」ボタン・起動時の自動更新）。もう動いていれば何もしない結果を返す。 */
    public static CompletableFuture<Result> updateAsync() {
        if (!RUNNING.compareAndSet(false, true)) {
            return CompletableFuture.completedFuture(new Result(false, 0, 0, 0, "いま更新しているところです"));
        }
        return CompletableFuture.supplyAsync(() -> {
            try {
                return update();
            } finally {
                RUNNING.set(false);
            }
        }, r -> {
            Thread t = new Thread(r, "wynntaro-update");
            t.setDaemon(true);
            t.start();
        });
    }

    /** 更新する（呼んだスレッドで）。 */
    static Result update() {
        Path dir = Translations.dir();
        int updated = 0, kept = 0, removed = 0, failed = 0;
        try {
            byte[] vbytes = get(base + "version.json");
            if (vbytes == null) return new Result(false, 0, 0, 0, "訳ファイルの置き場所につながりませんでした（手元の訳を使います）");
            JsonObject version = JsonParser.parseString(new String(vbytes, StandardCharsets.UTF_8)).getAsJsonObject();
            Map<String, String> remote = new LinkedHashMap<>();
            if (version.has("files") && version.get("files").isJsonObject()) {
                for (Map.Entry<String, JsonElement> e : version.getAsJsonObject("files").entrySet()) {
                    if (!SAFE_NAME.matcher(e.getKey()).matches() || e.getKey().equals("version.json")) continue;
                    if (!e.getValue().isJsonPrimitive()) continue;
                    String sha = e.getValue().getAsString().toLowerCase(Locale.ROOT);
                    if (sha.matches("[0-9a-f]{64}")) remote.put(e.getKey(), sha);
                }
            }
            // ファイルの一覧が無い・空・形の合うものが 1 つも無い version.json は、置き場所の不具合とみて何も消さない
            if (remote.isEmpty()) {
                LOG.warn("[wynntaro] version.json にファイルの一覧がありません（何も変えずに手元の訳を使います）");
                return new Result(false, 0, 0, 0, "version.json がおかしいので更新しませんでした（手元の訳を使います）");
            }
            String remoteVersion = version.has("version") && version.get("version").isJsonPrimitive()
                    ? version.get("version").getAsString() : "?";
            Files.createDirectories(dir);
            Map<String, String> record = readState();
            String stateVersion = readStateVersion();
            // 消えるファイルが前回取った数の半分を超えるなら、置き場所の不具合とみて止める
            int gone = 0;
            for (String name : record.keySet()) if (!remote.containsKey(name)) gone++;
            if (tooManyRemoved(gone, record.size())) {
                LOG.warn("[wynntaro] version.json から {} 個中 {} 個のファイルが消えています。多すぎるので更新しません", record.size(), gone);
                return new Result(false, 0, 0, 0, "消えるファイルが多すぎるので更新しませんでした（手元の訳を使います）");
            }
            for (Map.Entry<String, String> e : remote.entrySet()) {
                String name = e.getKey(), sha = e.getValue();
                try {
                    Path f = dir.resolve(name);
                    if (Files.exists(f)) {
                        String local = sha256(Files.readAllBytes(f));
                        if (local.equals(sha)) {
                            record.put(name, sha);
                            continue;
                        }
                        if (!local.equals(record.get(name))) {
                            kept++;
                            LOG.info("[wynntaro] {} は手で直されているので上書きしません", name);
                            continue;
                        }
                    }
                    byte[] data = get(base + name);
                    if (data == null || !sha256(data).equals(sha)) {
                        failed++;
                        LOG.warn("[wynntaro] {} を取れませんでした（中身が version.json と合わないか、つながりません）", name);
                        continue;
                    }
                    JsonParser.parseString(new String(data, StandardCharsets.UTF_8));   // JSON として読めるか
                    writeReplacing(f, data);
                    record.put(name, sha);
                    updated++;
                    // 途中で止まっても、入れ替えた分を「取ったもの」と分かるように、入れ替えるたびに書く
                    writeState(stateVersion, record);
                } catch (Exception ex) {
                    failed++;
                    LOG.warn("[wynntaro] {} を入れ替えられませんでした（飛ばします）: {}", name, ex.toString());
                }
            }
            for (String name : record.keySet().toArray(new String[0])) {
                if (remote.containsKey(name)) continue;
                try {
                    Path f = dir.resolve(name);
                    if (Files.exists(f) && sha256(Files.readAllBytes(f)).equals(record.get(name))) {
                        Files.delete(f);
                        removed++;
                    }
                    record.remove(name);
                    writeState(stateVersion, record);
                } catch (Exception ex) {
                    failed++;
                    LOG.warn("[wynntaro] {} を消せませんでした（飛ばします）: {}", name, ex.toString());
                }
            }
            writeState(remoteVersion, record);
            String msg = "訳ファイル 版 " + remoteVersion + ": " + updated + " 個更新"
                    + (removed > 0 ? "・" + removed + " 個削除" : "")
                    + (kept > 0 ? "・手直しした " + kept + " 個はそのまま" : "")
                    + (failed > 0 ? "・" + failed + " 個は取れませんでした" : "");
            LOG.info("[wynntaro] {}", msg);
            return new Result(failed == 0, updated, kept, removed, msg);
        } catch (Exception e) {
            LOG.warn("[wynntaro] 訳ファイルを更新できませんでした（手元の訳を使います）: {}", e.toString());
            return new Result(false, updated, kept, removed, "更新できませんでした（手元の訳を使います）");
        } finally {
            // 1 つでも入れ替えた・消したら読み直す（途中で失敗しても）
            if (updated > 0 || removed > 0) Translations.reload();
        }
    }

    /** 消えるファイルが多すぎるか（前回取った数の半分を超える） */
    static boolean tooManyRemoved(int gone, int recorded) {
        return gone > 0 && gone * 2 > recorded;
    }

    /** jar に入れて配った訳ファイルを読むもの（確かめでは差し替える） */
    interface Bundle {
        /** 名前のファイルの中身。無ければ null */
        byte[] read(String name) throws Exception;
    }

    /**
     * jar に入れて配った訳ファイルを広げる。
     * - 手元に無いものは広げる（初めて入れたとき用。前に取ったことがあって手元に無いものは、消したものとみて広げない）。
     * - jar の version.json の版が記録の版より新しければ（jar を新しくしたとき）、手で直していないファイル
     *   （手元の SHA-256 が記録と同じもの）を jar の中身に入れ替える。
     * 広げたファイルは「取ったもの」として記録するので、あとの更新で新しい版に入れ替わる。広げた・入れ替えた数を返す。
     */
    static int unpackBundled() {
        return unpack(name -> {
            try (InputStream in = Updater.class.getClassLoader().getResourceAsStream("wynntaro/ja_jp/" + name)) {
                return in == null ? null : in.readAllBytes();
            }
        });
    }

    static int unpack(Bundle bundle) {
        Path dir = Translations.dir();
        int n = 0;
        try {
            byte[] vb = bundle.read("version.json");
            if (vb == null) return 0;
            JsonObject version = JsonParser.parseString(new String(vb, StandardCharsets.UTF_8)).getAsJsonObject();
            if (!version.has("files") || !version.get("files").isJsonObject()) return 0;
            String jarVersion = version.has("version") && version.get("version").isJsonPrimitive()
                    ? version.get("version").getAsString() : "?";
            Map<String, String> record = readState();
            String stateVersion = readStateVersion();
            boolean newer = compareVersions(jarVersion, stateVersion) > 0;
            Files.createDirectories(dir);
            for (String name : version.getAsJsonObject("files").keySet()) {
                if (!SAFE_NAME.matcher(name).matches() || name.equals("version.json")) continue;
                try {
                    Path f = dir.resolve(name);
                    if (!Files.exists(f)) {
                        if (record.containsKey(name)) continue;
                    } else {
                        String rec = record.get(name);
                        if (!newer || rec == null) continue;                        // 自分で置いたもの
                        if (!sha256(Files.readAllBytes(f)).equals(rec)) continue;     // 手で直したもの
                    }
                    byte[] data = bundle.read(name);
                    if (data == null) continue;
                    String sha = sha256(data);
                    if (sha.equals(record.get(name)) && Files.exists(f)) continue;  // 同じ中身
                    JsonParser.parseString(new String(data, StandardCharsets.UTF_8));   // JSON として読めるか
                    writeReplacing(f, data);
                    record.put(name, sha);
                    n++;
                    writeState(stateVersion, record);
                } catch (Exception e) {
                    LOG.warn("[wynntaro] jar の訳ファイル {} を広げられませんでした（飛ばします）: {}", name, e.toString());
                }
            }
            if (newer) writeState(jarVersion, record);
            if (n > 0) LOG.info("[wynntaro] jar の訳ファイルを {} 個広げました（jar の版 {}）", n, jarVersion);
        } catch (Exception e) {
            LOG.warn("[wynntaro] jar の訳ファイルを広げられませんでした: {}", e.toString());
        }
        return n;
    }

    /**
     * 版の比べ方: 数字のかたまりを順に数として比べる（"2026.12.04-12" は 2026, 12, 4, 12）。
     * 数字の無い版（"jar"・"?"）は、どの版よりも古いとみる。a が新しければ正。
     */
    static int compareVersions(String a, String b) {
        long[] x = numbers(a), y = numbers(b);
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            long p = i < x.length ? x[i] : -1, q = i < y.length ? y[i] : -1;
            if (p != q) return Long.compare(p, q);
        }
        return 0;
    }

    private static long[] numbers(String v) {
        if (v == null) return new long[0];
        return java.util.Arrays.stream(v.split("[^0-9]+")).filter(t -> !t.isEmpty())
                .mapToLong(t -> {
                    try {
                        return Long.parseLong(t.length() > 18 ? t.substring(0, 18) : t);
                    } catch (NumberFormatException e) {
                        return 0;
                    }
                }).toArray();
    }

    /** 手元に訳ファイルが 1 つも無いか */
    static boolean noLocalFiles() {
        try (var st = Files.list(Translations.dir())) {
            return st.noneMatch(p -> {
                String n = p.getFileName().toString();
                return n.endsWith(".json") && !n.equals("version.json") && !n.startsWith("_");
            });
        } catch (Exception e) {
            return true;
        }
    }

    // ---- 小物 ----

    private static byte[] get(String url) {
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(30))
                    .header("User-Agent", userAgent)
                    .GET().build();
            HttpResponse<byte[]> res = HTTP.send(req, HttpResponse.BodyHandlers.ofByteArray());
            if (res.statusCode() != 200) {
                LOG.debug("[wynntaro] {} の取得で {} が返りました", url, res.statusCode());
                return null;
            }
            byte[] b = res.body();
            return b.length > MAX_FILE ? null : b;
        } catch (Exception e) {
            LOG.debug("[wynntaro] {} を取れませんでした: {}", url, e.toString());
            return null;
        }
    }

    private static void writeReplacing(Path f, byte[] data) throws Exception {
        Path tmp = f.resolveSibling(f.getFileName() + ".tmp");
        Files.write(tmp, data);
        try {
            Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    static String sha256(byte[] data) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
    }

    private static Map<String, String> readState() {
        Map<String, String> m = new LinkedHashMap<>();
        try {
            if (stateFile != null && Files.exists(stateFile)) {
                JsonObject o = JsonParser.parseString(Files.readString(stateFile, StandardCharsets.UTF_8)).getAsJsonObject();
                if (o.has("files")) {
                    for (Map.Entry<String, JsonElement> e : o.getAsJsonObject("files").entrySet()) m.put(e.getKey(), e.getValue().getAsString());
                }
            }
        } catch (Exception e) {
            LOG.warn("[wynntaro] 更新の記録が読めません（手元のファイルはすべて手直し扱いになります）: {}", e.toString());
        }
        return m;
    }

    private static String readStateVersion() {
        try {
            if (stateFile != null && Files.exists(stateFile)) {
                JsonObject o = JsonParser.parseString(Files.readString(stateFile, StandardCharsets.UTF_8)).getAsJsonObject();
                if (o.has("version")) return o.get("version").getAsString();
            }
        } catch (Exception ignored) {
        }
        return "jar";
    }

    private static void writeState(String version, Map<String, String> files) throws Exception {
        if (stateFile == null) return;
        JsonObject o = new JsonObject();
        o.addProperty("version", version);
        o.add("files", GSON.toJsonTree(files));
        Files.createDirectories(stateFile.getParent());
        writeReplacing(stateFile, GSON.toJson(o).getBytes(StandardCharsets.UTF_8));
    }
}
