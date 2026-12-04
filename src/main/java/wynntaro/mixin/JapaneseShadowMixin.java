package wynntaro.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.gui.font.glyphs.BakedGlyph;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.Style;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import wynntaro.Settings;
import wynntaro.text.SmoothFont;

/**
 * ドットの日本語の字（SmoothFont）の影と太字。字を 1 つずつ並べるところ（Font の PreparedTextBuilder）で変える。
 * 会話の枠の字（wynntaro の字）はそのまま。
 *
 * 影: 付けない。ドットの日本語の線は英語の字の半分の細さなので、Minecraft の影（右下に 1 マスずらした暗い字）が線から離れるため。
 * 太字: Minecraft は同じ字を右に 1 マスずらしてもう一度描いて太字にする。日本語の線は半マス（1 点）の細さなので、
 *   1 マスずらすと間に 1 点の隙間ができて二重線に見える。日本語の字だけ、ずらし幅を字の 1 点にする（線が 2 点の太さになる）。
 *   字の幅（次の字の位置）は Minecraft のまま変えない（幅の計算と描く位置がずれないように）。
 */
@Mixin(targets = "net.minecraft.client.gui.Font$PreparedTextBuilder")
public abstract class JapaneseShadowMixin {
    /** いま並べている字（下の accept(int, Style, BakedGlyph) には字ではなく何文字目かが渡るので、ここで覚えておく） */
    @org.spongepowered.asm.mixin.Unique
    private int wynntaro$codepoint;

    @ModifyVariable(method = "accept(ILnet/minecraft/network/chat/Style;I)Z", at = @At("HEAD"), argsOnly = true, require = 0)
    private Style wynntaro$noShadow(Style style, int index, Style same, int codepoint) {
        wynntaro$codepoint = codepoint;
        if (!SmoothFont.japanese(codepoint) || !Settings.get().smoothJapanese) return style;
        if (style.getFont() instanceof FontDescription.Resource r && r.id().getNamespace().equals("wynntaro")) return style;
        return style.withoutShadow();
    }

    @ModifyExpressionValue(method = "accept(ILnet/minecraft/network/chat/Style;Lnet/minecraft/client/gui/font/glyphs/BakedGlyph;)Z",
            at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/font/GlyphInfo;getBoldOffset()F"), require = 0)
    private float wynntaro$boldOffset(float offset, int index, Style style, BakedGlyph glyph) {
        if (!SmoothFont.japanese(wynntaro$codepoint) || !Settings.get().smoothJapanese) return offset;
        if (style.getFont() instanceof FontDescription.Resource r && r.id().getNamespace().equals("wynntaro")) return offset;
        return SmoothFont.boldOffset();
    }
}
