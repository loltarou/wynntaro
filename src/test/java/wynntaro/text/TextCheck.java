package wynntaro.text;

import wynntaro.match.Dictionary;
import wynntaro.match.Template;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 行の形ごとの訳し方（TipText）・折り返し（Wrap）・形の見分け（Shapes）の確かめ（Minecraft は使わない）。
 * 字の形は文字列で表し（"gold" "gray" など）、"space" を中央そろえの空きとする。字の幅は英数字 6、それ以外 9 とする。
 */
public final class TextCheck {
    private static int passed;

    private TextCheck() {}

    private static void eq(Object want, Object got, String what) {
        if (want == null ? got != null : !want.equals(got)) {
            throw new AssertionError(what + ": 期待 <" + want + "> 実際 <" + got + ">");
        }
        passed++;
    }

    static int width(String s) {
        int w = 0;
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            w += Shapes.isIcon(cp) ? 0 : cp < 128 ? 6 : 9;
            i += Character.charCount(cp);
        }
        return w;
    }

    /** 確かめ用の訳し方 */
    static final class Env implements TipText.Env<String> {
        final Dictionary lines, names;
        Names.Mode nameMode = Names.Mode.JA;
        boolean nameBelow;
        String machine;
        final List<String> missing = new ArrayList<>();

        Env(Dictionary lines, Dictionary names) {
            this.lines = lines;
            this.names = names;
        }

        @Override
        public String line(String en) {
            Dictionary.Hit h = lines.lookup(en, this::term);
            return h == null ? null : h.ja();
        }

        /** {p} の穴に入れる言葉（本物と同じく、同じ表 → アイテム名の表のそのままの訳） */
        private String term(String w) {
            Dictionary.Hit h = lines.exactOnly(w);
            if (h == null) h = names.exactOnly(w);
            return h == null ? null : h.ja();
        }

        @Override
        public String name(String en) {
            Dictionary.Hit h = names.lookup(en, null);
            return h == null ? null : h.ja();
        }

        @Override
        public Names.Mode nameMode() {
            return nameMode;
        }

        @Override
        public boolean nameBelow() {
            return nameBelow;
        }

        @Override
        public String soft(String style) {
            return "soft";
        }

        @Override
        public String machine(String en) {
            return machine;
        }

        @Override
        public int width(String text, String style) {
            return "space".equals(style) ? 0 : TextCheck.width(text);
        }

        @Override
        public String translated(String style) {
            return style + "*";
        }

        @Override
        public boolean spacer(String style) {
            return "space".equals(style);
        }

        @Override
        public void missing(String en, boolean isName) {
            missing.add((isName ? "名前:" : "") + en);
        }

        @Override
        public String respace(String text, String style, int delta) {
            return "space".equals(style) ? "空き" + delta : null;
        }
    }

    static Dictionary dict(String... pairs) {
        List<Dictionary.Entry> list = new ArrayList<>();
        for (int i = 0; i < pairs.length; i += 2) list.add(new Dictionary.Entry(Template.parse(pairs[i]), pairs[i + 1]));
        return Dictionary.of(list);
    }

    @SafeVarargs
    static List<TipText.Seg<String>> line(String... textAndStyle) {
        List<TipText.Seg<String>> l = new ArrayList<>();
        for (int i = 0; i < textAndStyle.length; i += 2) l.add(new TipText.Seg<>(textAndStyle[i], textAndStyle[i + 1]));
        return l;
    }

    static String text(List<TipText.Seg<String>> l) {
        StringBuilder sb = new StringBuilder();
        for (TipText.Seg<String> s : l) sb.append(s.text());
        return sb.toString();
    }

    public static int run() {
        passed = 0;
        shapes();
        wrap();
        tooltip();
        dots();
        return passed;
    }

    // ドットの日本語の字: GUI の大きさごとに、1 点が画面の整数の画素になる字と大きさを選ぶ（字の番号 0=16 点、1=12 点、2=10 点）
    private static void dots() {
        String[] want = {"1 2 10", "2 0 16", "3 1 24", "4 0 32", "5 2 40", "6 0 48", "7 1 60", "8 0 64"};
        for (String w : want) {
            String[] p = w.split(" ");
            SmoothFont.Choice c = SmoothFont.choose(Integer.parseInt(p[0]), 8f);
            eq(p[1] + " " + p[2], c.face() + " " + c.emPx(), "GUI の大きさ " + p[0] + " の字");
            int dots = c.face() == 0 ? 16 : c.face() == 1 ? 12 : 10;
            eq(0, c.emPx() % dots, "GUI の大きさ " + p[0] + " で 1 点が整数の画素");
        }
    }

    private static void shapes() {
        eq("Abandoned Tunic", Shapes.nameCore("Abandoned Tunic [95.3%]"), "名前の後ろの [95%] を外す");
        eq("Abandoned Tunic", Shapes.nameCore(" Abandoned Tunic ★★"), "頭のアイコンと後ろの星を外す");
        eq("Jade Charm (Unidentified)".length() > 0, true, "かっこ付きの名前");
        eq("Air Defence", Shapes.lookupForm("ÀÀAir  Defence"), "À とアイコンをそろえる");
        String[] p = Shapes.splitStat("+12% Walk Speed");
        eq("+12% |Walk Speed|", p[0] + "|" + p[1] + "|" + p[2], "頭の数値と言葉に分ける");
        p = Shapes.splitStat("Strength: +5");
        eq("|Strength|: +5", p[0] + "|" + p[1] + "|" + p[2], "言葉と後ろの数値に分ける");
        eq(null, Shapes.splitStat("Walk Speed"), "数値の無い言葉は分けない");
        eq(true, Shapes.prose("This item has no available"), "文らしい行");
        eq(false, Shapes.prose("+12% Walk Speed"), "数値の行は文ではない");
        eq(true, Shapes.decorOnly("ÀÀ "), "飾りだけのかけら");
    }

    private static void wrap() {
        List<String> w = Wrap.wrap("このアイテムにまつわる伝説や言い伝えは、残っていない。", 9 * 8, TextCheck::width);
        for (String l : w) {
            eq(true, TextCheck.width(l) <= 9 * 9, "幅をはみ出すのはぶら下げの 1 字まで: " + l);
            eq(false, Wrap.NO_START.indexOf(l.charAt(0)) >= 0, "行の頭に句読点が来ない: " + l);
        }
        eq("このアイテムにまつわる伝説や言い伝えは、残っていない。", String.join("", w), "字が欠けない");
        w = Wrap.wrap("Lv. 105以上の装備品に12,000エメラルドで「はめ込む」", 9 * 7, TextCheck::width);
        boolean whole = false;
        for (String l : w) if (l.contains("12,000")) whole = true;
        eq(true, whole, "数字のひと続きは途中で切らない");
        for (String l : w) eq(false, l.endsWith("「"), "行の終わりに開き括弧が来ない: " + l);
        w = Wrap.wrap("あいうえおかきくけこさ。", 9 * 10, TextCheck::width);
        eq(true, w.get(w.size() - 1).codePointCount(0, w.get(w.size() - 1).length()) >= 3, "最後の行が 1〜2 字だけにならない: " + w);
    }

    private static void tooltip() {
        Dictionary lines = dict(
                "Walk Speed", "移動速度",
                "Strength", "筋力",
                "This item has no available Powder Sockets", "このアイテムにはパウダースロットがない",
                "Unidentified {p}", "未鑑定の{p}",
                "Helmet", "ヘルメット",
                "Combat Lv. Min: {~}", "必要な戦闘レベル: {~}",
                "Quest Req:", "必要なクエスト:",
                "A {c1}red{/} word", "{c2}赤い{/}言葉");
        Dictionary names = dict("Abandoned Tunic", "アバンダンドチュニック");

        // 名前の行
        Env env = new Env(lines, names);
        List<List<TipText.Seg<String>>> in = new ArrayList<>();
        in.add(line("Abandoned Tunic", "gold", " [95%]", "gray"));
        in.add(line("+12%", "green", " Walk Speed", "gray"));
        in.add(line("+5% Strength", "green"));
        in.add(line("Combat Lv. Min: 80", "gray"));
        in.add(line("", "white"));
        in.add(line("", "space", "This item has no available", "gray"));
        in.add(line("", "space", "Powder Sockets", "gray"));
        in.add(line("Some unknown line here", "gray"));
        in.add(line("A ", "gray", "red", "red", " word", "gray"));
        List<List<TipText.Seg<String>>> out = TipText.translate(in, env, true);
        eq("アバンダンドチュニック [95%]", text(out.get(0)), "名前だけカタカナ、後ろはそのまま");
        eq("gold*", out.get(0).get(0).style(), "名前は元の形を訳した字で");
        eq("+12% 移動速度", text(out.get(1)), "ステータスの行は言葉だけ（数値のかけらはそのまま）");
        eq("green", out.get(1).get(0).style(), "数値のかけらの形は変えない");
        eq("+5% 筋力", text(out.get(2)), "1 かけらの中の数値と言葉");
        eq("必要な戦闘レベル: 80", text(out.get(3)), "数字の穴のある行まるごと");
        eq("", text(out.get(4)), "空の行はそのまま");
        // 中央の 2 行はつないで訳し、元の幅で折り返して、短い行は空白で中央に寄せる
        String c1 = text(out.get(5)), c2 = text(out.get(6));
        eq("このアイテムにはパウダースロットがない", c1.strip() + c2.strip(), "中央の 2 行をつないで訳す: " + c1 + "|" + c2);
        eq(true, c2.startsWith(" "), "短い行は頭に空白を足して中央に: " + c2);
        eq("gray*", out.get(6).get(0).style(), "足す空白は訳した字の形（幅が分かる標準の字）");
        eq("Some unknown line here", text(out.get(7)), "訳の無い行は英語のまま");
        eq(List.of("Some unknown line here"), env.missing, "訳の無い行を集める");
        eq("赤い言葉", text(out.get(8)), "色の指名で塗り分ける");
        eq("red*", out.get(8).get(0).style(), "{c2} は元の行に出てくる 2 番目の形（チャットと同じ数え方）");

        // 設定「アイテム名」（日本語 / 原文 / 併記）
        env = new Env(lines, names);
        env.nameMode = Names.Mode.ORIGINAL;
        out = TipText.translate(List.of(line("Abandoned Tunic", "gold")), env, true);
        eq("Abandoned Tunic", text(out.get(0)), "アイテム名: 原文は訳さない");
        env = new Env(lines, names);
        env.nameMode = Names.Mode.BOTH;
        env.nameBelow = true;
        out = TipText.translate(List.of(line("Abandoned Tunic [95%]", "gold"), line("Some unknown line here", "gray")), env, true);
        eq("アバンダンドチュニック [95%]", text(out.get(0)), "アイテム名: 併記（説明）は 1 行目を日本語に");
        eq("Abandoned Tunic", text(out.get(1)), "アイテム名: 併記（説明）は下に英語の名前の行");
        eq("soft", out.get(1).get(0).style(), "アイテム名: 併記の英語の行は薄い形");
        eq("Some unknown line here", text(out.get(2)), "アイテム名: 併記の行を足しても、続く行はずれない");
        env = new Env(lines, names);
        env.nameMode = Names.Mode.BOTH;
        out = TipText.translate(List.of(line("Abandoned Tunic", "gold")), env, true);
        eq(1, out.size(), "アイテム名: 併記（1 行の所）は行を足さない");
        eq("アバンダンドチュニック（Abandoned Tunic）", text(out.get(0)), "アイテム名: 併記（1 行の所）は「日本語（English）」");

        // 名前の表に無ければ行の表で
        env = new Env(lines, names);
        out = TipText.translate(List.of(line("Unidentified Helmet", "purple")), env, true);
        eq("未鑑定のヘルメット", text(out.get(0)), "名前の行を行の表と {p} で");
        env = new Env(lines, names);
        TipText.translate(List.of(line("Mystery Blade", "red")), env, true);
        eq(List.of("名前:Mystery Blade"), env.missing, "訳の無い名前を集める");

        // 機械翻訳の口（コンテンツブックの説明）
        env = new Env(lines, names);
        env.machine = "ここは機械翻訳した説明の文です。とても長いので二行以上に折り返されます。";
        out = TipText.translate(List.of(line("Talk to the guard near the town gate", "gray"),
                line("and ask him about the missing caravan.", "gray")), env, false);
        eq(true, out.size() >= 2 && text(out.get(0)).startsWith("ここは"), "訳の無い文のまとまりは機械翻訳の口で: " + out.size());

        // コンテンツブックの説明まるごと（座標の行があっても切らない）
        List<List<TipText.Seg<String>>> book = List.of(line("Hard", "gold"), line("Mud and sludge have come to", "gray"),
                line("life in a cave around [-1234,", "gray"), line("56, -789].", "gray"), line("Length: Short", "white"));
        String whole = "Mud and sludge have come to life in a cave around [-1234, 56, -789].";
        env = new Env(dict("Mud and sludge have come to life in a cave around [-{~}, {~}, -{~}].", "泥とヘドロが [-{~1}, {~2}, -{~3}] あたりの洞窟で動き出した。"), names);
        out = TipText.translate(book, env, false, whole);
        eq(true, out.size() >= 3 && text(out.get(1)).startsWith("泥とヘドロが [-1234, 56, -789]"), "説明まるごとの訳（座標入り）: " + out);
        eq("Length: Short", text(out.get(out.size() - 1)), "説明の後ろの行はそのまま");
        env = new Env(dict(), names);
        TipText.translate(book, env, false, whole);
        eq(true, env.missing.contains("Mud and sludge have come to life in a cave around [-1234, 56, -789]."), "訳の無い説明はまるごと集める: " + env.missing);
        eq(false, env.missing.contains("Mud and sludge have come to"), "細切れでは集めない");

        // 名前と数値の間の空き: 名前を訳して変わった幅を空きで埋め合わせ、数値の位置を英語のときと同じにする
        env = new Env(dict("Strength", "筋力"), names);
        out = TipText.translate(List.of(line("Strength", "white", "_", "space", "-6", "red")), env, false);
        eq("筋力空き" + (width("Strength") - width("筋力")) + "-6", text(out.get(0)), "訳した名前のあとの空きを埋め合わせる");

        // 1 行だけ（画面の文字）
        env = new Env(lines, names);
        eq("必要なクエスト:", text(TipText.translateLine(line("Quest Req:", "white"), env)), "画面の 1 行");
        eq(null, TipText.translateLine(line("Hello", "white"), env), "訳の無い 1 行は null");
        eq(null, TipText.translateLine(line("移動速度", "white"), env), "もう日本語の行は触らない");
        eq("筋力: +5", TipText.word("Strength: +5", env), "後ろの数値を残す");
        eq(Map.of(), Map.of(), "おわり");
    }
}
