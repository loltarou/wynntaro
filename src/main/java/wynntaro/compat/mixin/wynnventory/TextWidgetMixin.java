package wynntaro.compat.mixin.wynnventory;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import wynntaro.compat.WynnventoryText;

/**
 * Wynnventory の文字部品（報酬の画面の見出し・箱の名前・「Filters」など）を描く直前に訳す。
 * method_75752 は Minecraft の部品の中身を描く口（renderContents）の中間名、method_27535 は字を描く口（drawString）の中間名。
 *
 * 部品の幅は、コンストラクタ（TextWidget(int, int, Component, int, float)）が Font.width(FormattedText)（method_27525）で
 * 英語の文字から決めている（Wynnventory 2.2.5 の jar で確かめた）。描くときに訳すので、幅も訳した字で測らせる
 * （英語と訳の広いほう。原文を見るキーで英語に戻っても、はみ出さない）。
 */
@Mixin(targets = "com.wynnventory.gui.widget.TextWidget", remap = false)
public abstract class TextWidgetMixin {
    @ModifyArg(method = "method_75752(Lnet/minecraft/class_332;IIF)V",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/class_332;method_27535(Lnet/minecraft/class_327;Lnet/minecraft/class_2561;III)V",
                    remap = false),
            index = 1, remap = false, require = 0)
    private Component wynntaro$text(Component text) {
        try {
            return WynnventoryText.text(text);
        } catch (Throwable e) {
            return text;
        }
    }

    // コンストラクタの中で、親のコンストラクタを呼ぶ前の計算なので static にする
    @ModifyArg(method = "<init>(IILnet/minecraft/class_2561;IF)V",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/class_327;method_27525(Lnet/minecraft/class_5348;)I",
                    remap = false),
            index = 0, remap = false, require = 0)
    private static FormattedText wynntaro$width(FormattedText text) {
        try {
            return WynnventoryText.widthText(text);
        } catch (Throwable e) {
            return text;
        }
    }
}
