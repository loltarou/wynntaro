package wynntaro.text;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 何行かの文（アイテムの説明・コンテンツブックの説明・画面の 1 行）を、行の形ごとに訳す。
 * 文字の形（色・字の種類）は S で表し、中身は見ない（Minecraft の Style でも、確かめ用の文字列でもよい）。
 *
 * 1 行目（名前の行）: 後ろの飾り（[95%]・★ など）を外した名前をアイテム名の表で探し、名前の所だけ入れ替える。
 * 2 行目から:
 *   1. 文らしい行が続くときは、つないだまとまり（いちばん長いものから）を探す → 元の幅で折り直す
 *   2. 行まるごと（頭のアイコンなどは外して）を探す
 *   3. 文らしい行のまとまりは、機械翻訳の口があればそれで（コンテンツブックの説明など）
 *   4. 1 かけらずつ探す。数値の付いたかけらは言葉の所だけ訳し、数値はそのまま（「+12% Walk Speed」→「+12% 移動速度」）
 * 中央にそろえてあった行（頭に space の字の空きがある行）は、訳したあとの幅で空白を詰め直して中央に置く。
 */
public final class TipText {
    /** 1 かけら（同じ形の字のひと続き） */
    public record Seg<S>(String text, S style) {}

    /** 訳し方と、字の幅の測り方 */
    public interface Env<S> {
        /** 文・行の訳。無ければ null。{c1}…{/} の色の指名は付いたままでよい */
        String line(String en);

        /** アイテム名の訳。無ければ null */
        default String name(String en) {
            return null;
        }

        /** 名前の行（説明の 1 行目）の出し方（設定「アイテム名」: 日本語 / 原文 / 併記） */
        default Names.Mode nameMode() {
            return Names.Mode.JA;
        }

        /** 併記のとき、英語の名前を日本語の名前の下の行に出すか（説明）。false なら「日本語（English）」と 1 行に */
        default boolean nameBelow() {
            return false;
        }

        /** 併記で足す英語の名前の形（薄い色など） */
        default S soft(S style) {
            return style;
        }

        /** 訳ファイルに無い文のまとまりを機械翻訳で出す口（いま出せる訳。無ければ null） */
        default String machine(String en) {
            return null;
        }

        int width(String text, S style);

        /** 訳した文字に使う形（Wynncraft の字を標準の字に、など） */
        S translated(S style);

        /** 中央そろえのための空き（space の字）か */
        boolean spacer(S style);

        /** 訳の無かった文（集める）。isName はアイテム名 */
        default void missing(String en, boolean isName) {}

        /**
         * 行の途中の空き（名前と数値の間の、幅を決めた見えない字）を delta だけ広げた（負なら縮めた）字。作れなければ null。
         * 名前を訳して幅が変わっても、後ろの数値の位置を英語のときと同じにするため。
         */
        default String respace(String text, S style, int delta) {
            return null;
        }
    }

    private static final Pattern COLOR = Pattern.compile("\\{c(\\d+)\\}|\\{c:#[0-9A-Fa-f]{6}\\}|\\{/\\}");
    private static final int MAX_BLOCK = 8;
    private static final int MIN_WRAP = 80;

    private TipText() {}

    /** 1 行を調べたもの */
    private static final class Line<S> {
        final List<Seg<S>> segs;
        /** 頭の飾り（空き・アイコン）のかけらの数 */
        final int lead;
        final boolean centered;
        /** 探すときの形（飾りの後ろ） */
        final String plain;

        Line(List<Seg<S>> segs, Env<S> env) {
            this.segs = segs;
            int k = 0;
            boolean c = false;
            while (k < segs.size() && (Shapes.decorOnly(segs.get(k).text()) || env.spacer(segs.get(k).style()))) {
                if (env.spacer(segs.get(k).style())) c = true;
                k++;
            }
            lead = k;
            centered = c;
            StringBuilder sb = new StringBuilder();
            for (int i = k; i < segs.size(); i++) sb.append(segs.get(i).text());
            plain = Shapes.lookupForm(sb.toString());
        }

