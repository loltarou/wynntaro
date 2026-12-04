package wynntaro.wmixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.wynntils.core.text.StyledText;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import wynntaro.gui.GuiText;

/**
 * ギルドの地図で領地にマウスを乗せたときの説明の、いちばん上のギルド名（「名前 [略称]」）は訳さない。
 * 説明のほかの行（資源・守りの強さなど）は訳す。どちらの説明でも、最初に作る文（StyledText.fromString の 1 つめ）がギルド名
 * （Wynntils 4.2.20 の jar で確かめた）。
 */
@Mixin(targets = "com.wynntils.screens.maps.GuildMapScreen", remap = false)
public abstract class GuildMapTooltipMixin {
    @ModifyExpressionValue(method = {
            "renderTerritoryTooltip(Lnet/minecraft/class_332;IILcom/wynntils/services/map/pois/TerritoryPoi;)V",
            "renderTerritoryTooltipWithFakeInfo(Lnet/minecraft/class_332;IILcom/wynntils/services/map/pois/TerritoryPoi;)V"
    }, at = @At(value = "INVOKE",
            target = "Lcom/wynntils/core/text/StyledText;fromString(Ljava/lang/String;)Lcom/wynntils/core/text/StyledText;",
            ordinal = 0), remap = false, require = 0)
    private static StyledText wynntaro$guildName(StyledText text) {
        return GuiText.keepRaw(text);
    }
}
