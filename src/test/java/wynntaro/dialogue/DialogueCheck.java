package wynntaro.dialogue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import wynntaro.Place;
import wynntaro.Translations;
import wynntaro.machine.Engine;
import wynntaro.match.Template;
import wynntaro.text.TipText.Seg;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 会話の枠（段 3）の確かめ: 前方一致の当て方・英語が出た割合だけ出す・フォント定義の計算・位置ずらしの計算し直し・
 * 押し出しとスクロール・アクションバーの読み分け・本物の会話の訳ファイル。Minecraft は使わない（字の形は文字列で表す）。
 */
public final class DialogueCheck {
    private static int passed;

    private DialogueCheck() {}

    private static void eq(Object want, Object got, String what) {
        if (want == null ? got != null : !want.equals(got)) {
            throw new AssertionError(what + ": 期待 <" + want + "> 実際 <" + got + ">");
        }
        passed++;
    }

    public static int run() throws Exception {
        passed = 0;
        norm();
        book();
        wild();
        ratio();
        layout();
        actionBar();
        shifts();
        scroll();
        state();
        widthAndHistory();
        bookReload();
        settingsFile();
        real();
        return passed;
    }

    private static Translations.DialogueLine line(String sp, String key, String ja, String quest, int order) {
        return new Translations.DialogueLine(sp, Template.parse(key), ja, quest, order);
    }

    private static void norm() {
        eq("hello,¤.youhave#coins...", DialogueNorm.text("Hello, {u}. You have {~} coins…"), "鍵をならす");
        eq("hello,steve_#.youhave#coins...", DialogueNorm.text("Hello, Steve_2.  You have 1,000 coins…"), "英文をならす（名前の中の数字も #。受け口と同じ）");
        eq("it's\"ok\"", DialogueNorm.text("It’s “ok”"), "引用符をそろえる");
        eq("farmercevalus", DialogueNorm.speaker("Farmer  Cevalus"), "話し手をならす");
        eq("Steve_2", DialogueNorm.recover("steve_#", "Hello, Steve_2. You"), "名前を元の書き方に（数字も戻す）");
        eq("Old Man", DialogueNorm.recover("oldman", "I am Old Man here"), "空白の入った名前も戻す");
        eq(List.of("1,000", "5"), DialogueNorm.numbers("pay 1,000 then 5"), "数字を拾う");
    }

    private static DialogueBook sample() {
        return new DialogueBook(List.of(
                line("tasim", "hello,{p}.welcometowynn.", "やあ、{p}。ウィンへようこそ。", "King's Recruit", 0),
                line("tasim", "gotothecastle.", "城へ行け。", "King's Recruit", 1),
                line("tasim", "gotothecave.", "洞窟へ行け。", "King's Recruit", 2),
                line("tasim", "bringme{~}wheat.", "小麦を {~} 束持ってこい。", "King's Recruit", 3),
                line("", "theskyisfalling!", "空が落ちてくる！", "Other", 0),
                line("guard", "gotothecastle.", "城へ行け！（衛兵）", "Guard Quest", 0),
                line("guard", "gotothecave.", "洞窟へ行け！（衛兵）", "Guard Quest", 1)));
    }

    private static void book() {
        DialogueBook b = sample();
        eq(7, b.size(), "会話の本の文の数");
        Map<String, String> terms = Map.of("Ragni", "ラグニ");
        // 書き出しで当てる（話し手は大文字・空白が違ってもよい）
        DialogueBook.Hit h = b.find("Tasim", "Bring me", terms::get);
        eq("小麦を  束持ってこい。", h.full(), "数字がまだ出ていない文は数字の所を空ける");
        eq(false, h.complete(), "打ち途中");
        h = b.find("Tasim", "Bring me 12 wheat.", terms::get);
        eq("小麦を 12 束持ってこい。", h.full(), "数字を埋める");
        eq(true, h.complete(), "打ち終わり");
        // 名前の入る所: 用語表にあれば日本語、無ければ元の書き方
        h = b.find("Tasim", "Hello, Ragni. Welcome to Wynn.", terms::get);
        eq("やあ、ラグニ。ウィンへようこそ。", h.full(), "名前（用語表）");
        h = b.find("Tasim", "Hello, Steve_2. Welcome to Wynn.", terms::get);
        eq("やあ、Steve_2。ウィンへようこそ。", h.full(), "名前（プレイヤー）");
        h = b.find("Tasim", "Hello, Ste", terms::get);
        eq(true, h != null && !h.complete(), "名前の途中でも当たる");
        // 候補が 2 つ（訳が違う）: さっき当てた文の次を先に疑う
        DialogueBook fresh = sample();
        eq(null, fresh.find("Tasim", "Go to the ca", null), "決まらなければ当てない");
        fresh.find("Tasim", "Go to the castle.", null);   // 1 番目を当てた
        h = fresh.find("Tasim", "Go to the ca", null);
        eq("城へ行け。", h.entry().ja(), "さっき当てた文そのものを先に");
        DialogueBook next = sample();
        next.find("Tasim", "Hello, Steve. Welcome to Wynn.", null);   // 0 番目
        h = next.find("Tasim", "Go to the ca", null);
        eq("城へ行け。", h.entry().ja(), "クエストの次の文を先に");
        // 話し手が違えば違う訳
        eq("城へ行け！（衛兵）", sample().find("Guard", "Go to the castle.", null).full(), "話し手で分ける");
        // 話し手の名前が付いていない文
        eq("空が落ちてくる！", sample().find("Old Man", "The sky is falling!", null).full(), "話し手なしの文も探す");
        eq(null, sample().find("Tasim", "Go", null), "4 字に満たないうちは当てない");
        eq(null, sample().find("Tasim", "Nothing like this", null), "無い文");
        eq(2, sample().find("Tasim", "Go to the cave.", null).entry().indexInQuest(), "クエストの中の何番目");
    }

