package wynntaro.dialogue;

import wynntaro.Translations;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 会話の訳（dialogue.json）から、英語が 1 文字ずつ出てくる途中で「どの文か」を当てる。
 *
 * 当て方（今のアドオンの DialogueBook と同じ考え方）:
 *  1. 話し手が同じ文のうち、今出ている英語（ならした形）で始まる文を探す。名前の入る所（¤）のある文は、
 *     固定部分を頭から順に探し（名前は NAME_MAX 字まで）、最後に出ている固定部分だけ途中まででよい、で見る。
 *     全部の文を毎回は見ず、頭の固定部分（頭が名前なら名前の後ろの固定部分）の頭の字で分けて持つ。
 *  2. 候補が 1 つ、さっき当てた文そのもの、またはさっき当てた文のクエストの次の文が候補にあれば、それに決める。
 *  3. 話し手の名前が付いていない文（wiki から入れた文など）も同じように探す。
 * 英語が出た割合と同じだけ訳を出す（打ち終われば全部）。
 */
public final class DialogueBook {
    /**
     * 1 文。text はならした英文、indexInQuest はクエストの中の何番目か（0 から）。
     * 名前の入る所（¤）のある文は、wild がまるごとの形、parts が ¤ で分けた固定部分（頭から順に）。
     */
    public record Entry(int id, String speaker, String text, String ja, String quest, int indexInQuest, Pattern wild, String[] parts) {}

    /**
     * 当たった結果。full は訳の全部（数字・名前を埋めたもの）、shown は英語が出た割合だけのもの、
     * complete は英語が打ち終わったか、ratio は出た割合（0〜1）。
     */
    public record Hit(Entry entry, String full, String shown, boolean complete, double ratio) {}

    private static final Pattern HOLE = Pattern.compile("\\{([~p])(\\d*)\\}");
    private static final Pattern ANY_MARK = Pattern.compile("\\{[^{}]*\\}");
    private static final int MIN_TYPED = 4;
    /** 名前の入る所に入る名前の長さの上限（ならした形。Minecraft の名前は 16 字まで。用語表の名前のぶん少しゆとりを見る） */
    static final int NAME_MAX = 24;
    /** 名前の入る所のある文を分けて持つときの、固定部分の頭の字数（MIN_TYPED 以下） */
    private static final int BUCKET = MIN_TYPED;

    /** 話し手ごとの、名前の入る所のある文。全部を毎回は見ないよう、固定部分の頭で分けて持つ */
    private static final class Wild {
        /** 頭の固定部分が BUCKET 字以上: その頭 BUCKET 字で引く */
        final Map<String, List<Entry>> byHead = new HashMap<>();
        /** 頭の固定部分が 1〜(BUCKET−1) 字（少ないので毎回見る） */
        final List<Entry> shortHead = new ArrayList<>();
        /** 頭が名前の入る所: 穴の後ろの固定部分の順に並べたもの（BUCKET 字以上） */
        Entry[] byAfter = new Entry[0];
        final List<Entry> afterList = new ArrayList<>();
        /** 頭が名前の入る所で、穴の後ろの固定部分が BUCKET 字に満たない（少ないので毎回見る） */
        final List<Entry> shortAfter = new ArrayList<>();
    }

    private final Map<String, Entry[]> plain = new HashMap<>();
    private final Map<String, Wild> wild = new HashMap<>();
    private final Entry[] order;
    private Entry last;

    private static volatile DialogueBook shared;
    private static volatile int sharedGeneration = -1;

    public DialogueBook(List<Translations.DialogueLine> lines) {
        List<Entry> all = new ArrayList<>(lines.size());
        Map<String, Integer> perQuest = new HashMap<>();
        for (Translations.DialogueLine l : lines) {
            String text = DialogueNorm.text(l.template().key);
            if (text.isEmpty()) continue;
            String quest = l.quest() == null ? "" : l.quest();
            int idx = quest.isEmpty() ? -1 : perQuest.merge(quest, 1, Integer::sum) - 1;
            boolean hole = text.indexOf('¤') >= 0;
            all.add(new Entry(all.size(), DialogueNorm.speaker(l.speaker()), text, l.ja(), quest, idx,
                    hole ? wildPattern(text) : null, hole ? text.split("¤", -1) : null));
        }
        Map<String, List<Entry>> p = new HashMap<>();
        for (Entry e : all) {
            if (e.wild() == null) {
                p.computeIfAbsent(e.speaker(), k -> new ArrayList<>()).add(e);
                continue;
            }
            Wild w = wild.computeIfAbsent(e.speaker(), k -> new Wild());
            String head = e.parts()[0];
            if (head.length() >= BUCKET) w.byHead.computeIfAbsent(head.substring(0, BUCKET), k -> new ArrayList<>()).add(e);
            else if (!head.isEmpty()) w.shortHead.add(e);
            else if (e.parts()[1].length() >= BUCKET) w.afterList.add(e);
            else w.shortAfter.add(e);
        }
        for (Wild w : wild.values()) {
            w.byAfter = w.afterList.toArray(new Entry[0]);
            w.afterList.clear();
            Arrays.sort(w.byAfter, Comparator.comparing(e -> e.parts()[1]));
        }
        for (Map.Entry<String, List<Entry>> e : p.entrySet()) {
            Entry[] a = e.getValue().toArray(new Entry[0]);
            Arrays.sort(a, Comparator.comparing(Entry::text));
            plain.put(e.getKey(), a);
        }
        order = all.toArray(new Entry[0]);
    }

