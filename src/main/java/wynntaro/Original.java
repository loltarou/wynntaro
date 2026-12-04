package wynntaro;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.Window;
import com.wynntils.screens.base.TextboxScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import org.lwjgl.glfw.GLFW;

/**
 * 「原文を見る」キー（既定 左 Shift）を押している間かどうか。段 2 以降の各場所は、訳す前にここに問い合わせ、
 * true なら原文のまま出す。
 *
 * Minecraft のキー割り当て（KeyMapping）には入れず、キーの状態を直接見る（Shift はしゃがむキーと同じなので、
 * 割り当てに入れるとぶつかるため）。描画のスレッド（ゲームのいちばん元のスレッド）から呼ぶこと。
 */
public final class Original {
    private static String cachedName;
    private static InputConstants.Key cachedKey = InputConstants.UNKNOWN;

    private Original() {}

    /** いま原文を見せるときか */
    public static boolean showing() {
        return isDown(Settings.get().originalKey);
    }

    /**
     * 画面・アイテムの説明・HUD を原文に戻すときか。原文を見るキーを押していても、文字を打っている間
     * （チャット欄が開いている・文字の入力欄にフォーカスがある）は、大文字を打つための Shift なので戻さない。
     * 会話の枠は Shift を見ない作りなので、ここは使わない。
     */
    public static boolean viewing() {
        if (!showing()) return false;
        try {
            return !typing();
        } catch (Throwable e) {
            return true;
        }
    }

    /** いま文字を打っているところか（チャット欄が開いている・検索欄などの入力欄にフォーカスがある） */
    public static boolean typing() {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null) return false;
        Screen s = mc.screen;
        if (s == null) return false;
        if (s instanceof ChatScreen) return true;
        GuiEventListener f = s.getFocused();
        if (f instanceof EditBox || (f != null && f.getClass().getName().contains("TextInput"))) return true;
        // Wynntils の画面・入れ物の画面の検索欄は、フォーカスを Wynntils が別に持っている
        try {
            return s instanceof TextboxScreen tb && tb.getFocusedTextInput() != null;
        } catch (Throwable e) {
            return false;
        }
    }

    /** 原文の名前をコピーするキーを押しているか（段 4 でアイテムの説明から使う） */
    public static boolean copyNameKeyDown() {
        return isDown(Settings.get().copyNameKey);
    }

    /** Minecraft のキーの名前（key.keyboard.left.shift など）で、そのキーを押しているか */
    public static boolean isDown(String name) {
        try {
            InputConstants.Key key = resolve(name);
            if (key == InputConstants.UNKNOWN) return false;
            Minecraft mc = Minecraft.getInstance();
            if (mc == null) return false;
            Window w = mc.getWindow();
            if (w == null) return false;
            if (key.getType() == InputConstants.Type.MOUSE) {
                return GLFW.glfwGetMouseButton(w.handle(), key.getValue()) == GLFW.GLFW_PRESS;
            }
            return InputConstants.isKeyDown(w, key.getValue());
        } catch (Throwable e) {
            return false;
        }
    }

    private static synchronized InputConstants.Key resolve(String name) {
        if (name == null) return InputConstants.UNKNOWN;
        if (!name.equals(cachedName)) {
            InputConstants.Key k;
            try {
                k = InputConstants.getKey(name);
            } catch (Exception e) {
                k = InputConstants.UNKNOWN;
            }
            cachedName = name;
            cachedKey = k;
        }
        return cachedKey;
    }
}
