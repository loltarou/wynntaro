package wynntaro.wmixin;

import com.wynntils.core.text.StyledText;
import com.wynntils.utils.render.TextRenderTask;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import wynntaro.gui.GuiText;

/** Wynntils の通知（右下などに出る知らせ）に入る前に、文を訳す（GuiText） */
@Mixin(targets = "com.wynntils.core.notifications.NotificationManager", remap = false)
public abstract class NotificationManagerMixin {
    @Inject(method = "queueMessage(Lcom/wynntils/utils/render/TextRenderTask;)Lcom/wynntils/core/notifications/MessageContainer;",
            at = @At("HEAD"), remap = false, require = 0)
    private void wynntaro$queue(TextRenderTask task, CallbackInfoReturnable<?> cir) {
        try {
            GuiText.notification(task);
        } catch (Throwable ignored) {
        }
    }

    @ModifyVariable(method = "editMessage(Lcom/wynntils/core/notifications/MessageContainer;Lcom/wynntils/core/text/StyledText;)Lcom/wynntils/core/notifications/MessageContainer;",
            at = @At("HEAD"), argsOnly = true, remap = false, require = 0)
    private StyledText wynntaro$edit(StyledText text) {
        try {
            return GuiText.notification(text);
        } catch (Throwable e) {
            return text;
        }
    }
}
