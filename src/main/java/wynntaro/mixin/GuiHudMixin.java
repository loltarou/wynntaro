package wynntaro.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.gui.Gui;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import wynntaro.hud.Hud;
import wynntaro.hud.ScoreboardText;

/**
 * バニラの HUD の文字を、描く直前（幅を測る前）にだけ訳す（段 5）。もとの文字（Gui の欄）は書き換えない。
 * タイトル・サブタイトル、アクションバー（会話の枠は段 3 が受け持つので何もしない）、持っているアイテムの名前、スコアボードの行。
 * 途中で例外が出たら原文（Hud・ScoreboardText の中でつかまえる）。
 */
@Mixin(Gui.class)
public abstract class GuiHudMixin {
    @ModifyExpressionValue(method = "renderTitle",
            at = @At(value = "FIELD", target = "Lnet/minecraft/client/gui/Gui;title:Lnet/minecraft/network/chat/Component;"),
            require = 0)
    private Component wynntaro$title(Component c) {
        return Hud.title(c);
    }

    @ModifyExpressionValue(method = "renderTitle",
            at = @At(value = "FIELD", target = "Lnet/minecraft/client/gui/Gui;subtitle:Lnet/minecraft/network/chat/Component;"),
            require = 0)
    private Component wynntaro$subtitle(Component c) {
        return Hud.subtitle(c);
    }

    @ModifyExpressionValue(method = "renderOverlayMessage",
            at = @At(value = "FIELD", target = "Lnet/minecraft/client/gui/Gui;overlayMessageString:Lnet/minecraft/network/chat/Component;"),
            require = 0)
    private Component wynntaro$actionBar(Component c) {
        return Hud.actionBar(c);
    }

    @ModifyExpressionValue(method = "renderSelectedItemName",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/ItemStack;getHoverName()Lnet/minecraft/network/chat/Component;"),
            require = 0)
    private Component wynntaro$heldName(Component c) {
        return Hud.heldName(c);
    }

    /** スコアボードの 1 行の名前を作る所（displayScoreboardSidebar の中のラムダ）。幅はこの名前で測られる */
    @ModifyExpressionValue(method = "method_55439",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/scores/PlayerTeam;formatNameForTeam(Lnet/minecraft/world/scores/Team;Lnet/minecraft/network/chat/Component;)Lnet/minecraft/network/chat/MutableComponent;"),
            require = 0)
    private MutableComponent wynntaro$scoreLine(MutableComponent c) {
        Component r = ScoreboardText.vanilla(c);
        return r instanceof MutableComponent m ? m : c;
    }
}
