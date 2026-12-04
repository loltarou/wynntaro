package wynntaro.hud;

import wynntaro.Place;
import wynntaro.Settings;
import wynntaro.Translations;
import wynntaro.dialogue.ActionBar;
import wynntaro.match.Dictionary;
import wynntaro.match.Template;
import wynntaro.text.Names;
import wynntaro.text.TipText;
import wynntaro.text.TipText.Seg;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * 段 5 の場所（空中の文字・名札、スコアボード、ボスバー、タイトル、アクションバー、クエストの追跡、持っているアイテム名、地図の目印）の確かめ。
 * Minecraft は使わない。字の形は文字列で表し、字の幅は英数字 6、それ以外 9、位置ずらしの字はその進む幅とする。
 */
public final class HudCheck {
    private static int passed;

    private HudCheck() {}

    private static void eq(Object want, Object got, String what) {
        if (want == null ? got != null : !want.equals(got)) {
            throw new AssertionError(what + ": 期待 <" + want + "> 実際 <" + got + ">");
        }
        passed++;
    }

    static int width(String s, String style) {
        int w = 0;
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            if (ActionBar.isShift(cp)) w += cp - 0xD0000;
            else if (cp >= 0xE000 && cp <= 0xF8FF) w += 0;
            else w += cp < 128 ? 6 : 9;
            i += Character.charCount(cp);
        }
        return w;
    }

    /** 確かめ用の訳し方。字の形の「hud/…」はフォントの名前として扱う */
    static final class Env implements BarRuns.Env<String> {
        final Dictionary lines, names;
        final List<String> missing = new ArrayList<>();
        String machine;

        Env(Dictionary lines, Dictionary names) {
            this.lines = lines;
            this.names = names;
        }

        @Override
        public String line(String en) {
            Dictionary.Hit h = lines.lookup(en, null);
            return h == null ? null : h.ja();
        }

        @Override
        public String name(String en) {
            Dictionary.Hit h = names.lookup(en, null);
            return h == null ? null : h.ja();
        }

        @Override
        public String machine(String en) {
            return machine;
        }

        @Override
        public int width(String text, String style) {
            return HudCheck.width(text, style);
        }

        @Override
        public String translated(String style) {
            return style.startsWith("hud/") || style.startsWith("language/") ? "default" : style;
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
        public String font(String style) {
            return style.startsWith("hud/") || style.startsWith("language/") || style.equals("space") ? style : "default";
        }

        @Override
        public String shiftStyle() {
            return "space";
        }
    }

    static Dictionary dict(String... pairs) {
        List<Dictionary.Entry> list = new ArrayList<>();
        for (int i = 0; i < pairs.length; i += 2) list.add(new Dictionary.Entry(Template.parse(pairs[i]), pairs[i + 1]));
        return Dictionary.of(list);
    }

    static List<Seg<String>> line(String... textAndStyle) {
        List<Seg<String>> l = new ArrayList<>();
        for (int i = 0; i < textAndStyle.length; i += 2) l.add(new Seg<>(textAndStyle[i], textAndStyle[i + 1]));
        return l;
    }

    static String text(List<Seg<String>> l) {
        StringBuilder sb = new StringBuilder();
        for (Seg<String> s : l) sb.append(s.text());
        return sb.toString();
    }

    public static int run() throws Exception {
        passed = 0;
        guard();
        world();
        rewrite();
        scoreboard();
        bossbarAndTitle();
        actionBar();
        tracker();
        heldName();
        memo();
        files();
        return passed;
    }

    // ---- 名前・戦闘の数字の見分け ----

    private static void guard() {
        List<String> names = List.of("steve_hd", "notch");
        eq(true, Guard.hasName("Notch has joined", names), "一覧の名前が入っている（大文字小文字は見ない）");
        eq(false, Guard.hasName("Notchy Village", names), "言葉の一部だけ同じなのは名前ではない");
        eq(true, Guard.nameLikeWord("Steve_HD"), "_ の入った言葉は名前らしい");
        eq(true, Guard.nameLikeWord("xX1234Xx"), "数字の混ざった言葉は名前らしい");
        eq(true, Guard.nameLikeWord("SteveHD"), "途中に大文字のある言葉は名前らしい");
        eq(false, Guard.nameLikeWord("Merchant"), "ふつうの言葉は名前らしくない");
        eq(false, Guard.nameLikeWord("1234"), "数字だけは名前ではない");
        eq(true, Guard.combat("-1,234 ❤"), "ダメージの数字");
        eq(true, Guard.combat("+120 Combat XP"), "経験値の数字");
        eq(true, Guard.combat("x3"), "連続の数字");
        eq(false, Guard.combat("Ragni Guard"), "名前は戦闘の数字ではない");
        eq(false, Guard.combat("[Lv. 5] Wolf"), "レベル付きの名札は戦闘の数字ではない");
        eq(false, Guard.sendable("Talk to Steve_HD", List.of()), "名前らしい言葉の入った文は送らない");
        eq(false, Guard.sendable("Notch's Shop", names), "一覧の名前の入った文は送らない");
        eq(false, Guard.sendable("-500 ❤", names), "戦闘の数字は送らない");
        eq(true, Guard.sendable("Click to talk", names), "ふつうの文は送る");
    }

    // ---- 空中の文字・名札 ----

    private static void world() {
        List<String> names = List.of("notch");
        eq(Guard.World.TRANSLATE, Guard.world("Merchant\nClick to talk", false, names), "NPC の名札は訳す");
        eq(Guard.World.PLAYER, Guard.world("[VIP] Notch", false, names), "プレイヤーの名前の入った名札は訳さない");
        eq(Guard.World.PLAYER, Guard.world("Guild Master", true, names), "プレイヤーに乗っている文字（プレイヤーの名札）は訳さない");
        eq(Guard.World.COMBAT, Guard.world("-2,345 ✤ -120 ✦", false, names), "ダメージの数字は訳さない");
        eq(Guard.World.COMBAT, Guard.world("+57 XP", false, names), "経験値の数字は訳さない");
        eq(Guard.World.NOTHING, Guard.world("商人", false, names), "日本語（もう訳したもの）は何もしない");

        Env env = new Env(dict("Merchant", "商人", "Click to talk", "クリックで話す", "Ragni", "ラグニ"), dict());
        List<Seg<String>> out = Lines.translate(line("Merchant\n", "yellow", "Click to talk", "gray"), env);
        eq("商人\nクリックで話す", text(out), "何行かの名札は 1 行ずつ訳す");
        eq("yellow", out.get(0).style(), "色は元の行から");
        eq("gray", out.get(out.size() - 1).style(), "2 行目の色も元の行から");
        out = Lines.translate(line("Welcome to ", "gray", "Ragni", "aqua"), env);
        eq("Welcome to ラグニ", text(out), "行まるごとに訳が無ければ、かけらごと（地名）");
        env.missing.clear();
        eq(null, Lines.translate(line("Unknown Sign", "white"), env), "訳の無い名札はそのまま");
        eq(List.of("Unknown Sign"), env.missing, "訳の無い名札は集める口に渡す");
    }

    // ---- 書き戻し ----

    private static void rewrite() {
        // 訳の無かった名札も控えておき、あとで訳が足されたら読み直しのときに出す（サーバーは送り直さない）
        RewriteBook<String> later = new RewriteBook<>(8);
        Map<Integer, String> now = new HashMap<>();
        now.put(1, later.put(1, "Corkus Citizen", null, true));
        now.put(2, later.put(2, "PlayerTag", null, false));
        eq("Corkus Citizen", now.get(1), "訳の無い名札は原文のまま出す");
        eq(1, later.size(), "訳してよい名札だけ控える");
        Map<Integer, String> got = later.retranslate(t -> t.equals("Corkus Citizen") ? "コーカスの住民" : null, now::get);
        eq(Map.of(1, "コーカスの住民"), got, "訳が足されたら出す");
        now.putAll(got);
        Map<Integer, String> back = later.switchTo(false, now::get);
        eq(Map.of(1, "Corkus Citizen"), back, "足された訳も原文を見るキーで戻せる");

        RewriteBook<String> book = new RewriteBook<>(3);
        Map<Integer, String> shown = new HashMap<>();
        shown.put(1, book.put(1, "Merchant", "商人"));
        shown.put(2, book.put(2, "Guard", "衛兵"));
        eq("商人", shown.get(1), "届いた名札は訳を出す");
        eq("Unknown", book.put(3, "Unknown", null), "訳の無い名札は原文のまま");
        eq(2, book.size(), "訳の無い名札は控えない");

        // 原文を見るキー・場所をオフ: 覚えた原文から書き戻す
        Map<Integer, String> ch = book.switchTo(false, shown::get);
        eq(Map.of(1, "Merchant", 2, "Guard"), ch, "切り替えたら控えた原文に書き戻す");
        shown.putAll(ch);
        String s4 = book.put(4, "Smith", "鍛冶屋");
        eq("Smith", s4, "戻している間に届いた名札は原文のまま出す");
        eq("鍛冶屋", book.get(4).translated(), "戻している間に届いた名札も控える");
        shown.put(4, s4);
        // 戻している間にサーバーが別の文に変えた名札は、控えを捨てる（人の文を上書きしない）
        shown.put(2, "Captain");
        ch = book.switchTo(true, shown::get);
        eq(Map.of(1, "商人", 4, "鍛冶屋"), ch, "オンに戻したら訳を出し直す（変わった名札は触らない）");
        eq(null, book.get(2), "サーバーが変えた名札の控えは捨てる");
        shown.putAll(ch);

        // 訳ファイルの読み直し: 控えた原文から訳を作り直す
        ch = book.retranslate(en -> en.equals("Merchant") ? "行商人" : null, shown::get);
        eq(Map.of(1, "行商人", 4, "Smith"), ch, "読み直したら訳を作り直し、訳が無くなった名札は原文に戻す");
        eq(2, book.size(), "訳が無くなった名札も原文の控えとして残す（また訳が足されたら出すため）");
        eq(null, book.get(4).translated(), "訳が無くなった名札の控えは訳なし");

        // エンティティが消えたら控えを捨てる
        book.prune(id -> false);
        eq(0, book.size(), "消えたエンティティの控えは捨てる");

        // 上限を超えたら古いものから捨てる
        for (int i = 10; i < 15; i++) book.put(i, "a" + i, "ja" + i);
        eq(3, book.size(), "控えは上限まで");
        eq(null, book.get(10), "古い控えから捨てる");
    }

    // ---- スコアボード ----

    private static void scoreboard() {
        Env env = new Env(dict("Daily Objective:", "デイリー目標:", "Party:", "パーティー:", "Kill {~} mobs", "モンスターを {~} 体倒す",
                "Guild Master", "ギルドマスター"), dict());
        Set<String> party = Set.of("Party:", "- Notch [100%]", "- Guild Master [80%]");
        List<String> names = List.of("notch");
        List<List<Seg<String>>> in = new ArrayList<>();
        in.add(line("Daily Objective:", "gold"));
        in.add(line("Kill 30 mobs", "white"));
        in.add(line("Party:", "yellow"));
        in.add(line("- Notch [100%]", "white"));
        in.add(line("- Guild Master [80%]", "white"));
        in.add(line("Notch's Bounty", "white"));
        List<List<Seg<String>>> out = ScoreLines.lines(in, party, names, env);
        eq("デイリー目標:", text(out.get(0)), "見出しを訳す");
        eq("モンスターを 30 体倒す", text(out.get(1)), "数字の穴のある行");
        eq("Party:", text(out.get(2)), "隊の欄の見出しは訳さない");
        eq("- Notch [100%]", text(out.get(3)), "隊の仲間の名前の行は訳さない");
        eq("- Guild Master [80%]", text(out.get(4)), "隊の仲間の名前が言葉と同じでも訳さない");
        eq("Notch's Bounty", text(out.get(5)), "プレイヤーの名前の入った行は訳さない");
        eq(6, out.size(), "行の数は変えない");
        eq(true, ScoreLines.keep("  Party:  ", party, names), "前後の空白は見ない");
    }

    // ---- ボスバー・タイトル ----

    private static void bossbarAndTitle() {
        Env env = new Env(dict("Corrupted Village", "堕ちた村", "Quest Completed", "クエスト達成", "{~} Seconds Left", "残り {~} 秒"), dict());
        eq("残り 30 秒", text(Lines.translate(line("", "hud/icons", " 30 Seconds Left", "red"), env)),
                "頭のアイコンはそのままで、ボスバーの名前を訳す");
        eq("クエスト達成", text(Lines.translate(line("Quest Completed", "gold"), env)), "タイトル");
        eq("堕ちた村", text(Lines.translate(line("Corrupted Village", "gray"), env)), "サブタイトル");
        eq(null, Lines.translate(line("12,345", "white"), env), "数字だけの文は何もしない");
        // 位置を焼き込んだ字（英字がふつうでないフォント）のタイトル・ボスバーは訳さない
        eq(null, BarRuns.lines(line("Quest Completed", "hud/title/big"), env), "位置を焼き込んだタイトルは訳さない");
        eq(true, text(BarRuns.lines(line("", "hud/icons", " 30 Seconds Left", "red"), env)).endsWith("残り 30 秒"),
                "アイコンだけのふつうでないフォントは焼き込みと見ない");
        eq("堕ちた村", text(BarRuns.lines(line("X", "hud/icons", "Corrupted Village", "gray"), env)).substring(1),
                "英字が 1 字だけなら焼き込みとは見ない");
        eq("クエスト達成", text(BarRuns.lines(line("Quest Completed", "language/wynncraft"), env)), "ふつうの字のフォントは訳す");
        eq(null, BarRuns.lines(line("Corrupted", "hud/title/big", "\n", "default", "Corrupted Village", "default"), env),
                "何行かでも、どこかに焼き込みがあれば訳さない");
    }

    // ---- アクションバー（会話以外） ----

    private static void actionBar() {
        Env env = new Env(dict("Not enough mana!", "マナが足りない！", "Sprinting", "ダッシュ中"), dict());
        // 位置ずらしの無いふつうの文
        List<Seg<String>> out = BarRuns.translate(line("Not enough mana!", "red"), env);
        eq("マナが足りない！", text(out), "ふつうの文を訳す");
        // 位置ずらしで並べたバー: 訳して幅が変わった分を後ろで埋め、後ろの文字の位置を変えない
        String left = ActionBar.shiftChars(-40), right = ActionBar.shiftChars(20);
        List<Seg<String>> bar = line("", "hud/bars", left, "space", "Sprinting", "default", right, "space", "", "hud/bars");
        out = BarRuns.translate(bar, env);
        eq(true, text(out).contains("ダッシュ中"), "並べたバーの中のふつうの字を訳す: " + text(out));
        eq(BarRuns.width(bar, env), BarRuns.width(out, env), "後ろの文字の位置（全体の幅）は変わらない");
        eq(true, text(out).endsWith(""), "後ろのアイコンはそのまま");
        // 英字が位置を焼き込んだフォント（/class の選択画面など）にあれば、まるごと訳さない
        List<Seg<String>> cls = line("Sprint", "hud/class/left", left, "space", "Not enough mana!", "default");
        eq(null, BarRuns.translate(cls, env), "位置を焼き込んだ画面は訳さない");
        eq(true, BarRuns.plainFont("language/wynncraft") && BarRuns.plainFont("default") && !BarRuns.plainFont("hud/class/left"),
                "ふつうの字のフォントの見分け");
        eq(null, BarRuns.translate(line("", "hud/bars"), env), "アイコンだけのバーは何もしない");
    }

    // ---- クエストの追跡 ----

    private static void tracker() {
        Env env = new Env(dict("Quest", "クエスト", "Talk to {p} in Ragni.", "ラグニで {p} と話す。"), dict());
        List<List<Seg<String>>> in = new ArrayList<>();
        in.add(line("Quest", "green"));
        in.add(line("Talk to Tasim in Ragni.", "white"));
        List<List<Seg<String>>> out = TipText.translate(in, env, false);
        eq("クエスト", text(out.get(0)), "見出し");
        eq("ラグニで Tasim と話す。", text(out.get(1)), "目標の文（名前の穴）");
        // 訳ファイルに無い文は、機械翻訳の口から
        env.machine = "鉱山の奥へ進み、宝石を3つ集める";
        in = new ArrayList<>();
        in.add(line("Head deeper into the mine and collect 3 gems.", "white"));
        out = TipText.translate(in, env, false);
        eq("鉱山の奥へ進み、宝石を3つ集める", text(out.get(0)), "訳の無い文は機械翻訳で出す");
        env.machine = null;
        env.missing.clear();
        out = TipText.translate(in, env, false);
        eq(in, out, "機械翻訳がまだなら英語のまま");
        eq(1, env.missing.size(), "訳の無い文は集める口に渡す");
        // 目標の文の目標の所だけを替える
        eq("モンスターを倒す: 3/10", TrackerText.replaceGoal("Slay mobs: 3/10", "Slay mobs", "モンスターを倒す"), "目標の所だけ訳す");
        eq("Slay mobs: 3/10", TrackerText.replaceGoal("Slay mobs: 3/10", "Slay", null), "訳が無ければそのまま");
    }

    // ---- 持っているアイテムの名前 ----

    private static void heldName() {
        Env env = new Env(dict(), dict("Accursed Effigy", "アカースドエフィジー"));
        List<List<Seg<String>>> in = List.of(line("", "hud/icons", "Accursed Effigy", "language/wynncraft", " [97%]", "aqua"));
        List<List<Seg<String>>> out = TipText.translate(in, env, true);
        eq("アカースドエフィジー [97%]", text(out.get(0)), "持っているアイテムの名前はカタカナ、前後はそのまま");
        eq("default", out.get(0).get(1).style(), "訳した名前は標準の字");
        env.missing.clear();
        in = List.of(line("Mystery Thing", "white"));
        eq(in, TipText.translate(in, env, true), "訳の無い名前は英語のまま");
        eq(List.of("名前:Mystery Thing"), env.missing, "訳の無い名前はアイテム名として集める");
    }

    // ---- 覚え（設定の切り替え・スコアボードの隊の行） ----

    private static void memo() {
        // 設定「訳の無い文を機械翻訳」を覚えの印に混ぜる: 切り替えたら、見たことのある文も訳し直す
        eq(false, Memo.with(7, true) == Memo.with(7, false), "設定のオン・オフで印が変わる");
        eq(false, Memo.with(7, false) == Memo.with(8, false), "訳ファイルの読み直しで印が変わる");
        Memo<String, String> m = new Memo<>(8);
        boolean[] machine = {false};
        java.util.function.Function<String, String> make = en -> machine[0] ? "機械の訳" : en;
        eq("Head deeper", m.get("Head deeper", Memo.with(1, machine[0]), make), "設定がオフなら英語のまま覚える");
        machine[0] = true;
        eq("機械の訳", m.get("Head deeper", Memo.with(1, machine[0]), make), "設定をオンにしたら覚えを捨てて訳し直す");
        // タイトルとサブタイトルを別の覚えにすると、交互に来ても近道（直前と同じもの）が効く
        int[] made = {0};
        Memo<String, String> title = new Memo<>(8), subtitle = new Memo<>(8);
        java.util.function.Function<String, String> count = k -> { made[0]++; return k; };
        for (int i = 0; i < 3; i++) {
            title.get("Quest Completed", 1, count);
            subtitle.get("Corrupted Village", 1, count);
        }
        eq(2, made[0], "交互に来ても 1 回ずつしか作らない");

        // スコアボード: 隊の行の組が変わったときだけ覚えを捨てる
        ScoreboardText.setParty(Set.of());
        eq(true, ScoreboardText.setParty(Set.of("Party:", "- Notch [100%]")), "隊の行が変わったら捨てる");
        eq(false, ScoreboardText.setParty(new java.util.HashSet<>(Set.of("Party:", "- Notch [100%]"))), "同じ組なら捨てない");
        eq(true, ScoreboardText.setParty(Set.of()), "隊を抜けたら捨てる");
        eq(false, ScoreboardText.setParty(Set.of()), "隊が無いまま数字だけ変わっても捨てない");
    }

    // ---- 場所ごとの訳ファイルの照合 ----

    private static void files() throws Exception {
        Path dir = Files.createTempDirectory("wynntaro-hud-check");
        try {
            write(dir, "world.json", "Click to talk", "クリックで話す");
            write(dir, "scoreboard.json", "Daily Objective:", "デイリー目標:");
            write(dir, "bossbar.json", "{~} Seconds Left", "残り {~} 秒");
            write(dir, "title.json", "Quest Completed", "クエスト達成");
            write(dir, "actionbar.json", "Not enough mana!", "マナが足りない！");
            write(dir, "tracker.json", "Talk to {p}.", "{p} と話す。");
            write(dir, "item_name.json", "Accursed Effigy", "アカースドエフィジー");
            write(dir, "terms-x.json", "Tasim", "タシム");
            Translations.setDir(dir);
            Translations.reload();
            eq("クリックで話す", Translations.lookup(Place.WORLD, "Click to talk").ja(), "world.json");
            eq("デイリー目標:", Translations.lookup(Place.SCOREBOARD, "Daily Objective:").ja(), "scoreboard.json");
            eq("残り 45 秒", Translations.lookup(Place.BOSSBAR, "45 Seconds Left").ja(), "bossbar.json（数字の穴）");
            eq("クエスト達成", Translations.lookup(Place.TITLE, "Quest Completed").ja(), "title.json");
            eq("マナが足りない！", Translations.lookup(Place.ACTIONBAR, "Not enough mana").ja(), "actionbar.json（ゆるい形）");
            eq("タシム と話す。", Translations.lookup(Place.TRACKER, "Talk to Tasim.").ja(), "tracker.json（名前の穴は用語表で）");
            eq("アカースドエフィジー", Translations.lookup(Place.ITEM_NAME, "Accursed Effigy").ja(), "item_name.json");
            eq(null, Translations.lookup(Place.WORLD, "Daily Objective:"), "場所ごとに別の表");
            eq(Place.WAYPOINT, Place.ofFile("waypoint"), "地図の目印の場所");
            eq(true, Place.WORLD.hud && Place.ITEM_NAME.hud && !Place.CHAT.hud, "段 5 の場所の印");
            properNames(dir);
        } finally {
            try (Stream<Path> st = Files.walk(dir)) {
                st.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
            }
        }
    }

    /** 設定「固有名詞の出し方」（日本語 / 原文 / 併記） */
    private static void properNames(Path dir) throws Exception {
        Files.writeString(dir.resolve("terms-names.json"), "{\"format\":1,\"entries\":["
                + "{\"en\":\"Maxie\",\"ja\":\"マクシー\"},{\"en\":\"Fruma\",\"ja\":\"フルーマ\"},"
                + "{\"en\":\"Gate of Fruma\",\"ja\":\"フルーマの門\"},{\"en\":\"Sui\",\"ja\":\"スイ\"},"
                + "{\"en\":\"Gavel\",\"ja\":\"ギャベル\"},{\"en\":\"Gavel Province\",\"ja\":\"ギャベル地方\"}]}", StandardCharsets.UTF_8);
        Translations.reload();
        Settings s = Settings.get();
        String before = s.properNames;
        try {
            String en = "Maxie! Go to the Gate of Fruma, Maxie.";
            String ja = "マクシー！ フルーマの門へ行け、マクシー。";
            s.properNames = "ja";
            eq(ja, Names.apply(en, ja), "固有名詞: 日本語はそのまま");
            s.properNames = "both";
            eq("マクシー（Maxie）！ フルーマの門（Gate of Fruma）へ行け、マクシー。", Names.apply(en, ja), "固有名詞: 併記は最初の 1 回だけ・長い名前を先に");
            eq(Names.apply(en, ja), Names.apply(en, Names.apply(en, ja)), "固有名詞: 併記を 2 度当てても増えない");
            eq("マクシー{c:#A8A8A8}（Maxie）{/}", Names.applyMarked("Maxie", "マクシー"), "固有名詞: 色の指名が使える所は薄い色");
            eq("{c1}マクシー（Maxie）{/}", Names.applyMarked("Maxie", "{c1}マクシー{/}"), "固有名詞: 色の指名の中では色を変えない");
            s.properNames = "en";
            eq("Maxie！ Gate of Frumaへ行け、Maxie。", Names.apply(en, ja), "固有名詞: 原文に戻す");
            s.properNames = "both";
            eq("スイッチを押せ。", Names.apply("Sui, press the switch.", "スイッチを押せ。"), "固有名詞: カタカナの語の一部は名前とみなさない");
            eq("ギャベル地方（Gavel Province）へ", Names.apply("to the Gavel Province", "ギャベル地方へ"), "固有名詞: 同じ頭の名前は長いほう");
            eq("フルーマへ", Names.apply("to the west", "フルーマへ"), "固有名詞: 英文に無い名前は触らない");
            eq(null, Names.apply("Maxie", null), "固有名詞: 訳が無いときは null のまま");
        } finally {
            s.properNames = before;
        }
        String itemsBefore = s.itemNames;
        try {
            s.itemNames = "ja";
            eq("鉄の剣", Names.item("Iron Sword", "鉄の剣"), "アイテム名（1 行の所）: 日本語");
            s.itemNames = "en";
            eq(null, Names.item("Iron Sword", "鉄の剣"), "アイテム名（1 行の所）: 原文は英語のまま（null）");
            s.itemNames = "both";
            eq("鉄の剣（Iron Sword）", Names.item("Iron Sword", "鉄の剣"), "アイテム名（1 行の所）: 併記");
            eq(null, Names.item("Iron Sword", null), "アイテム名（1 行の所）: 訳が無ければ null");
        } finally {
            s.itemNames = itemsBefore;
        }
    }

    private static void write(Path dir, String name, String en, String ja) throws Exception {
        String body = "{\"format\":1,\"entries\":[{\"en\":" + json(en) + ",\"ja\":" + json(ja) + "}]}";
        Files.writeString(dir.resolve(name), body, StandardCharsets.UTF_8);
    }

    private static String json(String s) {
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }
}
