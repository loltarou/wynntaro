package wynntaro.compat.mixin.wynnventory;

import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import wynntaro.compat.WynnventoryText;

import java.util.List;

/**
 * Wynnventory の価格の窓を描くところ（RenderUtils.drawTooltip(描く先, x, y, アイテムの説明, 価格の行)）。
 *
 * Wynnventory は Wynntils の説明の出来事を wynntaro より先に受けるので、英語の説明の幅で価格の窓の位置を決めてしまい、
 * wynntaro が訳した説明と重なる。そこで位置を決める前に、アイテムの説明を wynntaro が出す形（訳した形）にする。
 * 価格の行の焼き込みの英語も訳す。画面からはみ出さないようにするのは Wynnventory の位置の計算（端でとめる・高すぎれば縮める）に任せる。
 */
@Mixin(targets = "com.wynnventory.util.RenderUtils", remap = false)
public abstract class PriceWindowMixin {
    @ModifyVariable(method = "drawTooltip", at = @At("HEAD"), argsOnly = true, ordinal = 0, remap = false, require = 0)
    private static List<Component> wynntaro$items(List<Component> lines) {
        try {
            return WynnventoryText.items(lines);
        } catch (Throwable e) {
            return lines;
        }
    }

    @ModifyVariable(method = "drawTooltip", at = @At("HEAD"), argsOnly = true, ordinal = 1, remap = false, require = 0)
    private static List<Component> wynntaro$price(List<Component> lines) {
        try {
            return WynnventoryText.price(lines);
        } catch (Throwable e) {
            return lines;
        }
    }
}
