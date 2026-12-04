package wynntaro.hud;

import com.wynntils.core.WynntilsMod;
import com.wynntils.handlers.scoreboard.event.ScoreboardUpdatedEvent;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 段 5 の、Wynntils の出来事を受ける所の登録と、毎ティックの仕事（空中の文字の切り替え）。
 * 描く直前に差し替える場所（タイトル・ボスバーなど）は mixin から Hud を呼ぶので、ここには無い。
 */
public final class HudHook {
    private static final Logger LOG = LoggerFactory.getLogger("wynntaro");
    private static final HudHook INSTANCE = new HudHook();
    private static boolean registered;

    private HudHook() {}

    /** スコアボードの読み分け: 一番高い優先度で（Wynntils のスコアボード表示が行を作るより前に）隊の欄の行を覚える */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onScoreboard(ScoreboardUpdatedEvent e) {
        try {
            ScoreboardText.onSegments(e);
        } catch (Throwable ex) {
            Hud.warn("スコアボードの読み分け", ex);
        }
    }

    /** 毎ティック（MinecraftMixin から） */
    public static void tick() {
        if (!registered) {
            try {
                WynntilsMod.registerEventListener(INSTANCE);
                WynntilsMod.registerEventListener(WorldNames.INSTANCE);
                registered = true;
                LOG.info("[wynntaro] 空中の文字・スコアボードなどを訳す準備ができました");
            } catch (Throwable ignored) {
                // Wynntils がまだ起きていない
                return;
            }
        }
        WorldNames.tick();
    }
}
