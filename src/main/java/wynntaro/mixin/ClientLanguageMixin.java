package wynntaro.mixin;

import net.minecraft.client.resources.language.ClientLanguage;
import net.minecraft.server.packs.resources.ResourceManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import wynntaro.lang.LangTable;

import java.util.List;
import java.util.Map;

/**
 * Minecraft が全部のリソースパックの言語ファイルを 1 つの表にまとめた直後に、Wynntils 自体の言葉の訳を上から重ねた表に取り替える
 * （LangTable）。日本語を読み込まないときは何もしない。失敗したら元の表のまま。
 */
@Mixin(ClientLanguage.class)
public abstract class ClientLanguageMixin {
    @Inject(method = "loadFrom", at = @At("RETURN"), cancellable = true)
    private static void wynntaro$addWynntils(ResourceManager resources, List<String> languages, boolean rightToLeft,
                                            CallbackInfoReturnable<ClientLanguage> cir) {
        try {
            ClientLanguage base = cir.getReturnValue();
            if (base == null) return;
            ClientLanguageAccess a = (ClientLanguageAccess) base;
            Map<String, String> merged = LangTable.apply(languages, a.wynntaro$storage());
            if (merged != null) cir.setReturnValue(ClientLanguageAccess.wynntaro$create(merged, a.wynntaro$rightToLeft()));
        } catch (Throwable ignored) {
            // 元の表のまま
        }
    }
}
