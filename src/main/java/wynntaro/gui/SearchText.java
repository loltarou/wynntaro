package wynntaro.gui;

import wynntaro.Place;
import wynntaro.Translations;
import wynntaro.match.Dictionary;
import wynntaro.match.Template;

import java.util.Locale;

/**
 * Wynntils の検索欄で、訳した名前でも探せるようにする（段 4）。
 * Wynntils の「当たったか」が外れで、探す言葉に日本語が入っているときだけ、英語の名前の訳（アイテム名・用語・画面の言葉）で比べ直す。
 * 英語だけで探すときは何も変えない。ひらがなとカタカナ、空白と「・」の違いは見ない。
 */
public final class SearchText {
    private SearchText() {}

    /** query（日本語入り）が en の訳に入っているか */
    public static boolean matches(String en, String query) {
        if (en == null || query == null || ascii(query)) return false;
        String q = norm(query);
        if (q.isEmpty()) return false;
        String name = Template.stripColors(en).strip();
        if (name.isEmpty()) return false;
        if (contains(hit(Place.ITEM_NAME, name), q)) return true;
        if (contains(Translations.term(name), q)) return true;
        return contains(hit(Place.GUI, name), q);
    }

    private static String hit(Place p, String en) {
        Dictionary.Hit h = Translations.lookup(p, en);
        return h == null ? null : h.plain();
    }

    private static boolean contains(String ja, String q) {
        return ja != null && norm(ja).contains(q);
    }

    public static boolean ascii(String s) {
        for (int i = 0; i < s.length(); i++) if (s.charAt(i) >= 128) return false;
        return true;
    }

    /** 比べる形: 小文字に、ひらがなをカタカナに、空白と「・」を抜く */
    public static String norm(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isWhitespace(c) || c == '・' || c == '･') continue;
            if (c >= 0x3041 && c <= 0x3096) c = (char) (c + 0x60);
            sb.append(c);
        }
        return sb.toString().toLowerCase(Locale.ROOT);
    }
}
