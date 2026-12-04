package wynntaro.wmixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import wynntaro.hud.Hud;

/**
 * Wynntils が空中に出す目印（ウェイポイント）の説明の文。描く前に読む説明だけを訳す（段 5）。目印そのものは書き換えない。
 * Wynntils の版が変わって合わなくなったら、この部分だけ外れる（require = 0）。
 */
@Mixin(targets = "com.wynntils.features.map.WorldWaypointDistanceFeature", remap = false)
public abstract class WorldWaypointMixin {
    @ModifyExpressionValue(method = "onRenderLevelPost",
            at = @At(value = "INVOKE", target = "Lcom/wynntils/models/marker/type/MarkerInfo;additionalText()Ljava/lang/String;", remap = false),
            remap = false, require = 0)
    private String wynntaro$text(String s) {
        return Hud.waypoint(s);
    }
}