        S textStyle() {
            for (int i = lead; i < segs.size(); i++) if (!segs.get(i).text().isBlank()) return segs.get(i).style();
            return segs.isEmpty() ? null : segs.get(segs.size() - 1).style();
        }

        boolean wanted() {
            return Shapes.hasEnglish(plain) && !Shapes.hasJapanese(plain);
        }
    }

    /** 出す 1 行。centerWidth が 0 以上なら、その幅の文字を中央に置く（頭の空白はあとで足す） */
    private record Out<S>(List<Seg<S>> segs, int centerWidth, S padStyle) {}

    /** 何行かを訳す。何も変わらなければ同じ list を返す。 */
    public static <S> List<List<Seg<S>>> translate(List<List<Seg<S>>> lines, Env<S> env, boolean firstIsName) {
        return translate(lines, env, firstIsName, null);
    }

    /**
     * 何行かを訳す。whole（コンテンツブックの説明など、折り返す前の 1 つの文）が渡され、その文に当たる行のひと続きが
     * 見つかれば、そこは座標などの行があっても切らずに 1 つのまとまりとして訳す・集める（細切れにしない）。
     */
    public static <S> List<List<Seg<S>>> translate(List<List<Seg<S>>> lines, Env<S> env, boolean firstIsName, String whole) {
        List<Line<S>> ls = new ArrayList<>(lines.size());
        for (List<Seg<S>> l : lines) ls.add(new Line<>(l, env));
        int[] forced = whole == null ? null : findBlock(ls, whole);
        List<Out<S>> out = new ArrayList<>();
        boolean changed = false;
        int i = 0;
        if (firstIsName && !ls.isEmpty()) {
            Line<S> first = ls.get(0);
            Names.Mode nm = env.nameMode();
            boolean below = nm == Names.Mode.BOTH && env.nameBelow();
            List<Seg<S>> n = nm == Names.Mode.ORIGINAL ? null : nameLine(first, env, nm == Names.Mode.BOTH && !below);
            out.add(new Out<>(n != null ? n : first.segs, -1, null));
            changed |= n != null;
            if (n != null && below) {
                // 併記: 日本語の名前の下に、英語の名前を薄い色で 1 行
                String en = Shapes.nameCore(first.plain);
                if (en.isEmpty()) en = first.plain.strip();
                out.add(new Out<>(List.of(new Seg<>(en, env.soft(firstStyle(first)))), -1, null));
            }
            i = 1;
        }
        while (i < ls.size()) {
            Line<S> l = ls.get(i);
            if (forced != null && i == forced[0]) {
                // 説明まるごと: 表（空白でつないだ形・改行でつないだ形）→ 機械翻訳。無ければまるごと集めて、英語のまま出す
                int e = forced[1];
                String sp = joined(ls, i, e, " ");
                String ja = env.line(sp);
                if (ja == null && e > i) ja = env.line(joined(ls, i, e, "\n"));
                if (ja == null) ja = env.machine(sp);
                if (ja != null) {
                    block(ls, i, e, ja, env, out);
                    changed = true;
                } else {
                    env.missing(sp, false);
                    for (int k = i; k <= e; k++) out.add(new Out<>(ls.get(k).segs, -1, null));
                }
                i = e + 1;
                continue;
            }
            if (!l.wanted()) {
                out.add(new Out<>(l.segs, -1, null));
                i++;
                continue;
            }
            // 文らしい行のひと続き
            int end = i;
            if (Shapes.prose(l.plain)) {
                while (end + 1 < ls.size() && end + 1 - i < MAX_BLOCK && ls.get(end + 1).wanted()
                        && Shapes.prose(ls.get(end + 1).plain)) end++;
            }
            // 1. つないだまとまり
            boolean done = false;
            for (int e = end; e > i && !done; e--) {
                String ja = env.line(joined(ls, i, e, "\n"));
                if (ja != null) {
                    block(ls, i, e, ja, env, out);
                    i = e + 1;
                    done = true;
                }
            }
            if (done) {
                changed = true;
                continue;
            }
            // 2. 行まるごと
            String ja = env.line(l.plain);
            if (ja != null) {
                out.add(whole(l, ja, env));
                changed = true;
                i++;
                continue;
            }
            // 3. 機械翻訳（文のまとまり）
            if (Shapes.prose(l.plain)) {
                String en = joined(ls, i, end, " ");
                String m = env.machine(en);
                if (m != null) {
                    block(ls, i, end, m, env, out);
                    changed = true;
                    i = end + 1;
                    continue;
                }
                // 4. 1 かけらずつ（文のまとまりは、まとまりで集める）
                env.missing(en, false);
                for (int k = i; k <= end; k++) {
                    List<Seg<S>> p = pieces(ls.get(k), env, null);
                    out.add(new Out<>(p != null ? p : ls.get(k).segs, -1, null));
                    changed |= p != null;
                }
                i = end + 1;
                continue;
            }
            boolean[] left = {false};
            List<Seg<S>> p = pieces(l, env, left);
            if (left[0]) env.missing(l.plain, false);
            out.add(new Out<>(p != null ? p : l.segs, -1, null));
            changed |= p != null;
            i++;
        }
        if (!changed) return lines;
        return finish(out, env);
    }