    /** 名前の入る所のある文（とくに頭が {p} の文）の前方一致 */
    private static void wild() {
        List<Translations.DialogueLine> ls = new ArrayList<>(List.of(
                line("", "theskyisfalling!", "空が落ちてくる！", "Other", 0),
                line("", "{p},welcometothecity.", "{p}、町へようこそ。", "Other", 1),
                line("", "{p}?whatareyoudoinghere?", "{p}？ ここで何を？", "Other", 2),
                line("", "{p}!", "{p}！", "Other", 3),
                line("tasim", "hello,{p}.bringme{~}wheat.", "やあ、{p}。小麦を {~} 束持ってこい。", "King's Recruit", 0)));
        // 頭が {p} の文をたくさん（どんな文にも当たると、話し手なしの文が決まらなくなる）
        for (int i = 0; i < 600; i++) ls.add(line("", "{p},line" + i + "isabouttostart.", "{p}、" + i, "Many", i));
        DialogueBook b = new DialogueBook(ls);
        DialogueBook.Hit h = b.find("Old Man", "The sky is fal", null);
        eq("空が落ちてくる！", h == null ? null : h.entry().ja(), "頭が {p} の文がたくさんあっても、書き出しの途中で当たる");
        h = b.find("Old Man", "Steve_2, welcome to", null);
        eq("{p}、町へようこそ。", h == null ? null : h.entry().ja(), "頭が {p} の文も名前の後ろで当てる");
        eq("Steve_2、町へようこそ。", b.find("Old Man", "Steve_2, welcome to the city.", null).full(), "打ち終わりは名前を埋める");
        h = b.find("Old Man", "Alex? What are", null);
        eq("{p}？ ここで何を？", h == null ? null : h.entry().ja(), "名前の後ろの固定部分が短くても当てる");
        eq(null, b.find("Old Man", "Nothing like this at all", null), "無い文は当てない（名前に見えても）");
        eq(null, b.find("Old Man", "Steve", null), "名前しか出ていないうちは頭が {p} の文に決めない");

        String[] parts = "hello,¤.welcome".split("¤", -1);
        eq(true, DialogueBook.prefix(parts, "hel"), "頭の固定部分の途中");
        eq(true, DialogueBook.prefix(parts, "hello,ste"), "名前の途中");
        eq(true, DialogueBook.prefix(parts, "hello,steve.wel"), "最後の固定部分の途中");
        eq(true, DialogueBook.prefix(parts, "hello,mr.smith.welcome"), "名前の中に固定部分と同じ字があっても");
        eq(false, DialogueBook.prefix(parts, "hello,steve.xyz"), "固定部分が違えば当てない");
        eq(false, DialogueBook.prefix(parts, "hello,steve.welcomeback"), "鍵より長ければ当てない");
        eq(false, DialogueBook.prefix(parts, "hello,thisisaverylongnamethatcannotbeaname"), "名前が長すぎれば当てない");
        eq(false, DialogueBook.prefix(parts, "hello,howareyou?"), "名前らしくない字が入れば当てない");
        String[] head = "¤,welcome".split("¤", -1);
        eq(true, DialogueBook.prefix(head, "steve,wel"), "頭が名前: 名前の後ろが出ていれば当てる");
        eq(false, DialogueBook.prefix(head, "thisisnotit"), "頭が名前: 名前しか出ていないうちは当てない");
        eq(false, DialogueBook.prefix(head, "theskyisfalling!"), "頭が名前: 固定部分が無ければ当てない");

        // 名前の中の数字は {~} に入れない
        h = b.find("Tasim", "Hello, Steve_2. Bring me 12 wheat.", null);
        eq("やあ、Steve_2。小麦を 12 束持ってこい。", h.full(), "名前の中の数字を飛ばして数字を埋める");
        h = b.find("Tasim", "Hello, Steve_2. Bring me 12", null);
        eq(true, h.full().contains("を 12 束"), "打ち途中でも名前の中の数字を飛ばす: " + h.full());
        h = b.find("Tasim", "Hello, Bob. Bring me 3 wheat.", null);
        eq("やあ、Bob。小麦を 3 束持ってこい。", h.full(), "名前に数字が無いとき");
    }

