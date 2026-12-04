package wynntaro.chat;

import java.util.ArrayList;
import java.util.List;

/** チャットの行の見分け方と、止めた行を来た順に出す列の確かめ（Minecraft は使わない） */
public final class ChatCheck {
    private static int passed;

    private ChatCheck() {}

    private static void eq(Object want, Object got, String what) {
        if (want == null ? got != null : !want.equals(got)) {
            throw new AssertionError(what + ": 期待 <" + want + "> 実際 <" + got + ">");
        }
        passed++;
    }

    public static int run() {
        passed = 0;
        talk();
        game();
        collect();
        ordered();
        return passed;
    }

    private static void talk() {
        String line = "À[Guild] Steve_2: anyone want to do a raid?";
        ChatLines.Talk t = ChatLines.parseTalk(line);
        eq("Steve_2", t.sender(), "発言の名前（記号・札を飛ばす）");
        eq("anyone want to do a raid?", t.body(), "発言の本文");
        eq("anyone want to do a raid?", line.substring(t.bodyStart()), "本文の位置は元の文字列で");
        t = ChatLines.parseTalk("Bob [WC3] shouts: selling mythic for 10 le");
        eq("Bob", t.sender(), "shouts の名前");
        eq("selling mythic for 10 le", t.body(), "shouts の本文");
        t = ChatLines.parseTalk("Alice ➤ Bob: are you online now");
        eq("Alice", t.sender(), "私信は送った人");
        eq("are you online now", t.body(), "私信の本文");
        eq(null, ChatLines.parseTalk("You have 3 soul points."), "発言でない文");
        eq(null, ChatLines.parseTalk("Steve: hi\nthere"), "改行のある文は発言として扱わない");
        eq(false, ChatLines.worthTranslating("gg"), "gg は訳さない");
        eq(false, ChatLines.worthTranslating("gg ez"), "短いのは訳さない");
        eq(true, ChatLines.worthTranslating("where is the trade market"), "ふつうの文は訳す");
        eq(false, ChatLines.worthTranslating("こんにちは everyone here"), "日本語が入っていれば訳さない");
        eq(false, ChatLines.worthTranslating("12345 67890"), "英字が無ければ訳さない");
    }

    private static void game() {
        ChatLines.Game g = ChatLines.gameText(" [1/5] Tasim: Hello there, traveller.");
        eq(true, g.npc(), "NPC のせりふ");
        eq("Tasim", g.speaker(), "話し手");
        eq("Hello there, traveller.", g.body(), "せりふの本文");
        eq(1, g.index(), "何番目か");
        eq(" [1/5] Tasim: ".length(), g.bodyStart(), "本文の位置");
        g = ChatLines.gameText("À You have found a secret!");
        eq(false, g.npc(), "お知らせ");
        eq("You have found a secret!", g.text(), "頭の記号と空白を飛ばす");
        eq(3, g.start(), "飛ばした長さ");
        eq(null, ChatLines.gameText(" ---- 123 ----"), "英字が無ければ探さない");
    }

    /** 受け口に集めてよい行と、仕掛けの付いた名前の見つけ方 */
    private static void collect() {
        eq(false, ChatLines.mayCollect("Steve_2: anyone want to do a raid?"), "「名前: 本文」の形は種類に関係なく集めない");
        eq(false, ChatLines.mayCollect("À[Guild] Steve_2: selling stuff here"), "札つきの発言の形も集めない");
        eq(true, ChatLines.mayCollect(" [1/5] Tasim: Hello there, traveller."), "NPC のせりふは集める");
        eq(true, ChatLines.mayCollect("You have found a secret!"), "お知らせは集める");
        eq(false, ChatLines.mayCollect(" ---- 123 ----"), "英字の無い行は集めない");

        List<ChatLines.Bit> bits = List.of(new ChatLines.Bit("[Guild] ", false), new ChatLines.Bit("Steve_2", true),
                new ChatLines.Bit(" has joined the party", false));
        eq(List.of("Steve_2"), ChatLines.interactiveNames(bits), "仕掛けの付いた名前を拾う");
        bits = List.of(new ChatLines.Bit("Ali", true), new ChatLines.Bit("ce42 found a chest", false));
        eq(List.of("Alice42"), ChatLines.interactiveNames(bits), "かけらにまたがる名前は 1 語として拾う");
        bits = List.of(new ChatLines.Bit("Click ", false), new ChatLines.Bit("Abcdefghijklmnopq", true));
        eq(null, ChatLines.interactiveNames(bits), "17 文字以上の語に仕掛けがあれば伏せきれない");
        bits = List.of(new ChatLines.Bit("Bob and ", false), new ChatLines.Bit("[a]", true));
        eq(List.of(), ChatLines.interactiveNames(bits), "2 文字以下は名前でない");
        bits = List.of(new ChatLines.Bit("Bob found a chest", false));
        eq(List.of(), ChatLines.interactiveNames(bits), "仕掛けが無ければ拾わない");
        bits = List.of(new ChatLines.Bit("The Roots of Corruption Event starting in 5m Click here!", true));
        eq(List.of(), ChatLines.interactiveNames(bits), "仕掛けの付いた文（3 語以上）の言葉は名前にしない");
        bits = List.of(new ChatLines.Bit("Click to visit xXSteve99's shop now", true));
        eq(List.of("xXSteve99"), ChatLines.interactiveNames(bits), "仕掛けの付いた文でも、名前の形の語は伏せる");
    }

    /** 列の 1 行（確かめ用） */
    private static final class Slot implements Ordered.Slot<String> {
        final String name;
        boolean ready;

        Slot(String name, boolean ready) {
            this.name = name;
            this.ready = ready;
        }

        public boolean ready() {
            return ready;
        }

        public String done() {
            return name + "(訳)";
        }

        public String timedOut() {
            return name + "(英語)";
        }
    }

    private static void ordered() {
        Ordered<String> q = new Ordered<>();
        Slot a = new Slot("A", false), b = new Slot("B", true), c = new Slot("C", false);
        q.add(a, 1500);
        q.add(b, 0);
        q.add(c, 1600);
        eq(List.of(), q.drain(100), "先頭が待っている間は、後ろが出せても出さない");
        a.ready = true;
        eq(List.of("A(訳)", "B(訳)"), q.drain(200), "先頭が届いたら、続けて出せるものまで出す");
        eq(List.of(), q.drain(1500), "C はまだ待つ");
        eq(List.of("C(英語)"), q.drain(1600), "1.5 秒を過ぎたら英語で出す");
        eq(true, q.isEmpty(), "空になる");

        Ordered<String> flood = new Ordered<>();
        List<String> want = new ArrayList<>();
        for (int i = 0; i <= Ordered.LIMIT; i++) {
            flood.add(new Slot("x" + i, false), 999_999);
            want.add("x" + i + "(英語)");
        }
        eq(want, flood.drain(0), "たまりすぎたら待たずに全部出す");
    }
}
