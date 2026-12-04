package wynntaro.compat;

import java.util.List;
import java.util.Set;

/**
 * ほかの mod に英語で焼き込まれた文を訳すための決まり（どの呼び出しの前後に訳す口を足すか）。BakedRewrite が使う。
 * Minecraft のクラスを使わない（mixin の関所の中や確かめから使うため）。名前は相手の jar のまま（中間名）。
 *
 * 足す場所は 4 種類:
 * - sinks: 文字の定数をそのまま渡している呼び出し（Component.literal("…") など）。定数と呼び出しの間に訳す口を入れる
 * - allow: この文字の定数なら、どこで使っていても訳す口を通す（画面に描く文を変数を通さず直に渡している mod 用）
 * - getters: 名前・説明を返す呼び出し（設定の名前など）。戻ってきた値を訳す口に通す
 * - arrays: 画面に出す文の表（文字の 2 段の配列）を読むところ。読んだ表を訳す口に通す
 * どれも scope の中のクラス（excluded を除く）だけ。英語で見分けに使う文（String.equals や contains に渡す定数）は触らない。
 * keepFor の呼び出しにすぐ渡す値（探す欄に入れる名前など）にも付けない。
 */
public final class BakedRules {
    /** 訳す口のクラス（中の名前） */
    public static final String HELPER = "wynntaro/compat/BakedText";
    /** 訳す口の形（何でも受けて返す。戻りは元の型に直す） */
    public static final String HELPER_DESC = "(Ljava/lang/Object;)Ljava/lang/Object;";

    /** 名前・説明を返す呼び出しを見分ける */
    public interface Getter {
        boolean matches(String owner, String name, String desc, String inClass);
    }

    /**
     * keepFor: この呼び出しに（すぐ）渡す値には訳す口を付けない（英語のまま検索・比較に使うところ）。
     * 書き方は sinks と同じ「持ち主.名前(形)」。
     */
    public record Rules(String label, String helperName, List<String> scope, Set<String> excluded, Set<String> sinks,
                        Set<String> allow, Set<String> arrays, Getter getters, Set<String> keepFor) {
        /** この決まりで書き換えるクラスか（中の名前: a/b/C） */
        public boolean inScope(String internalName) {
            if (internalName == null || excluded.contains(internalName)) return false;
            for (String s : excluded) if (s.endsWith("/") && internalName.startsWith(s)) return false;
            for (String s : scope) if (internalName.startsWith(s)) return true;
            return false;
        }
    }

    private static final String LITERAL = "net/minecraft/class_2561.method_43470(Ljava/lang/String;)Lnet/minecraft/class_5250;";
    private static final String NULL_TO_EMPTY = "net/minecraft/class_2561.method_30163(Ljava/lang/String;)Lnet/minecraft/class_2561;";
    private static final String APPEND = "net/minecraft/class_5250.method_27693(Ljava/lang/String;)Lnet/minecraft/class_5250;";
    private static final String HINT = "net/minecraft/class_342.method_1887(Ljava/lang/String;)V";
    /** MutableComponent.append(Component)（append(String) を描くときに訳す部品に替えるときに使う） */
    public static final String APPEND_COMPONENT_NAME = "method_10852";
    public static final String APPEND_COMPONENT_DESC = "(Lnet/minecraft/class_2561;)Lnet/minecraft/class_5250;";
    /** Component の中の名前 */
    public static final String COMPONENT_TYPE = "net/minecraft/class_2561";

    /**
     * コンストラクタ（&lt;init&gt;・&lt;clinit&gt;）の中で、文字の定数から文字部品を作る呼び出し。機能のコンストラクタは
     * 訳を読み込む前（起動のとき）に動くので、ここで訳しても英語のまま固まる。そこで作った部品を「描くときに訳す部品」に替える
     * （BakedText.wynnmodLate など）。LATE_RESULT は戻ってきた部品を替え、LATE_APPEND（append(String)）は文字を部品にして
     * append(Component) に付け替える。
     */
    public static final Set<String> LATE_RESULT = Set.of(LITERAL, NULL_TO_EMPTY);
    public static final String LATE_APPEND = APPEND;

    /** 訳す口の名前の後ろに付ける名前（描くときに訳す部品にする口） */
    public static final String LATE_SUFFIX = "Late";
    public static final String LATE_TEXT_SUFFIX = "LateText";

    private static final String STRING = "()Ljava/lang/String;";
    private static final String COMPONENT = "()Lnet/minecraft/class_2561;";

    /** どの mod でも、訳した値を渡すと英語の比べ合わせが崩れる呼び出し */
    private static final Set<String> COMPARE = Set.of(
            "java/lang/String.equals(Ljava/lang/Object;)Z",
            "java/lang/String.equalsIgnoreCase(Ljava/lang/String;)Z",
            "java/lang/String.contains(Ljava/lang/CharSequence;)Z",
            "java/lang/String.startsWith(Ljava/lang/String;)Z",
            "java/lang/String.endsWith(Ljava/lang/String;)Z",
            "java/lang/String.compareTo(Ljava/lang/String;)I",
            "java/lang/String.compareToIgnoreCase(Ljava/lang/String;)I",
            "java/util/Objects.equals(Ljava/lang/Object;Ljava/lang/Object;)Z");