    private static void ratio() {
        DialogueBook b = sample();
        // 「gotothecastle.」は 14 字。「gotothecas」の 10 字が出たら 10/14
        eq(null, b.find("Guard", "Go to t", null), "castle と cave のどちらか決まらないうちは当てない");
        DialogueBook.Hit h = sample().find("Guard", "Go to the cas", null);
        eq(10.0 / 14, h.ratio(), "出た割合");
        eq(false, h.complete(), "まだ打ち途中");
        eq("城へ行け！（衛", h.shown(), "割合だけ出す（9 字の 71% → 7 字）");
        eq("城へ行け！（衛兵）", h.full(), "全部の訳も持っている");
        eq("あ", DialogueBook.part("あいうえお", 0.0), "1 字は出す");
        eq("あいうえお", DialogueBook.part("あいうえお", 1.0), "全部");
        eq("あいう", DialogueBook.part("あいうえお", 0.5), "半分は切り上げ");
        eq("😀a", DialogueBook.part("😀abc", 0.5), "サロゲートの字も 1 字として数える");
    }

    private static void layout() throws Exception {
        Layout l = Layout.get();
        eq(5, l.body.length, "本文の行のフォントの数（パックから）");
        eq(34f, l.body[0], "body_0 の上端");
        eq(-14f, l.body[4], "body_4 の上端");
        eq(5, l.lineCount(12), "行の間 12 で 5 行");
        eq(6, l.lineCount(10), "行の間 10 で 6 行");
        eq(7, l.lineCount(8), "行の間 8 で 7 行");
        eq(-26f, l.lineShift(0, 1, 12), "行 0 のずらし = 1 + 7 − 34");
        eq(-14f, l.lineShift(1, 1, 12), "行 1 は 12 下");
        eq(22f, l.lineShift(4, 1, 12), "行 4");
        eq(-24f, l.lineShift(0, 3, 12), "上下の位置を 2 下げる");
        eq(-102f, l.choiceShift(0, 1), "選択肢 0 のずらし = 1 + 7 − 110");
        eq(1f, l.plainShift(1), "ふつうの高さ");
        // jar に入れるフォント定義が、同じ式の既定の値になっているか（道具と mod の式が食い違っていないか）
        for (int k = 0; k < l.maxLines; k++) {
            eq(l.lineShift(k, l.defaultBase, l.defaultGap), shiftOf("line_" + k), "line_" + k + ".json のずらし");
        }
        for (int n = 0; n < l.choice.length; n++) {
            eq(l.choiceShift(n, l.defaultBase), shiftOf("choice_" + n), "choice_" + n + ".json のずらし");
        }
        eq(l.plainShift(l.defaultBase), shiftOf("plain"), "plain.json のずらし");
        // 定義が読めないときの式も同じ
        Layout parsed = Layout.parse(JsonParser.parseString("""
                {"standardTop":7,"body":[30,20,10],"choice":[100],"maxLines":8,"defaults":{"size":9,"base":0,"gap":10}}"""));
        eq(3, parsed.lineCount(10), "高さ 30 の場所に行の間 10 で 3 行");
        eq(-23f, parsed.lineShift(0, 0, 10), "道具の式と同じ");
    }

    private static float shiftOf(String name) throws Exception {
        try (InputStream in = DialogueCheck.class.getResourceAsStream("/assets/wynntaro/font/dialogue/" + name + ".json")) {
            if (in == null) throw new AssertionError(name + ".json が jar の中にありません");
            JsonObject o = JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
            JsonObject p = o.getAsJsonArray("providers").get(0).getAsJsonObject();
            eq("wynntaro:mplus1p-regular.ttf", p.get("file").getAsString(), name + " のフォントの場所");
            return p.getAsJsonArray("shift").get(1).getAsFloat();
        }
    }

    // ---- アクションバー（字の形は「名前空間:場所」の文字列で表す） ----

