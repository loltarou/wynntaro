package wynntaro.mixin;

import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import wynntaro.dialogue.DialogueHook;

/** 見返しのキーを押しながらホイールを回したら、会話の枠を上下させ、ホットバーは回さない */
@Mixin(MouseHandler.class)
public abstract class MouseHandlerMixin {
    @Inject(method = "onScroll", at = @At("HEAD"), cancellable = true)
    private void wynntaro$scroll(long window, double x, double y, CallbackInfo ci) {
        try {
            if (DialogueHook.onScroll(y)) ci.cancel();
        } catch (Throwable ignored) {
            // ゲームを止めない（ふつうにホットバーが回る）
        }
    }
}
