package wynntaro.mixin;

import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import wynntaro.chat.ChatHook;

/** 毎ティック: 止めたチャットを出す・原文を見るキーの切り替え・会話のキー・Wynntils への登録（チャット・会話・アイテムの説明・段 5 の場所。Fabric API を使わないので自分で）・空中の文字の切り替え */
@Mixin(Minecraft.class)
public abstract class MinecraftMixin {
    @Inject(method = "tick", at = @At("HEAD"))
    private void wynntaro$tick(CallbackInfo ci) {
        try {
            ChatHook.tick();
        } catch (Throwable ignored) {
            // ゲームを止めない
        }
        try {
            wynntaro.tooltip.TooltipHook.tick();
        } catch (Throwable ignored) {
        }
        try {
            wynntaro.dialogue.DialogueHook.tick();
        } catch (Throwable ignored) {
        }
        try {
            wynntaro.hud.HudHook.tick();
        } catch (Throwable ignored) {
        }
        try {
            wynntaro.text.SmoothFont.reloadIfScaleChanged();
        } catch (Throwable ignored) {
        }
        try {
            wynntaro.LiveReload.tick();
        } catch (Throwable ignored) {
        }
    }
}
