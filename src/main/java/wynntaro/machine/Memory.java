package wynntaro.machine;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import wynntaro.match.Template;

/**
 * 機械翻訳の覚え（同じ文を二度訳しに行かないため）。キーは「訳し先＋原文」（文の訳で数字のあるものは、数字を {~} にした形）。
 *
 * - 文の訳（kept）: 起動中のメモリに持ち、手元のファイル（machine.json）にも書く。上限を超えたら、いちばん長く使っていないものから捨てる。
 * - プレイヤーの発言（talk）: 起動中のメモリだけ。ファイルには書かない（人の発言を手元に残さない）。
 * どのスレッドから呼んでもよい。
 */
public final class Memory {
    /** ファイルに残す文の上限 */
    public static final int KEPT_LIMIT = 20000;
    /** 発言を覚えておく上限（メモリだけ） */
    public static final int TALK_LIMIT = 1000;

    private final int keptLimit;
    private final Map<String, String> kept;
    private final Map<String, String> talk;
    private boolean dirty;

    public Memory() {
        this(KEPT_LIMIT, TALK_LIMIT);
    }

    Memory(int keptLimit, int talkLimit) {
        this.keptLimit = keptLimit;
        this.kept = lru(keptLimit);
        this.talk = lru(talkLimit);
    }

