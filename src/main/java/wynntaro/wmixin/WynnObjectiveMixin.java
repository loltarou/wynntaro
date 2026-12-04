package wynntaro.wmixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import wynntaro.hud.TrackerText;

/**
 * デイリー・ギルドの目標の文（「目標: 3/10」）を出す口。目標の所だけ訳す（段 5、クエストの追跡と同じ扱い）。
 * Wynntils が判定に使う目標の英文（goal）は書き換えない。
 */
@Mixin(targets = "com.wynntils.models.objectives.WynnObjective", remap = false)
public abstract class WynnObjectiveMixin {
    @Shadow
    public abstract String getGoal();

    @Inject(method = "asObjectiveString()Ljava/lang/String;", at = @At("RETURN"), cancellable = true, remap = false, require = 0)
    private void wynntaro$translate(CallbackInfoReturnable<String> cir) {
        try {
            String in = cir.getReturnValue();
            String out = TrackerText.objective(in, getGoal());
            if (out != null && !out.equals(in)) cir.setReturnValue(out);
        } catch (Throwable ignored) {
        }
    }
}
