package wynntaro.mixin;

import net.minecraft.client.gui.Font;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** 字の出どころ（フォントごとの字の表）。会話の訳の字が日本語のフォントで描けるかを見るのに使う */
@Mixin(Font.class)
public interface FontAccess {
    @Accessor("provider")
    Font.Provider wynntaro$provider();
}
