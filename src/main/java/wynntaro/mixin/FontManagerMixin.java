package wynntaro.mixin;

import com.mojang.datafixers.util.Pair;
import net.minecraft.client.gui.font.FontManager;
import net.minecraft.client.gui.font.providers.GlyphProviderDefinition;
import net.minecraft.client.gui.font.providers.TrueTypeGlyphProviderDefinition;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import net.minecraft.client.gui.font.FontOption;
import wynntaro.dialogue.DialogueFonts;
import wynntaro.text.SmoothFont;

import java.util.ArrayList;
import java.util.List;

/**
 * 会話の枠の日本語のフォント（wynntaro:dialogue/…）を読むとき、設定の字の大きさ・行の間・上下の位置で大きさとずらしを作り直す。
 * 外れても（Minecraft の版が違うなど）jar の中の定義（道具で作った既定の値）のまま動く。
 */
@Mixin(FontManager.class)
public abstract class FontManagerMixin {
    @Inject(method = "loadResourceStack", at = @At("RETURN"), cancellable = true, require = 0)
    @SuppressWarnings({"rawtypes", "unchecked"})
    private static void wynntaro$dialogueFonts(List<Resource> resources, Identifier id, CallbackInfoReturnable<List> cir) {
        try {
            if (id.equals(SmoothFont.TARGET)) {
                wynntaro$smooth(cir);
                return;
            }
            if (!id.getNamespace().equals("wynntaro") || !id.getPath().startsWith("dialogue/")) return;
            List in = cir.getReturnValue();
            if (in == null) return;
            List out = new ArrayList<>(in.size());
            for (Object o : in) {
                Pair p = (Pair) o;
                GlyphProviderDefinition.Conditional c = (GlyphProviderDefinition.Conditional) p.getSecond();
                if (c.definition() instanceof TrueTypeGlyphProviderDefinition t) {
                    out.add(Pair.of(p.getFirst(), new GlyphProviderDefinition.Conditional(DialogueFonts.adjust(id.getPath(), t), c.filter())));
                } else {
                    out.add(p);
                }
            }
            cir.setReturnValue(out);
        } catch (Throwable ignored) {
            // 作り直せなければ jar の中の定義のまま
        }
    }

    /**
     * unifont の字の表のいちばん前に、日本語だけを持つなめらかな字（SmoothFont）を足す。
     * この並びは後ろほど優先される（Minecraft があとで逆に並べる）ので、末尾に足す。
     * 並びの印（BuilderId）は Minecraft の中の型なので、すでにある印の型から作る。外れたら何もしない（unifont のまま）。
     */
    @org.spongepowered.asm.mixin.Unique
    @SuppressWarnings({"rawtypes", "unchecked"})
    private static void wynntaro$smooth(CallbackInfoReturnable<List> cir) throws Exception {
        TrueTypeGlyphProviderDefinition def = SmoothFont.definition();
        List in = cir.getReturnValue();
        if (def == null || in == null || in.isEmpty()) return;
        Object first = ((Pair) in.get(0)).getFirst();
        java.lang.reflect.Constructor<?> make = null;
        for (java.lang.reflect.Constructor<?> c : first.getClass().getDeclaredConstructors()) {
            Class<?>[] t = c.getParameterTypes();
            if (t.length == 3 && t[0] == Identifier.class && t[1] == String.class && t[2] == int.class) make = c;
        }
        if (make == null) return;
        make.setAccessible(true);
        Object builderId = make.newInstance(SmoothFont.TARGET, "wynntaro", 0);
        List out = new ArrayList<>(in);
        out.add(Pair.of(builderId, new GlyphProviderDefinition.Conditional(def, FontOption.Filter.ALWAYS_PASS)));
        cir.setReturnValue(out);
    }
}
