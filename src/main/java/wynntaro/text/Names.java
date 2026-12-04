package wynntaro.text;

import wynntaro.Settings;
import wynntaro.Translations;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 設定「固有名詞の出し方」（日本語 / 原文 / 併記）に合わせて、訳の中の固有名詞を直す。
 * 英文に出ている名前（terms-names.json の英語）のうち、訳に表どおりのカタカナで出ているものだけを扱う。
 *   日本語: そのまま
 *   原文:   カタカナを英語に戻す（「コルジムに会ってくれ」→「Korzimに会ってくれ」）
 *   併記:   1 つの文の中で最初に出たカタカナの後ろに（英語）を足す（「マクシー（Maxie）、マクシーは…」）
 * 前後がカタカナの所（「スイ」と「スイッチ」など）は名前とみなさない。
 */
public final class Names {
    public enum Mode {
        JA("ja", "日本語"), ORIGINAL("en", "原文"), BOTH("both", "併記");

        public final String id, label;

        Mode(String id, String label) {
            this.id = id;
            this.label = label;
        }

        public static Mode of(String id) {
            for (Mode m : values()) if (m.id.equals(id)) return m;
            return JA;
        }
    }

    /** 併記の（英語）の色（色の指名が使える所だけ）。灰色。色が見分けにくくても括弧で分かる */
    private static final String SOFT = "{c:#A8A8A8}";

    private record Name(String en, String ja) {}

    private record Index(int generation, Map<String, List<Name>> byFirst) {}

    private static volatile Index index = new Index(-1, Map.of());

    private Names() {}

    public static Mode mode() {
        return Mode.of(Settings.get().properNames);
    }

    /** アイテム名の出し方（設定「アイテム名」） */
    public static Mode itemMode() {
        return Mode.of(Settings.get().itemNames);
    }

    /**
     * 1 行しか出せない所のアイテム名: 日本語なら ja、原文なら null（英語のまま）、併記なら「ja（en）」。
     * ja が null（訳が無い）なら null
     */
    public static String item(String en, String ja) {
        if (ja == null || ja.equals(en)) return ja;
        return switch (itemMode()) {
            case JA -> ja;
            case ORIGINAL -> null;
            case BOTH -> ja + "（" + en + "）";
        };
    }

    /** 色の指名が使えない所（会話の枠・履歴）用 */
    public static String apply(String en, String ja) {
        return apply(en, ja, false);
    }

    /** 色の指名（{c:#…}…{/}）が使える所（チャット・説明・追跡・名札）用。併記の（英語）を薄い色にする */
    public static String applyMarked(String en, String ja) {
        return apply(en, ja, true);
    }

    static String apply(String en, String ja, boolean marks) {
        Mode m = mode();
        if (m == Mode.JA || en == null || ja == null || en.isEmpty() || ja.isEmpty()) return ja;
        List<Name> found = find(en);
        if (found.isEmpty()) return ja;
        // 長い名前から当てる（「フルーマの門」の中の「フルーマ」を別に数えない）
        found.sort(Comparator.comparingInt((Name n) -> n.ja.length()).reversed());
        boolean[] used = new boolean[ja.length()];
        List<int[]> edits = new ArrayList<>();      // [始め, 終わり, 名前の番号]
        for (int k = 0; k < found.size(); k++) {
            Name n = found.get(k);
            int from = 0;
            while (true) {
                int at = ja.indexOf(n.ja, from);
                if (at < 0) break;
                int end = at + n.ja.length();
                from = at + 1;
                if (!edge(ja, at - 1) || !edge(ja, end) || overlaps(used, at, end)) continue;
                for (int i = at; i < end; i++) used[i] = true;
                if (m == Mode.BOTH) {
                    String tail = "（" + n.en + "）";
                    if (!ja.startsWith(tail, end) && !ja.startsWith(SOFT + tail, end)) edits.add(new int[]{at, end, k});
                    break;   // 併記は最初の 1 回だけ
                }
                edits.add(new int[]{at, end, k});
            }
        }
        if (edits.isEmpty()) return ja;
        edits.sort(Comparator.comparingInt(e -> e[0]));
        StringBuilder sb = new StringBuilder(ja.length() + 16);
        int pos = 0;
        for (int[] e : edits) {
            Name n = found.get(e[2]);
            sb.append(ja, pos, e[0]);
            if (m == Mode.ORIGINAL) {
                sb.append(n.en);
            } else {
                sb.append(ja, e[0], e[1]);
                String tail = "（" + n.en + "）";
                // 色の指名の中（{c1}…{/} の途中）では色を変えない（{/} で元の色が切れてしまうため）
                if (marks && !insideColor(ja, e[1])) sb.append(SOFT).append(tail).append("{/}");
                else sb.append(tail);
            }
            pos = e[1];
        }
        sb.append(ja, pos, ja.length());
        return sb.toString();
    }

