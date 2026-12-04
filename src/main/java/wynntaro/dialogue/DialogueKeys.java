package wynntaro.dialogue;

import net.minecraft.client.KeyMapping;
import net.minecraft.resources.Identifier;
import org.lwjgl.glfw.GLFW;

import java.util.Arrays;

/**
 * 会話のキー。Minecraft のキー割り当て（操作設定 → キー割り当て の「wynntaro」）で変えられる。
 *   見返し（既定 左 Alt）: 押しながらホイールで会話の枠の中を上下に戻して読む
 *   履歴（既定 H）: その会話で出た文の一覧を開く
 */
public final class DialogueKeys {
    public static final KeyMapping.Category CATEGORY = KeyMapping.Category.register(Identifier.fromNamespaceAndPath("wynntaro", "main"));
    public static final KeyMapping SCROLL = new KeyMapping("key.wynntaro.dialogue_scroll", GLFW.GLFW_KEY_LEFT_ALT, CATEGORY);
    public static final KeyMapping HISTORY = new KeyMapping("key.wynntaro.dialogue_history", GLFW.GLFW_KEY_H, CATEGORY);

    private DialogueKeys() {}

    /** キー割り当ての一覧に足す（もう入っていればそのまま） */
    public static KeyMapping[] addTo(KeyMapping[] all) {
        KeyMapping[] out = all;
        for (KeyMapping k : new KeyMapping[]{SCROLL, HISTORY}) {
            if (Arrays.asList(out).contains(k)) continue;
            out = Arrays.copyOf(out, out.length + 1);
            out[out.length - 1] = k;
        }
        return out;
    }
}
