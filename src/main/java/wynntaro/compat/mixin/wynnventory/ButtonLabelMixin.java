package wynntaro.compat.mixin.wynnventory;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import wynntaro.compat.WynnventoryText;

/** Wynnventory のボタンの文字（絞り込みのボタンにマウスを乗せたときの説明などに使われる）を訳す */
@Mixin(targets = "com.wynnventory.gui.widget.WynnventoryButton", remap = false)
public abstract class ButtonLabelMixin {
    @Inject(method = "getLabel", at = @At("RETURN"), cancellable = true, remap = false, require = 0)
    private void wynntaro$label(CallbackInfoReturnable<String> cir) {
        try {
            String en = cir.getReturnValue();
            String ja = WynnventoryText.label(en);
            if (ja != null && !ja.equals(en)) cir.setReturnValue(ja);
        } catch (Throwable ignored) {
        }
    }
}
