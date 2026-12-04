package wynntaro.dialogue;

import wynntaro.machine.Engine;
import wynntaro.match.Template;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.function.Function;

/**
 * いま出ている会話の文と、これまでに出た文（会話の履歴、最後の 200 文まで）と、見返しの位置。
 * ゲームのいちばん元のスレッドから使う（Minecraft にはさわらない。確かめで時計を渡せるように）。
 */
public final class DialogueState {
    public static final int HISTORY_MAX = 200;
    /** 英語がこれだけの間増えなければ、打ち終わったとみなす */
    public static final long SETTLE_MS = 500;
    /** これだけの間会話が出なければ、会話が途切れたとみなす（クエストの推しをやめる） */
    public static final long IDLE_MS = 120_000;
    /** 1 文で機械翻訳を頼む・受け口に集める回数の上限（止まっては続きが出る文で、何度も頼まない） */
    public static final int ASK_MAX = 3;

    /** 1 文 */
    public static final class Sentence {
        public final String speaker;
        public String en;
        /** 出している訳の全部（null なら英語のまま） */
        public String ja;
        /** 機械翻訳ならその訳し先（訳ファイルなら null） */
        public Engine engine;
        public boolean finished;
        /** 案内・選択肢が出て、打ち終わりがはっきりしている（止まっていただけの打ち終わりとは違い、もう戻さない） */
        public boolean done;
        public long changedAt;
        public String quest = "";
        public int index = -1;
        /** 機械翻訳を頼んだとき・受け口に集めたときの英文（英文が変わったら頼み直す） */
        public String askedEn, collectedEn;
        /** この文で機械翻訳を頼んだ回数・受け口に集めた回数（同じ文で何度も頼まないよう ASK_MAX まで） */
        public int asks, collects;

        /** 機械翻訳をいまの英文で頼むべきか */
        public boolean needAsk() {
            return asks < ASK_MAX && !en.equals(askedEn);
        }

        /** 受け口にいまの英文を集めるべきか */
        public boolean needCollect() {
            return collects < ASK_MAX && !en.equals(collectedEn);
        }

        Sentence(String speaker, String en, long now) {
            this.speaker = speaker;
            this.en = en;
            this.changedAt = now;
        }

        public boolean machine() {
            return engine != null;
        }

        /** この文の日本語の 1 行の幅（最初に決めたもの。0 はまだ決めていない）と、決めたときの設定の幅 */
        int lineWidth, lineWidthSetting;
    }

    /**
     * 履歴の画面の行を作り直すかどうかを見る鍵。履歴の数・幅・原文を見ているか・各文の中身（英文・訳・訳し先）が
     * 変わったら別の鍵になる（中身は同じものかどうかだけを見るので、毎フレーム作っても軽い）。
     */
    static Object[] historyKey(List<Sentence> history, int width, boolean original) {
        Object[] k = new Object[3 + history.size() * 5];
        k[0] = width;
        k[1] = original;
        k[2] = history.size();
        int i = 3;
        for (Sentence s : history) {
            k[i++] = s;
            k[i++] = s.speaker;
            k[i++] = s.en;
            k[i++] = s.ja;
            k[i++] = s.engine;
        }
        return k;
    }

    /** historyKey が同じか（文と文字は同じものかどうか、数は値で比べる） */
    static boolean sameKey(Object[] a, Object[] b) {
        if (a == null || b == null || a.length != b.length) return false;
        if (!a[0].equals(b[0]) || !a[1].equals(b[1]) || !a[2].equals(b[2])) return false;
        for (int i = 3; i < a.length; i++) if (a[i] != b[i]) return false;
        return true;
    }

    /**
     * 文の日本語の 1 行の幅。文の中では最初に決めた幅を変えない（打ち進むと英語の行が広がり、折り返しが組み替わってしまうため）。
     * 最初に決めるときは「設定の幅」と「そのとき出ている英語の行の幅」の広いほう。英語の行は枠の中に描かれているので、
     * これより広くはならず枠からはみ出さない。設定の幅を変えたときだけ決め直す。
     */
    static int lineWidth(Sentence s, int setting, float widestBody) {
        if (s == null) return Math.max(setting, (int) Math.ceil(widestBody));
        if (s.lineWidth <= 0 || s.lineWidthSetting != setting) {
            s.lineWidth = Math.max(setting, (int) Math.ceil(widestBody));
            s.lineWidthSetting = setting;
        }
        return s.lineWidth;
    }

    private final Deque<Sentence> history = new ArrayDeque<>();
    private Sentence current;
    private long lastSeen;
    private int offset;
    /** さっき当てた文のクエストと、その中の何番目か（訳の無い文のクエスト・何番目を推すため） */
    private String lastQuest = "";
    private int lastIndex = -1;
    private int sinceHit = 0;

