package wynntaro.machine;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import wynntaro.Place;
import wynntaro.Settings;
import wynntaro.Translations;
import wynntaro.match.Dictionary;

import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Collection;
import java.util.function.LongSupplier;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * 機械翻訳の口。ここを通せば、覚え・二重に聞かない・訳し先が使えないときに Google へ戻す、がそろう。
 *
 * 文の場所（会話・選択肢・チャットのお知らせ・コンテンツブックのクエスト説明・追跡。段 3 以降で使う）の訳す順:
 *   訳ファイル → 受け口が DeepL で訳して配っている訳（Shared）→ 覚え（DeepL の分を先に）→ 選んだ訳し先（既定「自動」= 本人の DeepL 鍵があれば DeepL、なければ Google）→ だめなら Google
 * プレイヤーの発言: 覚え（メモリだけ）→ Google（設定で、DeepL 鍵がある人だけ DeepL にもできる。そのときは名前などを消してから送る）
 *
 * 外へ送るのは訳す文だけで、受け口には何も送らない。鍵はログに出さない。
 */
public final class Machine {
    private static final Logger LOG = LoggerFactory.getLogger("wynntaro");

    /** 訳した結果。engine は機械翻訳なら訳し先（訳ファイルなら null）。fromFile は訳ファイル、fromMemory は覚えから出したもの。 */
    public record Result(String ja, Engine engine, boolean fromFile, boolean fromMemory) {
        public static Result file(String ja) {
            return new Result(ja, null, true, false);
        }
    }

    /** 実際に訳し先へ聞く部分（確かめのときだけ差し替える） */
    public interface Caller {
        String call(Engine engine, String text, Keys keys) throws Exception;
    }

    private static final Memory MEMORY = new Memory();
    private static final Map<String, CompletableFuture<Result>> IN_FLIGHT = new ConcurrentHashMap<>();
    private static final ThreadPoolExecutor WORKERS = new ThreadPoolExecutor(2, 2, 30, TimeUnit.SECONDS,
            new LinkedBlockingQueue<>(64), r -> {
                Thread t = new Thread(r, "wynntaro-machine");
                t.setDaemon(true);
                return t;
            });
    private static volatile Caller caller = Providers::call;
    private static volatile Path memoryFile;
    private static ScheduledExecutorService saver;
    private static int warned = 0;

    private Machine() {}

    static {
        WORKERS.allowCoreThreadTimeOut(true);
    }

