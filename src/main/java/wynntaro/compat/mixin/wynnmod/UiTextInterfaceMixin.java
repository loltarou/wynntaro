package wynntaro.compat.mixin.wynnmod;

import org.spongepowered.asm.mixin.Mixin;

/**
 * 目印の mixin（インターフェース用。中身は無い）。設定の名前を描く既定の口（SettingBuilder.renderTitle）に、
 * 関所（Gate.ForWynnMod）が訳す口を足す。UiTextMixin と同じ決まり。
 */
@Mixin(targets = "com.wynnmod.screen.config.setting.SettingBuilder", remap = false)
public interface UiTextInterfaceMixin {
}
