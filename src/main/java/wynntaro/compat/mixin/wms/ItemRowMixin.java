package wynntaro.compat.mixin.wms;

import me.a0g.api.WynnItem;
import net.minecraft.client.gui.GuiGraphics;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import wynntaro.compat.WmsText;

/** WynnMarketSearch の一覧の行（ItemButtonWidget.draw）を描いた最後に、入りきるなら訳した名前を添える */
@Mixin(targets = "me.a0g.gui.widgets.ItemButtonWidget", remap = false)
public abstract class ItemRowMixin {
    @Shadow(remap = false)
    protected int x;
    @Shadow(remap = false)
    protected int y;
    @Shadow(remap = false)
    protected int width;
    @Shadow(remap = false)
    protected int height;
    @Shadow(remap = false)
    protected boolean visible;
    @Shadow(remap = false)
    private WynnItem item;

    @Inject(method = "draw", at = @At("TAIL"), remap = false, require = 0)
    private void wynntaro$name(GuiGraphics g, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        try {
            if (!visible || item == null) return;
            WmsText.drawName(g, item.getName(), x, y, width, height);
        } catch (Throwable ignored) {
        }
    }
}
