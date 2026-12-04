package wynntaro.wmixin;

import com.wynntils.core.text.StyledText;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import wynntaro.hud.ScoreboardText;

import java.util.List;

/**
 * Wynntils のスコアボード表示（段 5）。Wynntils が描く行と枠の幅を作った直後に、行を訳した行に替え、
 * 枠の幅を訳した行に合わせる（訳が長くても枠からはみ出さない）。もとの行（Wynntils が読んだ英語）は書き換えない。
 * 原文を見るキー・設定・訳ファイルが変わったら、描く前に Wynntils に行を作り直させる。
 * Wynntils の版が変わって欄や口が合わなくなったら、この部分だけ外れる（require = 0）。
 */
@Mixin(targets = "com.wynntils.overlays.ScoreboardOverlay", remap = false)
public abstract class ScoreboardOverlayMixin {
    @Shadow
    private List<StyledText> linesToRender;
    @Shadow
    private float longestLineWidth;
    @Unique
    private int wynntaro$stamp = Integer.MIN_VALUE;

    @Shadow
    private void updateLines() {
        throw new AssertionError();
    }

    @Inject(method = "updateLines", at = @At("RETURN"), remap = false, require = 0)
    private void wynntaro$translate(CallbackInfo ci) {
        try {
            wynntaro$stamp = ScoreboardText.stamp();
            List<StyledText> in = linesToRender;
            List<StyledText> out = ScoreboardText.wynntils(in);
            if (out != in) {
                longestLineWidth = ScoreboardText.width(in, out, longestLineWidth);
                linesToRender = out;
            }
        } catch (Throwable ignored) {
            // 原文のまま
        }
    }

    @Inject(method = "render", at = @At("HEAD"), remap = false, require = 0)
    private void wynntaro$check(CallbackInfo ci) {
        try {
            if (wynntaro$stamp != Integer.MIN_VALUE && wynntaro$stamp != ScoreboardText.stamp()) updateLines();
        } catch (Throwable ignored) {
        }
    }
}
