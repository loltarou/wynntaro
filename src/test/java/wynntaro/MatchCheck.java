package wynntaro;

import com.sun.net.httpserver.HttpServer;
import wynntaro.collect.Collector;
import wynntaro.match.Dictionary;
import wynntaro.match.Template;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

/**
 * 照合・訳ファイルの読み込み・更新の確かめ（JUnit が手元に無いので main で走らせる。gradlew check で動く）。
 * 1 つでも違えば例外で止まる。
 */
public final class MatchCheck {
    private static int passed = 0;

    public static void main(String[] args) throws Exception {
        templates();
        dictionary();
        squashed();
        files();
        collector();
        updater();
        realChat();
        int chat = wynntaro.chat.ChatCheck.run();
        int machine = wynntaro.machine.MachineCheck.run();
        int text = wynntaro.text.TextCheck.run();
        int item = wynntaro.gui.ItemCheck.run();
        int dialogue = wynntaro.dialogue.DialogueCheck.run();
        int shared = wynntaro.machine.SharedCheck.run();
        int compat = wynntaro.compat.CompatCheck.run();
        // 訳ファイルの置き場所を替えるので最後に
        int hud = wynntaro.hud.HudCheck.run();
        System.out.println("照合の確かめ: " + passed + " 件、チャットの見分け: " + chat + " 件、機械翻訳: " + machine
                + " 件、行の形と折り返し: " + text + " 件、言語表・検索・アイテムの訳: " + item
                + " 件、会話の枠: " + dialogue + " 件、受け口の DeepL の訳: " + shared
                + " 件、段 5 の場所: " + hud + " 件、ほかの mod への手当て: " + compat
                + " 件、合わせて " + (passed + chat + machine + text + item + dialogue + shared + hud + compat) + " 件すべて合いました");
    }

    private static void eq(Object want, Object got, String what) {
        if (want == null ? got != null : !want.equals(got)) {
            throw new AssertionError(what + ": 期待 <" + want + "> 実際 <" + got + ">");
        }
        passed++;
    }

    private static Dictionary dict(String... pairs) {
        List<Dictionary.Entry> list = new java.util.ArrayList<>();
        for (int i = 0; i < pairs.length; i += 2) {
            Template t = Template.parse(pairs[i]);
            if (t.checkTranslation(pairs[i + 1]) == null) list.add(new Dictionary.Entry(t, pairs[i + 1]));
        }
        return Dictionary.of(list);
    }

    private static String ja(Dictionary d, String text) {
        Dictionary.Hit h = d.lookup(text, Map.of("Ragni", "ラグニ", "Detlas", "デトラス")::get);
        return h == null ? null : h.ja();
    }

    private static void templates() {
        Template t = Template.parse("{u} has {~} soul points.");
        eq(null, t.checkTranslation("{u} のソウルポイントは {~}"), "穴の数が合う");
        eq(null, t.checkTranslation("ソウルポイントは {~}"), "{u} は少なくてよい");
        eq(true, t.checkTranslation("{u} {u} {~}") != null, "{u} が多いのはだめ");
        eq(true, t.checkTranslation("ソウルポイント") != null, "{~} が足りないのはだめ");
        eq(true, t.checkTranslation("{~} {~2}") != null, "原文に無い番号はだめ");
        eq("You have {~} of {~}{#}", Template.skeleton("You have 1,000 of 12.5", null, null), "骨組み");
    }