    static final String BODY0 = "minecraft:hud/dialogue/text/wynncraft/body_0";
    static final String BODY1 = "minecraft:hud/dialogue/text/wynncraft/body_1";
    static final String ICON1 = "minecraft:hud/dialogue/text/common/body_1";
    static final String CHOICE0 = "minecraft:hud/dialogue/text/wynncraft/choice_0";
    static final String NAME = "minecraft:hud/dialogue/text/nameplate";
    static final String CONTROL = "minecraft:hud/dialogue/text/control";
    static final String FRAME = "minecraft:hud/dialogue/style/default/frame";

    /** 英字は 1 字 6、日本語のフォント（wynntaro:）は 1 字 8.6（小数）、位置ずらしの字はその差 */
    static final ActionBar.Env<String> ENV = new ActionBar.Env<>() {
        @Override
        public String font(String s) {
            return s == null ? "" : s.substring(s.indexOf(':') + 1);
        }

        @Override
        public float width(String text, String s) {
            float w = 0;
            for (int i = 0; i < text.length(); ) {
                int cp = text.codePointAt(i);
                i += Character.charCount(cp);
                if (ActionBar.isShift(cp)) w += cp - ActionBar.SHIFT_CENTER;
                else w += s != null && s.startsWith("wynntaro:") ? 8.6f : 6f;
            }
            return w;
        }

        @Override
        public String shiftStyle() {
            return "minecraft:space";
        }
    };

    static String sh(int k) {
        return ActionBar.shiftChars(k);
    }

    /** 会話の枠の例: 名札・本文 2 行（2 行目の頭にアイコン）・選択肢・案内・枠の絵 */
    static List<Seg<String>> sampleBar() {
        List<Seg<String>> s = new ArrayList<>();
        s.add(new Seg<>(sh(-120), FRAME));
        s.add(new Seg<>("Tasim", NAME));
        s.add(new Seg<>(sh(-30) , NAME));
        s.add(new Seg<>("Hello there,", BODY0));            // 12 字 = 72
        s.add(new Seg<>(sh(-72), BODY0));
        s.add(new Seg<>("", ICON1));                  // アイコン 6
        s.add(new Seg<>(" my friend.", BODY1));             // 11 字 = 66
        s.add(new Seg<>(sh(-72), BODY1));
        s.add(new Seg<>("Yes", CHOICE0));                   // 18
        s.add(new Seg<>(sh(10), CHOICE0));
        s.add(new Seg<>("Shift", CONTROL));
        s.add(new Seg<>("F", FRAME));
        return s;
    }

    /** かけらごとの書き始めの位置 */
    static List<Float> positions(List<Seg<String>> segs) {
        List<Float> out = new ArrayList<>();
        float x = 0;
        for (Seg<String> s : segs) {
            out.add(x);
            x += ENV.width(s.text(), s.style());
        }
        out.add(x);
        return out;
    }

    static float posOf(List<Seg<String>> segs, String text, String style) {
        List<Float> p = positions(segs);
        for (int i = 0; i < segs.size(); i++) if (segs.get(i).text().equals(text) && segs.get(i).style().equals(style)) return p.get(i);
        throw new AssertionError("かけらが見つかりません: " + text);
    }

    private static void actionBar() {
        ActionBar.Frame<String> f = ActionBar.read(sampleBar(), ENV);
        eq("Tasim", f.speaker(), "話し手");
        eq("Hello there, my friend.", f.bodyText(), "本文の行をつなぐ（アイコンは入れない）");
        eq(List.of("Yes"), f.choices(), "選択肢");
        eq(true, f.control(), "案内がある（打ち終わっている）");
        eq(false, f.cipher(), "ふつうの字");
        eq(BODY0, f.bodyStyle(), "本文の形");
        eq(72f, f.widestBody(ENV), "いちばん広い本文の行");
        eq(null, ActionBar.read(List.of(new Seg<>("Mana 100/100", "minecraft:default")), ENV), "会話の枠でないものは読まない");
        List<Seg<String>> cipher = new ArrayList<>(sampleBar());
        cipher.add(new Seg<>("secret", "minecraft:hud/dialogue/text/old_fruman/body_2"));
        eq(true, ActionBar.read(cipher, ENV).cipher(), "読めない言葉の字は訳さない印");
        eq("Old Man", ActionBar.clean("OldÀMan"), "名札の飾りの空白");
    }

