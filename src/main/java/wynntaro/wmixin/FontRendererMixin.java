package wynntaro.wmixin;

import com.wynntils.core.text.StyledText;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import wynntaro.gui.GuiText;

/**
 * Wynntils の文字描画の入口（FontRenderer）。Wynntils の画面の文字はほぼ全部ここを通るので、描く前に文を差し替える（GuiText）。
 * 折り返す・流す・中央に置く描き方は、幅を測る前（入口）で差し替える（日本語の幅で折り返し・位置が決まるように）。
 * Wynntils の中の名前（中間名）で書くので、Wynntils の版が変わって合わなくなったら、その口だけ外れる（require = 0）。
 */
@Mixin(targets = "com.wynntils.utils.render.FontRenderer", remap = false)
public abstract class FontRendererMixin {
    @ModifyVariable(method = {
            "renderText(Lnet/minecraft/class_332;Lcom/wynntils/core/text/StyledText;FFLcom/wynntils/utils/colors/CustomColor;Lcom/wynntils/utils/render/type/HorizontalAlignment;Lcom/wynntils/utils/render/type/VerticalAlignment;Lcom/wynntils/utils/render/type/TextShadow;F)V",
            "renderText(Lnet/minecraft/class_332;Lcom/wynntils/core/text/StyledText;FFFLcom/wynntils/utils/colors/CustomColor;Lcom/wynntils/utils/render/type/HorizontalAlignment;Lcom/wynntils/utils/render/type/VerticalAlignment;Lcom/wynntils/utils/render/type/TextShadow;F)V",
            "renderAlignedTextInBox(Lnet/minecraft/class_332;Lcom/wynntils/core/text/StyledText;FFFFFLcom/wynntils/utils/colors/CustomColor;Lcom/wynntils/utils/render/type/HorizontalAlignment;Lcom/wynntils/utils/render/type/VerticalAlignment;Lcom/wynntils/utils/render/type/TextShadow;F)V",
            "renderAlignedHighlightedTextInBox(Lnet/minecraft/class_332;Lcom/wynntils/core/text/StyledText;FFFFFLcom/wynntils/utils/colors/CustomColor;Lcom/wynntils/utils/colors/CustomColor;Lcom/wynntils/utils/render/type/HorizontalAlignment;Lcom/wynntils/utils/render/type/VerticalAlignment;)V",
            "renderScrollingText(Lnet/minecraft/class_332;Lcom/wynntils/core/text/StyledText;FFFLcom/wynntils/utils/colors/CustomColor;Lcom/wynntils/utils/render/type/HorizontalAlignment;Lcom/wynntils/utils/render/type/VerticalAlignment;Lcom/wynntils/utils/render/type/TextShadow;F)V",
            "renderScrollingAlignedTextInBox(Lnet/minecraft/class_332;Lcom/wynntils/core/text/StyledText;FFFFFLcom/wynntils/utils/colors/CustomColor;Lcom/wynntils/utils/render/type/HorizontalAlignment;Lcom/wynntils/utils/render/type/VerticalAlignment;Lcom/wynntils/utils/render/type/TextShadow;F)V"
    }, at = @At("HEAD"), argsOnly = true, remap = false, require = 0)
    private StyledText wynntaro$text(StyledText text) {
        try {
            return GuiText.render(text);
        } catch (Throwable e) {
            return text;
        }
    }
}
