package wynntaro.wmixin;

import com.wynntils.core.text.StyledText;
import com.wynntils.models.activities.type.ActivityInfo;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import wynntaro.gui.GuiText;

import java.util.List;

/**
 * コンテンツブックの項目。
 * 一覧ができたとき（項目を作ったとき）: 訳の無い文を集める（マウスを乗せなくても、開いたページの全部の項目の分）。
 * マウスを乗せたとき: 説明の行を訳す（GuiText.contentBook）。
 * どちらも、説明（ActivityInfo の description。折り返す前の 1 つの文）は座標の行などで切らずにまるごと扱う。
 */
@Mixin(targets = "com.wynntils.screens.activities.widgets.ContentBookWidget", remap = false)
public abstract class ContentBookWidgetMixin {
    @Shadow(remap = false) @Final private ActivityInfo activityInfo;
    @Shadow(remap = false) @Final private List<Component> tooltip;

    private String wynntaro$whole() {
        try {
            if (activityInfo == null) return null;
            return activityInfo.description().map(StyledText::getStringWithoutFormatting).orElse(null);
        } catch (Throwable e) {
            return null;
        }
    }

    @Inject(method = "<init>", at = @At("RETURN"), remap = false, require = 0)
    private void wynntaro$collect(CallbackInfo ci) {
        try {
            GuiText.collectBook(tooltip, wynntaro$whole());
        } catch (Throwable ignored) {
        }
    }

    @Inject(method = "getTooltipLines()Ljava/util/List;", at = @At("RETURN"), cancellable = true, remap = false, require = 0)
    private void wynntaro$translate(CallbackInfoReturnable<List<Component>> cir) {
        try {
            List<Component> in = cir.getReturnValue();
            List<Component> out = GuiText.contentBook(in, wynntaro$whole());
            if (out != in) cir.setReturnValue(out);
        } catch (Throwable ignored) {
        }
    }
}
