package wynntaro.hud;

import wynntaro.text.TipText;
import wynntaro.text.TipText.Seg;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;

/**
 * スコアボード（右側の欄）の行の訳し方（Minecraft は使わない）。行の数は変えない（1 行ずつ訳す）。
 * 次の行は訳さない: 隊（パーティー）の欄の行（party に入っている行。見出しも仲間の名前も）、プレイヤーの名前の入った行。
 */
public final class ScoreLines {
    private ScoreLines() {}

    /** 訳さない行か。plain は行の文字（書式なし） */
    public static boolean keep(String plain, Set<String> party, Collection<String> namesLower) {
        if (plain == null) return true;
        String p = plain.strip();
        if (party != null && party.contains(p)) return true;
        return Guard.hasName(p, namesLower);
    }

    /** 1 行を訳す。訳さない行・訳の無い行は null */
    public static <S> List<Seg<S>> line(List<Seg<S>> segs, Set<String> party, Collection<String> namesLower, TipText.Env<S> env) {
        if (keep(Lines.plain(segs), party, namesLower)) return null;
        return Lines.one(segs, env);
    }

    /** 何行かを訳す。何も変わらなければ同じ list を返す */
    public static <S> List<List<Seg<S>>> lines(List<List<Seg<S>>> lines, Set<String> party, Collection<String> namesLower,
                                               TipText.Env<S> env) {
        List<List<Seg<S>>> out = new ArrayList<>(lines.size());
        boolean changed = false;
        for (List<Seg<S>> l : lines) {
            List<Seg<S>> t = line(l, party, namesLower, env);
            changed |= t != null;
            out.add(t != null ? t : l);
        }
        return changed ? out : lines;
    }
}
