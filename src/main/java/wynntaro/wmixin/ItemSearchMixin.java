package wynntaro.wmixin;

import com.wynntils.services.itemfilter.type.ItemSearchQuery;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import wynntaro.gui.SearchText;

/** Wynntils のアイテムの絞り込み（持ち物・銀行などの検索欄）で、アイテム名の訳でも当たるようにする */
@Mixin(targets = "com.wynntils.services.itemfilter.ItemFilterService", remap = false)
public abstract class ItemSearchMixin {
    @Inject(method = "itemNameMatches(Lcom/wynntils/services/itemfilter/type/ItemSearchQuery;Ljava/lang/String;)Z",
            at = @At("RETURN"), cancellable = true, remap = false, require = 0)
    private void wynntaro$japanese(ItemSearchQuery query, String name, CallbackInfoReturnable<Boolean> cir) {
        try {
            if (cir.getReturnValueZ() || query == null) return;
            String q = String.join("", query.plainTextTokens());
            if (SearchText.matches(name, q)) cir.setReturnValue(true);
        } catch (Throwable ignored) {
        }
    }
}
