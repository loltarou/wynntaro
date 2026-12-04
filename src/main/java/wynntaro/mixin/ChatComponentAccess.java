package wynntaro.mixin;

import net.minecraft.client.gui.components.ChatComponent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** チャット欄の行を並べ直す（原文を見るキーを押した・離したとき）ための口 */
@Mixin(ChatComponent.class)
public interface ChatComponentAccess {
    @Invoker("refreshTrimmedMessages")
    void wynntaro$refresh();
}
