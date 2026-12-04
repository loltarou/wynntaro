package wynntaro.wmixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import wynntaro.gui.GuiText;

/** 地図の領地名と、地図の上のプレイヤーの名前を描く間は「原文のまま」の囲いに入る */
@Mixin(targets = {
        "com.wynntils.services.map.pois.TerritoryPoi",
        "com.wynntils.services.map.pois.ManageTerritoryPoi",
        "com.wynntils.services.map.pois.PlayerMainMapPoi"
}, remap = false)
public abstract class RawMapPoiMixin {
    @Inject(method = "renderAt(Lnet/minecraft/class_332;FFZFFFZ)V", at = @At("HEAD"), remap = false, require = 0)
    private void wynntaro$enter(CallbackInfo ci) {
        GuiText.enterRaw();
    }

    @Inject(method = "renderAt(Lnet/minecraft/class_332;FFZFFFZ)V", at = @At("RETURN"), remap = false, require = 0)
    private void wynntaro$exit(CallbackInfo ci) {
        GuiText.exitRaw();
    }
}
