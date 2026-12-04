package wynntaro.wmixin;

import com.wynntils.core.text.StyledText;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import wynntaro.hud.TrackerText;

/**
 * Wynntils の文字の重ね表示の行を描く直前。クエストの追跡の表示（ContentTrackerOverlay）のときだけ、行を訳す（段 5）。
 * Wynntils の版が変わって合わなくなったら、この部分だけ外れる（require = 0）。
 */
@Mixin(targets = "com.wynntils.core.consumers.overlays.TextOverlay", remap = false)
public abstract class TextOverlayMixin {
    @ModifyVariable(method = "renderTemplate", at = @At("HEAD"), argsOnly = true, remap = false, require = 0)
    private StyledText[] wynntaro$lines(StyledText[] lines) {
        try {
            if (!getClass().getName().equals("com.wynntils.overlays.ContentTrackerOverlay")) return lines;
            return TrackerText.lines(lines);
        } catch (Throwable e) {
            return lines;
        }
    }
}
