package wynntaro.text;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.font.providers.TrueTypeGlyphProviderDefinition;
import net.minecraft.resources.Identifier;
import wynntaro.Settings;

/**
 * チャット・説明・画面の日本語を、ドットの日本語の字で描くための字の定義。
 *
 * Minecraft は、自分のフォントに無い字（日本語）を unifont（16×16 の点の字を半分にしたもの）で描くので粗く見える。
 * そこで unifont の字の表（minecraft:include/unifont）のいちばん前に、日本語の字だけを持つドットの字を差し込む（FontManagerMixin）。
 * unifont にたどり着く字だけが変わるので、英語・Wynncraft の絵の字・記号はそのまま。
 *
 * ドットの字は、字の 1 点が画面の画素の整数個にぴったり乗るときだけくっきり出る。乗らないと線が 1 画素と 2 画素に
 * ばらついて二重に見える（GUI の大きさ 3 で 16 点の字を使うと 1 点が 1.5 画素になる。2026-12-04 に見つけた）。
 * そこで 1 文字の点の数がちがう字を 3 つ持ち、いまの GUI の大きさで 1 点がぴったり整数の画素になるものを選ぶ:
 *   DotGothic16（16 点）… GUI 2・4・6・8、PixelMplus12（12 点）… GUI 3・6、PixelMplus10（10 点）… GUI 5。
 * どれも割り切れない大きさ（GUI 1・7 など）では、字の大きさを少し変えて割り切れるようにする。
 * 字の細かさ（oversample）は GUI の大きさと同じにする（字の絵の 1 画素 = 画面の 1 画素）。
 * GUI の大きさが変わったら、字を作り直す（reloadIfScaleChanged）。
 */
public final class SmoothFont {
    public static final Identifier TARGET = Identifier.fromNamespaceAndPath("minecraft", "include/unifont");

    /** 字の候補。dots は 1 文字（1 em）の点の数、edge は点の下の端の位置（em を 1000 とした高さ。0 なら基準線の上にそろう） */
    private record Face(Identifier file, int dots, float edge) {}

    private static final Face[] FACES = {
            new Face(Identifier.fromNamespaceAndPath("wynntaro", "dotgothic16-regular.ttf"), 16, 0f),
            new Face(Identifier.fromNamespaceAndPath("wynntaro", "pixelmplus12-regular.ttf"), 12, 50f),
            new Face(Identifier.fromNamespaceAndPath("wynntaro", "pixelmplus10-regular.ttf"), 10, 0f),
    };

    /** 字を作ったときの GUI の大きさ（0 はまだ作っていない） */
    private static volatile int builtScale;
    /** 字を作ったときの 1 点の大きさ（GUI の単位）。太字のずらし幅に使う */
    private static volatile float dotGui = 0.5f;

    /** ドットの字で描く字（それ以外は skip に入れて unifont に任せる） */
    public static boolean japanese(int cp) {
        return (cp >= 0x3000 && cp <= 0x30FF)      // 和文の記号・ひらがな・カタカナ
                || (cp >= 0x31F0 && cp <= 0x31FF)  // 小さいカタカナ
                || (cp >= 0x4E00 && cp <= 0x9FFF)  // 漢字
                || (cp >= 0xFF01 && cp <= 0xFF60)  // 全角の英数・記号
                || (cp >= 0xFF61 && cp <= 0xFF9F); // 半角カタカナ
    }

    private static String skip;

    /** 日本語でない字をすべて並べたもの（TrueType の skip。ここに入った字はドットの字では描かない） */
    private static synchronized String skip() {
        if (skip == null) {
            StringBuilder b = new StringBuilder(50_000);
            for (int cp = 1; cp <= 0xFFFF; cp++) {
                if (cp >= 0xD800 && cp <= 0xDFFF) continue;   // サロゲートの半分は字ではない
                if (!japanese(cp)) b.append((char) cp);
            }
            skip = b.toString();
        }
        return skip;
    }

    private static int guiScale() {
        try {
            return Math.max(1, Minecraft.getInstance().getWindow().getGuiScale());
        } catch (Throwable e) {
            return 2;
        }
    }

    /** 選んだ字と、画面の画素での 1 文字の大きさ */
    record Choice(int face, int emPx) {}

    /**
     * GUI の大きさ scale・設定の字の大きさ want（GUI の単位）で、1 点が画面のちょうど整数の画素になる字と大きさを選ぶ。
     * 設定の大きさにいちばん近いもの。同じ近さなら前の字（点の多いもの）。
     */
    static Choice choose(int scale, float want) {
        float target = want * scale;
        Choice best = null;
        float bestErr = Float.MAX_VALUE;
        for (int i = 0; i < FACES.length; i++) {
            int d = FACES[i].dots;
            int k = Math.max(1, Math.round(target / d));
            float err = Math.abs(d * k - target);
            if (err < bestErr - 1e-3f) {
                bestErr = err;
                best = new Choice(i, d * k);
            }
        }
        return best;
    }

    /** 差し込む字の定義。オフなら null */
    public static TrueTypeGlyphProviderDefinition definition() {
        Settings s = Settings.get();
        if (!s.smoothJapanese) return null;
        int scale = guiScale();
        Choice c = choose(scale, s.jaFontSize);
        Face f = FACES[c.face()];
        builtScale = scale;
        dotGui = (float) (c.emPx() / f.dots()) / scale;
        // 点の下の端が画素の境目に来るように、下へずらす（画素の単位で 0〜1 未満、近い方へ）
        float edgePx = f.edge() / 1000f * c.emPx();
        float frac = edgePx - (float) Math.floor(edgePx);
        float downPx = frac <= 0.5f ? frac : frac - 1f;
        // 設定のずらしも画素の境目に丸める
        float userPx = Math.round(s.jaFontShift * scale);
        return new TrueTypeGlyphProviderDefinition(f.file(), (float) c.emPx() / scale, scale,
                new TrueTypeGlyphProviderDefinition.Shift(0f, (downPx + userPx) / scale), skip());
    }

    /** 太字のときのずらし幅（GUI の単位）。字の 1 点分だけずらすと、線が太くなるだけで二重に見えない */
    public static float boldOffset() {
        return dotGui;
    }

    /** GUI の大きさが字を作ったときと変わっていたら、字を作り直す（毎ティック） */
    public static void reloadIfScaleChanged() {
        if (builtScale == 0 || !Settings.get().smoothJapanese) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.getOverlay() != null) return;   // 読み込み中
        int scale = guiScale();
        if (scale == builtScale) return;
        builtScale = scale;   // 作り直しが終わるまでに何度も頼まない
        mc.reloadResourcePacks();
    }

    private SmoothFont() {}
}
