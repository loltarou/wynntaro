package wynntaro.mixin;

import net.minecraft.client.gui.Gui;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** いま出ているアクションバーの文。会話の枠を見返したときなどに、次の受信を待たずに出し直すのに使う */
@Mixin(Gui.class)
public interface GuiAccess {
    @Accessor("overlayMessageString")
    Component wynntaro$overlay();

    @Accessor("overlayMessageString")
    void wynntaro$setOverlay(Component c);

    @Accessor("overlayMessageTime")
    int wynntaro$overlayTime();
}