    private static void shifts() {
        List<Seg<String>> in = sampleBar();
        ActionBar.Frame<String> f = ActionBar.read(in, ENV);
        List<ActionBar.Line<String>> lines = List.of(
                new ActionBar.Line<>("やあ、友よ。", "wynntaro:dialogue/line_0"),
                new ActionBar.Line<>("元気かい？", "wynntaro:dialogue/line_1"),
                new ActionBar.Line<>("ずっと待っていた。", "wynntaro:dialogue/line_2"));
        List<Seg<String>> out = ActionBar.rebuild(f, lines, (en, st, slot) -> en.equals("Yes")
                ? new ActionBar.Line<>("はい", "wynntaro:dialogue/choice_" + slot) : null, ENV);
        // 本文の英字は残らない
        for (Seg<String> s : out) eq(false, s.style().equals(BODY0) && s.text().contains("Hello"), "英語の本文を抜く");
        // 後ろの枠の位置は変わらない（丸めのずれは 0.5 まで）
        float before = posOf(in, "F", FRAME), after = posOf(out, "F", FRAME);
        eq(true, Math.abs(before - after) <= 0.5f, "後ろの枠の位置 " + before + " → " + after);
        eq(true, Math.abs(posOf(in, "Shift", CONTROL) - posOf(out, "Shift", CONTROL)) <= 0.5f, "案内の位置");
        // 日本語の行は、どれも元の本文の行の頭から始まる
        float start = posOf(in, "Hello there,", BODY0);
        for (ActionBar.Line<String> l : lines) {
            float p = posOf(out, l.text(), l.style());
            eq(true, Math.abs(p - start) <= 0.5f, "「" + l.text() + "」の頭 " + p + "（元 " + start + "）");
        }
        // 選択肢はその場で替わり、後ろの位置は保つ
        eq(true, Math.abs(posOf(out, "はい", "wynntaro:dialogue/choice_0") - posOf(in, "Yes", CHOICE0)) <= 0.5f, "選択肢の位置");
        // 本文の中のアイコンも抜く（訳には入らないので）。名札はそのまま
        eq(false, out.stream().anyMatch(s -> s.text().contains("")), "本文の中のアイコンも抜く");
        eq(true, out.stream().anyMatch(s -> s.text().startsWith("Tasim")), "名札はそのまま");
        // 全体の幅も同じ（中央そろえがずれない）
        List<Float> pi = positions(in), po = positions(out);
        eq(true, Math.abs(pi.get(pi.size() - 1) - po.get(po.size() - 1)) <= 0.5f, "全体の幅");
        // 小数の幅が何行続いても、ずれはたまらない
        List<ActionBar.Line<String>> many = new ArrayList<>();
        for (int i = 0; i < 8; i++) many.add(new ActionBar.Line<>("あいうえおかきくけこ".substring(0, 1 + i), "wynntaro:dialogue/line_" + i));
        List<Seg<String>> out2 = ActionBar.rebuild(f, many, null, ENV);
        for (ActionBar.Line<String> l : many) {
            eq(true, Math.abs(posOf(out2, l.text(), l.style()) - start) <= 0.5f, "8 行目まで頭がそろう: " + l.text());
        }
        eq(true, Math.abs(posOf(in, "F", FRAME) - posOf(out2, "F", FRAME)) <= 0.5f, "8 行でも後ろの位置は同じ");
        eq(joined(in), joined(ActionBar.rebuild(f, null, null, ENV)), "何も替えなければそのまま");
        // 位置ずらしの字
        eq(1, sh(4096).codePointCount(0, sh(4096).length()), "4096 は 1 字");
        eq(3, sh(-9000).codePointCount(0, sh(-9000).length()), "4096 を超える分は分ける");
        eq(-9000f, ENV.width(sh(-9000), "minecraft:space"), "分けても同じ幅");
        eq("", sh(0), "0 は字なし");
    }

    private static void scroll() {
        eq(List.of(2, 7), box(DialogueState.window(7, 5, 0)), "いちばん下: 新しい 5 行");
        eq(List.of(1, 6), box(DialogueState.window(7, 5, 1)), "1 行戻す");
        eq(List.of(0, 5), box(DialogueState.window(7, 5, 9)), "戻しすぎてもいちばん上で止まる");
        eq(List.of(0, 3), box(DialogueState.window(3, 5, 0)), "入りきるときは全部");
        eq(List.of(0, 3), box(DialogueState.window(3, 5, 2)), "入りきるときは戻せない");
        List<String> all = List.of("あいう", "えおか", "きく");
        eq(List.of(), DialogueState.reveal(all, 0), "まだ出ていない");
        eq(List.of("あい"), DialogueState.reveal(all, 2), "1 行目の途中");
        eq(List.of("あいう", "え"), DialogueState.reveal(all, 4), "2 行目に入る");
        eq(all, DialogueState.reveal(all, 99), "全部");
        // 押し出し: 字が増えて行が増えると、窓は下へ動く（古い行が上へ消える）
        List<String> six = List.of("1", "2", "3", "4", "5", "6");
        List<String> cur = DialogueState.reveal(six, 6);
        int[] w = DialogueState.window(cur.size(), 5, 0);
        eq(List.of("2", "3", "4", "5", "6"), cur.subList(w[0], w[1]), "6 行目が出ると 1 行目が押し出される");
    }

