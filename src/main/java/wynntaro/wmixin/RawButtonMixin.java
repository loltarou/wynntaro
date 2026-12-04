package wynntaro.wmixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import wynntaro.gui.GuiText;

/**
 * ルートランの一覧のボタン（人が付けたルートランの名前）を描く間は「原文のまま」の囲いに入る。
 * method_75752 はボタンの中身を描く口（renderContents）の中間名（Wynntils 4.2.20 の jar で、ここで名前を描くことを確かめた）。
 */
@Mixin(targets = "com.wynntils.screens.lootrunpaths.widgets.LootrunPathButton", remap = false)
public abstract class RawButtonMixin {
    @Inject(method = "method_75752(Lnet/minecraft/class_332;IIF)V", at = @At("HEAD"), remap = false, require = 0)
    private void wynntaro$enter(CallbackInfo ci) {
        GuiText.enterRaw();
    }

    @Inject(method = "method_75752(Lnet/minecraft/class_332;IIF)V", at = @At("RETURN"), remap = false, require = 0)
    private void wynntaro$exit(CallbackInfo ci) {
        GuiText.exitRaw();
    }
}
