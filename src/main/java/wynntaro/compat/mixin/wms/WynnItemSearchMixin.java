package wynntaro.compat.mixin.wms;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import wynntaro.compat.WmsText;

/** WynnMarketSearch の検索（WynnItem.matchesSearch）で、外れたときだけアイテム名の訳でも比べ直す。英語で探すときは何も変えない */
@Mixin(targets = "me.a0g.api.WynnItem", remap = false)
public abstract class WynnItemSearchMixin {
    @Shadow(remap = false)
    @Final
    private String name;

    @Inject(method = "matchesSearch", at = @At("RETURN"), cancellable = true, remap = false, require = 0)
    private void wynntaro$japanese(String query, CallbackInfoReturnable<Boolean> cir) {
        try {
            if (!cir.getReturnValueZ() && WmsText.matches(name, query)) cir.setReturnValue(true);
        } catch (Throwable ignored) {
        }
    }
}
