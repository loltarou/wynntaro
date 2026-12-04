package wynntaro.machine;

import wynntaro.Place;
import wynntaro.Translations;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 機械翻訳の確かめ（外にはつながない。訳し先は偽物に差し替える）。
 * 名前などの消し戻し、覚えの優先順（訳ファイル → 覚え → 訳し先 → Google）、二重に聞かない、発言はファイルに書かない、を見る。
 */
public final class MachineCheck {
    private static int passed;

    private MachineCheck() {}

    private static void eq(Object want, Object got, String what) {
        if (want == null ? got != null : !want.equals(got)) {
            throw new AssertionError(what + ": 期待 <" + want + "> 実際 <" + got + ">");
        }
        passed++;
    }

    public static int run() throws Exception {
        passed = 0;
        masker();
        providers();
        order();
        rests();
        numbers();
        return passed;
    }

    /** 訳し先が「もう受けない」と返したときの休みと、訳せなかった文を頼み直さないこと */
    private static void rests() throws Exception {
        Path dir = Files.createTempDirectory("wynntaro-rest");
        long[] now = {java.time.LocalDate.of(2026, 12, 4).atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()};
        try {
            Translations.setDir(dir);
            Translations.reload();
            Machine.resetRests();
            Machine.setClock(() -> now[0]);
            Keys k = new Keys();
            k.deepl = "test-key:fx";
            Keys.set(k);
            List<String> calls = Collections.synchronizedList(new ArrayList<>());
            int[] deeplStatus = {456};
            int[] googleStatus = {200};
            Machine.setCaller((engine, text, keys) -> {
                calls.add(engine.id + ":" + text);
                if (engine == Engine.DEEPL && deeplStatus[0] != 200) throw new Providers.Refused("DeepL " + deeplStatus[0], deeplStatus[0]);
                if (engine == Engine.GOOGLE && googleStatus[0] != 200) throw new Providers.Refused("Google " + googleStatus[0], googleStatus[0]);
                return "[" + engine.id + "]" + text;
            });

            // DeepL の 456（今月の分を使い切った）: 来月まで DeepL には聞かず、Google へ直行
            Machine.Result r = Machine.forText(Place.CHAT, "rest one").get(5, TimeUnit.SECONDS);
            eq(Engine.GOOGLE, r.engine(), "456 のあとは Google の訳");
            eq(List.of("deepl:rest one", "google:rest one"), List.copyOf(calls), "456 のときは DeepL のあと Google");
            calls.clear();
            r = Machine.forText(Place.CHAT, "rest two").get(5, TimeUnit.SECONDS);
            eq(List.of("google:rest two"), List.copyOf(calls), "休んでいる間は DeepL に聞かない");
            eq(java.time.LocalDate.of(2027, 1, 1).atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli(),
                    Machine.nextMonth(now[0]), "休みは次の月の 1 日まで");
            now[0] = Machine.nextMonth(now[0]) - 1;
            eq(true, Machine.resting(Engine.DEEPL, k), "月の終わりまで休む");
            now[0] += 1;
            eq(false, Machine.resting(Engine.DEEPL, k), "次の月になったらまた聞く");

            // 403（鍵が使えない）: 鍵が変わるまで
            Machine.resetRests();
            deeplStatus[0] = 403;
            Machine.forText(Place.CHAT, "rest three").get(5, TimeUnit.SECONDS);
            now[0] += 365L * 24 * 3600_000;
            eq(true, Machine.resting(Engine.DEEPL, k), "403 は時間がたっても休んだまま");
            Keys k2 = new Keys();
            k2.deepl = "other-key:fx";
            Keys.set(k2);
            eq(false, Machine.resting(Engine.DEEPL, k2), "鍵を変えたらまた聞く");

            // 429（混みすぎ）: 少しずつ長く（上限あり）。Google も同じ
            Machine.resetRests();
            deeplStatus[0] = 200;
            googleStatus[0] = 429;
            Keys.set(new Keys());
            calls.clear();
            eq(null, Machine.forText(Place.CHAT, "busy one").get(5, TimeUnit.SECONDS), "Google も 429 なら訳せない");
            eq(true, Machine.resting(Engine.GOOGLE, Keys.get()), "429 のあとは休む");
            eq(null, Machine.forText(Place.CHAT, "busy two").get(5, TimeUnit.SECONDS), "休んでいる間は訳せない");
            eq(1, calls.size(), "休んでいる間は Google にも聞かない");
            now[0] += Machine.BUSY_FIRST_MS;
            eq(false, Machine.resting(Engine.GOOGLE, Keys.get()), "1 回目の休みは " + Machine.BUSY_FIRST_MS / 1000 + " 秒");
            Machine.forText(Place.CHAT, "busy three").get(5, TimeUnit.SECONDS);
            now[0] += Machine.BUSY_FIRST_MS;
            eq(true, Machine.resting(Engine.GOOGLE, Keys.get()), "2 回続けば倍休む");
            now[0] += Machine.BUSY_FIRST_MS;
            eq(false, Machine.resting(Engine.GOOGLE, Keys.get()), "2 回目は倍の長さで終わる");
            for (int i = 0; i < 12; i++) {
                Machine.forText(Place.CHAT, "busy more " + i).get(5, TimeUnit.SECONDS);
                now[0] += Machine.BUSY_MAX_MS;
            }
            eq(false, Machine.resting(Engine.GOOGLE, Keys.get()), "休みの長さには上限がある");

            // 訳せなかった文は、しばらく同じ文を頼み直さない
            googleStatus[0] = 500;
            eq(null, Machine.forText(Place.CHAT, "fail once").get(5, TimeUnit.SECONDS), "500 で訳せない");
            eq(false, Machine.resting(Engine.GOOGLE, Keys.get()), "500 では休まない");
            calls.clear();
            googleStatus[0] = 200;
            Machine.Result again = Machine.forText(Place.CHAT, "fail once").get(5, TimeUnit.SECONDS);
            eq(null, again, "さっき訳せなかった文はしばらく頼まない");
            eq(0, calls.size(), "外に聞かない");
            eq("[google]other line", Machine.forText(Place.CHAT, "other line").get(5, TimeUnit.SECONDS).ja(), "ほかの文は頼む");
            now[0] += Machine.FAILED_MS;
            eq("[google]fail once", Machine.forText(Place.CHAT, "fail once").get(5, TimeUnit.SECONDS).ja(), "しばらくたてば頼み直す");
        } finally {
            Machine.setClock(null);
            Machine.resetRests();
            Machine.setCaller(Providers::call);
            Keys.set(new Keys());
            try (var s = Files.walk(dir)) {
                s.sorted(java.util.Comparator.reverseOrder()).forEach(x -> x.toFile().delete());
            }
        }
    }

