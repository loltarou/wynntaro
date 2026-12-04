package wynntaro.hud;

import com.wynntils.core.text.StyledText;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Style;
import wynntaro.Place;
import wynntaro.Settings;
import wynntaro.machine.Machine;
import wynntaro.match.Template;
import wynntaro.text.McText;
import wynntaro.text.TipText;
import wynntaro.text.TipText.Seg;
import wynntaro.text.Names;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * クエストの追跡（段 5）: Wynntils の追跡の表示（ContentTrackerOverlay）の行と、目標の文（デイリー・ギルドの目標の WynnObjective）。
 *
 * 文の場所なので、訳ファイル（tracker → gui）に無い文は、設定「訳の無い文を機械翻訳」がオンなら機械翻訳（文の場所の口）で出す。
 * 届くまでは英語。届いたら覚えを捨てて出し直す。見出しの言葉やクエスト名は、表に無ければ用語表のそのままの訳で。
 */
public final class TrackerText {
    private static final Memo<List<StyledText>, StyledText[]> LINES = new Memo<>(32);
    private static final Memo<String, String> GOALS = new Memo<>(64);
    private static final Set<String> WAITING = ConcurrentHashMap.newKeySet();
    /** いちばん最近の配列（Wynntils はティックごとに配列を作り直すので、その間のフレームは表を引かずに返す） */
    private static StyledText[] lastIn, lastOut;
    private static int lastStamp;

    private TrackerText() {}

    /** 覚えの印: 訳ファイルの読み直しと、設定「訳の無い文を機械翻訳」（切り替えたら見たことのある行も出し直す） */
    static int stamp() {
        return Memo.with(Hud.stamp(), Settings.get().machineText());
    }

    /** 追跡の表示の行（描く直前）。変えなければ同じ配列 */
    public static StyledText[] lines(StyledText[] in) {
        if (in == null || in.length == 0) return in;
        try {
            if (!Hud.active(Place.TRACKER)) return in;
            int stamp = stamp();
            if (in == lastIn && stamp == lastStamp) return lastOut;
            StyledText[] out = LINES.get(Arrays.asList(in), stamp, k -> {
                List<List<Seg<Style>>> segs = new ArrayList<>(k.size());
                for (StyledText t : k) segs.add(McText.segs(t.getComponent()));
                List<List<Seg<Style>>> res = TipText.translate(segs, new Env(), false);
                if (res == segs) return k.toArray(new StyledText[0]);
                StyledText[] arr = new StyledText[res.size()];
                for (int i = 0; i < res.size(); i++) arr[i] = StyledText.fromComponent(McText.join(res.get(i)));
                return arr;
            });
            if (out == null) out = in;
            lastIn = in;
            lastOut = out;
            lastStamp = stamp;
            return out;
        } catch (Throwable e) {
            Hud.warn("クエストの追跡", e);
            return in;
        }
    }

    /** 目標の文（「目標: 3/10」の形）の目標の所を訳す。full は WynnObjective が作った文、goal は目標の英文 */
    public static String objective(String full, String goal) {
        if (full == null || goal == null || goal.isBlank()) return full;
        try {
            if (!Hud.active(Place.TRACKER)) return full;
            String ja = GOALS.get(goal, stamp(), g -> {
                Env env = new Env();
                String t = env.line(g);
                if (t == null) t = env.machine(g);
                if (t == null) env.missing(g, false);
                return t == null ? g : Template.stripColors(t);
            });
            return replaceGoal(full, goal, ja);
        } catch (Throwable e) {
            Hud.warn("目標の文", e);
            return full;
        }
    }

    /** full の中の goal（最初の 1 つ）を ja に替える。見つからなければ full のまま */
    public static String replaceGoal(String full, String goal, String ja) {
        if (ja == null || ja.equals(goal)) return full;
        int i = full.indexOf(goal);
        return i < 0 ? full : full.substring(0, i) + ja + full.substring(i + goal.length());
    }

    /** 機械翻訳が届いたら、覚えを捨てて出し直す */
    private static void arrived() {
        lastIn = null;
        LINES.clear();
        GOALS.clear();
    }

    /** 追跡の訳し方: tracker → gui → 用語表。無い文は機械翻訳（設定がオンのとき）。訳の無い文は tracker として集める */
    private static final class Env extends HudEnv {
        Env() {
            super(Place.TRACKER, true, Place.TRACKER, Place.GUI);
        }

        @Override
        public String machine(String en) {
            Machine.Result r = Machine.now(Place.TRACKER, en);
            if (r != null) return Names.applyMarked(en, r.ja());
            if (!Settings.get().machineText()) return null;
            if (WAITING.add(en)) {
                Machine.forText(Place.TRACKER, en).whenComplete((res, ex) -> {
                    WAITING.remove(en);
                    if (res != null) Minecraft.getInstance().execute(TrackerText::arrived);
                });
            }
            return null;
        }
    }
}