    /** 1 行だけ（画面の文字など）。何も変わらなければ null。 */
    public static <S> List<Seg<S>> translateLine(List<Seg<S>> segs, Env<S> env) {
        Line<S> l = new Line<>(segs, env);
        if (!l.wanted()) return null;
        String ja = env.line(l.plain);
        if (ja != null) {
            List<Out<S>> out = new ArrayList<>();
            out.add(whole(l, ja, env));
            return finish(out, env).get(0);
        }
        return pieces(l, env, null);
    }

    /** whole に（空白を無視して比べて）ちょうど当たる行のひと続き {始め, 終わり}。無ければ null */
    private static <S> int[] findBlock(List<Line<S>> ls, String whole) {
        String target = Shapes.lookupForm(whole).replaceAll("\\s+", "");
        if (target.isEmpty()) return null;
        for (int i = 0; i < ls.size(); i++) {
            if (!ls.get(i).wanted()) continue;
            StringBuilder acc = new StringBuilder();
            for (int e = i; e < ls.size(); e++) {
                acc.append(ls.get(e).plain.replaceAll("\\s+", ""));
                String a = acc.toString();
                if (a.isEmpty() || !target.startsWith(a)) break;
                if (a.length() == target.length()) return new int[]{i, e};
            }
        }
        return null;
    }

    private static <S> String joined(List<Line<S>> ls, int from, int to, String sep) {
        StringBuilder sb = new StringBuilder();
        for (int k = from; k <= to; k++) {
            if (k > from) sb.append(sep);
            sb.append(ls.get(k).plain);
        }
        return sb.toString();
    }

    // ---- 名前の行 ----

    /** 名前の行の最初の字のある所の形（無ければ最初の形） */
    private static <S> S firstStyle(Line<S> l) {
        for (Seg<S> s : l.segs) if (!s.text().isBlank()) return s.style();
        return l.segs.isEmpty() ? null : l.segs.get(0).style();
    }

    /** 名前の行を訳す。inline なら「日本語（English）」と 1 行に添える（設定「アイテム名」の併記で、1 行しか出せない所） */
    private static <S> List<Seg<S>> nameLine(Line<S> l, Env<S> env, boolean inline) {
        if (!l.wanted()) return null;
        String core = Shapes.nameCore(l.plain);
        String ja = core.isEmpty() ? null : env.name(core);
        if (ja != null && inline) ja = ja + "（" + core + "）";
        if (ja == null) {
            // 名前の表に無ければ、行の表（「Unidentified Helmet」など）で
            String whole = env.line(l.plain);
            if (whole != null && inline) whole = whole + "（" + l.plain.strip() + "）";
            if (whole != null) {
                List<Out<S>> out = new ArrayList<>();
                out.add(whole(l, whole, env));
                return finish(out, env).get(0);
            }
            if (!core.isEmpty()) env.missing(core, true);
            return null;
        }
        // 名前の所だけ入れ替える（前後の飾り・[95%] などは元のまま）
        StringBuilder raw = new StringBuilder();
        for (Seg<S> s : l.segs) raw.append(s.text());
        String norm = Shapes.sameLength(raw.toString()).replaceAll("\\s", " ");
        int a = norm.indexOf(core);
        if (a < 0) a = norm.toLowerCase().indexOf(core.toLowerCase());
        if (a < 0) return null;
        return replaceRange(l.segs, a, a + core.length(), Template.plain(ja), env);
    }

