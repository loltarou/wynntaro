package wynntaro.dialogue;

import wynntaro.text.TipText.Seg;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * アクションバーに描かれた会話の枠を読み分け、本文の行・選択肢だけを日本語に組み直す。
 * 字の形（色・フォント）は S で表し、中身は見ない（Minecraft の Style でも、確かめ用の文字列でもよい）。
 *
 * Wynncraft の会話の枠はアクションバーの 1 行で、フォントで上下の位置を変えて何段にも見せている:
 *   hud/dialogue/text/<種類>/body_N   … 本文の行 N（<種類> wynncraft が英字。common・currency などはアイコン）
 *   hud/dialogue/text/<種類>/choice_N … 選択肢の行 N
 *   hud/dialogue/text/nameplate       … 話し手の名前
 *   hud/dialogue/text/control         … 「Shift で次へ」などの案内
 * 横の位置は「位置ずらしの字」（U+C0000〜U+DFFFF。U+D0000 を中心に、そこからの差が進む幅）で動かしている。
 *
 * 組み直し方: 本文の行の字はすべて抜き、同じ幅の位置ずらしの字に置き換える（後ろの枠・名札・顔の位置は変わらない）。
 * 最初の本文の行があった所に、日本語の行を「書く → 行の頭まで戻る」の繰り返しで置く。選択肢はその場で日本語に替え、
 * 幅の差を後ろの位置ずらしで埋める。字の幅は小数なので、ずれは足し合わせて 1 字ごとに丸め直す（たまらない）。
 */
public final class ActionBar {
    /** 字の種類 */
    public enum Kind { SHIFT, BODY, CHOICE, NAME, CONTROL, OTHER }

    /** 1 かけら。slot は本文・選択肢の行の番号、plain は英字の種類（wynncraft など）の字か */
    public record Piece<S>(String text, S style, Kind kind, int slot, boolean plain, String fontKind) {}

    /** 読み分けた会話の枠 */
    public record Frame<S>(List<Piece<S>> pieces, String speaker, Map<Integer, String> body, List<String> choices,
                           boolean control, boolean cipher) {
        /** 本文の英字の形（色を写すのに使う） */
        public S bodyStyle() {
            for (Piece<S> p : pieces) if (p.kind() == Kind.BODY && p.plain() && !p.text().isBlank()) return p.style();
            return null;
        }

        /** 本文の行の英字の幅のうち、いちばん広いもの */
        public float widestBody(Env<S> env) {
            Map<Integer, Float> w = new TreeMap<>();
            for (Piece<S> p : pieces) if (p.kind() == Kind.BODY && p.plain()) w.merge(p.slot(), env.width(p.text(), p.style()), Float::sum);
            float max = 0;
            for (float v : w.values()) max = Math.max(max, v);
            return max;
        }

        /** 本文の行を空白でつないだもの */
        public String bodyText() {
            StringBuilder sb = new StringBuilder();
            for (String l : body.values()) {
                String t = l.strip();
                if (t.isEmpty()) continue;
                if (sb.length() > 0) sb.append(' ');
                sb.append(t);
            }
            return sb.toString();
        }
    }

    /** 字の形からフォントの名前（minecraft:hud/dialogue/... の : の後ろ）と、字の幅を測るもの */
    public interface Env<S> {
        /** フォントの場所（名前空間を除いた path）。無ければ "" */
        String font(S style);

        /** 字の幅（小数） */
        float width(String text, S style);

        /** 位置ずらしの字に使う形 */
        S shiftStyle();
    }

    /** 選択肢の訳し方: （英文, 元の英字の形, 選択肢の行の番号）→ 日本語の行。訳さないなら null */
    public interface Choices<S> {
        Line<S> apply(String en, S style, int slot);
    }

    /** 日本語の 1 行（形には日本語のフォントが入っている） */
    public record Line<S>(String text, S style) {}

    static final int SHIFT_CENTER = 0xD0000;
    static final int SHIFT_MAX = 4096;
    private static final Pattern BODY = Pattern.compile("hud/dialogue/text/([^/]+)/body_(\\d+)");
    private static final Pattern CHOICE = Pattern.compile("hud/dialogue/text/([^/]+)/choice_(\\d+)");
    /** 英字が入る種類（これ以外の種類の字はアイコンとして扱う） */
    private static final String LETTERS_KIND = "wynncraft";
    /** 読めないようにわざと別の字にしてある言葉の種類（訳すと中身が分かってしまうので訳さない） */
    private static final Pattern CIPHER_KIND = Pattern.compile(".*(fruman|gavellian|ahmsord|corkian|wynnic|ancient).*");

