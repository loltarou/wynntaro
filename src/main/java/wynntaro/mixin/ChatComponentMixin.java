package wynntaro.mixin;

import net.minecraft.client.GuiMessage;
import net.minecraft.client.gui.components.ChatComponent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import wynntaro.chat.ChatView;

/** チャット欄に行を並べる直前に、原文を見せているときは訳した行を原文に差し替える（ChatView） */
@Mixin(ChatComponent.class)
public abstract class ChatComponentMixin {
    @ModifyVariable(method = "addMessageToDisplayQueue", at = @At("HEAD"), argsOnly = true)
    private GuiMessage wynntaro$showOriginal(GuiMessage message) {
        try {
            return ChatView.display(message);
        } catch (Throwable e) {
            return message;
        }
    }
}