    /** [a, b) の文字を ja にしたかけらの並び（ja の形は a の所の形を訳した字に） */
    private static <S> List<Seg<S>> replaceRange(List<Seg<S>> segs, int a, int b, String ja, Env<S> env) {
        List<Seg<S>> out = new ArrayList<>();
        int pos = 0;
        boolean put = false;
        for (Seg<S> s : segs) {
            String t = s.text();
            int start = pos, end = pos + t.length();
            pos = end;
            if (end <= a || start >= b) {
                if (start >= b && !put) {
                    out.add(new Seg<>(ja, env.translated(s.style())));
                    put = true;
                }
                out.add(s);
                continue;
            }
            if (start < a) out.add(new Seg<>(t.substring(0, a - start), s.style()));
            if (!put) {
                out.add(new Seg<>(ja, env.translated(s.style())));
                put = true;
            }
            if (end > b) out.add(new Seg<>(t.substring(b - start), s.style()));
        }
        return out;
    }

    // ---- まとまり・行まるごと ----

    private static <S> void block(List<Line<S>> ls, int from, int to, String ja, Env<S> env, List<Out<S>> out) {
        Line<S> first = ls.get(from);
        S ts = env.translated(first.textStyle());
        int w = MIN_WRAP;
        for (int k = from; k <= to; k++) w = Math.max(w, textWidth(ls.get(k), env));
        List<String> wrapped = Wrap.wrap(Template.plain(ja), w, s -> env.width(s, ts));
        for (int k = 0; k < wrapped.size(); k++) {
            List<Seg<S>> segs = new ArrayList<>();
            if (first.centered) {
                segs.add(new Seg<>(wrapped.get(k), ts));
                out.add(new Out<>(segs, env.width(wrapped.get(k), ts), ts));
            } else {
                if (k == 0) segs.addAll(first.segs.subList(0, first.lead));
                segs.add(new Seg<>(wrapped.get(k), ts));
                out.add(new Out<>(segs, -1, null));
            }
        }
    }

    private static <S> int textWidth(Line<S> l, Env<S> env) {
        int w = 0;
        for (int i = l.lead; i < l.segs.size(); i++) w += env.width(l.segs.get(i).text(), l.segs.get(i).style());
        return w;
    }

    /** 行まるごとを訳した 1 行。{c1}…{/} は元の行の n 番目の形で塗る */
    private static <S> Out<S> whole(Line<S> l, String ja, Env<S> env) {
        S base = env.translated(l.textStyle());
        List<S> styles = new ArrayList<>();
        for (int i = l.lead; i < l.segs.size(); i++) {
            Seg<S> s = l.segs.get(i);
            if (!s.text().isBlank() && !styles.contains(s.style())) styles.add(s.style());
        }
        List<Seg<S>> segs = new ArrayList<>();
        if (!l.centered) segs.addAll(l.segs.subList(0, l.lead));
        Matcher m = COLOR.matcher(ja);
        int last = 0;
        S cur = base;
        int w = 0;
        while (m.find()) {
            if (m.start() > last) {
                String t = ja.substring(last, m.start());
                segs.add(new Seg<>(t, cur));
                w += env.width(t, cur);
            }
            if (m.group(1) != null) {
                int k = Integer.parseInt(m.group(1)) - 1;
                cur = k >= 0 && k < styles.size() ? env.translated(styles.get(k)) : base;
            } else {
                cur = base;   // {/} と、直接の色（形が分からないので元の形のまま）
            }
            last = m.end();
        }
        if (last < ja.length()) {
            String t = ja.substring(last);
            segs.add(new Seg<>(t, cur));
            w += env.width(t, cur);
        }
        return new Out<>(segs, l.centered ? w : -1, base);
    }