    /** 起動時に 1 回: 覚えのファイルを読み、1 分ごとに（変わっていれば）書く。 */
    public static synchronized void setup(Path file) {
        memoryFile = file;
        try {
            MEMORY.load(file);
        } catch (Exception e) {
            LOG.warn("[wynntaro] 機械翻訳の覚えが読めないので、空から始めます: {}", e.toString());
        }
        if (saver == null) {
            saver = Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "wynntaro-machine-save");
                t.setDaemon(true);
                return t;
            });
            saver.scheduleWithFixedDelay(Machine::save, 60, 60, TimeUnit.SECONDS);
            Runtime.getRuntime().addShutdownHook(new Thread(Machine::save, "wynntaro-machine-save-last"));
        }
    }

    public static void save() {
        try {
            MEMORY.save(memoryFile);
        } catch (Exception e) {
            LOG.warn("[wynntaro] 機械翻訳の覚えを書けませんでした: {}", e.toString());
        }
    }

    static Memory memory() {
        return MEMORY;
    }

    /** 確かめ用 */
    static void setCaller(Caller c) {
        caller = c;
    }

    // ---- 文の場所 ----

    /** 文の場所で使う訳し先（設定の「訳し先」。鍵が無ければ Google） */
    public static Engine textEngine() {
        Keys k = Keys.get();
        String id = Settings.get().machineEngine;
        Engine e = Engine.ofId(id == null ? "" : id);
        if (e == null) e = k.has(Engine.DEEPL) ? Engine.DEEPL : Engine.GOOGLE;   // 自動
        return k.has(e) ? e : Engine.GOOGLE;
    }

    /** いますぐ出せる訳（訳ファイル → 覚え）。無ければ null。外には聞かない。 */
    public static Result now(Place place, String text) {
        if (text == null || text.isBlank()) return null;
        Dictionary.Hit h = Translations.lookup(place, text);
        if (h != null) {
            MEMORY.forget(text);   // 本物の訳がある文は、覚えた機械翻訳を使わない
            return Result.file(h.ja());
        }
        // 受け口が DeepL で訳して配っている訳（ふつう版で取ってきたもの）があれば、本人の鍵や Google より先に
        Shared.Row row = Shared.lookup(place, text);
        if (row != null) return new Result(row.ja(), row.engine(), false, true);
        String deepl = MEMORY.get(Engine.DEEPL, text);
        if (deepl != null) return new Result(deepl, Engine.DEEPL, false, true);
        Engine e = textEngine();
        String ja = MEMORY.get(e, text);
        if (ja == null && e != Engine.GOOGLE) {
            // 前に Google で訳した分があれば、それでもよい（DeepL を使い切ったときなど）
            ja = MEMORY.get(Engine.GOOGLE, text);
            if (ja != null) return new Result(ja, Engine.GOOGLE, false, true);
        }
        return ja == null ? null : new Result(ja, e, false, true);
    }

    /** 文の訳を覚える（受け口の DeepL の訳で置き換えたときなど）。ファイルにも残す。 */
    public static void remember(Engine engine, String text, String ja) {
        if (engine != null && text != null && !text.isBlank()) MEMORY.put(engine, text, ja, true);
    }

    /** 文の場所の訳。訳ファイル → 受け口の DeepL の訳 → 覚え → 訳し先 → Google。訳せなければ null で終わる（例外にはしない）。 */
    public static CompletableFuture<Result> forText(Place place, String text) {
        Result r = now(place, text);
        if (r != null) return CompletableFuture.completedFuture(r);
        return ask(textEngine(), text, true, null);
    }

    // ---- プレイヤーの発言 ----

    /** 発言に使う訳し先 */
    public static Engine talkEngine() {
        Keys k = Keys.get();
        return Settings.get().playerChatDeepl && !k.key(Engine.DEEPL).isEmpty() ? Engine.DEEPL : Engine.GOOGLE;
    }

    /** 覚えている発言の訳。無ければ null。 */
    public static Result talkNow(String body) {
        Engine e = talkEngine();
        String ja = MEMORY.getTalk(e, body);
        if (ja == null && e != Engine.GOOGLE) {
            ja = MEMORY.getTalk(Engine.GOOGLE, body);
            if (ja != null) return new Result(ja, Engine.GOOGLE, false, true);
        }
        return ja == null ? null : new Result(ja, e, false, true);
    }

    /**
     * 発言の本文を訳す（名前は呼ぶ側で外し、本文だけを渡すこと）。覚えはメモリだけ。
     * names は DeepL などへ送る前に消す名前（タブの一覧・自分）。Google へは本文をそのまま送る。
     */
    public static CompletableFuture<Result> forTalk(String body, Collection<String> names) {
        Result r = talkNow(body);
        if (r != null) return CompletableFuture.completedFuture(r);
        return ask(talkEngine(), body, false, names);
    }

    // ---- 共通 ----

    private static CompletableFuture<Result> ask(Engine engine, String text, boolean keep, Collection<String> names) {
        String key = (keep ? "t" : "p") + Memory.key(engine, text);
        if (failedRecently(key)) return CompletableFuture.completedFuture(null);   // さっき訳せなかった文は、しばらく頼み直さない
        CompletableFuture<Result> mine = new CompletableFuture<>();
        CompletableFuture<Result> running = IN_FLIGHT.putIfAbsent(key, mine);
        if (running != null) return running;   // 訳し中の文は二重に聞かない
        try {
            WORKERS.execute(() -> {
                Result r = null;
                try {
                    r = run(engine, text, keep, names);
                    if (r == null) rememberFailed(key);
                } finally {
                    IN_FLIGHT.remove(key);
                    mine.complete(r);
                }
            });
        } catch (RejectedExecutionException e) {
            // たまりすぎ: 訳さずに終わる（英語のまま出る）
            IN_FLIGHT.remove(key);
            mine.complete(null);
        }
        return mine;
    }

    private static Result run(Engine engine, String text, boolean keep, Collection<String> names) {
        Keys keys = Keys.get();
        // 休んでいる訳し先には聞かず、次の訳し先（Google）へ
        if (engine != Engine.GOOGLE && !resting(engine, keys)) {
            try {
                String ja;
                if (keep) {
                    ja = caller.call(engine, text, keys);
                } else {
                    // 発言を鍵のある訳し先へ送るときは、名前などを消してから
                    Masker.Masked m = Masker.mask(text, names);
                    ja = m.restore(caller.call(engine, m.text(), keys));
                }
                recovered(engine);
                if (usable(ja, text)) {
                    MEMORY.put(engine, text, ja, keep);
                    return new Result(ja, engine, false, false);
                }
            } catch (Exception e) {
                failed(engine, e, keys);
                warn(engine, e);
            }
        }
        if (resting(Engine.GOOGLE, keys)) return null;
        try {
            String ja = caller.call(Engine.GOOGLE, text, keys);
            recovered(Engine.GOOGLE);
            if (usable(ja, text)) {
                MEMORY.put(Engine.GOOGLE, text, ja, keep);
                return new Result(ja, Engine.GOOGLE, false, false);
            }
        } catch (Exception e) {
            failed(Engine.GOOGLE, e, keys);
            warn(Engine.GOOGLE, e);
        }
        return null;
    }

    // ---- 休み（訳し先が「もう受けない」と返したとき）と、訳せなかった文 ----

    /** 訳せなかった文を覚えておく長さ（そのあいだ同じ文は頼み直さない） */
    static final long FAILED_MS = 10 * 60_000L;
    private static final int FAILED_MAX = 2000;
    /** 429（混みすぎ）で休む長さの始めと上限（続けて返されるたびに倍にする） */
    static final long BUSY_FIRST_MS = 30_000L;
    static final long BUSY_MAX_MS = 30 * 60_000L;

    /** 休みの期限。until までか、keyHash が付いていれば鍵が変わるまで */
    private record Rest(long until, Integer keyHash) {}

    private static final Map<Engine, Rest> RESTS = new ConcurrentHashMap<>();
    private static final Map<Engine, Integer> BUSY_STREAK = new ConcurrentHashMap<>();
    private static final Map<String, Long> FAILED = new java.util.LinkedHashMap<>(64, 0.75f, false) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Long> e) {
            return size() > FAILED_MAX;
        }
    };
    /** いまの時刻（確かめのときだけ差し替える） */
    private static volatile LongSupplier clock = System::currentTimeMillis;

    /** 確かめ用 */
    static void setClock(LongSupplier c) {
        clock = c == null ? System::currentTimeMillis : c;
    }

    /** 確かめ用: 休みと訳せなかった文を忘れる */
    static void resetRests() {
        RESTS.clear();
        BUSY_STREAK.clear();
        synchronized (FAILED) {
            FAILED.clear();
        }
    }

    /** その訳し先がいま休んでいるか */
    static boolean resting(Engine e, Keys keys) {
        Rest r = RESTS.get(e);
        if (r == null) return false;
        if (r.keyHash() != null) {
            if (r.keyHash() == keys.key(e).hashCode()) return true;
            RESTS.remove(e, r);   // 鍵が変わった
            return false;
        }
        if (clock.getAsLong() < r.until()) return true;
        RESTS.remove(e, r);
        return false;
    }

    private static void recovered(Engine e) {
        BUSY_STREAK.remove(e);
    }

    /** 失敗の返事から、その訳し先を休ませる長さを決める */
    private static void failed(Engine e, Exception ex, Keys keys) {
        if (!(ex instanceof Providers.Refused rf)) return;
        long now = clock.getAsLong();
        if (e == Engine.DEEPL && rf.status == 456) {
            // DeepL の今月の分を使い切った: 次の月まで
            RESTS.put(e, new Rest(nextMonth(now), null));
            LOG.warn("[wynntaro] DeepL の今月の分を使い切ったので、来月まで DeepL には聞きません");
        } else if (e.needsKey && (rf.status == 401 || rf.status == 403)) {
            // 鍵が使えない: 鍵が変わるまで
            RESTS.put(e, new Rest(Long.MAX_VALUE, keys.key(e).hashCode()));
            LOG.warn("[wynntaro] {} の鍵が受け付けられないので、鍵を変えるまで {} には聞きません", e.label, e.label);
        } else if (rf.status == 429) {
            // 混みすぎ: 少しずつ長く休む（上限あり）
            int n = BUSY_STREAK.merge(e, 1, Integer::sum);
            long wait = Math.min(BUSY_MAX_MS, BUSY_FIRST_MS << Math.min(20, n - 1));
            RESTS.put(e, new Rest(now + wait, null));
            LOG.warn("[wynntaro] {} が混んでいるので、{} 秒休みます", e.label, wait / 1000);
        }
    }

    /** now の次の月の 1 日 0 時（この PC の時刻で） */
    static long nextMonth(long now) {
        ZoneId z = ZoneId.systemDefault();
        return Instant.ofEpochMilli(now).atZone(z).toLocalDate().withDayOfMonth(1).plusMonths(1)
                .atStartOfDay(z).toInstant().toEpochMilli();
    }

    private static boolean failedRecently(String key) {
        synchronized (FAILED) {
            Long until = FAILED.get(key);
            if (until == null) return false;
            if (clock.getAsLong() < until) return true;
            FAILED.remove(key);
            return false;
        }
    }

    private static void rememberFailed(String key) {
        synchronized (FAILED) {
            FAILED.put(key, clock.getAsLong() + FAILED_MS);
        }
    }

    private static boolean usable(String ja, String src) {
        return ja != null && !ja.isBlank() && !ja.strip().equalsIgnoreCase(src.strip());
    }

    private static synchronized void warn(Engine e, Exception ex) {
        // 鍵が文に入らないよう伏せてから。何度も出さない
        if (warned++ < 20) LOG.warn("[wynntaro] {} で訳せませんでした: {}", e.label, Keys.get().hide(String.valueOf(ex.getMessage())));
    }
}
