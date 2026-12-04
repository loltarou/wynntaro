package wynntaro.mixin;

import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.world.entity.Display;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/** 空中の文字（TextDisplay）の文字の欄。名札を日本語に書き換え・原文に書き戻すのに使う（hud.WorldNames） */
@Mixin(Display.TextDisplay.class)
public interface TextDisplayAccess {
    @Accessor("DATA_TEXT_ID")
    static EntityDataAccessor<Component> wynntaro$textId() {
        throw new AssertionError();
    }

    @Invoker("getText")
    Component wynntaro$getText();

    @Invoker("setText")
    void wynntaro$setText(Component text);
}
