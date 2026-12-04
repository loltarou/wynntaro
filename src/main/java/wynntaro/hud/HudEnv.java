package wynntaro.hud;

import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.Style;
import wynntaro.Place;
import wynntaro.Translations;
import wynntaro.collect.Collector;
import wynntaro.collect.PlayerNames;
import wynntaro.text.McText;
import wynntaro.text.Names;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 段 5 の場所の訳し方: 場所の表を順に探し、無ければ（names が true なら）用語表のそのままの訳（NPC の名前・地名・クエスト名）。
 * 訳の無い文は collect の場所として集める。ただしプレイヤーの名前・名前らしい言葉・戦闘の数字の入った文は送らない。
 * アクションバーで使う位置ずらしの字の形とフォントの名前も持つ（BarRuns.Env）。
 */
public class HudEnv extends McText.Env implements BarRuns.Env<Style> {
    static final Style SHIFT = Style.EMPTY.withFont(new FontDescription.Resource(
            net.minecraft.resources.Identifier.withDefaultNamespace("space")));

    private final Place[] places;
    private final Place collect;
    private final boolean terms;
    private List<String> namesLower;

    public HudEnv(Place collect, boolean terms, Place... places) {
        this.places = places;
        this.collect = collect;
        this.terms = terms;
    }

    @Override
    public String line(String en) {
        String ja = McText.lookup(en, places);
        if (ja == null && terms) ja = Translations.term(en);
        return properNames() ? Names.applyMarked(en, ja) : ja;
    }

    /** 固有名詞の出し方（併記・原文）を当てる場所か（クエストの追跡と、空中の文字・名札） */
    protected boolean properNames() {
        return places.length > 0 && (places[0] == Place.TRACKER || places[0] == Place.WORLD);
    }

    @Override
    public String name(String en) {
        return McText.lookup(en, Place.ITEM_NAME);
    }

    @Override
    public void missing(String en, boolean isName) {
        if (collect == null || en == null || !Collector.enabled()) return;
        if (!Guard.sendable(en, names())) return;
        Collector.note(isName ? Place.ITEM_NAME : collect, en, null, -1, null, null);
    }

    /** いまのプレイヤーの名前（小文字）。1 回の訳の間は同じものを使う */
    List<String> names() {
        if (namesLower == null) namesLower = namesLower();
        return namesLower;
    }

    /** 自分とまわりのプレイヤーの名前（小文字。3 文字以上） */
    public static List<String> namesLower() {
        List<String> out = new ArrayList<>();
        for (String n : PlayerNames.current()) if (n != null && n.length() >= 3) out.add(n.toLowerCase(Locale.ROOT));
        return out;
    }

    @Override
    public String font(Style s) {
        return s != null && s.getFont() instanceof FontDescription.Resource r ? r.id().getPath() : "";
    }

    @Override
    public Style shiftStyle() {
        return SHIFT;
    }
}