    private static void dictionary() {
        Dictionary d = dict(
                "Welcome to Wynncraft!", "Wynncraft へようこそ！",
                "You have {~} soul points.", "ソウルポイントが {~} あります。",
                "{#} Level {~} to {~}", "{#} レベル {~2} ← {~1}",
                "{u} has joined the party.", "{u} がパーティーに入りました。",
                "Travel to {p}.", "{p} へ向かう。",
                "Bad {~} key", "穴が無い訳",
                "Press 5 to win", "5 を押すと勝ち",
                "Hello there", "やあ",
                "Hello there.", "こんにちは",
                "Go home", "家に帰れ");
        eq("Wynncraft へようこそ！", ja(d, "Welcome to Wynncraft!"), "ぴったり");
        eq("ソウルポイントが 1,234 あります。", ja(d, "You have 1,234 soul points."), "数字の穴");
        eq(" レベル 20 ← 10", ja(d, " Level 10 to 20"), "アイコンと番号付きの穴");
        eq("Steve_2 がパーティーに入りました。", ja(d, "Steve_2 has joined the party."), "名前の穴");
        eq("ラグニ へ向かう。", ja(d, "Travel to Ragni."), "地名を用語表で");
        eq("Unknown Town へ向かう。", ja(d, "Travel to Unknown Town."), "用語表に無い地名はそのまま");
        eq(null, ja(d, "Bad 3 key"), "穴の数が合わない訳は使わない");
        eq("5 を押すと勝ち", ja(d, "Press 5 to win"), "文字の数字はぴったりで");
        eq(null, ja(d, "Press 6 to win"), "文字の数字が違えば当てない");
        eq("    Wynncraft へようこそ！", ja(d, "    Welcome to Wynncraft!"), "字下げを外して戻す");
        eq("ソウルポイントが 7 あります。", ja(d, "You have 7\nsoul points."), "行をつなぐ");
        eq("ソウルポイントが 7 あります。", ja(d, "you  have 7 SOUL points"), "ゆるい形");
        eq(null, ja(d, "hello there!"), "ゆるい形で違う訳がぶつかったら使わない");
        eq("やあ", ja(d, "Hello there"), "ぶつかっていてもぴったりは使う");
        eq("家に帰れ", ja(d, "Go home!"), "末尾の句読点をそろえる");
        Dictionary.Hit h = dict("A {c1}red{/} word", "{c1}赤い{/}言葉").lookup("A red word", null);
        eq("{c1}赤い{/}言葉", h.ja(), "色の指名は訳文に残す");
        eq("赤い言葉", h.plain(), "色の指名を外す");
    }

    /** 5 段目「詰めた形」（今のアドオンの辞書を移した鍵） */
    private static void squashed() {
        Dictionary d = dict(
                "yessir,everythingwentsmoothly.{p}didagreatthingforthecompany.", "はい、順調です。{p}は立派に働きました。",
                "mechpl{~}y.canyouunderstandme?", "メカ PL{~1}Y。理解デキルカ？",
                "ok,{~}...{~}...{~}...!", "よし、{~1}……{~2}……{~3}……！",
                "{p},comewithme!castaspell.", "{p}、一緒に来て！ 呪文を唱えて。",
                "thesameline", "同じ文 A",
                "the same line", "同じ文 B");
        eq("はい、順調です。Ragni Guardは立派に働きました。",
                ja(d, "Yes sir, everything went smoothly. Ragni Guard did a great thing for the company."), "名前を元の書き方で戻す");
        eq("はい、順調です。ラグニは立派に働きました。",
                ja(d, "Yes sir, everything went smoothly. Ragni did a great thing for the company."), "名前は用語表で日本語に");
        eq("メカ PL4Y。理解デキルカ？", ja(d, "Mech PL4Y. Can you understand me?"), "数字の穴");
        eq("よし、3……2……1……！", ja(d, "Ok, 3... 2... 1...!"), "数字が何個も");
        eq("Steve_2、一緒に来て！ 呪文を唱えて。", ja(d, " Steve_2, come with me! Cast a spell."), "頭のアイコンを外して、名前で始まる鍵");
        eq("はい、順調です。Ragni Guardは立派に働きました。",
                ja(d, "Yes sir,  everything went smoothly.\nRagni Guard did a great thing for the company."), "折れた行もつないで");
        eq("同じ文 B", ja(d, "the same line"), "ぴったりが先");
        eq(null, ja(d, "TheSame  Line"), "詰めた形でぶつかる訳は使わない");
        eq(null, ja(d, "ok"), "短すぎる文は詰めた形で当てない");
        Dictionary.Hit h = dict("mechpl{~}y.canyouunderstandme?", "メカ PL{~1}Y").lookup("Mech PL4Y. Can you understand me?", null);
        eq(Dictionary.Stage.SQUASHED, h.stage(), "詰めた形の段で当たる");
    }

