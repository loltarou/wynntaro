package wynntaro.hud;

import com.wynntils.core.text.StyledText;
import com.wynntils.handlers.scoreboard.ScoreboardPart;
import com.wynntils.handlers.scoreboard.ScoreboardSegment;
import com.wynntils.handlers.scoreboard.event.ScoreboardUpdatedEvent;
import com.wynntils.models.players.scoreboard.PartyScoreboardPart;
import com.wynntils.utils.type.Pair;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import wynntaro.Place;
import wynntaro.Settings;
import wynntaro.text.McText;
import wynntaro.text.TipText.Seg;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * スコアボード（右側の欄。段 5）。行の数は変えず、1 行ずつ訳す（scoreboard → tracker → 用語表）。
 *
 * - Wynntils のスコアボード表示を使っているとき: Wynntils が行の並びと枠の幅を作った直後（ScoreboardOverlay.updateLines の終わり）に、
 *   描く行を訳した行に替え、枠の幅を訳した行のいちばん広い幅に合わせる（訳が長くても枠からはみ出さない）。
 *   原文を見るキー・設定・訳ファイルが変わったら、Wynntils に行を作り直させる（ScoreboardOverlayMixin）。
 * - バニラのスコアボードのとき: 行の名前を作る所（Gui の中）で訳す。幅はバニラが訳した文で測る。
 * 隊（パーティー）の欄の行（見出し・仲間の名前）と、プレイヤーの名前の入った行は訳さない。
 */
public final class ScoreboardText {
    /** 隊の欄の行（書式なしの文字） */
    private static volatile Set<String> party = Set.of();
    private static final Memo<Component, Component> VANILLA = new Memo<>(128);
    private static final Memo<StyledText, StyledText> WYNNTILS = new Memo<>(128);
    /** 1 回の作り直しの間に使う、いまのプレイヤーの名前 */
    private static List<String> names = List.of();
    private static long namesAt;

    private ScoreboardText() {}

    /** Wynntils がスコアボードを読み分けた（一番高い優先度で、Wynntils の表示が行を作るより前に） */
    public static void onSegments(ScoreboardUpdatedEvent e) {
        Set<String> p = new HashSet<>();
        for (Pair<ScoreboardPart, ScoreboardSegment> pair : e.getScoreboardSegments()) {
            if (!(pair.key() instanceof PartyScoreboardPart)) continue;
            ScoreboardSegment seg = pair.value();
            if (seg.getHeader() != null) p.add(seg.getHeader().getStringWithoutFormatting().strip());
            for (StyledText t : seg.getContent()) p.add(t.getStringWithoutFormatting().strip());
        }
        setParty(p);
    }

    /**
     * 隊の欄の行の組を入れ替える。組が変わったときだけ訳の覚えを捨てる（隊の行かどうかで訳す・訳さないが変わるため）。
     * スコアボードは数字が動くたびに来るので、毎回は捨てない（覚えは Memo の上限で古いものから消える）。捨てたら true。
     */
    static boolean setParty(Set<String> p) {
        if (p.equals(party)) return false;
        party = p;
        VANILLA.clear();
        WYNNTILS.clear();
        return true;
    }

    /** 結果を変えるもの（訳ファイルの読み直し・場所のオン・オフ・原文を見るキー）をまとめた印 */
    public static int stamp() {
        boolean on = Hud.active(Place.SCOREBOARD);
        return Hud.stamp() * 2 + (on ? 1 : 0);
    }

    private static List<String> names() {
        long now = System.currentTimeMillis();
        if (now - namesAt > 1000) {
            names = HudEnv.namesLower();
            namesAt = now;
        }
        return names;
    }

    private static HudEnv env() {
        return new HudEnv(Place.SCOREBOARD, true, Place.SCOREBOARD, Place.TRACKER);
    }

    // ---- バニラ ----

    /** バニラのスコアボードの 1 行（チームの前後の文字を付けたもの） */
    public static Component vanilla(Component c) {
        if (c == null) return null;
        try {
            if (!Hud.active(Place.SCOREBOARD)) return c;
            return VANILLA.get(c, Hud.stamp(), k -> {
                List<Seg<Style>> out = ScoreLines.line(McText.segs(k), party, names(), env());
                return out == null ? k : McText.join(out);
            });
        } catch (Throwable e) {
            Hud.warn("スコアボード", e);
            return c;
        }
    }

    // ---- Wynntils ----

    /** Wynntils のスコアボード表示の行を訳す。変えなければ同じ list */
    public static List<StyledText> wynntils(List<StyledText> lines) {
        if (lines == null || lines.isEmpty() || !Hud.active(Place.SCOREBOARD)) return lines;
        try {
            List<StyledText> out = new ArrayList<>(lines.size());
            boolean changed = false;
            for (StyledText t : lines) {
                StyledText r = WYNNTILS.get(t, Hud.stamp(), k -> {
                    List<Seg<Style>> segs = ScoreLines.line(McText.segs(k.getComponent()), party, names(), env());
                    return segs == null ? k : StyledText.fromComponent(McText.join(segs));
                });
                if (r == null) r = t;
                changed |= r != t;
                out.add(r);
            }
            return changed ? out : lines;
        } catch (Throwable e) {
            Hud.warn("スコアボード", e);
            return lines;
        }
    }

    /**
     * 訳した行に合わせた枠の幅。英語の行より広い元の幅（見出しの幅）はそのまま残し、訳した行のいちばん広い幅と比べて広い方。
     */
    public static float width(List<StyledText> english, List<StyledText> translated, float oldWidth) {
        Font font = Minecraft.getInstance().font;
        float en = 0, ja = 0;
        for (StyledText t : english) en = Math.max(en, font.width(t.getComponent()));
        for (StyledText t : translated) ja = Math.max(ja, font.width(t.getComponent()));
        float title = oldWidth > en ? oldWidth : 0;
        return Math.max(title, ja);
    }
}