    private static void masker() {
        String text = "hey Steve_2 look at https://example.com/a?b=1 or discord.gg/abc, mail me at bob.k@mail.example.jp "
                + "or call 090-1234-5678, ping @Alice.W and add me Tom#1234, steve_2 too";
        Masker.Masked m = Masker.mask(text, List.of("Steve_2", "Ste"));
        String sent = m.text();
        for (String bad : List.of("Steve_2", "steve_2", "example.com", "discord.gg", "bob.k@", "1234-5678", "@Alice", "Tom#1234")) {
            eq(false, sent.contains(bad), "送る文に「" + bad + "」が残らない");
        }
        eq(true, sent.startsWith("hey {n"), "置き換えは {n番号} の形: " + sent);
        eq(text, m.restore(sent), "そのまま戻すと元の文");
        // 訳で印の順が変わっても、番号で戻る
        String fake = sent.replace("hey ", "やあ ").replace(" look at ", " 見て ");
        eq(text.replace("hey ", "やあ ").replace(" look at ", " 見て "), m.restore(fake), "訳のあとで戻す");
        // 印が消えたら、最後にかっこで添える（なくさない）
        Masker.Masked one = Masker.mask("thanks Steve_2", List.of("Steve_2"));
        eq("thanks {n1}", one.text(), "名前だけ");
        eq("ありがとう（Steve_2）", one.restore("ありがとう"), "消えた印は添える");
        eq("ありがとう Steve_2", one.restore("ありがとう { n1 }"), "空白の入った印も戻す");
        Masker.Masked none = Masker.mask("how are you doing today", List.of("Bob"));
        eq(false, none.changed(), "何も無ければ置き換えない");
        eq(false, Masker.mask("I have 1234 gold", List.of()).changed(), "4 けたの数字は残す");
        eq(true, Masker.mask("my id is 123456789", List.of()).changed(), "長い数字は消す");
        eq(false, Masker.mask("Bobby is here", List.of("Bob")).changed(), "名前の一部は消さない");
    }

