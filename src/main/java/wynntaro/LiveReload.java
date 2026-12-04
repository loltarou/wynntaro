package wynntaro;

import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;

/**
 * 訳ファイルの場所（config/wynntaro/ja_jp）を 3 秒ごとに見て、ファイルが足された・書き換えられた・消えたら裏で読み直す。
 * ゲームを動かしたまま訳を足したとき、設定画面の「訳ファイルを読み直す」を押さなくても日本語になるように。
 * 見るのはファイルの名前・大きさ・更新時刻だけ（中身は読まない）。読み直しは十数万件あるので、ゲームのスレッドでは読まない。
 */
public final class LiveReload {
    private static final Logger LOG = LoggerFactory.getLogger("wynntaro");
    private static final int EVERY_TICKS = 60;
    private static final AtomicBoolean RUNNING = new AtomicBoolean(false);
    private static int ticks;
    /** 最後に見たときのファイルの様子（null はまだ見ていない） */
    private static String last;

    private LiveReload() {}

    /** 毎ティック（MinecraftMixin から） */
    public static void tick() {
        if (++ticks < EVERY_TICKS) return;
        ticks = 0;
        Path d = Translations.dir();
        if (d == null || RUNNING.get()) return;
        String now = signature(d);
        if (last == null) {
            last = now;   // 初めて見たとき（起動のときの読み込みは別で済んでいる）
            return;
        }
        if (now.equals(last)) return;
        last = now;
        RUNNING.set(true);
        Thread t = new Thread(() -> {
            try {
                String msg = Translations.reload();
                LOG.info("[wynntaro] 訳ファイルが変わったので読み直しました: {}", msg);
                Minecraft mc = Minecraft.getInstance();
                mc.execute(() -> {
                    if (mc.player != null) mc.gui.setOverlayMessage(Component.literal("wynntaro: 新しい訳を読み込みました"), false);
                });
            } catch (Throwable e) {
                LOG.warn("[wynntaro] 訳ファイルを読み直せませんでした: {}", e.toString());
            } finally {
                RUNNING.set(false);
            }
        }, "wynntaro-live-reload");
        t.setDaemon(true);
        t.start();
    }

    /** 場所の中の .json の名前・大きさ・更新時刻を並べたもの */
    static String signature(Path d) {
        StringBuilder b = new StringBuilder();
        try (Stream<Path> st = Files.list(d)) {
            st.filter(p -> p.getFileName().toString().endsWith(".json")).sorted().forEach(p -> {
                try {
                    b.append(p.getFileName()).append(':').append(Files.size(p)).append(':')
                            .append(Files.getLastModifiedTime(p).toMillis()).append('\n');
                } catch (Exception ignored) {
                    // 書いている途中などで読めないファイルは次の回に
                }
            });
        } catch (Exception e) {
            return "";
        }
        return b.toString();
    }
}
