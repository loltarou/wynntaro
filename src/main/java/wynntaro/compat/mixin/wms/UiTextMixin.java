package wynntaro.compat.mixin.wms;

import org.spongepowered.asm.mixin.Mixin;

/**
 * 目印の mixin（中身は無い）。ここに並べたクラスに当てる直前に、関所（Gate.ForWms）が BakedRewrite で
 * 焼き込みの英語を訳す口（BakedText.wms）を足す。決まりは BakedRules.WMS。
 *
 * 並べるのは、WynnMarketSearch 2.1.0 の jar で決まりに当たる所があるクラス（検索の画面・説明の箱・並べ替えと履歴の欄・
 * 検索の欄・/wms の返事）。確かめ（CompatCheck）が jar を書き換えてみて、この並びと食い違えば止まる。
 */
@Mixin(targets = {
        "me.a0g.WmsClient",
        "me.a0g.command.WmsCommand",
        "me.a0g.gui.SearchGuiScreen",
        "me.a0g.gui.widgets.InstructionsWidget",
        "me.a0g.gui.widgets.SearchInputWidget",
        "me.a0g.gui.widgets.SortPanelWidget"
}, remap = false)
public abstract class UiTextMixin {
}
