package wynntaro.compat;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import wynntaro.Settings;
import wynntaro.Translations;
import wynntaro.lang.LangTable;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * 段 6 の確かめ: WynnMod の英語のまま残す文の見分け、Wynnventory の焼き込みの文の置き換え・集めてよい文、
 * WynnMarketSearch の行に添える名前の切り方、言葉の訳ファイルの選び方、mod ごとの mixin 設定ファイルの形、
 * 相手の mod がいないときは何もしないこと。焼き込みの英語を訳す決まりと jar の書き換えは BakedCheck。
 */
public final class CompatCheck {
    private static int passed;

    private CompatCheck() {}

    private static void eq(Object want, Object got, String what) {
        if (want == null ? got != null : !want.equals(got)) {
            throw new AssertionError(what + ": 期待 <" + want + "> 実際 <" + got + ">");
        }
        passed++;
    }

    public static int run() throws Exception {
        passed = 0;
        wynnModKeep();
        toast();
        collectable();
        fit();
        absent();
        lang();
        configs();
        passed += BakedCheck.run();
        return passed;
    }

    private static void wynnModKeep() {
        eq(true, WynnModKeep.matches("Raid Completed!"), "討伐戦の勝ちのチャット");
        eq(true, WynnModKeep.matches("§6§lRaid Failed!"), "討伐戦の負けのチャット（色つき）");
        eq(true, WynnModKeep.matches("Raid Completed"), "討伐戦の勝ちのタイトル");
        eq(true, WynnModKeep.matches("Time Elapsed: 12:34"), "かかった時間の行");
        eq(true, WynnModKeep.matches("Hover for more info: 12.5k Combat Experience"), "経験値の行");
        eq(false, WynnModKeep.matches("Raid Party"), "ほかの討伐戦の言葉は訳す");
        eq(false, WynnModKeep.matches("The Nameless Anomaly"), "関係のない文は訳す");
        eq(false, WynnModKeep.matches(""), "空の文");
        eq(false, WynnModKeep.matches(null), "無い文");
        eq(true, WynnModKeep.matches("󟿼 Steve_2 has chosen the Vigor buff!"), "強化を取ったチャット（BUFF_TAKEN_PATTERN）");
        eq(true, WynnModKeep.matches("󟿼󟿿 Steve_2 would like to start The Canyon Colossus!"),
                "討伐戦を始める誘い（RAID_START_PATTERN）");
        eq(false, WynnModKeep.matches("You have chosen a path"), "似ているだけの文は訳す");
    }

    private static void toast() {
        Map<String, String> names = Map.of("Thrundacrack", "スランダクラック");
        Map<String, String> pools = Map.of("COTL", "失われた谷");
        eq("§5スランダクラック§7（§b失われた谷§7）",
                WynnventoryWords.toast("§5Thrundacrack§7 in §bCOTL", names::get, pools::get), "アイテム名と箱の名前を訳す");
        eq("§5スランダクラック§7（§bSE§7）",
                WynnventoryWords.toast("§5Thrundacrack§7 in §bSE", names::get, pools::get), "箱の名前の訳が無ければ英語のまま");
        eq("Some Item（失われた谷）", WynnventoryWords.toast("Some Item in COTL", names::get, pools::get), "色の無い形");
        eq(null, WynnventoryWords.toast("§5Unknown§7 in §bSE", names::get, pools::get), "どちらの訳も無ければ置き換えない");
        eq("ほか 3 件…", WynnventoryWords.toast("3 more...", names::get, pools::get), "残りの件数");
        eq("§7ほか 12 件…", WynnventoryWords.toast("§712 more...", names::get, pools::get), "残りの件数（色つき）");
        eq(null, WynnventoryWords.toast("Favourite Found", names::get, pools::get), "形の違う文は置き換えない");
        eq(null, WynnventoryWords.toast(null, names::get, pools::get), "無い文");
    }

    private static void collectable() {
        eq(true, WynnventoryWords.collectable("Filters"), "見出しは集める");
        eq(true, WynnventoryWords.collectable("No data yet."), "焼き込みの文は集める");
        eq(false, WynnventoryWords.collectable("12"), "数字だけは集めない");
        eq(false, WynnventoryWords.collectable("  "), "空白だけは集めない");
        eq(false, WynnventoryWords.collectable("§cRed"), "色の印の残った文は集めない");
        eq(false, WynnventoryWords.collectable("a".repeat(30) + " " + "b".repeat(60)), "長すぎる文は集めない");
        eq(false, WynnventoryWords.collectable(null), "無い文");
    }