    private static String joined(List<Seg<String>> segs) {
        StringBuilder sb = new StringBuilder();
        for (Seg<String> s : segs) sb.append(s.text());
        return sb.toString();
    }

    private static List<Integer> box(int[] a) {
        return List.of(a[0], a[1]);
    }

    private static void state() {
        DialogueState st = new DialogueState();
        DialogueState.Sentence a = st.update("Tasim", "Hel", false, 1000);
        eq(a, st.update("Tasim", "Hello th", false, 1100), "続きは同じ文");
        eq("Hello th", a.en, "英語が増える");
        eq(false, st.settle(1400), "まだ打ち終わりでない");
        eq(true, st.settle(1700), "0.5 秒増えなければ打ち終わり");
        eq(true, a.finished, "打ち終わりの印");
        eq(true, st.scroll(true, 3), "上へ戻す");
        eq(true, st.scroll(true, 3), "もう 1 行");
        eq(2, st.offset(), "2 行戻した");
        eq(false, st.scroll(true, 2), "上限で止まる");
        eq(true, st.scroll(false, 3), "下へ");
        DialogueState.Sentence b = st.update("Tasim", "Go", false, 2000);
        eq(true, a != b, "短くなったら次の文");
        eq(0, st.offset(), "次の文でいちばん下に戻る");
        eq(true, st.update("Tasim", "Go", true, 2100).finished, "案内が出たら打ち終わり");
        DialogueState.Sentence c = st.update("Guard", "Go away", false, 2200);
        eq(true, c != b, "話し手が変わったら次の文");
        eq(3, st.history().size(), "履歴に 3 文");
        for (int i = 0; i < 250; i++) st.update("X", "Line number " + (char) ('a' + i % 26) + i, true, 3000 + i);
        eq(DialogueState.HISTORY_MAX, st.history().size(), "履歴は最後の 200 文まで");
        // クエストの推し
        DialogueState q = new DialogueState();
        DialogueState.Sentence h = q.update("Tasim", "Known line", true, 0);
        q.hit(h, "King's Recruit", 4);
        DialogueState.Sentence m = q.update("Tasim", "Unknown line", true, 100);
        q.guessQuest(m, "Tracked");
        eq("King's Recruit", m.quest, "さっき当てた文のクエスト");
        eq(5, m.index, "その次の番号");
        DialogueState r = new DialogueState();
        DialogueState.Sentence n = r.update("Tasim", "Unknown line", true, 0);
        r.guessQuest(n, "Tracked Quest");
        eq("Tracked Quest", n.quest, "当てた文が無ければ追跡中のクエスト");
        // DeepL の訳に置き換える（Google で出していた文だけ）
        DialogueState d = new DialogueState();
        DialogueState.Sentence g = d.update("Tasim", "Bring me five wheat.", true, 0);
        g.ja = "小麦を5つ持ってきて。";
        g.engine = Engine.GOOGLE;
        DialogueState.Sentence fileOne = d.update("Tasim", "Go to the castle.", true, 10);
        fileOne.ja = "城へ行け。";
        List<DialogueState.Sentence> rep = d.replaceMachine(en -> en.startsWith("Bring") || en.startsWith("Go") ? "（DeepL）" + en : null);
        eq(1, rep.size(), "機械翻訳の文だけ置き換える");
        eq(Engine.DEEPL, g.engine, "DeepL の印");
        eq("（DeepL）Bring me five wheat.", g.ja, "訳が替わる");
        eq("城へ行け。", fileOne.ja, "訳ファイルの文はそのまま");
        eq(0, d.replaceMachine(en -> "x").size(), "もう DeepL の文は置き換えない");
        DialogueState.Sentence colored = d.update("Tasim", "Wait here.", true, 20);
        colored.ja = "ここで待て。";
        colored.engine = Engine.GOOGLE;
        d.replaceMachine(en -> "{c1}ここで{/}待っていろ。");
        eq("ここで待っていろ。", colored.ja, "DeepL の訳に置き換えるときも色の印を外す");

        // 止まっただけの打ち終わりは、続きが出たら打ち途中に戻す（訳も頼み直せる）
        DialogueState p = new DialogueState();
        DialogueState.Sentence ps = p.update("Tasim", "Well, let me think", false, 0);
        eq(true, p.settle(DialogueState.SETTLE_MS + 10), "0.5 秒止まって打ち終わり");
        eq(true, ps.needAsk(), "まだ頼んでいない");
        ps.askedEn = ps.en;
        ps.asks++;
        ps.ja = "ええと、考えさせて";
        ps.engine = Engine.GOOGLE;
        eq(false, ps.needAsk(), "同じ英文では頼み直さない");
        eq(ps, p.update("Tasim", "Well, let me think... about it.", false, 700), "続きは同じ文");
        eq(false, ps.finished, "続きが出たら打ち途中に戻す");
        eq(null, ps.ja, "前の英文で頼んだ訳は捨てる");
        eq(true, ps.needAsk(), "英文が変わったら頼み直せる");
        ps.asks = DialogueState.ASK_MAX;
        eq(false, ps.needAsk(), "1 文で頼む回数には上限がある");
        DialogueState.Sentence fin = p.update("Tasim", "Well, let me think... about it.", true, 800);
        eq(true, fin.finished && fin.done, "案内が出たら打ち終わり");
        p.update("Tasim", "Well, let me think... about it. Ok", false, 900);
        eq(true, fin.finished, "会話が終わった（案内が出た）文は戻さない");
    }

