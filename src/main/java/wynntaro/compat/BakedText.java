package wynntaro.compat;

import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.contents.PlainTextContents;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import wynntaro.Original;
import wynntaro.Place;
import wynntaro.Translations;
import wynntaro.match.Dictionary;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

/**
 * 焼き込みの英語を訳す口（段 6 の続き）。BakedRewrite が WynnMod・WynnMarketSearch のクラスに足した呼び出しが、ここに来る。
 *
 * 受けるのは文字（String）・文字部品（Component）・文の表（String[][]）。訳は画面の言葉の表（gui.json と
 * gui-wynnmod.json・gui-wms.json）→ 用語表の順に引く。翻訳キーの部品は言語表に任せて触らない。
 * 訳が無い・その mod の手当てがオフ・原文を見るキーを押している・失敗したときは、受けた値をそのまま返す。
 * 訳の無い文は集めない（言葉の一覧は tools/ の道具で jar から作る）。
 * コンストラクタの中（機能のコンストラクタは訳を読み込む前の起動のときに動く）で作る部品は、ここで訳すと英語のまま固まるので、
 * 描くときに訳す部品（LateText）にする。
 */
public final class BakedText {
    private static final Logger LOG = LoggerFactory.getLogger("wynntaro");
    private static final Function<String, String> LOOKUP = BakedText::lookup;
    private static int failures;

    /** 文の表の訳の覚え（毎回作り直さないように） */
    private static Object lastTable;
    private static String[][] lastOut;
    private static int lastGeneration = -1;

    private BakedText() {}

    /** WynnMod のクラスから呼ばれる */
    public static Object wynnmod(Object value) {
        return apply(value, OtherMod.WYNNMOD);
    }

    /** WynnMarketSearch のクラスから呼ばれる */
    public static Object wms(Object value) {
        return apply(value, OtherMod.WMS);
    }

    private static Object apply(Object value, OtherMod mod) {
        try {
            if (value == null || !mod.on() || showingOriginal()) return value;
            if (value instanceof String s) {
                String ja = BakedWords.translate(s, LOOKUP);
                return ja == null ? s : ja;
            }
            if (value instanceof Component c) return component(c);
            if (value instanceof String[][] table) return table(table);
            return value;
        } catch (Throwable e) {
            if (failures++ < 5) LOG.warn("[wynntaro] {} の文を訳せませんでした（英語のまま出します）: {}", mod.label, e.toString());
            return value;
        }
    }

    /** 原文を見るキーを押しているか。キーを見るのは描く流れ（主のスレッド）からだけ（ほかのスレッドで作る知らせは訳す） */
    static boolean showingOriginal() {
        Minecraft mc = Minecraft.getInstance();
        return mc != null && mc.isSameThread() && Original.showing();
    }

    // ---- コンストラクタの中で作る部品（描くときに訳す） ----

    /** WynnMod のコンストラクタの中の Component.literal("…") の戻り（BakedRewrite が足す） */
    public static Object wynnmodLate(Object value) {
        return late(value, OtherMod.WYNNMOD);
    }

    /** WynnMod のコンストラクタの中の append("…") の文字（BakedRewrite が append(Component) に付け替える） */
    public static Object wynnmodLateText(Object value) {
        return lateText(value, OtherMod.WYNNMOD);
    }

    public static Object wmsLate(Object value) {
        return late(value, OtherMod.WMS);
    }

    public static Object wmsLateText(Object value) {
        return lateText(value, OtherMod.WMS);
    }

    /** 飾りの無い文字だけの部品なら、同じ文を描くときに訳す部品に替える。ほかはそのまま */
    private static Object late(Object value, OtherMod mod) {
        try {
            if (value instanceof MutableComponent c && c.getContents() instanceof PlainTextContents p
                    && c.getSiblings().isEmpty() && c.getStyle().isEmpty()) {
                return MutableComponent.create(new LateText(p.text(), mod));
            }
        } catch (Throwable e) {
            if (failures++ < 5) LOG.warn("[wynntaro] {} の文を訳す部品にできませんでした（英語のまま出します）: {}", mod.label, e.toString());
        }
        return value;
    }

    /** 文字を、描くときに訳す部品にする（append に渡すもの。文字が無ければ空の部品） */
    private static Object lateText(Object value, OtherMod mod) {
        String s = value instanceof String str ? str : String.valueOf(value);
        try {
            return MutableComponent.create(new LateText(s, mod));
        } catch (Throwable e) {
            if (failures++ < 5) LOG.warn("[wynntaro] {} の文を訳す部品にできませんでした（英語のまま出します）: {}", mod.label, e.toString());
            return Component.literal(s);
        }
    }

