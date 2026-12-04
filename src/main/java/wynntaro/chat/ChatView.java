package wynntaro.chat;

import net.minecraft.client.GuiMessage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.network.chat.Component;
import wynntaro.Original;
import wynntaro.mixin.ChatComponentAccess;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 「原文を見るキー」（既定 左 Shift）を押している間、訳したチャットの行を原文で見せる。
 *
 * 訳した行ごとに「出した文字 → 原文」を覚えておき、キーを押した・離したときにチャット欄の行を並べ直す
 * （並べ直すときに、覚えている行だけ原文に差し替える。ChatComponentMixin から display が呼ばれる）。
 * チャットの入力欄を開いている間は、大文字を打つための Shift で切り替わらないよう、切り替えない。
 */
public final class ChatView {
    /** チャット欄に残る行の数（100）より多めに覚える */
    private static final int LIMIT = 400;
    private static final Map<String, Component> ORIGINALS = new LinkedHashMap<>(256, 0.75f, false) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Component> e) {
            return size() > LIMIT;
        }
    };
    private static boolean showing;

    private ChatView() {}

    static void remember(Component shown, Component original) {
        if (shown == null || original == null) return;
        synchronized (ORIGINALS) {
            ORIGINALS.put(shown.getString(), original);
        }
    }

    /** チャット欄に並べる直前の行。原文を見せているときで、訳した行なら原文に差し替える。 */
    public static GuiMessage display(GuiMessage m) {
        if (!showing || m == null) return m;
        Component orig;
        synchronized (ORIGINALS) {
            if (ORIGINALS.isEmpty()) return m;
            orig = ORIGINALS.get(m.content().getString());
        }
        return orig == null ? m : new GuiMessage(m.addedTime(), orig, m.signature(), m.tag());
    }

    /** 毎ティック: キーの状態が変わったら並べ直す */
    static void tick(Minecraft mc) {
        boolean now = !(mc.screen instanceof ChatScreen) && Original.showing();
        if (now == showing) return;
        showing = now;
        boolean any;
        synchronized (ORIGINALS) {
            any = !ORIGINALS.isEmpty();
        }
        if (any && mc.gui != null) ((ChatComponentAccess) mc.gui.getChat()).wynntaro$refresh();
    }
}
