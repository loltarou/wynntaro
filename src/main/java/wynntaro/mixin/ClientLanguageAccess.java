package wynntaro.mixin;

import net.minecraft.client.resources.language.ClientLanguage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

import java.util.Map;

/** Minecraft の言語表の中身を読む・同じ形の表を作る口（LangTable で使う） */
@Mixin(ClientLanguage.class)
public interface ClientLanguageAccess {
    @Accessor("storage")
    Map<String, String> wynntaro$storage();

    @Accessor("defaultRightToLeft")
    boolean wynntaro$rightToLeft();

    @Invoker("<init>")
    static ClientLanguage wynntaro$create(Map<String, String> storage, boolean defaultRightToLeft) {
        throw new AssertionError();
    }
}
