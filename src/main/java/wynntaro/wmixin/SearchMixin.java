package wynntaro.wmixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import wynntaro.gui.SearchText;

/**
 * Wynntils の検索欄（ガイド・コンテンツブックなどの一覧の絞り込み）で、日本語でも探せるようにする。
 * 外れたときだけ、訳した名前で比べ直す（英語で探すときは何も変えない）。
 */
@Mixin(targets = "com.wynntils.utils.StringUtils", remap = false)
public abstract class SearchMixin {
    @Inject(method = "partialMatch(Ljava/lang/String;Ljava/lang/String;)Z", at = @At("RETURN"), cancellable = true,
            remap = false, require = 0)
    private static void wynntaro$japanese(String source, String query, CallbackInfoReturnable<Boolean> cir) {
        try {
            if (!cir.getReturnValueZ() && SearchText.matches(source, query)) cir.setReturnValue(true);
        } catch (Throwable ignored) {
        }
    }
}