    private ActionBar() {}

    public static boolean isShift(int cp) {
        return cp >= 0xC0000 && cp <= 0xDFFFF;
    }

    /** かけらに分ける（位置ずらしの字は別のかけらに）。会話の枠でなければ null。 */
    public static <S> Frame<S> read(List<Seg<S>> segs, Env<S> env) {
        List<Piece<S>> pieces = new ArrayList<>();
        StringBuilder speaker = new StringBuilder();
        Map<Integer, StringBuilder> body = new TreeMap<>();
        Map<Integer, StringBuilder> choices = new TreeMap<>();
        boolean control = false, cipher = false, any = false;
        int lastChoiceSlot = -1;
        for (Seg<S> s : segs) {
            String font = env.font(s.style());
            Kind kind = Kind.OTHER;
            int slot = -1;
            String fontKind = "";
            Matcher m;
            if ((m = BODY.matcher(font)).find()) {
                kind = Kind.BODY;
                fontKind = m.group(1);
                slot = Integer.parseInt(m.group(2));
            } else if ((m = CHOICE.matcher(font)).find()) {
                kind = Kind.CHOICE;
                fontKind = m.group(1);
                slot = Integer.parseInt(m.group(2));
            } else if (font.endsWith("hud/dialogue/text/nameplate")) {
                kind = Kind.NAME;
            } else if (font.endsWith("hud/dialogue/text/control")) {
                kind = Kind.CONTROL;
            }
            boolean plain = fontKind.equals(LETTERS_KIND);
            String t = s.text();
            int i = 0;
            while (i < t.length()) {
                boolean sh = isShift(t.codePointAt(i));
                int j = i;
                while (j < t.length() && isShift(t.codePointAt(j)) == sh) j += Character.charCount(t.codePointAt(j));
                String part = t.substring(i, j);
                Kind k = sh ? Kind.SHIFT : kind;
                pieces.add(new Piece<>(part, s.style(), k, sh ? -1 : slot, plain, fontKind));
                if (!sh) {
                    switch (kind) {
                        case BODY -> {
                            any = true;
                            if (plain) body.computeIfAbsent(slot, x -> new StringBuilder()).append(part);
                            else if (CIPHER_KIND.matcher(fontKind).matches() && hasLetters(part)) cipher = true;
                        }
                        case CHOICE -> {
                            if (plain) {
                                StringBuilder c = choices.computeIfAbsent(slot, x -> new StringBuilder());
                                c.append(part);
                            }
                            lastChoiceSlot = slot;
                        }
                        case NAME -> speaker.append(part);
                        case CONTROL -> control |= !part.isBlank();
                        default -> {
                        }
                    }
                }
                i = j;
            }
        }
        if (!any) return null;
        Map<Integer, String> bodyText = new TreeMap<>();
        body.forEach((k, v) -> bodyText.put(k, v.toString()));
        List<String> choiceText = new ArrayList<>();
        choices.forEach((k, v) -> choiceText.add(v.toString().strip()));
        return new Frame<>(pieces, clean(speaker.toString()), bodyText, choiceText, control, cipher);
    }

    private static boolean hasLetters(String s) {
        for (int i = 0; i < s.length(); i++) if (Character.isLetter(s.charAt(i)) && s.charAt(i) < 128) return true;
        return false;
    }

    /** 話し手の名前（Wynncraft の名札の字は À などを空白に使うことがあるので、英字以外の飾りを外す） */
    static String clean(String s) {
        return s.replace('À', ' ').replace('‌', ' ').replaceAll("\\s+", " ").strip();
    }

