package wynntaro.machine;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * 本人の機械翻訳の鍵（config/wynntaro/keys.json）。
 *
 * 設定ファイル（wynntaro.json）と分けて置くのは、設定ファイルを人に渡したりモッドパックに入れたりしたときに、
 * 鍵まで一緒に渡らないようにするため。鍵はこのファイルにだけ置き、訳す相手（DeepL など）に付けて送るだけで、
 * 受け口にもほかのどこにも送らない。ログにも出さない（toString も中身を出さない）。
 */
public final class Keys {
    private static final Logger LOG = LoggerFactory.getLogger("wynntaro");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    public String deepl = "";
    public String microsoft = "";
    /** Microsoft Translator の地域（global のリソースなら空のまま） */
    public String microsoftRegion = "";
    public String claude = "";
    /** Claude のモデル。空なら既定 */
    public String claudeModel = "";
    public String gemini = "";
    /** Gemini のモデル。空なら既定 */
    public String geminiModel = "";

    private static volatile Keys current = new Keys();
    private static Path file;

    public static Keys get() {
        return current;
    }

    /** その訳し先の鍵があるか（Google はいつも true） */
    public boolean has(Engine e) {
        return !key(e).isEmpty() || !e.needsKey;
    }

    public String key(Engine e) {
        String k = switch (e) {
            case GOOGLE -> "";
            case DEEPL -> deepl;
            case MICROSOFT -> microsoft;
            case CLAUDE -> claude;
            case GEMINI -> gemini;
        };
        return k == null ? "" : k.strip();
    }

    /** 文の中に鍵が入っていたら伏せる（相手のエラーの文をログに出す前に通す） */
    public String hide(String s) {
        if (s == null) return "";
        for (Engine e : Engine.values()) {
            String k = key(e);
            if (k.length() >= 6) s = s.replace(k, "***");
        }
        return s;
    }

    @Override
    public String toString() {
        return "Keys(伏せてあります)";
    }

    public static synchronized void load(Path path) {
        file = path;
        Keys k = null;
        try {
            if (Files.exists(path)) k = GSON.fromJson(Files.readString(path, StandardCharsets.UTF_8), Keys.class);
        } catch (Exception e) {
            // 中身は出さない
            LOG.warn("[wynntaro] 鍵のファイルが読めないので、鍵なしで動きます（{}）", e.getClass().getSimpleName());
        }
        if (k == null) k = new Keys();
        k.fill();
        current = k;
    }

    /** テスト用: 鍵を直接入れる（ファイルには書かない） */
    static void set(Keys k) {
        k.fill();
        current = k;
    }

    private void fill() {
        if (deepl == null) deepl = "";
        if (microsoft == null) microsoft = "";
        if (microsoftRegion == null) microsoftRegion = "";
        if (claude == null) claude = "";
        if (claudeModel == null) claudeModel = "";
        if (gemini == null) gemini = "";
        if (geminiModel == null) geminiModel = "";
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
            LOG.warn("[wynntaro] 鍵のファイルを書けませんでした: {}", e.getClass().getSimpleName());
        }
    }
}