    /** 本物の会話の訳ファイル（translations/ja_jp/dialogue.json） */
    private static void real() throws Exception {
        Path realDir = Path.of("translations", "ja_jp");
        if (!Files.exists(realDir.resolve("dialogue.json"))) {
            System.out.println("（translations/ja_jp/dialogue.json が無いので、本物の会話の確かめは飛ばします）");
            return;
        }
        Translations.setDir(realDir);
        long t0 = System.nanoTime();
        Translations.reload();   // 会話の本も、この読み直しのスレッドで作る
        DialogueBook b = DialogueBook.get();
        long ms = (System.nanoTime() - t0) / 1_000_000;   // 読み直しと本づくりを合わせた時間
        eq(Translations.generation(), DialogueBook.builtGeneration(), "本物の訳でも読み直しのスレッドで本を作っておく");
        eq(true, b.size() > 40000, "本物の会話の本（" + b.size() + " 文、" + ms + " ms）");
        DialogueBook.Hit h = b.find("Farmer Cevalus", "Dexterity's a bit of a tricky one.", Translations::term);
        eq(true, h != null && h.entry().ja().startsWith("器用さ"), "書き出しで本物の文を当てる");
        eq(false, h.complete(), "まだ打ち途中");
        eq(true, h.shown().length() < h.full().length(), "割合だけ出す");
        h = b.find("Farmer Cevalus", "Dexterity's a bit of a tricky one. The more of it you've got, the higher the likelihood is that "
                + "your attacks will deal double damage. Neat, right?", Translations::term);
        eq(true, h.complete(), "打ち終わり");
        eq(false, h.full().contains("{"), "印が残らない");
        // まるごとの文は、照合の「詰めた形」でも当たる（選択肢や話し手が分からないとき）
        eq(true, Translations.lookup(Place.DIALOGUE, "Dexterity's a bit of a tricky one. The more of it you've got, the higher the "
                + "likelihood is that your attacks will deal double damage. Neat, right?") != null, "まるごとの文は訳ファイルの照合でも当たる");
        System.out.println("本物の会話の本: " + b.size() + " 文（読み直しと本づくりで " + ms + " ms）");
    }

    /** 打ち進んでも文の中では日本語の行の幅を変えない・履歴の画面の作り直しの見分け */
    private static void widthAndHistory() {
        DialogueState st = new DialogueState();
        DialogueState.Sentence s = st.update("Tasim", "Hel", false, 1000);
        eq(200, DialogueState.lineWidth(s, 200, 40f), "最初は設定の幅（英語の行がまだ狭い）");
        st.update("Tasim", "Hello there, traveller", false, 1100);
        eq(200, DialogueState.lineWidth(s, 200, 260f), "打ち進んで英語の行が広がっても、文の中では幅を変えない");
        eq(260, DialogueState.lineWidth(s, 220, 260f), "設定の幅を変えたら、そのときの英語の行の幅も見て決め直す");
        DialogueState.Sentence wide = new DialogueState().update("Tasim", "Already wide line", false, 0);
        eq(251, DialogueState.lineWidth(wide, 200, 250.2f), "最初から英語の行が広ければ英語の幅（枠の中なのではみ出さない）");
        eq(251, DialogueState.lineWidth(wide, 200, 300f), "そのあとは変えない");

        List<DialogueState.Sentence> h = st.history();
        Object[] k1 = DialogueState.historyKey(h, 300, false);
        eq(true, DialogueState.sameKey(k1, DialogueState.historyKey(st.history(), 300, false)), "何も変わらなければ作り直さない");
        eq(false, DialogueState.sameKey(k1, DialogueState.historyKey(st.history(), 280, false)), "幅が変わったら作り直す");
        eq(false, DialogueState.sameKey(k1, DialogueState.historyKey(st.history(), 300, true)), "原文の表示に変わったら作り直す");
        s.ja = "こんにちは";
        eq(false, DialogueState.sameKey(k1, DialogueState.historyKey(st.history(), 300, false)), "訳が届いたら作り直す");
        Object[] k2 = DialogueState.historyKey(st.history(), 300, false);
        st.update("Other", "Next line", false, 1200);
        eq(false, DialogueState.sameKey(k2, DialogueState.historyKey(st.history(), 300, false)), "文が増えたら作り直す");
        eq(false, DialogueState.sameKey(k2, null), "まだ作っていなければ作る");
    }