    /**
     * 組み直す。lines は本文の場所に置く日本語の行（null なら本文はそのまま）、
     * choices は（選択肢の英文, 元の英字の形）→ 日本語の行（null の選択肢はそのまま）。
     */
    public static <S> List<Seg<S>> rebuild(Frame<S> frame, List<Line<S>> lines, Choices<S> choices, Env<S> env) {
        List<Seg<S>> out = new ArrayList<>();
        List<Piece<S>> ps = frame.pieces();
        float err = 0;                  // いまの位置 −（元の並びでの位置）
        boolean placed = false;
        int i = 0;
        while (i < ps.size()) {
            Piece<S> p = ps.get(i);
            if (p.kind() == Kind.BODY && lines != null) {
                // 同じ行の続きのかけら（位置ずらしを挟まないもの）をまとめる
                float w = 0;
                int j = i;
                while (j < ps.size() && ps.get(j).kind() == Kind.BODY && ps.get(j).slot() == p.slot()) {
                    w += env.width(ps.get(j).text(), ps.get(j).style());
                    j++;
                }
                float pos = err;   // 行の頭（元の位置 0）からの、いまの位置
                if (!placed) {
                    placed = true;
                    for (Line<S> l : lines) {
                        if (l.text().isEmpty()) continue;
                        out.add(new Seg<>(l.text(), l.style()));
                        pos += env.width(l.text(), l.style());
                        pos += shift(out, -pos, env);   // 行の頭へ戻る
                    }
                }
                pos += shift(out, w - pos, env);         // 元の行の終わりへ
                err = pos - w;
                i = j;
                continue;
            }
            if (p.kind() == Kind.CHOICE && choices != null) {
                int j = i;
                StringBuilder en = new StringBuilder();
                S letterStyle = null;
                float w = 0;
                while (j < ps.size() && ps.get(j).kind() == Kind.CHOICE && ps.get(j).slot() == p.slot()) {
                    Piece<S> q = ps.get(j);
                    if (q.plain()) {
                        en.append(q.text());
                        if (letterStyle == null) letterStyle = q.style();
                    }
                    w += env.width(q.text(), q.style());
                    j++;
                }
                Line<S> ja = hasLetters(en.toString()) ? choices.apply(en.toString().strip(), letterStyle, p.slot()) : null;
                if (ja == null) {
                    for (int k = i; k < j; k++) out.add(new Seg<>(ps.get(k).text(), ps.get(k).style()));
                } else {
                    float pos = err;
                    // アイコン（英字の種類でない字）はそのまま前に置く
                    for (int k = i; k < j; k++) {
                        Piece<S> q = ps.get(k);
                        if (q.plain()) continue;
                        out.add(new Seg<>(q.text(), q.style()));
                        pos += env.width(q.text(), q.style());
                    }
                    // 頭の空白はそのまま残す（字下げ）
                    String s = en.toString();
                    int lead = 0;
                    while (lead < s.length() && s.charAt(lead) == ' ') lead++;
                    if (lead > 0) {
                        String sp = s.substring(0, lead);
                        out.add(new Seg<>(sp, letterStyle));
                        pos += env.width(sp, letterStyle);
                    }
                    out.add(new Seg<>(ja.text(), ja.style()));
                    pos += env.width(ja.text(), ja.style());
                    pos += shift(out, w - pos, env);
                    err = pos - w;
                }
                i = j;
                continue;
            }
            out.add(new Seg<>(p.text(), p.style()));
            i++;
        }
        return merge(out);
    }

    /** 位置ずらしの字を足す（小数は丸める）。実際に動いた幅を返す。 */
    static <S> int shift(List<Seg<S>> out, float want, Env<S> env) {
        int k = Math.round(want);
        if (k == 0) return 0;
        out.add(new Seg<>(shiftChars(k), env.shiftStyle()));
        return k;
    }

    /** 幅 k だけ進める（負なら戻る）位置ずらしの字 */
    public static String shiftChars(int k) {
        StringBuilder sb = new StringBuilder();
        int left = k;
        while (left != 0) {
            int step = Math.max(-SHIFT_MAX, Math.min(SHIFT_MAX, left));
            sb.appendCodePoint(SHIFT_CENTER + step);
            left -= step;
        }
        return sb.toString();
    }

    /** 同じ形の隣り合うかけらをつなぐ */
    private static <S> List<Seg<S>> merge(List<Seg<S>> in) {
        List<Seg<S>> out = new ArrayList<>(in.size());
        for (Seg<S> s : in) {
            if (s.text().isEmpty()) continue;
            if (!out.isEmpty()) {
                Seg<S> last = out.get(out.size() - 1);
                if (java.util.Objects.equals(last.style(), s.style())) {
                    out.set(out.size() - 1, new Seg<>(last.text() + s.text(), s.style()));
                    continue;
                }
            }
            out.add(s);
        }
        return out;
    }
}
