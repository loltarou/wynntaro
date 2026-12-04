package wynntaro.wmixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.wynntils.core.text.StyledText;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import wynntaro.hud.Hud;

/**
 * Wynntils の「持っているアイテムの名前」の表示（HeldItemNameOverlay）。描くときに読む名前だけを訳す（段 5）。
 * Wynntils の版が変わって合わなくなったら、この部分だけ外れる（require = 0）。
 */
@Mixin(targets = "com.wynntils.overlays.HeldItemNameOverlay", remap = false)
public abstract class HeldItemNameOverlayMixin {
    @ModifyExpressionValue(method = "render",
            at = @At(value = "FIELD", target = "Lcom/wynntils/overlays/HeldItemNameOverlay;itemText:Lcom/wynntils/core/text/StyledText;",
                    opcode = Opcodes.GETFIELD, remap = false),
            remap = false, require = 0)
    private StyledText wynntaro$name(StyledText t) {
        return Hud.heldName(t);
    }
}
