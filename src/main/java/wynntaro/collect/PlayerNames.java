package wynntaro.collect;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;

import java.util.ArrayList;
import java.util.List;

/**
 * 送る前に {u} に置き換える名前の一覧（自分と、いまのサーバーのプレイヤー一覧にいる人）。手元で使うだけで、どこにも送らない。
 */
public final class PlayerNames {
    private PlayerNames() {}

    public static List<String> current() {
        List<String> out = new ArrayList<>();
        try {
            Minecraft mc = Minecraft.getInstance();
            if (mc == null) return out;
            if (mc.getUser() != null) out.add(mc.getUser().getName());
            ClientPacketListener c = mc.getConnection();
            if (c != null) {
                for (PlayerInfo p : c.getOnlinePlayers()) {
                    if (p.getProfile() != null && p.getProfile().name() != null) out.add(p.getProfile().name());
                }
            }
        } catch (Throwable ignored) {
        }
        return out;
    }
}
