package wynntaro.compat.mixin.wynnmod;

import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import wynntaro.compat.OtherMod;
import wynntaro.tooltip.TooltipHook;

import java.util.List;

/**
 * WynnMod がアイテムの説明の行を作り直して差し替えるところ（ContainerEvents$DrawItemTooltip.setText。WynnMod 2.4.3 で確かめた）。
 * 差し替える行を、wynntaro のアイテムの説明の訳（TooltipHook）で訳した形にする。
 * 説明の場所がオフ・原文を見るキーを押している間・設定で WynnMod の手当てをオフにしているときは、WynnMod の行のまま。
 */
@Mixin(targets = "com.wynnmod.mixin.events.ContainerEvents$DrawItemTooltip", remap = false)
public abstract class DrawItemTooltipMixin {
    @ModifyVariable(method = "setText", at = @At("HEAD"), argsOnly = true, remap = false, require = 0)
    private List<Component> wynntaro$translate(List<Component> text) {
        try {
            if (text == null || !OtherMod.WYNNMOD.on()) return text;
            return TooltipHook.shown(text);
        } catch (Throwable e) {
            return text;
        }
    }
}