    private static void providers() {
        eq("こんにちは、世界", Providers.parseGoogle("[[[\"こんにちは、\",\"Hello, \",null],[\"世界\",\"world\",null]],null,\"en\"]"),
                "Google の返事をつなぐ");
        eq("a &lt;b&gt; &amp; c", Providers.escapeXml("a <b> & c"), "XML のエスケープ");
        eq("a <b> & c", Providers.unescapeXml("a &lt;b&gt; &amp; c"), "XML を戻す");
        eq("{n1} さん、{n2} へ", Providers.restoreTokens("<x i=\"1\"/> さん、<x i=\"2\" /> へ"), "DeepL の伏せた印を戻す");
        eq("{n1} さん &lt;", Providers.restoreTokens("<x i=\"1\"></x> さん &amp;lt;"), "開いて閉じる形の印も戻す");
        eq("{n3} と {n4}", Providers.restoreTokens("<x i='3'/> と <x i=\"4\"> </x>"), "引用符や空白が違う印も戻す");
        Keys k = new Keys();
        k.deepl = "abcdef-secret-key:fx";
        eq("DeepL 403 key=***", k.hide("DeepL 403 key=abcdef-secret-key:fx"), "鍵をログに出さない");
        eq("Keys(伏せてあります)", k.toString(), "toString に鍵を出さない");
    }