    private static Map<String, String> lru(int limit) {
        return new LinkedHashMap<>(256, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, String> e) {
                return size() > limit;
            }
        };
    }

    static String key(Engine e, String source) {
        return e.id + "\n" + source;
    }

    /** 数字を伏せた形の訳の中の、数字の入る所（{~1} {~2} …。番号は原文の中の数字の順） */
    private static final Pattern SLOT = Pattern.compile("\\{~(\\d+)\\}");
    /** 訳の中の数字（Template の数字のひとかたまりと同じ形） */
    private static final Pattern NUMBER = Pattern.compile("\\d+(?:[.,]\\d+)*");

    /** 原文の数字を {~} にした形（Template.skeleton）。数字が無い・アイコンの字がある文は null（そのままの形で覚える） */
    static String shape(String source, List<String> numbers) {
        if (source == null) return null;
        List<String> icons = new ArrayList<>();
        String sk = Template.skeleton(source, numbers, icons);
        if (numbers.isEmpty() || !icons.isEmpty()) return null;
        return sk;
    }

    /**
     * 訳の中の数字を、原文の何番目の数字かの印（{~1} など）に替えた形。原文と訳で数字の数が違う・同じ数字が 2 度出て
     * どれか決められない・原文に無い数字が訳にある、のどれかなら null（数字を伏せては覚えない）。
     */
    static String slotted(String ja, List<String> numbers) {
        if (SLOT.matcher(ja).find()) return null;
        for (int i = 0; i < numbers.size(); i++) {
            for (int j = i + 1; j < numbers.size(); j++) if (numbers.get(i).equals(numbers.get(j))) return null;
        }
        Matcher m = NUMBER.matcher(ja);
        StringBuilder sb = new StringBuilder();
        boolean[] used = new boolean[numbers.size()];
        int count = 0;
        while (m.find()) {
            int at = numbers.indexOf(m.group());
            if (at < 0 || used[at]) return null;
            used[at] = true;
            count++;
            m.appendReplacement(sb, Matcher.quoteReplacement("{~" + (at + 1) + "}"));
        }
        if (count != numbers.size()) return null;
        m.appendTail(sb);
        return sb.toString();
    }

    /** slotted の形に、いまの文の数字を戻す。番号が数字の数を超えるときは null（使わない） */
    static String unslot(String t, List<String> numbers) {
        Matcher m = SLOT.matcher(t);
        StringBuilder sb = new StringBuilder();
        int count = 0;
        while (m.find()) {
            int i = Integer.parseInt(m.group(1)) - 1;
            if (i < 0 || i >= numbers.size()) return null;
            count++;
            m.appendReplacement(sb, Matcher.quoteReplacement(numbers.get(i)));
        }
        if (count != numbers.size()) return null;
        m.appendTail(sb);
        return sb.toString();
    }

    /**
     * 覚えた文の訳（文の場所）。原文そのままの覚え → 数字だけ違う文の覚え（数字を伏せた形）→ 発言の覚え、の順。無ければ null。
     */
    public synchronized String get(Engine e, String source) {
        String k = key(e, source);
        String v = kept.get(k);
        if (v != null) return v;
        List<String> nums = new ArrayList<>();
        String sh = shape(source, nums);
        if (sh != null) {
            String t = kept.get(key(e, sh));
            String filled = t == null ? null : unslot(t, nums);
            if (filled != null) return filled;
        }
        return talk.get(k);
    }

    /** 覚えた発言の訳。原文そのままでだけ引く（発言は数字を伏せると意味が変わるので）。無ければ null。 */
    public synchronized String getTalk(Engine e, String source) {
        String k = key(e, source);
        String v = talk.get(k);
        return v != null ? v : kept.get(k);
    }

    /**
     * 覚える。keep が false（プレイヤーの発言）ならメモリだけで、原文そのままで覚える。
     * 文の訳（keep）は、数字があれば数字を伏せた形で覚える（数字だけ違う文を訳しに行かないように）。数字の数が合わない訳は、原文そのままで覚える。
     */
    public synchronized void put(Engine e, String source, String ja, boolean keep) {
        if (source == null || ja == null || ja.isBlank()) return;
        String k = key(e, source);
        if (keep) {
            List<String> nums = new ArrayList<>();
            String sh = shape(source, nums);
            String t = sh == null ? null : slotted(ja, nums);
            if (t != null) {
                kept.remove(k);
                kept.put(key(e, sh), t);
            } else {
                kept.put(k, ja);
            }
            dirty = true;
        } else {
            talk.put(k, ja);
        }
    }

    /** 本物の訳が配られた文は、覚えた機械翻訳を捨てる（どの訳し先の分も。数字を伏せた形の分も）。 */
    public synchronized void forget(String source) {
        if (source == null) return;
        String sh = shape(source, new ArrayList<>());
        for (Engine e : Engine.values()) {
            if (kept.remove(key(e, source)) != null) dirty = true;
            if (sh != null && kept.remove(key(e, sh)) != null) dirty = true;
            talk.remove(key(e, source));
        }
    }

    public synchronized int keptSize() {
        return kept.size();
    }

    public synchronized boolean dirty() {
        return dirty;
    }

    /** ファイルから読む（無ければ何もしない）。古いものから順に入っている。 */
    public synchronized void load(Path file) throws IOException {
        if (file == null || !Files.exists(file)) return;
        JsonElement root = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8));
        if (!root.isJsonObject() || !root.getAsJsonObject().has("entries")) return;
        for (JsonElement el : root.getAsJsonObject().getAsJsonArray("entries")) {
            if (!el.isJsonArray()) continue;
            JsonArray a = el.getAsJsonArray();
            if (a.size() < 3) continue;
            Engine e = Engine.ofId(a.get(0).getAsString());
            if (e == null) continue;
            kept.put(key(e, a.get(1).getAsString()), a.get(2).getAsString());
        }
        dirty = false;
    }

    /** ファイルに書く（変わっていなければ書かない）。一時ファイルに書いてから入れ替える。 */
    public void save(Path file) throws IOException {
        if (file == null) return;
        List<Map.Entry<String, String>> snapshot;
        synchronized (this) {
            if (!dirty) return;
            snapshot = new ArrayList<>(kept.entrySet());
            dirty = false;
        }
        JsonArray entries = new JsonArray();
        for (Map.Entry<String, String> en : snapshot) {   // 古いもの（長く使っていないもの）から順
            int nl = en.getKey().indexOf('\n');
            JsonArray a = new JsonArray();
            a.add(en.getKey().substring(0, nl));
            a.add(en.getKey().substring(nl + 1));
            a.add(en.getValue());
            entries.add(a);
        }
        JsonObject root = new JsonObject();
        root.addProperty("format", 1);
        root.addProperty("note", "wynntaro が機械翻訳した文の覚え。消しても困りません（また訳しに行くだけ）。上限 " + keptLimit + " 件");
        root.add("entries", entries);
        Files.createDirectories(file.getParent());
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        Files.writeString(tmp, root.toString(), StandardCharsets.UTF_8);
        Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
    }
}
