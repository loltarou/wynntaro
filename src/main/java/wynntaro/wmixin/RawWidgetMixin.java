package wynntaro.wmixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import wynntaro.gui.GuiText;

/**
 * 訳してはいけない部品を描く間は「原文のまま」の囲いに入る。method_48579 は Minecraft の部品を描く口（renderWidget）の中間名。
 * - 文字の入力欄（TextInputBoxWidget）
 * - パーティーのプレイヤーの名前
 * - ロードアウトの名前（右の欄の名前の部品は、入力欄の描く口を呼ぶ前に名前を描くので、その部品の口も囲う。左の一覧の部品）
 * - ウェイポイントの管理画面の一覧（名前と座標）
 * jar（Wynntils 4.2.20）で、どれも method_48579 の中で FontRenderer に名前を渡すことを確かめた。
 */
@Mixin(targets = {
        "com.wynntils.screens.base.widgets.TextInputBoxWidget",
        "com.wynntils.screens.partymanagement.widgets.AbstractPlayerListEntryWidget",
        "com.wynntils.screens.buildloadouts.widgets.LoadoutMenuNameWidget",
        "com.wynntils.screens.buildloadouts.widgets.LoadoutWidget",
        "com.wynntils.screens.maps.widgets.WaypointManagerWidget"
}, remap = false)
public abstract class RawWidgetMixin {
    @Inject(method = "method_48579(Lnet/minecraft/class_332;IIF)V", at = @At("HEAD"), remap = false, require = 0)
    private void wynntaro$enter(CallbackInfo ci) {
        GuiText.enterRaw();
    }

    @Inject(method = "method_48579(Lnet/minecraft/class_332;IIF)V", at = @At("RETURN"), remap = false, require = 0)
    private void wynntaro$exit(CallbackInfo ci) {
        GuiText.exitRaw();
    }
}