    private static void order() throws Exception {
        Path dir = Files.createTempDirectory("wynntaro-machine");
        try {
            Files.writeString(dir.resolve("chat.json"), """
                    [ { "en": "Hello friend", "ja": "やあ、友よ" } ]""", StandardCharsets.UTF_8);
            Translations.setDir(dir);
            Translations.reload();
            Keys.set(new Keys());
            List<String> calls = Collections.synchronizedList(new ArrayList<>());
            Machine.setCaller((engine, text, keys) -> {
                calls.add(engine.id + ":" + text);
                if (engine == Engine.DEEPL && text.contains("fail")) throw new IllegalStateException("456 使い切り");
                return "[" + engine.id + "]" + text;
            });

            // 1. 訳ファイルにある文は外に聞かない
            Machine.Result r = Machine.forText(Place.CHAT, "Hello friend").get(5, TimeUnit.SECONDS);
            eq(true, r.fromFile(), "訳ファイルが先");
            eq("やあ、友よ", r.ja(), "訳ファイルの訳");
            eq(0, calls.size(), "訳ファイルにあれば聞かない");

            // 2. 鍵が無ければ Google。2 回目は覚えから
            r = Machine.forText(Place.CHAT, "Where is the bank").get(5, TimeUnit.SECONDS);
            eq(Engine.GOOGLE, r.engine(), "鍵なしは Google");
            eq(false, r.fromMemory(), "1 回目は聞く");
            r = Machine.forText(Place.CHAT, "Where is the bank").get(5, TimeUnit.SECONDS);
            eq(true, r.fromMemory(), "2 回目は覚えから");
            eq(1, calls.size(), "同じ文は二度聞かない");

            // 3. DeepL の鍵があれば DeepL（自動）。DeepL がだめなら Google
            Keys k = new Keys();
            k.deepl = "test-key:fx";
            Keys.set(k);
            eq(Engine.DEEPL, Machine.textEngine(), "鍵があれば自動で DeepL");
            r = Machine.forText(Place.CHAT, "Open the gate").get(5, TimeUnit.SECONDS);
            eq(Engine.DEEPL, r.engine(), "DeepL で訳す");
            r = Machine.forText(Place.CHAT, "please fail here").get(5, TimeUnit.SECONDS);
            eq(Engine.GOOGLE, r.engine(), "DeepL がだめなら Google");
            eq("[google]please fail here", r.ja(), "Google の訳");
            r = Machine.forText(Place.CHAT, "please fail here").get(5, TimeUnit.SECONDS);
            eq(true, r.fromMemory(), "Google で訳した分も覚えから出す");
            Keys.set(new Keys());

            // 4. 訳し中の文は二重に聞かない
            CountDownLatch gate = new CountDownLatch(1);
            AtomicInteger slow = new AtomicInteger();
            Machine.setCaller((engine, text, keys) -> {
                slow.incrementAndGet();
                gate.await(5, TimeUnit.SECONDS);
                return "遅い訳";
            });
            CompletableFuture<Machine.Result> a = Machine.forText(Place.CHAT, "Slow line");
            CompletableFuture<Machine.Result> b = Machine.forText(Place.CHAT, "Slow line");
            eq(true, a == b, "訳し中は同じ待ちを返す");
            gate.countDown();
            eq("遅い訳", a.get(5, TimeUnit.SECONDS).ja(), "届いた訳");
            eq(1, slow.get(), "1 回だけ聞いた");

            // 5. 本物の訳が配られたら、覚えた機械翻訳より本物
            Files.writeString(dir.resolve("chat.json"), """
                    [ { "en": "Hello friend", "ja": "やあ、友よ" }, { "en": "Where is the bank", "ja": "銀行はどこ？" } ]""",
                    StandardCharsets.UTF_8);
            Translations.reload();
            r = Machine.forText(Place.CHAT, "Where is the bank").get(5, TimeUnit.SECONDS);
            eq(true, r.fromFile(), "配られた訳が勝つ");
            eq("銀行はどこ？", r.ja(), "本物の訳");
            eq(null, Machine.memory().get(Engine.GOOGLE, "Where is the bank"), "覚えは消す");

            // 6. 発言はメモリだけ。ファイルには書かない
            Machine.setCaller((engine, text, keys) -> "[" + engine.id + "]" + text);
            r = Machine.forTalk("anyone selling a bow", List.of("Steve")).get(5, TimeUnit.SECONDS);
            eq(Engine.GOOGLE, r.engine(), "発言は Google");
            eq(true, Machine.talkNow("anyone selling a bow") != null, "発言の訳を覚える");
            Path file = dir.resolve("machine.json");
            Machine.memory().save(file);
            String saved = Files.readString(file, StandardCharsets.UTF_8);
            eq(false, saved.contains("anyone selling a bow"), "発言はファイルに書かない");
            eq(true, saved.contains("Open the gate"), "文の訳はファイルに書く");
            Memory back = new Memory();
            back.load(file);
            eq("[deepl]Open the gate", back.get(Engine.DEEPL, "Open the gate"), "ファイルから読み戻す");
            eq(null, back.get(Engine.GOOGLE, "anyone selling a bow"), "読み戻しても発言は無い");

            // 7. 発言を DeepL にしたときは、名前を消して送り、訳のあとで戻す
            k = new Keys();
            k.deepl = "test-key:fx";
            Keys.set(k);
            wynntaro.Settings.get().playerChatDeepl = true;
            List<String> sent = Collections.synchronizedList(new ArrayList<>());
            Machine.setCaller((engine, text, keys) -> {
                sent.add(engine.id + ":" + text);
                return "訳:" + text;
            });
            r = Machine.forTalk("Steve_2 want to trade with me", List.of("Steve_2")).get(5, TimeUnit.SECONDS);
            eq(Engine.DEEPL, r.engine(), "発言も DeepL");
            eq("deepl:{n1} want to trade with me", sent.get(0), "名前を消して送る");
            eq("訳:Steve_2 want to trade with me", r.ja(), "訳のあとで名前を戻す");
            wynntaro.Settings.get().playerChatDeepl = false;
            Keys.set(new Keys());

            // 8. 覚えの上限: 古いもの（長く使っていないもの）から捨てる
            Memory small = new Memory(3, 2);
            small.put(Engine.GOOGLE, "a", "あ", true);
            small.put(Engine.GOOGLE, "b", "い", true);
            small.put(Engine.GOOGLE, "c", "う", true);
            small.get(Engine.GOOGLE, "a");   // a を使った
            small.put(Engine.GOOGLE, "d", "え", true);
            eq(null, small.get(Engine.GOOGLE, "b"), "いちばん使っていない b を捨てる");
            eq("あ", small.get(Engine.GOOGLE, "a"), "使った a は残る");
            eq(3, small.keptSize(), "上限の数");
        } finally {
            Machine.setCaller(Providers::call);
            try (var s = Files.walk(dir)) {
                s.sorted(java.util.Comparator.reverseOrder()).forEach(x -> x.toFile().delete());
            }
        }
    }