    /** 変換した本物の chat.json（tools/チャットの辞書を変換.cjs で作ったもの）で当たるか */
    private static void realChat() throws Exception {
        Path real = Path.of("translations", "ja_jp");
        if (!Files.exists(real.resolve("chat.json"))) {
            System.out.println("（translations/ja_jp/chat.json が無いので、本物の辞書の確かめは飛ばします）");
            return;
        }
        Translations.setDir(real);
        long t0 = System.nanoTime();
        Translations.reload();
        long ms = (System.nanoTime() - t0) / 1_000_000;
        eq(true, Translations.size(Place.CHAT) > 40000, "本物のチャット辞書を読む（" + Translations.size(Place.CHAT) + " 件、" + ms + " ms）");
        eq("おい、そこのあんた！ 鼻のちっこいあんただよ！ ちょいと頼みてえことがあるんだ。少しいいか？",
                Translations.lookup(Place.CHAT, "Oi, you there! With the small nose and whatnot! I got somethin' to ask you. Got a minute?").ja(),
                "本物の辞書で NPC のせりふ");
        eq("了解！ 行こう、Steve_2！", Translations.lookup(Place.CHAT, "Yes ma'am! Let's go Steve_2!").ja(), "本物の辞書で名前入り");
        eq(null, Translations.lookup(Place.CHAT, "hello how are you doing today my friend"), "プレイヤーのような文は当たらない");
        // 当たらない文を探す速さ（名前入りの鍵を全部見ることがあるので）
        t0 = System.nanoTime();
        for (int i = 0; i < 200; i++) Translations.lookup(Place.CHAT, "Some unknown line number " + i + " that never matches anything at all");
        long each = (System.nanoTime() - t0) / 200_000;
        eq(true, each < 20_000, "当たらない文 1 件の探す時間 " + each + " µs（20 ms 未満）");
        System.out.println("本物のチャット辞書: " + Translations.size(Place.CHAT) + " 件を " + ms + " ms で読み、当たらない文 1 件を " + each + " µs で探しました");
    }

    private static void files() throws Exception {
        Path dir = Files.createTempDirectory("wynntaro-check");
        try {
            Files.writeString(dir.resolve("chat.json"), """
                    { "format": 1, "entries": [
                      { "en": "You have {~} soul points.", "ja": "ソウルポイントが {~} あります。", "note": "メモ" },
                      { "en": "Unfinished", "ja": "" },
                      { "en": "Broken {~}", "ja": "穴なし" }
                    ] }""", StandardCharsets.UTF_8);
            Files.writeString(dir.resolve("chat-guild.json"), """
                    [ { "en": "Welcome to {p}!", "ja": "{p} へようこそ！" } ]""", StandardCharsets.UTF_8);
            Files.writeString(dir.resolve("terms.json"), """
                    { "entries": [ { "en": "Detlas", "ja": "デトラス" } ] }""", StandardCharsets.UTF_8);
            Files.writeString(dir.resolve("dialogue.json"), """
                    { "format": 1, "lines": [
                      ["Tasim", "Hello, {u}.", "やあ、{u}。", "King's Recruit"],
                      ["Tasim", "Go to {p}.", "{p} へ行け。", "King's Recruit"]
                    ] }""", StandardCharsets.UTF_8);
            Files.writeString(dir.resolve("_memo.json"), "これは読まない", StandardCharsets.UTF_8);
            Files.writeString(dir.resolve("broken-file.json"), "{ 壊れている", StandardCharsets.UTF_8);
            Translations.setDir(dir);
            int g0 = Translations.generation();
            Translations.reload();
            eq(2, Translations.size(Place.CHAT), "chat と chat-guild を合わせて読む（未訳・穴違いは除く）");
            eq("ソウルポイントが 3 あります。", Translations.lookup(Place.CHAT, "You have 3 soul points.").ja(), "ファイルから照合");
            eq("デトラス へようこそ！", Translations.lookup(Place.CHAT, "Welcome to Detlas!").ja(), "用語表で地名");
            eq(2, Translations.dialogueLines().size(), "会話の行");
            eq("King's Recruit", Translations.dialogueLines().get(1).quest(), "会話のクエスト");
            eq("やあ、Bob。", Translations.lookup(Place.DIALOGUE, "Hello, Bob.").ja(), "会話も照合できる");
            eq(null, Translations.lookup(Place.TOOLTIP, "You have 3 soul points."), "ほかの場所の訳は使わない");
            eq(null, Translations.lookup(Place.CHAT, "Nothing here"), "無いものは null（キャッシュにも入る）");
            // 書き換えて読み直すと、キャッシュも捨てる
            Files.writeString(dir.resolve("chat-guild.json"), """
                    [ { "en": "Nothing here", "ja": "何もない" } ]""", StandardCharsets.UTF_8);
            Translations.reload();
            eq(true, Translations.generation() > g0 + 1, "世代が進む");
            eq("何もない", Translations.lookup(Place.CHAT, "Nothing here").ja(), "読み直しでキャッシュを捨てる");
        } finally {
            delete(dir);
        }
    }

