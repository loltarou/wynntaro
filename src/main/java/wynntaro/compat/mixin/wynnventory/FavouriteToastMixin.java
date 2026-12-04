package wynntaro.compat.mixin.wynnventory;

import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import wynntaro.compat.WynnventoryText;

/** Wynnventory のお気に入りの通知の本文（「アイテム名 in 箱」「N more...」）を、通知を作るときに訳す。見出しは言語表で訳す */
@Mixin(targets = "com.wynnventory.feature.FavouriteNotifyFeature", remap = false)
public abstract class FavouriteToastMixin {
    @ModifyVariable(method = "showToast", at = @At("HEAD"), argsOnly = true, remap = false, require = 0)
    private static Component wynntaro$body(Component body) {
        try {
            return WynnventoryText.toast(body);
        } catch (Throwable e) {
            return body;
        }
    }
}
