package wynntaro.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.gui.components.BossHealthOverlay;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import wynntaro.hud.Hud;

/**
 * ボスバーの名前を、描く直前だけ訳す（段 5）。Wynntils はボスバーの英語を受信のときに読むので、ここで替えても判定は壊れない。
 */
@Mixin(BossHealthOverlay.class)
public abstract class BossHealthOverlayMixin {
    @ModifyExpressionValue(method = "render",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/components/LerpingBossEvent;getName()Lnet/minecraft/network/chat/Component;"),
            require = 0)
    private Component wynntaro$name(Component c) {
        return Hud.bossbar(c);
    }
}