    private static void collector() {
        eq("{u} found {~} emeralds near {u}", Collector.prepare("Alice found 12 emeralds near alice2_x", List.of("Alice", "alice2_x")), "名前と数字を穴に");
        eq("Malice is here", Collector.prepare("Malice is here", List.of("Alice")), "語の途中の名前は置き換えない");
        eq(null, Collector.prepare("12 34", List.of()), "英語の無い文は送らない");
        eq(false, Collector.available(), "確かめの中は送らない版と同じ（送る処理が見えない）");

        // 本文だけでなく、話し手とクエスト名の名前も伏せる
        List<String> names = List.of("Steve_2", "Alice");
        wynntaro.collect.MissingText m = Collector.shape(Place.CHAT, "Steve_2 opened the gate", "Alice's Quest", 2, "steve_2", names);
        eq("{u} opened the gate", m.text(), "本文の名前");
        eq("{u}'s Quest", m.quest(), "クエスト名の中の名前");
        eq("{u}", m.speaker(), "話し手が名前そのものなら {u}（大文字小文字に関係なく）");
        eq(2, m.index(), "何番目かはそのまま");
        m = Collector.shape(Place.DIALOGUE, "Welcome back, Alice.", "", -1, "Guard Captain", names);
        eq("Guard Captain", m.speaker(), "NPC の話し手はそのまま");
        eq("Welcome back, {u}.", m.text(), "会話の本文の名前");
        eq("{u}", Collector.speakerForSend("{u}", names), "もう伏せた話し手はそのまま");
        eq("", Collector.speakerForSend(null, names), "話し手が無ければ空");
        eq("Captain {u}", Collector.speakerForSend("Captain Alice", names), "話し手の中の名前も伏せる");
        eq(null, Collector.shape(Place.CHAT, "Alice", "", -1, "", names), "名前だけの文は送らない");
    }