    /** 作り直しの順番待ち（同時に 2 冊作らない） */
    private static final Object BUILD = new Object();
    /** 裏のスレッドで作り直している最中か（読み直しの知らせで作れなかったときの予備） */
    private static final AtomicBoolean LATER = new AtomicBoolean();

    static {
        // 訳ファイルを読み直したら、読み直しのスレッドでそのまま本を作り直す（4 万行あまりあるので、ゲームのスレッドでは作らない）
        Translations.onReload(DialogueBook::rebuild);
    }

    /**
     * いまの訳ファイルの会話から作った本。訳ファイルを読み直したあとは、新しい本ができるまで古い本を返す（待たせない）。
     * まだ 1 冊も無いときだけ、その場で作る（起動の読み込みのスレッドが先に作るので、ふつうはゲームのスレッドでは作らない）。
     */
    public static DialogueBook get() {
        DialogueBook b = shared;
        if (b == null) {
            rebuild();
            return shared;
        }
        if (sharedGeneration != Translations.generation()) rebuildLater();
        return b;
    }

    /** いまの訳で本を作り直す（もう新しければ何もしない）。読み直しのスレッドから呼ばれる */
    static void rebuild() {
        synchronized (BUILD) {
            int g = Translations.generation();
            if (shared != null && sharedGeneration == g) return;
            DialogueBook b = new DialogueBook(Translations.dialogueLines());
            sharedGeneration = g;
            shared = b;
        }
    }

    /** 本が古いのに作り直しが済んでいない: 裏のスレッドで作る（その間は古い本を使う） */
    private static void rebuildLater() {
        if (!LATER.compareAndSet(false, true)) return;
        Thread t = new Thread(() -> {
            try {
                rebuild();
            } catch (Throwable ignored) {
                // 作れなければ古い本のまま
            } finally {
                LATER.set(false);
            }
        }, "wynntaro-dialogue-book");
        t.setDaemon(true);
        t.start();
    }

    /** 確かめ用: いまの本を作ったときの訳の版（読み直しの回数） */
    static int builtGeneration() {
        return sharedGeneration;
    }

    public int size() {
        return order.length;
    }

