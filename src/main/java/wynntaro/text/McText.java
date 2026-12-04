package wynntaro.text;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import wynntaro.Place;
import wynntaro.Translations;
import wynntaro.match.Dictionary;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Minecraft の Component と、TipText のかけらの並びを行き来する。字の幅は Minecraft の字で測る。
 */
public final class McText {
    private McText() {}

    public static List<TipText.Seg<Style>> segs(Component c) {
        List<TipText.Seg<Style>> out = new ArrayList<>();
        c.visit((style, text) -> {
            if (text.indexOf('§') >= 0) legacy(text, style, out);
            else if (!text.isEmpty()) out.add(new TipText.Seg<>(text, style));
            return Optional.empty();
        }, Style.EMPTY);
        return out;
    }

    /**
     * 文の中に昔の書き方の色の印（§7・§n など）が埋め込まれているもの（アビリティツリーの説明など）を、
     * 印ごとに形を変えたかけらに分ける。印は文字として残さない（Minecraft が描くときと同じ形になる）。
     * 色の印はそれまでの太字・下線などを外し、§r は元の形に戻す（Minecraft と同じ決まり）。
     */
    static void legacy(String text, Style base, List<TipText.Seg<Style>> out) {
        Style cur = base;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (ch == '§' && i + 1 < text.length()) {
                net.minecraft.ChatFormatting f = net.minecraft.ChatFormatting.getByCode(text.charAt(i + 1));
                if (f != null) {
                    if (sb.length() > 0) {
                        out.add(new TipText.Seg<>(sb.toString(), cur));
                        sb.setLength(0);
                    }
                    cur = f == net.minecraft.ChatFormatting.RESET ? base : cur.applyLegacyFormat(f);
                    i++;
                    continue;
                }
            }
            sb.append(ch);
        }
        if (sb.length() > 0) out.add(new TipText.Seg<>(sb.toString(), cur));
    }

    public static MutableComponent join(List<TipText.Seg<Style>> segs) {
        MutableComponent out = Component.empty();
        for (TipText.Seg<Style> s : segs) out.append(Component.literal(s.text()).setStyle(s.style()));
        return out;
    }

    /** 場所の順に探して、最初に当たった訳（色の指名つき）。無ければ null */
    public static String lookup(String en, Place... places) {
        for (Place p : places) {
            Dictionary.Hit h = Translations.lookup(p, en);
            if (h != null) return h.ja();
        }
        return null;
    }

    /** Minecraft の字で幅を測る、Style 用の訳し方の土台 */
    public abstract static class Env implements TipText.Env<Style> {
        private final Font font = Minecraft.getInstance().font;

        @Override
        public int width(String text, Style style) {
            return font.width(FormattedText.of(text, style == null ? Style.EMPTY : style));
        }

        /** 名前の行の出し方は設定「アイテム名」 */
        @Override
        public Names.Mode nameMode() {
            return Names.itemMode();
        }

        /** 併記で足す英語の名前: 灰色・太字なし・斜体なし（字は元のまま） */
        @Override
        public Style soft(Style style) {
            Style s = style == null ? Style.EMPTY : style;
            return s.withColor(0xA8A8A8).withBold(false).withItalic(false).withUnderlined(false).withObfuscated(false);
        }

        /**
         * 訳した字の形: Wynncraft の独自の字（language/… など、英字だけの字）は標準の字に替え、斜体を外す
         * （日本語の字は標準の字にしか無く、斜めにすると読みにくいため）。色・太字などはそのまま。
         */
        @Override
        public Style translated(Style style) {
            Style s = style == null ? Style.EMPTY : style;
            if (s.getFont() instanceof FontDescription.Resource r && !r.equals(FontDescription.DEFAULT)
                    && !r.id().getPath().contains("space")) {
                s = s.withFont(FontDescription.DEFAULT);
            }
            return s.withItalic(false);
        }

        /**
         * Wynncraft の space の字（minecraft:space。U+D0000 から数えて n 番目の字が幅 n、-4096〜4096）で、幅を delta だけ変えた空き。
         * ほかの字の空きなら null（変えない）。
         */
        @Override
        public String respace(String text, Style style, int delta) {
            if (!(style != null && style.getFont() instanceof FontDescription.Resource r
                    && r.id().getNamespace().equals("minecraft") && r.id().getPath().equals("space"))) return null;
            int w = width(text, style) + delta;
            if (w < -4096 || w > 4096) return null;
            return new String(Character.toChars(0xD0000 + w));
        }

        /** 中央そろえの空き: Wynncraft の space の字（字の幅だけを持つ見えない字） */
        @Override
        public boolean spacer(Style style) {
            return style != null && style.getFont() instanceof FontDescription.Resource r && r.id().getPath().contains("space");
        }
    }
}