    /** 英文に出ている固有名詞（重なるときは長いほう） */
    static List<Name> find(String en) {
        Map<String, List<Name>> by = index().byFirst();
        List<Name> out = new ArrayList<>();
        if (by.isEmpty()) return out;
        int i = 0, n = en.length();
        while (i < n) {
            char c = en.charAt(i);
            boolean start = Character.isUpperCase(c) && (i == 0 || !Character.isLetterOrDigit(en.charAt(i - 1)));
            if (!start) {
                i++;
                continue;
            }
            int j = i;
            while (j < n && wordChar(en.charAt(j))) j++;
            List<Name> cands = by.get(en.substring(i, j));
            Name hit = null;
            if (cands != null) {
                for (Name cand : cands) {
                    int end = i + cand.en.length();
                    if (en.startsWith(cand.en, i) && (end >= n || !Character.isLetterOrDigit(en.charAt(end)))) {
                        hit = cand;
                        break;
                    }
                }
            }
            if (hit != null) {
                if (!out.contains(hit)) out.add(hit);
                i += hit.en.length();
            } else {
                i = Math.max(j, i + 1);
            }
        }
        return out;
    }

    private static Index index() {
        int g = Translations.generation();
        Index ix = index;
        if (ix.generation() == g) return ix;
        Map<String, List<Name>> by = new HashMap<>();
        for (Map.Entry<String, String> e : Translations.names().entrySet()) {
            String en = e.getKey(), ja = e.getValue();
            if (en.isEmpty() || ja.isEmpty()) continue;
            int j = 0;
            while (j < en.length() && wordChar(en.charAt(j))) j++;
            if (j == 0) continue;
            by.computeIfAbsent(en.substring(0, j), k -> new ArrayList<>()).add(new Name(en, ja));
        }
        // 同じ頭の名前は長いものから試す（「Gavel Province」を「Gavel」より先に）
        for (List<Name> l : by.values()) l.sort(Comparator.comparingInt((Name x) -> x.en.length()).reversed());
        ix = new Index(g, by);
        index = ix;
        return ix;
    }

    private static boolean wordChar(char c) {
        return Character.isLetterOrDigit(c) || c == '\'' || c == '-';
    }

    /** そこが名前の切れ目か（文の端か、カタカナ・長音でない字） */
    private static boolean edge(String s, int i) {
        if (i < 0 || i >= s.length()) return true;
        char c = s.charAt(i);
        return !((c >= 'ァ' && c <= 'ヺ') || c == 'ー');
    }

    private static boolean overlaps(boolean[] used, int a, int b) {
        for (int i = a; i < b; i++) if (used[i]) return true;
        return false;
    }

    /** その位置が {cN}…{/} の色の指名の中か */
    private static boolean insideColor(String s, int pos) {
        int depth = 0;
        for (int i = 0; i < pos; i++) {
            if (s.charAt(i) != '{') continue;
            if (s.startsWith("{/}", i)) depth = Math.max(0, depth - 1);
            else if (s.startsWith("{c", i) && s.indexOf('}', i) > i) depth++;
        }
        return depth > 0;
    }
}
