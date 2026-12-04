package wynntaro;

/**
 * 訳す場所。id は訳ファイルの名前（chat.json、chat-quest.json のように「id」か「id-なにか」で始まる）と、設定の欄の名前に使う。
 * hud が true の場所（段 5: 空中の文字・スコアボードなど）は、設定画面では「そのほかの場所…」の中に並べる。
 */
public enum Place {
    CHAT("chat", "チャット", false),
    DIALOGUE("dialogue", "会話", false),
    TOOLTIP("tooltip", "アイテムの説明", false),
    /** 訳ファイルはアイテム名の表（説明の名前の行にも使う）。設定のオン・オフは「持っているアイテムの名前（ホットバーの上）」 */
    ITEM_NAME("item_name", "持っているアイテム名", true),
    GUI("gui", "Wynntils の画面", false),
    NOTIFICATION("notification", "通知", false),
    WORLD("world", "空中の文字・名札", true),
    SCOREBOARD("scoreboard", "スコアボード", true),
    BOSSBAR("bossbar", "ボスバー", true),
    TITLE("title", "タイトル", true),
    ACTIONBAR("actionbar", "アクションバー", true),
    TRACKER("tracker", "クエストの追跡", true),
    /** 地図の目印の文字（Wynntils のウェイポイントの説明）。訳は waypoint・world・tracker の表で探し、訳の無い文は world として集める */
    WAYPOINT("waypoint", "地図の目印", true);

    public final String id;
    public final String label;
    /** 段 5 の場所（画面の上に重ねて出る文字・空中の文字） */
    public final boolean hud;

    Place(String id, String label, boolean hud) {
        this.id = id;
        this.label = label;
        this.hud = hud;
    }

    /** 訳ファイルの名前（拡張子なし）からどの場所かを決める。当てはまらなければ null。 */
    public static Place ofFile(String stem) {
        for (Place p : values()) {
            if (stem.equals(p.id) || stem.startsWith(p.id + "-")) return p;
        }
        return null;
    }

    public static Place ofId(String id) {
        for (Place p : values()) if (p.id.equals(id)) return p;
        return null;
    }
}
