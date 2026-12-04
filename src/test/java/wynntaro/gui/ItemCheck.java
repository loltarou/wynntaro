package wynntaro.gui;

import wynntaro.Place;
import wynntaro.Translations;
import wynntaro.match.Dictionary;
import wynntaro.lang.LangTable;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 段 4 の確かめ: 言語表の重ね方（こちらの訳が勝つ・日本語でなければ何もしない）、検索の比べ方、
 * 本物の訳ファイル（アイテムの説明・アイテム名・画面の言葉・Wynntils の言葉）が読めて当たること。
 */
public final class ItemCheck {
    private static int passed;

    private ItemCheck() {}

    private static void eq(Object want, Object got, String what) {
        if (want == null ? got != null : !want.equals(got)) {
            throw new AssertionError(what + ": 期待 <" + want + "> 実際 <" + got + ">");
        }
        passed++;
    }

    public static int run() throws Exception {
        passed = 0;
        lang();
        search();
        notice();
        real();
        return passed;
    }

    private static void lang() {
        eq(true, LangTable.wanted(List.of("en_us", "ja_jp")), "英語の上に日本語を読むとき");
        eq(true, LangTable.wanted(List.of("en_us", "JA_JP")), "大文字でも");
        eq(false, LangTable.wanted(List.of("en_us")), "英語だけなら何もしない");
        eq(false, LangTable.wanted(List.of("en_us", "zh_cn")), "ほかの言語なら何もしない");
        eq(null, LangTable.apply(List.of("en_us"), Map.of("a", "b")), "日本語でなければ表を取り替えない");

        Map<String, String> base = new HashMap<>();
        base.put("feature.wynntils.foo.name", "Wynntils 自身の訳");
        base.put("key.inventory", "インベントリ");
        Map<String, String> ours = Map.of("feature.wynntils.foo.name", "こちらの訳", "feature.wynntils.bar.name", "新しい訳");
        Map<String, String> m = LangTable.merge(base, ours);
        eq("こちらの訳", m.get("feature.wynntils.foo.name"), "同じ鍵はこちらの訳が勝つ");
        eq("新しい訳", m.get("feature.wynntils.bar.name"), "無い鍵は足す");
        eq("インベントリ", m.get("key.inventory"), "ほかの鍵（Minecraft やほかのパック）はそのまま");
        eq("Wynntils 自身の訳", base.get("feature.wynntils.foo.name"), "元の表は書き換えない");
    }

    private static void search() {
        eq("アバンダンドチュニック", SearchText.norm("あばんだんど・チュニック"), "ひらがな→カタカナ、「・」を抜く");
        eq("ab", SearchText.norm("A B"), "空白を抜いて小文字に");
        eq(true, SearchText.ascii("Tunic"), "英語だけの言葉");
        eq(false, SearchText.ascii("チュニック"), "日本語入り");
        eq(false, SearchText.matches("Abandoned Tunic", "Tunic"), "英語で探すときは Wynntils に任せる");
    }

    // 同じ通知が重なって後ろに回数が付いたもの（原文を見るキーで原文に戻すとき、回数を外して引く）
    private static void notice() {
        NoticeCount.Split s = NoticeCount.split("村に入った [x3]");
        eq("村に入った", s == null ? null : s.base(), "回数の前の文");
        eq(3, s == null ? null : s.count(), "回数");
        eq(null, NoticeCount.split("村に入った"), "回数が無ければ分けない");
        eq(null, NoticeCount.split("[x2]"), "回数だけの文は分けない");
        eq(null, NoticeCount.split("Slot [x1] used"), "途中の [x1] は回数ではない");
        eq(" §7[x12]",NoticeCount.suffix(12), "Wynntils と同じ回数の印を付け直す");
    }

