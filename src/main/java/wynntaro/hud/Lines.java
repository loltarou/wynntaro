package wynntaro.hud;

import wynntaro.text.Shapes;
import wynntaro.text.TipText;
import wynntaro.text.TipText.Seg;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 1 行か、改行（\n）で何行かになった文を、1 行ずつ TipText の行の訳し方（行まるごと → かけらごと）で訳す。
 * 字の形は S で表し、中身は見ない（Minecraft の Style でも、確かめ用の文字列でもよい）。
 * 訳の無かった行は env.missing に渡す（集めるかどうかは env が決める）。
 */
public final class Lines {
    private Lines() {}

    /** 何行かの文を訳す。何も変わらなければ null。 */
    public static <S> List<Seg<S>> translate(List<Seg<S>> segs, TipText.Env<S> env) {
        List<List<Seg<S>>> lines = new ArrayList<>();
        List<S> breaks = new ArrayList<>();
        List<Seg<S>> cur = new ArrayList<>();
        for (Seg<S> s : segs) {
            String t = s.text();
            int from = 0, nl;
            while ((nl = t.indexOf('\n', from)) >= 0) {
                if (nl > from) cur.add(new Seg<>(t.substring(from, nl), s.style()));
                lines.add(cur);
                breaks.add(s.style());
                cur = new ArrayList<>();
                from = nl + 1;
            }
            if (from < t.length()) cur.add(new Seg<>(t.substring(from), s.style()));
        }
        lines.add(cur);
        List<Seg<S>> out = new ArrayList<>();
        boolean changed = false;
        for (int i = 0; i < lines.size(); i++) {
            if (i > 0) out.add(new Seg<>("\n", breaks.get(i - 1)));
            List<Seg<S>> t = one(lines.get(i), env);
            changed |= t != null;
            out.addAll(t != null ? t : lines.get(i));
        }
        return changed ? merge(out) : null;
    }

    /** 1 行を訳す。変わらなければ null（英語があって訳の無かった行は env.missing へ）。 */
    public static <S> List<Seg<S>> one(List<Seg<S>> line, TipText.Env<S> env) {
        if (line.isEmpty()) return null;
        List<Seg<S>> t = TipText.translateLine(line, env);
        if (t == null) {
            String plain = Shapes.lookupForm(plain(line));
            if (Shapes.hasEnglish(plain) && !Shapes.hasJapanese(plain)) env.missing(plain, false);
        }
        return t;
    }

    public static <S> String plain(List<Seg<S>> segs) {
        StringBuilder sb = new StringBuilder();
        for (Seg<S> s : segs) sb.append(s.text());
        return sb.toString();
    }

    /** 同じ形の隣り合うかけらをつなぐ */
    static <S> List<Seg<S>> merge(List<Seg<S>> in) {
        List<Seg<S>> out = new ArrayList<>(in.size());
        for (Seg<S> s : in) {
            if (s.text().isEmpty()) continue;
            if (!out.isEmpty()) {
                Seg<S> last = out.get(out.size() - 1);
                if (Objects.equals(last.style(), s.style())) {
                    out.set(out.size() - 1, new Seg<>(last.text() + s.text(), s.style()));
                    continue;
                }
            }
            out.add(s);
        }
        return out;
    }
}