    private static void fit() {
        java.util.function.ToIntFunction<String> w = s -> s.length() * 6;
        eq("アバンダンド", WmsText.fit("アバンダンド", 100, w), "入るならそのまま");
        eq("あいうえお…", WmsText.fit("あいうえおかきくけこ", 40, w), "入らなければ後ろを「…」に");
        eq(null, WmsText.fit("あいうえお", 10, w), "場所が狭すぎれば添えない");
        eq(null, WmsText.fit("あいうえお", 24, s -> s.length() * 20), "2 字も入らなければ添えない");
        eq(null, WmsText.fit("", 100, w), "空の訳は添えない");
        int[] measured = {0};
        java.util.function.ToIntFunction<String> counting = s -> {
            measured[0]++;
            return s.length() * 6;
        };
        eq("あいうえお…", WmsText.fitMemo("あいうえおかきくけこ", 40, counting), "覚えつきでも同じ切り方");
        int once = measured[0];
        eq("あいうえお…", WmsText.fitMemo("あいうえおかきくけこ", 40, counting), "2 回目は覚えから");
        eq(once, measured[0], "2 回目は字の幅を測り直さない");
        eq(null, WmsText.fitMemo("あいうえお", 10, counting), "入らない組も覚える");
        eq("あいうえおかき…", WmsText.fitMemo("あいうえおかきくけこ", 50, counting), "幅が違えば別に覚える");
        for (int i = 0; i < WmsText.FITS_MAX + 5; i++) WmsText.fitMemo("名前" + i, 100, w);
        eq(true, WmsText.fitsSize() <= WmsText.FITS_MAX, "覚えには上限がある");

        // 価格の窓の横の説明: 直前と同じ行か
        net.minecraft.network.chat.Component a = net.minecraft.network.chat.Component.literal("Sword");
        List<net.minecraft.network.chat.Component> l1 = new java.util.ArrayList<>(List.of(a));
        eq(true, WynnventoryText.sameLines(l1, l1), "同じ list");
        eq(true, WynnventoryText.sameLines(l1, List.of(net.minecraft.network.chat.Component.literal("Sword"))), "作り直しても中身が同じなら同じ");
        eq(false, WynnventoryText.sameLines(l1, List.of(net.minecraft.network.chat.Component.literal("Bow"))), "中身が違えば違う");
        eq(false, WynnventoryText.sameLines(l1, List.of()), "行の数が違えば違う");
    }

    private static void absent() {
        for (OtherMod m : OtherMod.values()) {
            eq(false, m.present(), m.label + " が入っていないときは「入っていない」");
            eq(false, m.on(), m.label + " が入っていないときは手当てをしない");
        }
        eq(true, new Settings().mod(OtherMod.WYNNVENTORY), "手当ての設定は既定でオン");
        eq(false, WynnModKeep.keep("Raid Completed!"), "WynnMod が入っていなければ討伐戦の文も訳す");
        eq(false, WmsText.matches("Accursed Effigy", "えふぃじー"), "WynnMarketSearch が入っていなければ比べ直さない");
        eq(false, new Gate.ForWynnMod().shouldApplyMixin("com.wynnmod.Nothing", "wynntaro.compat.mixin.wynnmod.X"),
                "読み込み器の無いところでは差し込まない");
    }

    private static void lang() throws Exception {
        eq(List.of("lang-wynntils.json"), LangTable.files(false), "Wynnventory の手当てがオフなら Wynntils の言葉だけ");
        eq(List.of("lang-wynntils.json", "lang-wynnventory.json"), LangTable.files(true), "オンなら Wynnventory の言葉も重ねる");
        Path real = Path.of("translations", "ja_jp");
        Path f = real.resolve("lang-wynnventory.json");
        if (!Files.exists(f)) {
            System.out.println("（translations/ja_jp/lang-wynnventory.json が無いので、本物の Wynnventory の言葉の確かめは飛ばします）");
            return;
        }
        JsonObject o = JsonParser.parseString(Files.readString(f, StandardCharsets.UTF_8)).getAsJsonObject();
        int keys = 0, done = 0;
        for (Map.Entry<String, JsonElement> e : o.entrySet()) {
            if (e.getKey().startsWith("_")) continue;
            keys++;
            if (!e.getValue().getAsString().isEmpty()) done++;
        }
        eq(true, keys >= 100, "Wynnventory の言葉の鍵が全部ある（" + keys + " 件）");
        Path before = Translations.dir();
        Translations.setDir(real);
        try {
            eq(done, LangTable.load("lang-wynnventory.json").size(), "訳の空の鍵（まだ訳していないもの）は重ねない");
        } finally {
            Translations.setDir(before);
        }
        eq(true, Files.exists(real.resolve("gui-wynnventory.json")), "焼き込みの文の訳ファイルがある");
        JsonObject v = JsonParser.parseString(Files.readString(real.resolve("version.json"), StandardCharsets.UTF_8)).getAsJsonObject();
        eq(true, v.getAsJsonObject("files").has("lang-wynnventory.json") && v.getAsJsonObject("files").has("gui-wynnventory.json"),
                "version.json に新しい訳ファイルが載っている");
        System.out.println("Wynnventory の言葉: " + keys + " 件（訳あり " + done + " 件）");
    }

    private static void configs() throws Exception {
        String[][] all = {
                {"wynntaro.wynnmod.mixins.json", "wynntaro.compat.mixin.wynnmod", "wynnmod"},
                {"wynntaro.wynnventory.mixins.json", "wynntaro.compat.mixin.wynnventory", "wynnventory"},
                {"wynntaro.wms.mixins.json", "wynntaro.compat.mixin.wms", "wms"},
        };
        ClassLoader cl = CompatCheck.class.getClassLoader();
        for (String[] c : all) {
            JsonObject o;
            try (InputStream in = cl.getResourceAsStream(c[0])) {
                if (in == null) throw new AssertionError(c[0] + " がありません");
                o = JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
            }
            eq(false, o.get("required").getAsBoolean(), c[0] + " は無くても止めない");
            eq(0, o.getAsJsonObject("injectors").get("defaultRequire").getAsInt(), c[0] + " は当たらなくても止めない");
            eq(c[1], o.get("package").getAsString(), c[0] + " の包み");
            Class<?> plugin = Class.forName(o.get("plugin").getAsString(), false, cl);
            eq(true, Gate.class.isAssignableFrom(plugin), c[0] + " の関所");
            Gate g = (Gate) plugin.getDeclaredConstructor().newInstance();
            eq(c[2], g.modId(), c[0] + " の関所が見る mod");
            for (JsonElement m : o.getAsJsonArray("client")) {
                Class.forName(c[1] + "." + m.getAsString(), false, cl);
                passed++;
            }
        }
    }
}