    private static void real() throws Exception {
        Path real = Path.of("translations", "ja_jp");
        if (!Files.exists(real.resolve("item_name.json"))) {
            System.out.println("（translations/ja_jp/item_name.json が無いので、本物のアイテムの訳の確かめは飛ばします）");
            return;
        }
        Translations.setDir(real);
        Translations.reload();
        int names = Translations.size(Place.ITEM_NAME), tips = Translations.size(Place.TOOLTIP), gui = Translations.size(Place.GUI);
        eq(true, names > 5000, "アイテム名を読む（" + names + " 件）");
        eq(true, tips > 200, "アイテムの説明の行を読む（" + tips + " 件）");
        eq(true, gui > 10000, "画面の言葉を読む（" + gui + " 件）");
        eq("アカースドエフィジー", Translations.lookup(Place.ITEM_NAME, "Accursed Effigy").ja(), "アイテム名はカタカナ");
        eq("移動速度", Translations.lookup(Place.GUI, "Walk Speed").ja(), "画面の言葉");
        eq("ティア 3 [", Translations.lookup(Place.TOOLTIP, "Tier 3 [").ja(), "説明の行（数字の穴）");
        // アビリティツリーの説明（tooltip-ability.json）: 2 行に折れた文はつないだ形で、数値の行は数字の穴で当たる
        Dictionary.Hit ab = Translations.lookup(Place.TOOLTIP, "Heal and Arcane Transfer will purify\nallies of all negative effects and fire.");
        eq(true, ab != null && ab.ja().startsWith("ヒールとアーケイントランスファー"), "アビリティの説明（2 行に折れた文）");
        Dictionary.Hit cd = Translations.lookup(Place.TOOLTIP, "Cooldown: 3s");
        eq("クールダウン: 3秒", cd == null ? null : cd.ja(), "アビリティの数値の行");
        Dictionary.Hit dmg = Translations.lookup(Place.TOOLTIP, "( Damage: 987%) ( Earth: 12%)");
        eq("（ダメージ: 987%）（地: 12%）", dmg == null ? null : dmg.ja(), "アビリティの数値の行（数字だけ違っても当たる）");
        Dictionary.Hit bash = Translations.lookup(Place.TOOLTIP, "Bash will cast 7 times consecutively at double the speed.");
        eq(true, bash != null && bash.ja().contains("7 回"), "アビリティの説明の文（数字だけ違っても当たる）");
        Dictionary.Hit ap = Translations.lookup(Place.TOOLTIP, "Ability Points: 2");
        eq("アビリティポイント: 2", ap == null ? null : ap.ja(), "アビリティポイントの行");
        // スキルポイントの画面（アイコン入りの折れた文）と、地図の領地の説明
        Dictionary.Hit sk = Translations.lookup(Place.TOOLTIP, "Each point in this skill will\nincrease the chance to do a\ncritical hit (doubling damage),\nand increase the 󰀆 Thunder\ndamage you may inflict");
        eq(true, sk != null && sk.ja().contains("クリティカル"), "スキルの説明（アイコン入り・4 行）");
        Dictionary.Hit up = Translations.lookup(Place.TOOLTIP, "Upgrade your 󰀆 Dexterity skill");
        eq("器用さのスキルを上げる", up == null ? null : up.ja(), "スキルの見出し（アイコン入り）");
        Dictionary.Hit upName = Translations.lookup(Place.ITEM_NAME, "Upgrade your 󰀆 Strength skill");
        eq(true, upName != null && upName.ja().contains("筋力のスキルを上げる"), "スキルの見出し（アイテム名として、アイコン入り）");
        Dictionary.Hit len = Translations.lookup(Place.GUI, "Length: Medium");
        eq("長さ: 普通", len == null ? null : len.ja(), "コンテンツブックの長さ");
        Dictionary.Hit eff = Translations.lookup(Place.TOOLTIP, "❤ Effective Health: 28,695");
        eq(true, eff != null && eff.ja().contains("実質体力"), "戦闘情報の実質体力");
        Dictionary.Hit ore = Translations.lookup(Place.GUI, "7/300 Ore stored");
        eq("鉱石の蓄え 7/300", ore == null ? null : ore.ja(), "領地の資源の行");
        eq(true, SearchText.matches("Accursed Effigy", "えふぃじー"), "ひらがなでアイテム名を探せる");
        eq(false, SearchText.matches("Acid Magma", "えふぃじー"), "違う名前は当たらない");
        Map<String, String> lang = LangTable.load();
        eq(true, lang.size() > 1500, "Wynntils の言葉の訳を読む（" + lang.size() + " 件）");
        eq(true, Translations.size(Place.CHAT) > 0 && Translations.lookup(Place.CHAT, "command.wynntils.ping.add1") == null,
                "Wynntils の言葉の表は照合の辞書には入れない");
        System.out.println("本物のアイテムの訳: 名前 " + names + " 件、説明の行 " + tips + " 件、画面 " + gui + " 件、Wynntils の言葉 " + lang.size() + " 件");
    }
}
