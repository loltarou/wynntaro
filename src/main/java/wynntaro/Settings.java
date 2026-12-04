package wynntaro;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import wynntaro.collect.Collector;
import wynntaro.compat.OtherMod;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 設定ファイル（config/wynntaro.json）。欄が足りないときは既定の値で埋めて書き直す。
 */
public final class Settings {
    private static final Logger LOG = LoggerFactory.getLogger("wynntaro");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    /** 場所ごとに訳すか（Place の id → オン・オフ） */
    public Map<String, Boolean> places = new LinkedHashMap<>();
    /** ほかの mod（WynnMod・Wynnventory・WynnMarketSearch）への手当てをするか（mod の id → オン・オフ。既定オン） */
    public Map<String, Boolean> mods = new LinkedHashMap<>();
    /**
     * ほかのプレイヤーの発言を機械翻訳するか（オンにすると発言の本文が Google などに送られる。名前は送らない）。
     * 既定はふつう版オン・送らない版オフ。欄の名前は段 1 のときのまま（設定ファイルを読み替えなくてよいように）
     */
    public Boolean playerChatGoogle;
    /** 発言を、本人の DeepL 鍵で訳すか（鍵がある人だけ。既定オフ）。送る前に名前などを消す */
    public boolean playerChatDeepl = false;
    /** 文の場所（会話・選択肢など。段 3 以降）の訳し先。auto は「DeepL の鍵があれば DeepL、なければ Google」。google・deepl・microsoft・claude・gemini も選べる */
    public String machineEngine = "auto";
    /**
     * 訳ファイルに無い文の場所（コンテンツブックのクエストの説明など。段 3 からは会話も）を機械翻訳するか。
     * オンにすると、その文が訳し先（Google など）に送られる。既定はふつう版オン・送らない版オフ
     */
    public Boolean machineText;
    /** 起動時に訳ファイルを自動で更新するか */
    public boolean autoUpdate = false;
    /** 訳のない文を受け口に送るか。null はまだ聞いていない（送らない）。送らない版では使わない */
    public Boolean sendMissing;
    /** 押している間は原文を見せるキー（Minecraft のキーの名前） */
    public String originalKey = "key.keyboard.left.shift";
    /** マウスを乗せているアイテムの原文の名前をコピーするキー */
    public String copyNameKey = "key.keyboard.c";
    /** 前の設定「アイテム名は原文のまま」（0.1.1 まで）。読むときに itemNames へ引き継ぐだけで、今は使わない */
    public boolean itemNamesOriginal = false;
    /**
     * アイテム名の出し方。ja は日本語だけ、en は原文（英語）のまま、both は併記
     * （説明の 1 行目は日本語の名前の下に英語の名前を薄い色で 1 行足す。1 行しか出せない所は「日本語（English）」）
     */
    public String itemNames;
    /**
     * 文の中の固有名詞（人名・地名など）の出し方。ja は日本語だけ、en は原文（英語）に戻す、both は「マクシー（Maxie）」と併記。
     * 会話・選択肢・チャット・クエストの説明・追跡・名札で使う
     */
    public String properNames = "ja";
    /** 会話の枠の日本語の字の大きさ（仮の値。ゲームで見て合わせる） */
    public float dialogueFontSize = 9f;
    /** 会話の枠の日本語の行の間（行の頭から次の行の頭まで。仮の値） */
    public int dialogueLineGap = 12;
    /** 会話の枠の日本語の上下の位置（下へ正。仮の値） */
    public float dialogueShift = 1f;
    /** 会話の枠の日本語の 1 行の幅（英語の行がこれより広ければ英語の幅に合わせる。仮の値） */
    public int dialogueWidth = 200;

    /** チャット・説明・画面の日本語を、Minecraft の粗い点の字（unifont）の代わりにドットの日本語の字（DotGothic16・PixelMplus）で描くか */
    public boolean smoothJapanese = true;
    /** ドットの日本語の字の大きさ（Minecraft の字の高さの単位）。点が画素にぴったり乗るよう、GUI の大きさに合わせて近い大きさに丸める（SmoothFont） */
    public float jaFontSize = 8f;
    /** ドットの日本語の字の上下の位置（下へ正） */
    public float jaFontShift = 0f;

    /** 設定の値の範囲 */
    public static final float FONT_MIN = 6f, FONT_MAX = 14f;
    public static final int GAP_MIN = 8, GAP_MAX = 16;
    public static final float SHIFT_MIN = -8f, SHIFT_MAX = 8f;
    public static final int WIDTH_MIN = 120, WIDTH_MAX = 360;