    // ---- 1 かけらずつ ----

    /** かけらごとに訳した行。何も変わらなければ null。left[0] は英語のまま残ったかけらがあったか */
    private static <S> List<Seg<S>> pieces(Line<S> l, Env<S> env, boolean[] left) {
        List<Seg<S>> out = new ArrayList<>(l.segs.size());
        boolean changed = false;
        int carry = 0;   // 訳して短くなった幅（長くなったら負）。次の空きで埋め合わせる
        for (int i = 0; i < l.segs.size(); i++) {
            Seg<S> s = l.segs.get(i);
            String t = s.text();
            if (i >= l.lead && carry != 0 && env.spacer(s.style())) {
                String r = env.respace(t, s.style(), carry);
                if (r != null) {
                    out.add(new Seg<>(r, s.style()));
                    carry = 0;
                    changed = true;
                    continue;
                }
            }
            if (i < l.lead || !Shapes.hasEnglish(t)) {
                out.add(s);
                continue;
            }
            int a = 0, b = t.length();
            while (a < b && (Character.isWhitespace(t.charAt(a)) || t.charAt(a) == 0xC0)) a++;
            while (b > a && (Character.isWhitespace(t.charAt(b - 1)) || t.charAt(b - 1) == 0xC0)) b--;
            String ja = word(Shapes.lookupForm(t.substring(a, b)), env);
            if (ja == null) {
                if (left != null) left[0] = true;
                out.add(s);
                continue;
            }
            Seg<S> n = new Seg<>(t.substring(0, a) + ja + t.substring(b), env.translated(s.style()));
            carry += env.width(t, s.style()) - env.width(n.text(), n.style());
            out.add(n);
            changed = true;
        }
        return changed ? out : null;
    }

    /** かけら 1 つの訳: そのまま → 数値を外した言葉 → 末尾の「:」を外した言葉 */
    static <S> String word(String core, Env<S> env) {
        if (core.isEmpty()) return null;
        String ja = env.line(core);
        if (ja != null) return Template.plain(ja);
        String[] p = Shapes.splitStat(core);
        if (p == null) {
            if (core.endsWith(":")) {
                ja = env.line(core.substring(0, core.length() - 1).strip());
                if (ja != null) return Template.plain(ja) + ":";
            }
            return null;
        }
        ja = env.line(p[1]);
        if (ja == null && p[1].endsWith(":")) {
            ja = env.line(p[1].substring(0, p[1].length() - 1).strip());
            if (ja != null) ja = ja + ":";
        }
        if (ja == null) return null;
        return p[0] + Template.plain(ja) + p[2];
    }

    // ---- 仕上げ: 中央の行に頭の空白を足す ----

    private static <S> List<List<Seg<S>>> finish(List<Out<S>> out, Env<S> env) {
        int w = 0;
        for (Out<S> o : out) {
            int ow = o.centerWidth() >= 0 ? o.centerWidth() : 0;
            if (o.centerWidth() < 0) for (Seg<S> s : o.segs()) ow += env.width(s.text(), s.style());
            w = Math.max(w, ow);
        }
        List<List<Seg<S>>> res = new ArrayList<>(out.size());
        for (Out<S> o : out) {
            if (o.centerWidth() < 0) {
                res.add(o.segs());
                continue;
            }
            int space = Math.max(1, env.width(" ", o.padStyle()));
            int n = Math.max(0, Math.round((w - o.centerWidth()) / 2f / space));
            List<Seg<S>> segs = new ArrayList<>();
            if (n > 0) segs.add(new Seg<>(" ".repeat(n), o.padStyle()));
            segs.addAll(o.segs());
            res.add(segs);
        }
        return res;
    }

    /** 色の指名などを外すための小物（wynntaro.match.Template に頼らず、ここだけで使う） */
    static final class Template {
        private Template() {}

        static String plain(String ja) {
            return COLOR.matcher(ja).replaceAll("");
        }
    }
}
