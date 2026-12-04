package wynntaro.hud;

import wynntaro.dialogue.ActionBar;
import wynntaro.text.TipText;
import wynntaro.text.TipText.Seg;

import java.util.ArrayList;
import java.util.List;

/**
 * アクションバーの、会話の枠ではないふつうの文字（段 5）。字の形は S で表す（Minecraft は使わない）。
 *
 * Wynncraft のアクションバーは、位置ずらしの字（U+C0000〜U+DFFFF）で横の位置を決めて、いくつかの文字を並べることがある。
 * - 英字が「ふつうの字」（標準の字・language/… の字）でないフォントで書かれているときは、位置と高さを焼き込んだ画面
 *   （/class の選択画面など）なので、まるごと訳さない。
 * - ふつうの字のひと続き（位置ずらしの字で区切られた所）ごとに、行の訳し方で訳す。
 *   位置ずらしの字があるバーでは、訳して幅が変わった分を、すぐ後ろに位置ずらしの字を足して埋める（後ろの文字の位置を変えない）。
 */
public final class BarRuns {
    /** 訳し方に、字のフォントの名前と位置ずらしの字の形を足したもの */
    public interface Env<S> extends TipText.Env<S> {
        /** フォントの場所（名前空間を除いた path。標準の字は "default"。無ければ ""） */
        String font(S style);

        /** 位置ずらしの字に使う形 */
        S shiftStyle();
    }

    private BarRuns() {}

    /** ふつうの字のフォントか */
    public static boolean plainFont(String path) {
        return path == null || path.isEmpty() || path.equals("default") || path.equals("uniform") || path.startsWith("language/");
    }

    /**
     * タイトル・サブタイトル・ボスバー: 位置を焼き込んだ字（英字がふつうでないフォントで 2 字以上）なら訳さず null、
     * そうでなければ何行かの文として訳す（Lines.translate）。変わらなければ null。
     */
    public static <S> List<Seg<S>> lines(List<Seg<S>> segs, Env<S> env) {
        if (baked(split(segs), env)) return null;
        return Lines.translate(segs, env);
    }

    /** 位置ずらしの字を別のかけらに分ける */
    private static <S> List<Seg<S>> split(List<Seg<S>> segs) {
        List<Seg<S>> parts = new ArrayList<>();
        for (Seg<S> s : segs) {
            String t = s.text();
            int i = 0;
            while (i < t.length()) {
                boolean sh = ActionBar.isShift(t.codePointAt(i));
                int j = i;
                while (j < t.length() && ActionBar.isShift(t.codePointAt(j)) == sh) j += Character.charCount(t.codePointAt(j));
                parts.add(new Seg<>(t.substring(i, j), s.style()));
                i = j;
            }
        }
        return parts;
    }

    /** 英字がふつうでないフォントにあれば、位置を焼き込んだ画面 */
    private static <S> boolean baked(List<Seg<S>> parts, Env<S> env) {
        for (Seg<S> p : parts) {
            if (!plainFont(env.font(p.style())) && letters(p.text()) >= 2) return true;
        }
        return false;
    }

    /** 訳す。変わらなければ null（位置を焼き込んだ画面・訳の無い文も null）。 */
    public static <S> List<Seg<S>> translate(List<Seg<S>> segs, Env<S> env) {
        List<Seg<S>> parts = split(segs);
        boolean anyShift = false;
        for (Seg<S> p : parts) anyShift |= isShiftSeg(p);
        if (baked(parts, env)) return null;
        List<Seg<S>> out = new ArrayList<>();
        boolean changed = false;
        int i = 0;
        while (i < parts.size()) {
            if (isShiftSeg(parts.get(i))) {
                out.add(parts.get(i));
                i++;
                continue;
            }
            int j = i;
            while (j < parts.size() && !isShiftSeg(parts.get(j))) j++;
            List<Seg<S>> run = parts.subList(i, j);
            List<Seg<S>> t = Lines.one(new ArrayList<>(run), env);
            if (t == null) {
                out.addAll(run);
            } else {
                changed = true;
                out.addAll(t);
                if (anyShift) {
                    int d = width(run, env) - width(t, env);
                    if (d != 0) out.add(new Seg<>(ActionBar.shiftChars(d), env.shiftStyle()));
                }
            }
            i = j;
        }
        return changed ? Lines.merge(out) : null;
    }

    private static <S> boolean isShiftSeg(Seg<S> s) {
        return !s.text().isEmpty() && ActionBar.isShift(s.text().codePointAt(0));
    }

    private static int letters(String s) {
        int n = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z')) n++;
        }
        return n;
    }

    static <S> int width(List<Seg<S>> segs, TipText.Env<S> env) {
        int w = 0;
        for (Seg<S> s : segs) w += env.width(s.text(), s.style());
        return w;
    }
}
