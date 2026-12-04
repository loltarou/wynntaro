package wynntaro.machine;

import wynntaro.Place;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 受け口の DeepL の訳（GET /v2/machine の返事）を受け取って、出ている機械翻訳を置き換えるまでの確かめ。
 * 返事の形を読む・穴の数が合わない訳は捨てる・名前と数字を戻す・Google の覚えより先に使う・届いたら知らせる・手元に残す。
 */
public final class SharedCheck {
    private static int passed;

    private SharedCheck() {}

    private static void eq(Object want, Object got, String what) {
        if (want == null ? got != null : !want.equals(got)) {
            throw new AssertionError(what + ": 期待 <" + want + "> 実際 <" + got + ">");
        }
        passed++;
    }

    public static int run() throws Exception {
        passed = 0;
        Path dir = Files.createTempDirectory("wynntaro-shared");
        try {
            Shared.clearForCheck();
            Shared.setup(dir.resolve("machine-shared.json"));
            AtomicInteger told = new AtomicInteger();
            Shared.listen(told::incrementAndGet);
            eq(0L, Shared.last(), "初めは 0 番から");

            String en = "Bring {u} back {~} sheep before nightfall, please.";
            int added = Shared.acceptJson("""
                    {"rows":[
                      {"id":7,"place":"dialogue","text":"Bring {u} back {~} sheep before nightfall, please.","quest":"Sheep Quest","speaker":"Farmer","ja":"{u} を連れて、日が暮れる前に羊を {~} 匹戻して。","engine":"deepl"},
                      {"id":8,"place":"dialogue","text":"Broken {~} row","quest":"Q","speaker":"","ja":"穴が足りない","engine":"deepl"},
                      {"id":9,"place":"nowhere","text":"Unknown place","ja":"場所が無い","engine":"deepl"}
                    ],"last":9}""");
            eq(1, added, "使える訳だけ足す（穴の数が合わない・場所が分からないものは捨てる）");
            eq(9L, Shared.last(), "次は 9 番の後から");
            eq(1, told.get(), "届いたら知らせる");
            Shared.Row r = Shared.lookup(Place.DIALOGUE, "Bring Steve_2 back 12 sheep before nightfall, please.");
            eq("Steve_2 を連れて、日が暮れる前に羊を 12 匹戻して。", r.ja(), "名前と数字を戻す");
            eq(Engine.DEEPL, r.engine(), "DeepL の印");
            eq("Sheep Quest", r.quest(), "クエスト");
            eq(null, Shared.lookup(Place.CHAT, "Bring Steve_2 back 12 sheep before nightfall, please."), "場所が違えば使わない");
            eq(null, Shared.lookup(Place.DIALOGUE, "Something else entirely."), "無い文");

            // Google で覚えていた文でも、受け口の DeepL の訳を先に出す
            String text = "Bring Alex back 3 sheep before nightfall, please.";
            Machine.memory().put(Engine.GOOGLE, text, "Google の訳", true);
            Machine.Result now = Machine.now(Place.DIALOGUE, text);
            eq(Engine.DEEPL, now.engine(), "Google の覚えより DeepL");
            eq("Alex を連れて、日が暮れる前に羊を 3 匹戻して。", now.ja(), "DeepL の訳");
            // 置き換えた訳は覚えにも入れる（DeepL の分は Google の覚えより先に）
            String other = "A line only remembered by its DeepL translation.";
            Machine.memory().put(Engine.GOOGLE, other, "Google", true);
            Machine.remember(Engine.DEEPL, other, "DeepL の訳");
            eq("DeepL の訳", Machine.now(Place.DIALOGUE, other).ja(), "覚えの DeepL の分を先に");
            eq(Engine.DEEPL, Machine.now(Place.DIALOGUE, other).engine(), "覚えの DeepL の印");

            // 同じ文の訳が新しく来たら入れ替わる。もう持っている番号より前の分は送ってこない前提で last は戻らない
            eq(1, Shared.acceptJson("""
                    {"rows":[{"id":10,"place":"dialogue","text":"Bring {u} back {~} sheep before nightfall, please.","ja":"{u} と羊 {~} 匹を戻して。","engine":"deepl"}],"last":10}"""),
                    "同じ文の新しい訳");
            eq("Kim と羊 2 匹を戻して。", Shared.lookup(Place.DIALOGUE, "Bring Kim back 2 sheep before nightfall, please.").ja(), "新しい訳を使う");
            eq(0, Shared.acceptJson("{\"rows\":[],\"last\":10}"), "何も無い返事");
            eq(2, told.get(), "何も足さなければ知らせない");

            // 手元に残したものを読み直す
            Shared.clearForCheck();
            eq(0, Shared.size(), "空にした");
            Shared.setup(dir.resolve("machine-shared.json"));
            eq(1, Shared.size(), "手元の写しを読む");
            eq(10L, Shared.last(), "続きの番号も残る");
            eq("Kim と羊 2 匹を戻して。", Shared.lookup(Place.DIALOGUE, "Bring Kim back 2 sheep before nightfall, please.").ja(), "読み直しても引ける");
            eq(true, en.contains("{u}"), "鍵は受け口に集めたときと同じ形");
        } finally {
            Shared.clearForCheck();
            try (var s = Files.walk(dir)) {
                s.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
            }
        }
        return passed;
    }
}
