package wynntaro.compat;

import net.fabricmc.loader.api.FabricLoader;
import wynntaro.Settings;

/**
 * 手当てをするほかの mod（段 6）。入っているか（present）と、設定で手当てをオンにしているか（on）を答える。
 * 入っているかは FabricLoader に聞くだけで、相手のクラスは読み込まない。確かめの中など FabricLoader が無いときは「入っていない」。
 */
public enum OtherMod {
    WYNNMOD("wynnmod", "WynnMod", "WynnMod が作り直したアイテムの説明を、アイテムの説明の訳で書き換えます。"
            + "WynnMod の画面（設定・メニューなど）と知らせの言葉も、訳があれば日本語にします（開き直すと切り替わる所があります）。"
            + "WynnMod が入っている間は、WynnMod が討伐戦（レイド）の終わりを見分けるのに使う文（Raid Completed など）を英語のまま残します。"),
    WYNNVENTORY("wynnventory", "Wynnventory", "Wynnventory の言葉（設定画面・価格の窓・報酬の画面など）を日本語にします。"
            + "価格の窓は、訳したアイテムの説明の横に置き直します。言葉の表は切り替えたときに読み直します。"),
    WMS("wms", "WynnMarketSearch", "WynnMarketSearch の検索で、アイテム名の訳（カタカナ・ひらがな）でも当たるようにし、"
            + "一覧の行に入りきるなら訳した名前を添えます。取引所に送るのは英語の名前のままです。"
            + "検索の画面と設定画面の言葉も、訳があれば日本語にします。");

    /** mod の id（fabric.mod.json の id。設定ファイルの欄の名前にも使う） */
    public final String id;
    public final String label;
    public final String help;
    private Boolean present;

    OtherMod(String id, String label, String help) {
        this.id = id;
        this.label = label;
        this.help = help;
    }

    /** その mod が入っているか（一度聞いたら覚える） */
    public boolean present() {
        Boolean p = present;
        if (p == null) {
            p = loaded(id);
            present = p;
        }
        return p;
    }

    /** 入っていて、設定で手当てをオンにしているか */
    public boolean on() {
        return present() && Settings.get().mod(this);
    }

    static boolean loaded(String modId) {
        try {
            return FabricLoader.getInstance().isModLoaded(modId);
        } catch (Throwable e) {
            return false;
        }
    }
}