    /**
     * 描くとき（中身を読むとき）に訳す文字だけの中身。Minecraft の文字だけの中身（PlainTextContents）として振る舞うので、
     * 書き出し（保存・送る）も文字だけの部品として書かれる（そのときの訳の文字で）。
     * 訳ファイルを読み直したり、手当てをオン・オフしたら引き直す。
     * 原文を見るキーでは英語に戻さない（Minecraft は描いた形を言語ごとに覚えるので、押したり離したりで描く形と幅が食い違うため）。
     */
    static final class LateText implements PlainTextContents {
        final String en;
        private final OtherMod mod;
        private volatile Memo memo;

        private record Memo(int generation, boolean on, String text) {}

        LateText(String en, OtherMod mod) {
            this.en = en == null ? "" : en;
            this.mod = mod;
        }

        @Override
        public String text() {
            int g = Translations.generation();
            boolean on = mod.on();
            Memo m = memo;
            if (m != null && m.generation == g && m.on == on) return m.text;
            String ja = on ? BakedWords.translate(en, LOOKUP) : null;
            String t = ja == null ? en : ja;
            memo = new Memo(g, on, t);
            return t;
        }

        @Override
        public <T> Optional<T> visit(FormattedText.ContentConsumer<T> out) {
            return out.accept(text());
        }

        @Override
        public <T> Optional<T> visit(FormattedText.StyledContentConsumer<T> out, Style style) {
            return out.accept(style, text());
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof LateText l && l.en.equals(en) && l.mod == mod;
        }

        @Override
        public int hashCode() {
            return en.hashCode() * 31 + mod.hashCode();
        }

        @Override
        public String toString() {
            return "literal{" + text() + "}";
        }
    }

    /**
     * 文字部品: 翻訳キーが入っていなければ訳す。かけらが 1 つ（または全部同じ形）なら、まるごとの訳をその形で。
     * 形（色・押したときの動き）の違うかけらが 2 つ以上あれば、かけらごとに訳す。英字のかけらのどれかに訳が無ければ訳さない
     * （まるごと訳して 1 つ目の形にすると、2 つ目からの色や押したときの動きが消えるため）。
     */
    private static Component component(Component c) {
        if (WynnventoryText.fromLang(c)) return c;
        List<Style> styles = new ArrayList<>();
        List<String> texts = new ArrayList<>();
        c.visit((style, text) -> {
            if (!text.isEmpty()) {
                styles.add(style);
                texts.add(text);
            }
            return Optional.empty();
        }, Style.EMPTY);
        boolean oneStyle = true;
        for (Style s : styles) if (!s.equals(styles.get(0))) oneStyle = false;
        if (styles.size() <= 1 || oneStyle) {
            String ja = BakedWords.translate(c.getString(), LOOKUP);
            if (ja == null) return c;
            MutableComponent out = Component.literal(ja);
            return out.setStyle(styles.isEmpty() ? c.getStyle() : styles.get(0));
        }
        List<String> ja = pieces(texts, LOOKUP);
        if (ja == null) return c;
        MutableComponent out = Component.empty();
        for (int i = 0; i < ja.size(); i++) out.append(Component.literal(ja.get(i)).setStyle(styles.get(i)));
        return out;
    }

    /**
     * かけらごとの訳。英字のあるかけらが全部訳せたときだけ、訳したかけらの並び（英字の無いかけらはそのまま）。
     * どれか 1 つでも訳せなければ null。
     */
    static List<String> pieces(List<String> texts, Function<String, String> lookup) {
        List<String> out = new ArrayList<>(texts.size());
        boolean any = false;
        for (String t : texts) {
            if (BakedWords.key(t) == null) {
                out.add(t);
                continue;
            }
            String ja = BakedWords.translate(t, lookup);
            if (ja == null) return null;
            out.add(ja);
            any = true;
        }
        return any ? out : null;
    }

    private static synchronized String[][] table(String[][] table) {
        int g = Translations.generation();
        if (table == lastTable && g == lastGeneration && lastOut != null) return lastOut;
        String[][] out = BakedWords.lines(table, LOOKUP);
        lastTable = table;
        lastOut = out;
        lastGeneration = g;
        return out;
    }

    static Style firstStyle(Component c) {
        Style[] first = {null};
        c.visit((style, text) -> {
            if (!text.isEmpty()) {
                first[0] = style;
                return Optional.of(Boolean.TRUE);
            }
            return Optional.empty();
        }, Style.EMPTY);
        return first[0] == null ? c.getStyle() : first[0];
    }

    /** 画面の言葉の表 → 用語表 */
    private static String lookup(String en) {
        Dictionary.Hit h = Translations.lookup(Place.GUI, en);
        if (h != null) return h.plain();
        return Translations.term(en);
    }
}
