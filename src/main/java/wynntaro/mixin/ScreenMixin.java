package wynntaro.mixin;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import wynntaro.gui.GuiText;

/** 画面を描いている間だけ、Wynntils の文字を訳す（HUD の重ね表示は訳さないため）。GuiText に知らせる */
@Mixin(Screen.class)
public abstract class ScreenMixin {
    @Inject(method = "renderWithTooltipAndSubtitles", at = @At("HEAD"))
    private void wynntaro$begin(GuiGraphics g, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        try {
            GuiText.beginScreen(this);
        } catch (Throwable ignored) {
        }
    }

    @Inject(method = "renderWithTooltipAndSubtitles", at = @At("RETURN"))
    private void wynntaro$end(GuiGraphics g, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        GuiText.endScreen();
    }
}
