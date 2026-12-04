package wynntaro.mixin;

import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.Optional;

/** エンティティの名前の欄の番号。防具立てなどの名前を日本語に書き換えるのに使う（hud.WorldNames） */
@Mixin(Entity.class)
public interface EntityAccess {
    @Accessor("DATA_CUSTOM_NAME")
    static EntityDataAccessor<Optional<Component>> wynntaro$customNameId() {
        throw new AssertionError();
    }
}