    private static Pattern wildPattern(String text) {
        StringBuilder re = new StringBuilder();
        String[] parts = text.split("¤", -1);
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) re.append("(.+?)");
            re.append(Pattern.quote(parts[i]));
        }
        return Pattern.compile(re.toString());
    }

    /** さっき当てた文を忘れる（会話が途切れたとき） */
    public synchronized void forgetLast() {
        last = null;
    }

    public synchronized Entry last() {
        return last;
    }

    /**
     * 話し手と、今出ている本文（打ち途中でもよい）から訳を探す。決まらなければ null。
     * names は {p} に入った名前を日本語にするもの（用語表。無ければ元の書き方のまま）。
     */
    public synchronized Hit find(String speaker, String body, Function<String, String> names) {
        if (order.length == 0 || body == null) return null;
        String typed = DialogueNorm.text(body);
        if (typed.length() < MIN_TYPED) return null;
        String sp = DialogueNorm.speaker(speaker);
        Entry pick = choose(candidates(sp, typed), typed);
        if (pick == null && !sp.isEmpty()) pick = choose(candidates("", typed), typed);
        if (pick == null) return null;
        last = pick;

        boolean complete = pick.wild() != null ? pick.wild().matcher(typed).matches() : typed.length() >= pick.text().length();
        String full = fill(pick, typed, body, names);
        double ratio = complete ? 1.0 : Math.min(1.0, typed.length() / (double) Math.max(1, pick.text().length()));
        return new Hit(pick, full, complete ? full : part(full, ratio), complete, ratio);
    }

    /** 訳の頭から、割合だけの字を出す（1 字は出す） */
    static String part(String full, double ratio) {
        int n = full.codePointCount(0, full.length());
        int show = Math.max(1, (int) Math.ceil(n * Math.min(1.0, Math.max(0.0, ratio))));
        return full.substring(0, full.offsetByCodePoints(0, Math.min(show, n)));
    }

    private List<Entry> candidates(String sp, String typed) {
        List<Entry> out = new ArrayList<>();
        Entry[] a = plain.get(sp);
        if (a != null) {
            int lo = lowerBound(a, typed);
            for (int i = lo; i < a.length && a[i].text().startsWith(typed); i++) out.add(a[i]);
        }
        Wild w = wild.get(sp);
        if (w != null) {
            List<Entry> maybe = new ArrayList<>(w.shortHead);
            List<Entry> byHead = w.byHead.get(typed.substring(0, BUCKET));
            if (byHead != null) maybe.addAll(byHead);
            maybe.addAll(w.shortAfter);
            // 頭が名前の入る所の文: 名前が 1〜NAME_MAX 字のどこで終わるかを全部試し、その後ろの字で引く
            int len = typed.length();
            for (int j = 1; j <= Math.min(NAME_MAX, len - 1); j++) {
                String probe = typed.substring(j, Math.min(len, j + BUCKET));
                for (int i = lowerBoundAfter(w.byAfter, probe); i < w.byAfter.length && w.byAfter[i].parts()[1].startsWith(probe); i++) {
                    maybe.add(w.byAfter[i]);
                }
            }
            Set<Integer> seen = new HashSet<>();
            for (Entry e : maybe) if (seen.add(e.id()) && prefix(e.parts(), typed)) out.add(e);
        }
        return out;
    }

    private static int lowerBoundAfter(Entry[] a, String key) {
        int lo = 0, hi = a.length;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (a[mid].parts()[1].compareTo(key) < 0) lo = mid + 1;
            else hi = mid;
        }
        return lo;
    }

    /**
     * 名前の入る所のある文が、打ち途中の typed で始まりうるか。固定部分を頭から順に探し（名前は 1〜NAME_MAX 字）、
     * 最後に出ている固定部分だけは途中まででよい。
     */
    static boolean prefix(String[] parts, String typed) {
        return prefix(parts, typed, null);
    }

    /** prefix と同じ。当たったら、名前の入る所の位置を spans に入れる（穴ごとに [始め, 終わり)。届いていない穴は −1） */
    static boolean prefix(String[] parts, String typed, int[] spans) {
        if (spans != null) Arrays.fill(spans, -1);
        String head = parts[0];
        if (typed.length() <= head.length()) return head.startsWith(typed);
        if (!typed.startsWith(head)) return false;
        return after(parts, 1, typed, head.length(), spans);
    }

    /** 穴 i（parts[i] の前の名前）が pos から始まるとして、残りが当たりうるか */
    private static boolean after(String[] parts, int i, String typed, int pos, int[] spans) {
        String p = parts[i];
        boolean last = i == parts.length - 1;
        int len = typed.length();
        if (p.isEmpty()) {
            if (last) {
                // 文の終わりが名前: 残りが名前だけ（まだ出ていなくてもよい）
                // 名前だけの文（鍵が {p} だけ）は、どんな短い書き出しにも当たるので当てない
                if (pos == 0 || len - pos > NAME_MAX || !nameLike(typed, pos, len)) return false;
                return setSpan(spans, i, pos, len);
            }
            // 名前が 2 つ続く所: 前の名前の長さを全部試す
            if (pos == len) return setSpan(spans, i, pos, len);
            for (int at = pos + 1; at <= Math.min(len, pos + NAME_MAX); at++) {
                setSpan(spans, i, pos, at);
                if (at == len || after(parts, i + 1, typed, at, spans)) return true;
            }
            return false;
        }
        for (int at = typed.indexOf(p, pos + 1); at >= 0 && at - pos <= NAME_MAX; at = typed.indexOf(p, at + 1)) {
            setSpan(spans, i, pos, at);
            int end = at + p.length();
            if (last ? end == len : after(parts, i + 1, typed, end, spans)) return true;
        }
        // この固定部分がまだ出きっていない: 残りが「名前（NAME_MAX 字まで）＋この固定部分の途中まで」なら当たりうる
        if (pos == len) return setSpan(spans, i, pos, len);
        int rest = len - pos;
        // 頭が名前の文で、まだ名前しか出ていない（後ろの固定部分が 1 字も出ていない）ときは決めない（どんな書き出しも名前に見えるため）
        int least = pos == 0 ? 1 : 0;
        for (int k = Math.min(p.length() - 1, rest - 1); k >= least; k--) {
            if (rest - k > NAME_MAX) break;
            if (typed.regionMatches(len - k, p, 0, k) && nameLike(typed, pos, len - k)) return setSpan(spans, i, pos, len - k);
        }
        return false;
    }

    /**
     * 後ろの固定部分がまだ出ていない名前の所が、名前らしい字だけか（英字・数字の #・_・'・-）。
     * これが無いと「名前がまだ続いている」とみなして、どんな文にも当たってしまう。
     */
    private static boolean nameLike(String s, int from, int to) {
        for (int i = from; i < to; i++) {
            char c = s.charAt(i);
            if (!Character.isLetterOrDigit(c) && c != '#' && c != '_' && c != '\'' && c != '-') return false;
        }
        return true;
    }

    private static boolean setSpan(int[] spans, int hole, int from, int to) {
        if (spans != null && (hole - 1) * 2 + 1 < spans.length) {
            spans[(hole - 1) * 2] = from;
            spans[(hole - 1) * 2 + 1] = to;
        }
        return true;
    }

    private static int lowerBound(Entry[] a, String key) {
        int lo = 0, hi = a.length;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (a[mid].text().compareTo(key) < 0) lo = mid + 1;
            else hi = mid;
        }
        return lo;
    }

    private Entry choose(List<Entry> cands, String typed) {
        if (cands.isEmpty()) return null;
        if (cands.size() == 1) return cands.get(0);
        // さっき当てた文そのもの、またはさっき当てた文の次（同じクエスト）
        if (last != null) {
            for (Entry e : cands) if (e == last) return e;
            int next = last.id() + 1;
            if (!last.quest().isEmpty() && next < order.length && order[next].quest().equals(last.quest()))
                for (Entry e : cands) if (e == order[next]) return e;
        }
        // 打ち終わった短い文（ほかの文の頭と同じ文）
        for (Entry e : cands) if (e.wild() == null && e.text().equals(typed)) return e;
        // どれも訳が同じなら、どれでもよい
        String ja = cands.get(0).ja();
        for (Entry e : cands) if (!e.ja().equals(ja)) return null;
        return cands.get(0);
    }

    /** 訳の {~}（数字）と {p}（名前）を埋める。埋まらない印は外す。 */
    static String fill(Entry e, String typed, String body, Function<String, String> names) {
        List<String> nums = DialogueNorm.numbers(body);
        List<String> people = new ArrayList<>();
        if (e.wild() != null) {
            // 名前の中の数字（Steve_2 の 2 など）は {~} に入れない。ならした形の # と、出てきた数字は同じ順に並ぶ
            int[] spans = new int[(e.parts().length - 1) * 2];
            if (prefix(e.parts(), typed, spans)) {
                List<String> kept = new ArrayList<>();
                int k = 0;
                for (int i = 0; i < typed.length() && k < nums.size(); i++) {
                    if (typed.charAt(i) != '#') continue;
                    if (!inside(spans, i)) kept.add(nums.get(k));
                    k++;
                }
                nums = kept;
            }
            Matcher m = e.wild().matcher(typed);
            if (m.matches()) {
                for (int g = 1; g <= m.groupCount(); g++) {
                    String n = DialogueNorm.recover(m.group(g), body);
                    String ja = names == null ? null : names.apply(n);
                    people.add(ja != null ? ja : n);
                }
            }
        }
        Matcher h = HOLE.matcher(e.ja());
        StringBuilder sb = new StringBuilder();
        int[] next = new int[2];
        while (h.find()) {
            boolean num = h.group(1).equals("~");
            List<String> src = num ? nums : people;
            int k = num ? 0 : 1;
            int i = h.group(2).isEmpty() ? next[k]++ : Integer.parseInt(h.group(2)) - 1;
            h.appendReplacement(sb, Matcher.quoteReplacement(i >= 0 && i < src.size() ? src.get(i) : ""));
        }
        h.appendTail(sb);
        return ANY_MARK.matcher(sb.toString()).replaceAll("").strip();
    }

    private static boolean inside(int[] spans, int i) {
        for (int s = 0; s + 1 < spans.length; s += 2) if (spans[s] >= 0 && i >= spans[s] && i < spans[s + 1]) return true;
        return false;
    }
}
