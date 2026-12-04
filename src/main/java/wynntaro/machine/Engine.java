package wynntaro.machine;

/**
 * 機械翻訳の訳し先。Google だけは鍵なし（translate.googleapis.com の gtx）。ほかは本人の鍵が要る。
 * id は設定ファイルと覚え（machine.json）のキーに使うので変えない。
 */
public enum Engine {
    GOOGLE("google", "Google 翻訳", false),
    DEEPL("deepl", "DeepL", true),
    MICROSOFT("microsoft", "Microsoft Translator", true),
    CLAUDE("claude", "Claude", true),
    GEMINI("gemini", "Gemini", true);

    public final String id;
    public final String label;
    public final boolean needsKey;

    Engine(String id, String label, boolean needsKey) {
        this.id = id;
        this.label = label;
        this.needsKey = needsKey;
    }

    public static Engine ofId(String id) {
        for (Engine e : values()) if (e.id.equals(id)) return e;
        return null;
    }
}