    /** 訳ファイルを読み直したら、読み直しのスレッドで会話の本を作っておく（最初の会話で待たせない） */
    private static void bookReload() throws Exception {
        Path dir = Files.createTempDirectory("wynntaro-book");
        try {
            Files.writeString(dir.resolve("dialogue.json"), """
                    { "lines": [ ["Tasim", "Hello there traveller", "こんにちは、旅の人", "Q"] ] }""", StandardCharsets.UTF_8);
            Translations.setDir(dir);
            Translations.reload();
            eq(Translations.generation(), DialogueBook.builtGeneration(), "読み直しのすぐあとに本ができている");
            DialogueBook b = DialogueBook.get();
            eq(1, b.size(), "読み直した訳の本");
            Files.writeString(dir.resolve("dialogue.json"), """
                    { "lines": [ ["Tasim", "Hello there traveller", "こんにちは、旅の人", "Q"],
                                 ["Tasim", "Goodbye now friend", "さようなら", "Q"] ] }""", StandardCharsets.UTF_8);
            Translations.reload();
            eq(Translations.generation(), DialogueBook.builtGeneration(), "もう一度読み直しても、そのスレッドで作り直す");
            eq(2, DialogueBook.get().size(), "新しい本を使う");
        } finally {
            try (var s = Files.walk(dir)) {
                s.sorted(java.util.Comparator.reverseOrder()).forEach(x -> x.toFile().delete());
            }
        }
    }

    /** 読めない設定ファイルは写しを残してから既定の設定で作り直す */
    private static void settingsFile() throws Exception {
        java.lang.reflect.Field cur = wynntaro.Settings.class.getDeclaredField("current");
        java.lang.reflect.Field fl = wynntaro.Settings.class.getDeclaredField("file");
        cur.setAccessible(true);
        fl.setAccessible(true);
        Object keepCur = cur.get(null), keepFile = fl.get(null);
        Path dir = Files.createTempDirectory("wynntaro-settings");
        try {
            Path f = dir.resolve("wynntaro.json");
            Files.writeString(f, "{ \"dialogueWidth\": 250, ", StandardCharsets.UTF_8);
            wynntaro.Settings.load(f);
            eq("{ \"dialogueWidth\": 250, ", Files.readString(dir.resolve("wynntaro.json.bad"), StandardCharsets.UTF_8),
                    "壊れた設定ファイルの写しを残す");
            eq(200, wynntaro.Settings.get().dialogueWidth, "既定の設定で動く");
            eq(true, JsonParser.parseString(Files.readString(f, StandardCharsets.UTF_8)).isJsonObject(), "既定の設定で書き直す");
            Files.writeString(f, "not json at all {", StandardCharsets.UTF_8);
            wynntaro.Settings.load(f);
            eq("not json at all {", Files.readString(dir.resolve("wynntaro.json.bad2"), StandardCharsets.UTF_8),
                    "写しがもうあれば番号を付ける");
            eq("{ \"dialogueWidth\": 250, ", Files.readString(dir.resolve("wynntaro.json.bad"), StandardCharsets.UTF_8),
                    "前の写しは上書きしない");
            Files.writeString(f, "{ \"dialogueWidth\": 250 }", StandardCharsets.UTF_8);
            wynntaro.Settings.load(f);
            eq(250, wynntaro.Settings.get().dialogueWidth, "読める設定ファイルはそのまま使う");
            eq(false, Files.exists(dir.resolve("wynntaro.json.bad3")), "読めるときは写さない");
        } finally {
            cur.set(null, keepCur);
            fl.set(null, keepFile);
            try (var s = Files.walk(dir)) {
                s.sorted(java.util.Comparator.reverseOrder()).forEach(x -> x.toFile().delete());
            }
        }
    }
}