    /** 数字だけ違う文は、数字を伏せた覚えから出す（発言は原文そのままだけ） */
    private static void numbers() throws Exception {
        Memory m = new Memory();
        m.put(Engine.GOOGLE, "You need 5 more kills", "あと5体倒す必要があります", true);
        eq("あと12体倒す必要があります", m.get(Engine.GOOGLE, "You need 12 more kills"), "数字だけ違う文は覚えから出し、数字を戻す");
        eq("あと5体倒す必要があります", m.get(Engine.GOOGLE, "You need 5 more kills"), "同じ文もそのまま出る");
        m.put(Engine.GOOGLE, "Collect 3 of 10 items", "10個中3個のアイテムを集める", true);
        eq("20個中7個のアイテムを集める", m.get(Engine.GOOGLE, "Collect 7 of 20 items"), "訳で数字の順が入れ替わっても合わせる");
        m.put(Engine.GOOGLE, "Wait 4 seconds", "少し待って", true);
        eq(null, m.get(Engine.GOOGLE, "Wait 9 seconds"), "数字の数が合わない訳は数字を伏せて使わない");
        eq("少し待って", m.get(Engine.GOOGLE, "Wait 4 seconds"), "そのときは原文そのままでだけ覚える");
        m.put(Engine.GOOGLE, "Hit 2 then 2 again", "2回、また2回", true);
        eq(null, m.get(Engine.GOOGLE, "Hit 3 then 4 again"), "同じ数字が 2 度出てどれか決められない訳は伏せない");
        m.put(Engine.GOOGLE, "Level 30 boss", "レベル99のボス", true);
        eq(null, m.get(Engine.GOOGLE, "Level 40 boss"), "原文に無い数字が訳にあれば伏せない");
        m.put(Engine.GOOGLE, "Gate 1,000 open", "門 1,000 が開く", true);
        eq("門 2,500 が開く", m.get(Engine.GOOGLE, "Gate 2,500 open"), "区切りのある数字");
        eq(null, m.get(Engine.DEEPL, "You need 12 more kills"), "訳し先ごとに覚える");
        m.forget("You need 99 more kills");
        eq(null, m.get(Engine.GOOGLE, "You need 12 more kills"), "本物の訳が配られたら数字を伏せた覚えも捨てる");

        // 発言は原文そのままだけ（数字を伏せると意味が変わる）
        m.put(Engine.GOOGLE, "selling 5 bows", "弓を5本売ります", false);
        eq(null, m.getTalk(Engine.GOOGLE, "selling 6 bows"), "発言は数字が違えば別の文");
        eq("弓を5本売ります", m.getTalk(Engine.GOOGLE, "selling 5 bows"), "発言の覚え");
        m.put(Engine.GOOGLE, "Open 3 chests", "宝箱を3つ開ける", true);
        eq(null, m.getTalk(Engine.GOOGLE, "Open 4 chests"), "発言では文の覚えの数字を伏せた形を使わない");

        // ファイルに書いて読み戻しても使える
        Path dir = Files.createTempDirectory("wynntaro-num");
        try {
            Path file = dir.resolve("machine.json");
            m.save(file);
            String saved = Files.readString(file, StandardCharsets.UTF_8);
            eq(true, saved.contains("Open {~} chests"), "数字を伏せた形で書く");
            Memory back = new Memory();
            back.load(file);
            eq("宝箱を8つ開ける", back.get(Engine.GOOGLE, "Open 8 chests"), "読み戻しても数字を戻せる");
        } finally {
            try (var s = Files.walk(dir)) {
                s.sorted(java.util.Comparator.reverseOrder()).forEach(x -> x.toFile().delete());
            }
        }

        // 機械翻訳の口でも、数字だけ違う文は訳し先に聞かない
        Path tdir = Files.createTempDirectory("wynntaro-num2");
        try {
            Translations.setDir(tdir);
            Translations.reload();
            Keys.set(new Keys());
            Machine.resetRests();
            List<String> calls = Collections.synchronizedList(new ArrayList<>());
            Machine.setCaller((engine, text, keys) -> {
                calls.add(text);
                return "宝の部屋 " + text.replaceAll("[^0-9]+", "") + " 番";
            });
            Machine.Result r = Machine.forText(Place.CHAT, "Treasure room 41").get(5, TimeUnit.SECONDS);
            eq("宝の部屋 41 番", r.ja(), "1 回目は聞く");
            r = Machine.forText(Place.CHAT, "Treasure room 42").get(5, TimeUnit.SECONDS);
            eq("宝の部屋 42 番", r.ja(), "数字だけ違う文は覚えから");
            eq(true, r.fromMemory(), "覚えから出した印");
            eq(1, calls.size(), "数字だけ違う文は聞かない");
        } finally {
            Machine.setCaller(Providers::call);
            try (var s = Files.walk(tdir)) {
                s.sorted(java.util.Comparator.reverseOrder()).forEach(x -> x.toFile().delete());
            }
        }
    }
}