    private static Set<String> withCompare(String... more) {
        Set<String> s = new java.util.HashSet<>(COMPARE);
        s.addAll(List.of(more));
        return Set.copyOf(s);
    }

    /**
     * WynnMod 2.4.3（jar で確かめた）。設定画面・メニュー・統計などの画面と、機能の出す知らせ（オーバーレイ・チャットの知らせ）。
     * 設定の名前と説明は、画面で読むところ（getDisplayName などの戻り）で訳す。機能の探す欄（Feature.match）は Feature の中で
     * 名前を読むので、Feature は書き換えない（英語で探せるまま）。討伐戦の見分け（RaidState など）は scope の外。
     */
    public static final Rules WYNNMOD = new Rules("WynnMod", "wynnmod",
            List.of("com/wynnmod/screen/", "com/wynnmod/feature/", "com/wynnmod/wynncraft/abilitytree/tree/screen/",
                    "com/wynnmod/service/announcement/", "com/wynnmod/command/commands/"),
            Set.of("com/wynnmod/feature/Feature", "com/wynnmod/mixin/"),
            Set.of(LITERAL, NULL_TO_EMPTY, APPEND, HINT,
                    "com/wynnmod/util/text/TextBlock.addLine(Ljava/lang/String;)Lcom/wynnmod/util/text/TextBlock;",
                    "com/wynnmod/util/text/TextBlock.addTitle(Ljava/lang/String;)Lcom/wynnmod/util/text/TextBlock;",
                    "com/wynnmod/screen/widget/RelativeContainerWidget$Builder.addTitle(Ljava/lang/String;)V",
                    "com/wynnmod/util/general/McUtils.sendError(Ljava/lang/String;)V",
                    "com/wynnmod/util/general/McUtils.sendFeedback(Ljava/lang/String;)V",
                    "com/wynnmod/util/general/McUtils.sendSuccess(Ljava/lang/String;)V"),
            Set.of(),
            Set.of(),
            (owner, name, desc, inClass) -> {
                // 名前を読むのが画面と知らせの中だけ（機能の中では、名前から別の設定の名前を作ることがあるので触らない）
                if (!inClass.startsWith("com/wynnmod/screen/") && !inClass.startsWith("com/wynnmod/service/announcement/")) {
                    return false;
                }
                if (owner.equals("com/wynnmod/feature/Feature")) {
                    return (name.equals("getDisplayName") || name.equals("getDescription")) && desc.equals(STRING);
                }
                if (owner.startsWith("com/wynnmod/persistent/config/")) {
                    return (name.equals("getDisplayName") || name.equals("getDescription") || name.equals("getName")
                            || name.equals("getValueDisplay")) && (desc.equals(STRING) || desc.equals(COMPONENT));
                }
                // 選びの値の名前（FixedValueConfig の選択肢）。設定画面の中だけ（ほかでは名前で見分けることがあるため）
                if (owner.equals("com/wynnmod/util/enums/NameLinkedEnum")) {
                    return name.equals("getName") && desc.equals(STRING) && inClass.startsWith("com/wynnmod/screen/config/");
                }
                return false;
            },
            // パーティー一覧の設定ボタンなどで設定画面を開くとき、ConfigScreen が機能の名前（Feature.getDisplayName）を
            // そのまま探す欄に入れる。探すのは Feature.match が英語の名前で比べるので、ここに訳を渡すと一覧が空になる
            withCompare("com/wynnmod/screen/config/widget/FeatureEntryList.setSearch(Ljava/lang/String;)V"));

    /**
     * WynnMarketSearch 2.1.0（jar で確かめた）。検索の画面（説明の箱・並べ替えと履歴の欄・検索の欄）と /wms の返事。
     * 説明の箱と並べ替えの欄は文を Font に直に渡すので、allow と arrays で訳す。
     * 取引所に送る「cancel」（SearchGuiScreen）や、チャットの見分け（mixin の ChatHudMixin）は触らない。
     */
    public static final Rules WMS = new Rules("WynnMarketSearch", "wms",
            List.of("me/a0g/gui/", "me/a0g/command/", "me/a0g/WmsClient"),
            Set.of("me/a0g/mixin/", "me/a0g/api/"),
            Set.of(LITERAL, NULL_TO_EMPTY),
            Set.of("How it works", "Sort", "History", "(empty)", "A→Z", "Z→A"),
            Set.of("me/a0g/gui/widgets/InstructionsWidget.LINES[[Ljava/lang/String;"),
            (owner, name, desc, inClass) -> false,
            COMPARE);

    public static final List<Rules> ALL = List.of(WYNNMOD, WMS);

    private BakedRules() {}
}