    /**
     * アクションバーに出た本文で、いまの文を更新する。前の文の続きでなければ新しい文にする。
     * done は「打ち終わった」と分かっているとき（案内・選択肢が出ている）。
     */
    public Sentence update(String speaker, String en, boolean done, long now) {
        if (now - lastSeen > IDLE_MS) {
            lastQuest = "";
            lastIndex = -1;
        }
        lastSeen = now;
        String n = DialogueNorm.text(en);
        Sentence c = current;
        // 1 つの文の中では英語は増えるだけ。短くなった・頭が変わったら次の文（同じ文の言い直しも）
        boolean same = c != null && c.speaker.equals(speaker) && n.startsWith(DialogueNorm.text(c.en));
        if (!same) {
            c = new Sentence(speaker, en, now);
            current = c;
            history.addLast(c);
            while (history.size() > HISTORY_MAX) history.removeFirst();
            offset = 0;
            sinceHit++;
        } else if (!c.en.equals(en)) {
            c.en = en;
            c.changedAt = now;
            // 止まっていただけで打ち終わりにした文に続きが出た: 打ち途中に戻し、前の英文で出した訳は捨てる
            if (c.finished && !c.done) {
                c.finished = false;
                c.ja = null;
                c.engine = null;
            }
        }
        if (done) {
            c.finished = true;
            c.done = true;
        }
        return c;
    }

    /** 英語が増えなくなってしばらくたったら打ち終わりにする。変わったら true。 */
    public boolean settle(long now) {
        Sentence c = current;
        if (c == null || c.finished || now - c.changedAt < SETTLE_MS || now - lastSeen > SETTLE_MS * 4) return false;
        c.finished = true;
        return true;
    }

    /** 訳ファイルで当たった文のクエストを覚える */
    public void hit(Sentence s, String quest, int index) {
        s.quest = quest == null ? "" : quest;
        s.index = index;
        if (!s.quest.isEmpty()) {
            lastQuest = s.quest;
            lastIndex = index;
            sinceHit = 0;
        }
    }

    /** 訳の無い文のクエスト（さっき当てた文から推す。分からなければ fallback）と何番目か */
    public void guessQuest(Sentence s, String fallback) {
        if (!s.quest.isEmpty()) return;
        if (!lastQuest.isEmpty()) {
            s.quest = lastQuest;
            s.index = lastIndex >= 0 ? lastIndex + Math.max(1, sinceHit) : -1;
        } else if (fallback != null) {
            s.quest = fallback;
        }
    }

    public Sentence current() {
        return current;
    }

    public long lastSeen() {
        return lastSeen;
    }

    /** これまでの文（古い順） */
    public List<Sentence> history() {
        return new ArrayList<>(history);
    }

    // ---- 見返し ----

    public int offset() {
        return offset;
    }

    /** ホイール 1 目盛り分（上へ戻すなら up）。maxOffset はいちばん上まで戻したときの位置。変わったら true。 */
    public boolean scroll(boolean up, int maxOffset) {
        int o = Math.max(0, Math.min(maxOffset, offset + (up ? 1 : -1)));
        if (o == offset) return false;
        offset = o;
        return true;
    }

    /** いちばん下（新しい行）に戻す。変わったら true。 */
    public boolean resetScroll() {
        if (offset == 0) return false;
        offset = 0;
        return true;
    }

    /**
     * total 行のうち、slots 行の枠に出す範囲 [from, to)。新しい行が下に出て、古い行は上へ押し出される。
     * offset だけ上へ戻して読める（0 がいちばん下）。
     */
    public static int[] window(int total, int slots, int offset) {
        int max = Math.max(0, total - slots);
        int o = Math.max(0, Math.min(max, offset));
        int to = total - o;
        return new int[]{Math.max(0, to - slots), to};
    }

    /** 折り返した訳の全部の行から、頭から shown 字だけ出した行（まだ 1 字も出ていない行は入れない） */
    public static List<String> reveal(List<String> lines, int shown) {
        List<String> out = new ArrayList<>();
        int left = shown;
        for (String l : lines) {
            if (left <= 0) break;
            int n = l.codePointCount(0, l.length());
            if (n <= left) {
                out.add(l);
                left -= n;
            } else {
                out.add(l.substring(0, l.offsetByCodePoints(0, left)));
                left = 0;
            }
        }
        return out;
    }

    /**
     * 受け口から DeepL の訳が届いたとき: 機械翻訳（DeepL 以外）で出している文を置き換える。
     * lookup は英文 → DeepL の訳（無ければ null）。置き換えた文を返す。
     */
    public List<Sentence> replaceMachine(Function<String, String> lookup) {
        List<Sentence> out = new ArrayList<>();
        for (Sentence s : history) {
            if (!s.machine() || s.engine == Engine.DEEPL || !s.finished) continue;
            String ja = lookup.apply(s.en);
            if (ja == null || ja.isBlank()) continue;
            s.ja = Template.stripColors(ja);
            s.engine = Engine.DEEPL;
            out.add(s);
        }
        return out;
    }
}
