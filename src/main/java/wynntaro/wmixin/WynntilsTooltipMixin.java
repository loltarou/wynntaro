package wynntaro.wmixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import wynntaro.gui.GuiText;

import java.util.List;

/**
 * Wynntils の画面で、ボタン・項目にマウスを乗せたときに出す説明（TooltipProvider.getTooltipLines を画面が読む所）を訳す（GuiText.tooltipLines）。
 * コンテンツブックの絞り込み・地図のボタン・設定画面などがこの作り（Wynntils 4.2.20 の jar で、この 9 つの画面が読んでいるのを確かめた）。
 * 訳の無い文を集めるのは、プレイヤーの名前が並ばない画面（コンテンツブック・設定・アイテムの絞り込み・重ね表示の設定）だけ。
 * コンテンツブックの項目の説明は ContentBookWidgetMixin が先に訳しているので、日本語になった行はここでは変わらない。
 */
@Mixin(targets = {
        "com.wynntils.screens.activities.WynntilsContentBookScreen",
        "com.wynntils.screens.base.WynntilsListScreen",
        "com.wynntils.screens.buildloadouts.BuildLoadoutsScreen",
        "com.wynntils.screens.itemfilter.ItemFilterScreen",
        "com.wynntils.screens.maps.AbstractMapScreen",
        "com.wynntils.screens.overlays.selection.OverlaySettingsScreen",
        "com.wynntils.screens.settings.BaseWynntilsBookSettingsScreen",
        "com.wynntils.screens.territorymanagement.TerritoryManagementScreen",
        "com.wynntils.screens.trademarket.TradeMarketSearchResultScreen"
}, remap = false)
public abstract class WynntilsTooltipMixin {
    @ModifyExpressionValue(method = "*", at = @At(value = "INVOKE",
            target = "Lcom/wynntils/screens/base/TooltipProvider;getTooltipLines()Ljava/util/List;"), remap = false, require = 0)
    private List<Component> wynntaro$translate(List<Component> lines) {
        try {
            String n = getClass().getName();
            boolean collect = n.startsWith("com.wynntils.screens.activities.") || n.startsWith("com.wynntils.screens.settings.")
                    || n.startsWith("com.wynntils.screens.itemfilter.") || n.startsWith("com.wynntils.screens.overlays.");
            return GuiText.tooltipLines(lines, collect);
        } catch (Throwable e) {
            return lines;
        }
    }
}
