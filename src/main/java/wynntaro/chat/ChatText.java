package wynntaro.chat;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import wynntaro.Place;
import wynntaro.Translations;
import wynntaro.collect.Collector;
import wynntaro.collect.PlayerNames;
import wynntaro.match.Dictionary;

import wynntaro.text.Names;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * チャットの 1 件（Component）を組み直す道具。
 *
 * - ゲーム側の文: 訳ファイル chat.json で探し、当たれば頭の記号（アイコン・札）と NPC の「[1/5] 話し手: 」は元のまま残し、
 *   その後ろを日本語に入れ替える。色は元の文から写す（本文の書き出しの色。訳に {c1}…{/} があれば元の 1 番目の色…）。
 *   何行かある文は、まるごとで当たらなければ 1 行ずつ探す。訳が無ければ集める（呼ぶ側が許したときだけ）。
 * - 発言: 本文の所から後ろを日本語に入れ替える（名前の所は元のまま）。
 */
final class ChatText {
    /** 元の文の 1 かけら */
    record Piece(String text, Style style) {}

    private static final Pattern COLOR = Pattern.compile("\\{c(\\d+)\\}|\\{c:#([0-9A-Fa-f]{6})\\}|\\{/\\}");

    private ChatText() {}

    static List<Piece> flatten(Component c) {
        List<Piece> out = new ArrayList<>();
        c.visit((style, text) -> {
            if (!text.isEmpty()) out.add(new Piece(text, style));
            return Optional.empty();
        }, Style.EMPTY);
        return out;
    }

    static MutableComponent join(List<Piece> pieces) {
        MutableComponent out = Component.empty();
        for (Piece p : pieces) out.append(Component.literal(p.text()).setStyle(p.style()));
        return out;
    }

    /**
     * cut の位置（getString() での文字の位置）より前は元のまま、後ろを ja にした Component を作る。
     * hover が null でなければ、入れ替えた所にマウスを乗せたときに出す（元の所に仕掛けがあればそちらを残す）。
     */
    static Component replaceFrom(List<Piece> pieces, int cut, String ja, Component hover) {
        MutableComponent out = Component.empty();
        int pos = 0;
        Style base = null;
        List<TextColor> colors = new ArrayList<>();
        for (Piece p : pieces) {
            int end = pos + p.text().length();
            if (end <= cut) {
                out.append(Component.literal(p.text()).setStyle(p.style()));
            } else {
                if (pos < cut) out.append(Component.literal(p.text().substring(0, cut - pos)).setStyle(p.style()));
                if (base == null) base = p.style();
                TextColor c = p.style().getColor();
                if (c != null && !colors.contains(c)) colors.add(c);
            }
            pos = end;
        }
        if (base == null) base = pieces.isEmpty() ? Style.EMPTY : pieces.get(pieces.size() - 1).style();
        if (hover != null && base.getHoverEvent() == null) base = base.withHoverEvent(new HoverEvent.ShowText(hover));
        appendColored(out, ja, base, colors);
        return out;
    }

    /** 訳の {c1}…{/} を元の色で塗りながら足す */
    private static void appendColored(MutableComponent out, String ja, Style base, List<TextColor> colors) {
        Matcher m = COLOR.matcher(ja);
        int last = 0;
        Style cur = base;
        while (m.find()) {
            if (m.start() > last) out.append(Component.literal(ja.substring(last, m.start())).setStyle(cur));
            if (m.group(1) != null) {
                int i = Integer.parseInt(m.group(1)) - 1;
                cur = i >= 0 && i < colors.size() ? base.withColor(colors.get(i)) : base;
            } else if (m.group(2) != null) {
                cur = base.withColor(TextColor.fromRgb(Integer.parseInt(m.group(2), 16)));
            } else {
                cur = base;
            }
            last = m.end();
        }
        if (last < ja.length()) out.append(Component.literal(ja.substring(last)).setStyle(cur));
    }

    // ---- ゲーム側の文 ----

    /** 訳せたら新しい Component、訳せなければ null。collect が true なら訳の無い文を集める。 */
    static Component translateGame(Component msg, boolean collect) {
        List<Piece> pieces = flatten(msg);
        String s = msg.getString();
        Component whole = translateLine(pieces, s, collect && s.indexOf('\n') < 0);
        if (whole != null || s.indexOf('\n') < 0) return whole;
        // 何行か: 1 行ずつ
        List<List<Piece>> lines = splitLines(pieces);
        MutableComponent out = Component.empty();
        boolean any = false;
        for (int i = 0; i < lines.size(); i++) {
            List<Piece> line = lines.get(i);
            StringBuilder sb = new StringBuilder();
            for (Piece p : line) sb.append(p.text());
            Component t = translateLine(line, sb.toString(), collect);
            if (i > 0) out.append(Component.literal("\n"));
            if (t != null) {
                any = true;
                out.append(t);
            } else {
                out.append(join(line));
            }
        }
        return any ? out : null;
    }

    private static Component translateLine(List<Piece> pieces, String s, boolean collect) {
        ChatLines.Game g = ChatLines.gameText(s);
        if (g == null) return null;
        Dictionary.Hit h = Translations.lookup(Place.CHAT, g.text());
        if (h != null) return replaceFrom(pieces, g.start(), Names.applyMarked(g.text(), h.ja()), null);
        if (g.npc()) {
            h = Translations.lookup(Place.CHAT, g.body());
            if (h != null) return replaceFrom(pieces, g.bodyStart(), Names.applyMarked(g.body(), h.ja()), null);
        }
        if (!collect || !Collector.enabled()) return null;
        // 「名前: 本文」の形の行は、種類の見分けに失敗したプレイヤーの発言かもしれないので集めない（NPC の「[1/5] 話し手: 」は集める）
        if (!ChatLines.mayCollect(s)) return null;
        List<String> names = namesToHide(pieces);
        if (names == null) return null;   // 名前らしい所を伏せきれない
        if (g.npc()) Collector.note(Place.CHAT, g.body(), null, g.index(), g.speaker(), names);
        else Collector.note(Place.CHAT, g.text(), null, -1, null, names);
        return null;
    }

    /**
     * 送る前に {u} にする名前: 自分・プレイヤー一覧の名前と、行の中でマウスを乗せる・押す仕掛けの付いた所の名前らしい語。
     * 仕掛けの付いた所に名前かどうか決められない語があって伏せきれないときは null（その行は集めない）。
     */
    private static List<String> namesToHide(List<Piece> pieces) {
        List<ChatLines.Bit> bits = new ArrayList<>(pieces.size());
        for (Piece p : pieces) {
            Style st = p.style();
            bits.add(new ChatLines.Bit(p.text(), st.getHoverEvent() != null || st.getClickEvent() != null));
        }
        List<String> linked = ChatLines.interactiveNames(bits);
        if (linked == null) return null;
        List<String> out = new ArrayList<>(PlayerNames.current());
        out.addAll(linked);
        return out;
    }

    private static List<List<Piece>> splitLines(List<Piece> pieces) {
        List<List<Piece>> lines = new ArrayList<>();
        List<Piece> cur = new ArrayList<>();
        for (Piece p : pieces) {
            String[] parts = p.text().split("\n", -1);
            for (int i = 0; i < parts.length; i++) {
                if (i > 0) {
                    lines.add(cur);
                    cur = new ArrayList<>();
                }
                if (!parts[i].isEmpty()) cur.add(new Piece(parts[i], p.style()));
            }
        }
        lines.add(cur);
        return lines;
    }
}