    private static volatile Settings current = new Settings();
    private static Path file;

    public static Settings get() {
        return current;
    }

    public boolean place(Place p) {
        return places.getOrDefault(p.id, true);
    }

    public boolean mod(OtherMod m) {
        return mods == null || mods.getOrDefault(m.id, true);
    }

    public boolean googleChat() {
        return Boolean.TRUE.equals(playerChatGoogle);
    }

    public boolean machineText() {
        return Boolean.TRUE.equals(machineText);
    }

    /** 読み込む（無ければ作る）。 */
    public static synchronized void load(Path path) {
        file = path;
        Settings s = null;
        boolean write = true;
        if (Files.exists(path)) {
            String why = null;
            try {
                s = GSON.fromJson(Files.readString(path, StandardCharsets.UTF_8), Settings.class);
                if (s == null) why = "中身が空です";
            } catch (Exception e) {
                why = e.toString();
            }
            if (why != null) {
                // 壊れた設定ファイルは黙って上書きせず、写しを残してから既定の設定で作り直す（手で直したものを失わないように）
                Path bad = backupBroken(path);
                if (bad != null) {
                    LOG.warn("[wynntaro] 設定ファイルが読めないので {} に写して、既定の設定で作り直しました（{}）", bad.getFileName(), why);
                } else {
                    // 写せなければ元のファイルは残し、今回は既定の設定で動くだけ（書き込まない）
                    write = false;
                    LOG.warn("[wynntaro] 設定ファイルが読めず写しも作れないので、ファイルはそのままで既定の設定で動きます（{}）", why);
                }
            }
        }
        if (s == null) s = new Settings();
        s.fill();
        current = s;
        if (write) save();
    }

    /**
     * 読めない設定ファイルの写しを作る（wynntaro.json.bad。もうあれば wynntaro.json.bad2、bad3 …）。
     * 作った写しの場所を返す。作れなければ null。
     */
    static Path backupBroken(Path path) {
        try {
            String name = path.getFileName().toString();
            for (int i = 1; i < 1000; i++) {
                Path bad = path.resolveSibling(name + ".bad" + (i == 1 ? "" : String.valueOf(i)));
                if (Files.exists(bad)) continue;
                Files.copy(path, bad);
                return bad;
            }
        } catch (Exception ignored) {
            // 写せなかった
        }
        return null;
    }

    private void fill() {
        if (places == null) places = new LinkedHashMap<>();
        for (Place p : Place.values()) places.putIfAbsent(p.id, true);
        if (mods == null) mods = new LinkedHashMap<>();
        for (OtherMod m : OtherMod.values()) mods.putIfAbsent(m.id, true);
        if (playerChatGoogle == null) playerChatGoogle = Collector.available();
        if (machineText == null) machineText = Collector.available();
        if (machineEngine == null || machineEngine.isBlank()) machineEngine = "auto";
        if (originalKey == null || originalKey.isBlank()) originalKey = "key.keyboard.left.shift";
        if (copyNameKey == null || copyNameKey.isBlank()) copyNameKey = "key.keyboard.c";
        if (itemNames == null || itemNames.isBlank()) itemNames = itemNamesOriginal ? "en" : "ja";
        itemNamesOriginal = "en".equals(itemNames);   // 前の版に戻したときも同じように見えるように
        if (properNames == null || properNames.isBlank()) properNames = "ja";
        dialogueFontSize = clamp(dialogueFontSize, FONT_MIN, FONT_MAX, 9f);
        dialogueLineGap = dialogueLineGap < GAP_MIN || dialogueLineGap > GAP_MAX ? 12 : dialogueLineGap;
        dialogueShift = clamp(dialogueShift, SHIFT_MIN, SHIFT_MAX, 1f);
        jaFontSize = clamp(jaFontSize, FONT_MIN, FONT_MAX, 8f);
        jaFontShift = clamp(jaFontShift, SHIFT_MIN, SHIFT_MAX, 0f);
        dialogueWidth = dialogueWidth < WIDTH_MIN || dialogueWidth > WIDTH_MAX ? 200 : dialogueWidth;
    }

    private static float clamp(float v, float min, float max, float dflt) {
        return Float.isNaN(v) || v < min || v > max ? dflt : v;
    }

    /** 書き出す（一時ファイルに書いてから入れ替える）。 */
    public static synchronized void save() {
        if (file == null) return;
        try {
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(tmp, GSON.toJson(current), StandardCharsets.UTF_8);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception e) {
            LOG.warn("[wynntaro] 設定ファイルを書けませんでした: {}", e.toString());
        }
    }
}