    private static void updater() throws Exception {
        Map<String, byte[]> remote = new ConcurrentHashMap<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", ex -> {
            String name = ex.getRequestURI().getPath().substring(1);
            byte[] b = remote.get(name);
            if (b == null) {
                ex.sendResponseHeaders(404, -1);
            } else {
                ex.sendResponseHeaders(200, b.length);
                ex.getResponseBody().write(b);
            }
            ex.close();
        });
        server.start();
        Path root = Files.createTempDirectory("wynntaro-update");
        try {
            Path dir = root.resolve("ja_jp");
            Translations.setDir(dir);
            Updater.setup(root.resolve("update-state.json"), "check");
            Updater.setBase("http://127.0.0.1:" + server.getAddress().getPort() + "/");

            put(remote, "chat.json", "[ { \"en\": \"Hi\", \"ja\": \"やあ\" } ]");
            put(remote, "tooltip.json", "[ { \"en\": \"Sword\", \"ja\": \"剣\" } ]");
            put(remote, "world.json", "[ { \"en\": \"Gate\", \"ja\": \"門\" } ]");
            version(remote, "1", "chat.json", "tooltip.json", "world.json");
            Updater.Result r = Updater.update();
            eq(3, r.updated(), "初めは全部取る");
            eq("やあ", Translations.lookup(Place.CHAT, "Hi").ja(), "取ったあと読み直す");

            // 手で直したファイルは上書きしない／直していないものは新しくする／消えたものは消す
            Files.writeString(dir.resolve("tooltip.json"), "[ { \"en\": \"Sword\", \"ja\": \"わたしの剣\" } ]", StandardCharsets.UTF_8);
            put(remote, "chat.json", "[ { \"en\": \"Hi\", \"ja\": \"こんにちは\" } ]");
            put(remote, "tooltip.json", "[ { \"en\": \"Sword\", \"ja\": \"つるぎ\" } ]");
            version(remote, "2", "chat.json", "tooltip.json");
            r = Updater.update();
            eq(1, r.updated(), "変わったファイルだけ取る");
            eq(1, r.kept(), "手で直したファイルは残す");
            eq(1, r.removed(), "消えたファイルは消す");
            eq("こんにちは", Translations.lookup(Place.CHAT, "Hi").ja(), "新しい訳");
            eq("わたしの剣", Translations.lookup(Place.TOOLTIP, "Sword").ja(), "手直しが残る");
            eq(false, Files.exists(dir.resolve("world.json")), "world.json は消えた");

            // 中身が version.json の SHA-256 と合わないものは入れない
            remote.put("chat.json", "[ { \"en\": \"Hi\", \"ja\": \"にせもの\" } ]".getBytes(StandardCharsets.UTF_8));
            String fake = Updater.sha256("[ { \"en\": \"Hi\", \"ja\": \"ほんもの\" } ]".getBytes(StandardCharsets.UTF_8));
            remote.put("version.json", ("{ \"version\": \"3\", \"files\": { \"chat.json\": \"" + fake + "\", \"tooltip.json\": \""
                    + Updater.sha256(remote.get("tooltip.json")) + "\" } }").getBytes(StandardCharsets.UTF_8));
            r = Updater.update();
            eq(false, r.ok(), "合わないファイルは失敗として数える");
            eq("こんにちは", Translations.lookup(Place.CHAT, "Hi").ja(), "前の訳のまま");

            // 1 つが壊れていても（JSON として読めない）、ほかは入れ替えて読み直す
            put(remote, "chat.json", "[ { \"en\": \"Hi\", \"ja\": \"こんにちは\" } ]");
            put(remote, "gui.json", "[ { \"en\": \"Menu\", \"ja\": \"メニュー\" } ]");
            put(remote, "bossbar.json", "{ こわれた");
            version(remote, "4", "chat.json", "tooltip.json", "gui.json", "bossbar.json");
            r = Updater.update();
            eq(false, r.ok(), "壊れたファイルは失敗として数える");
            eq(1, r.updated(), "ほかのファイルは入れ替える");
            eq(false, Files.exists(dir.resolve("bossbar.json")), "壊れたファイルは置かない");
            eq("メニュー", Translations.lookup(Place.GUI, "Menu").ja(), "1 つでも入れ替えたら読み直す");

            // ファイルの一覧が無い・空の version.json では何も消さない
            put(remote, "version.json", "{ \"version\": \"5\", \"files\": {} }");
            r = Updater.update();
            eq(false, r.ok(), "一覧が空なら失敗");
            eq(true, Files.exists(dir.resolve("gui.json")) && Files.exists(dir.resolve("chat.json")), "一覧が空でも消さない");
            put(remote, "version.json", "{ \"version\": \"5\" }");
            eq(false, Updater.update().ok(), "一覧が無ければ失敗");
            put(remote, "version.json", "{ \"version\": \"5\", \"files\": { \"chat.json\": \"xyz\", \"../a.json\": \""
                    + Updater.sha256(remote.get("chat.json")) + "\" } }");
            eq(false, Updater.update().ok(), "形の合うものが 0 件なら失敗");
            eq(true, Files.exists(dir.resolve("gui.json")), "形の合うものが 0 件でも消さない");

            // 消えるファイルが前回取った数の半分を超えるなら止める
            version(remote, "6", "chat.json");
            r = Updater.update();
            eq(false, r.ok(), "消えるファイルが多すぎれば失敗");
            eq(0, r.removed(), "消えるファイルが多すぎれば消さない");
            eq(true, Files.exists(dir.resolve("gui.json")), "gui.json は残る");
            eq(true, Updater.tooManyRemoved(2, 3), "3 個中 2 個は多すぎる");
            eq(false, Updater.tooManyRemoved(1, 3), "3 個中 1 個は消してよい");
            eq(false, Updater.tooManyRemoved(0, 0), "消すものが無ければよい");

            // 版の比べ方
            eq(true, Updater.compareVersions("2026.12.04-12", "2026.12.04-9") > 0, "同じ日の後の版");
            eq(true, Updater.compareVersions("2026.12.10-1", "2026.12.04-12") > 0, "後の日の版");
            eq(true, Updater.compareVersions("2026.12.04-12", "jar") > 0, "数字の無い版より新しい");
            eq(0, Updater.compareVersions("2026.12.04-12", "2026.12.04-12"), "同じ版");
            eq(true, Updater.compareVersions("2026.12.04", "2026.12.04-1") < 0, "後ろに数字がある方が新しい");

            jarUnpack(root.resolve("jar"));
            Translations.setDir(dir);
            Updater.setup(root.resolve("update-state.json"), "check");

            // つながらないときは落ちずに手元の分を使う
            server.stop(0);
            r = Updater.update();
            eq(false, r.ok(), "つながらない");
            eq("こんにちは", Translations.lookup(Place.CHAT, "Hi").ja(), "手元の訳を使い続ける");
        } finally {
            try {
                server.stop(0);
            } catch (Exception ignored) {
            }
            delete(root);
        }
    }

    /** jar の訳ファイルを広げる: 無いものは広げ、jar が新しくなったら手で直していないものを入れ替える */
    private static void jarUnpack(Path root) throws Exception {
        Path dir = root.resolve("ja_jp");
        Translations.setDir(dir);
        Updater.setup(root.resolve("update-state.json"), "check");
        Map<String, byte[]> jar = new ConcurrentHashMap<>();
        put(jar, "chat.json", "[ { \"en\": \"Hi\", \"ja\": \"やあ\" } ]");
        put(jar, "gui.json", "[ { \"en\": \"Menu\", \"ja\": \"メニュー\" } ]");
        version(jar, "2026.01.01-1", "chat.json", "gui.json");
        eq(2, Updater.unpack(jar::get), "初めは全部広げる");

        Files.writeString(dir.resolve("gui.json"), "[ { \"en\": \"Menu\", \"ja\": \"わたしのメニュー\" } ]", StandardCharsets.UTF_8);
        put(jar, "chat.json", "[ { \"en\": \"Hi\", \"ja\": \"こんにちは\" } ]");
        put(jar, "gui.json", "[ { \"en\": \"Menu\", \"ja\": \"目次\" } ]");
        version(jar, "2026.02.01-1", "chat.json", "gui.json");
        eq(1, Updater.unpack(jar::get), "jar が新しくなったら、手で直していないものだけ入れ替える");
        eq(true, Files.readString(dir.resolve("chat.json"), StandardCharsets.UTF_8).contains("こんにちは"), "jar の新しい中身");
        eq(true, Files.readString(dir.resolve("gui.json"), StandardCharsets.UTF_8).contains("わたしのメニュー"), "手直しは残す");
        eq(0, Updater.unpack(jar::get), "同じ jar ではもう入れ替えない");

        put(jar, "chat.json", "[ { \"en\": \"Hi\", \"ja\": \"ふるい\" } ]");
        version(jar, "2026.01.15-1", "chat.json", "gui.json");
        eq(0, Updater.unpack(jar::get), "記録より古い jar では入れ替えない");
        eq(true, Files.readString(dir.resolve("chat.json"), StandardCharsets.UTF_8).contains("こんにちは"), "新しい方のまま");

        Files.delete(dir.resolve("chat.json"));
        put(jar, "chat.json", "[ { \"en\": \"Hi\", \"ja\": \"またね\" } ]");
        version(jar, "2026.03.01-1", "chat.json", "gui.json");
        eq(0, Updater.unpack(jar::get), "前に広げて手で消したものは広げ直さない");
    }

    private static void put(Map<String, byte[]> remote, String name, String body) {
        remote.put(name, body.getBytes(StandardCharsets.UTF_8));
    }

    private static void version(Map<String, byte[]> remote, String v, String... names) throws Exception {
        StringBuilder sb = new StringBuilder("{ \"format\": 1, \"version\": \"" + v + "\", \"files\": {");
        for (int i = 0; i < names.length; i++) {
            if (i > 0) sb.append(',');
            sb.append('"').append(names[i]).append("\": \"").append(Updater.sha256(remote.get(names[i]))).append('"');
        }
        put(remote, "version.json", sb.append("} }").toString());
    }

    private static void delete(Path p) throws Exception {
        try (Stream<Path> s = Files.walk(p)) {
            s.sorted(Comparator.reverseOrder()).forEach(x -> x.toFile().delete());
        }
    }
}
