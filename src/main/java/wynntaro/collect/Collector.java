package wynntaro.collect;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import wynntaro.Place;
import wynntaro.Settings;
import wynntaro.match.Template;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 訳のなかった文を集める入口（段 2 以降の各場所から呼ぶ）。
 *
 * 送る処理そのもの（wynntaro.send.Sender）はふつう版の jar にしか入っていない。送らない版ではそのクラスが無いので、
 * ここは何もしない。送るのは、本人が「送ってよい」と答えたとき（設定 sendMissing が true）だけ。
 * 名前は {u} に置き換え、プレイヤーの発言・私信・パーティー・ギルドのチャットは呼ぶ側で渡さない決まり。
 */
public final class Collector {
    private static final Logger LOG = LoggerFactory.getLogger("wynntaro");
    private static final String SENDER_CLASS = "wynntaro.send.Sender";
    private static final Pattern WORD = Pattern.compile("[A-Za-z]{2,}");
    private static final int MAX_TEXT = 1000;

    private static final MissingSink SINK = findSink();

    private Collector() {}

    private static MissingSink findSink() {
        try {
            Class<?> c = Class.forName(SENDER_CLASS);
            return (MissingSink) c.getDeclaredConstructor().newInstance();
        } catch (ClassNotFoundException e) {
            return null;   // 送らない版
        } catch (Throwable e) {
            LOG.warn("[wynntaro] 送る処理を用意できませんでした（送りません）: {}", e.toString());
            return null;
        }
    }

    /** ふつう版か（送る処理が jar に入っているか）。 */
    public static boolean available() {
        return SINK != null;
    }

    /** 初めに「送ってよいか」を聞く必要があるか（ふつう版で、まだ答えていない）。 */
    public static boolean needsConsent() {
        return available() && Settings.get().sendMissing == null;
    }

    /** 「送ってよいか」への答え（設定画面のボタンからも呼ぶ）。 */
    public static void setConsent(boolean yes) {
        Settings.get().sendMissing = yes;
        Settings.save();
        if (!yes && SINK != null) SINK.clear();
    }

    /** 受け口の DeepL の訳を取りに行き始める（送らない版では何もしない。送るのをオンにしていないときも取りに行かない） */
    public static void startShared() {
        if (SINK != null) SINK.startShared();
    }

    public static boolean enabled() {
        return SINK != null && Boolean.TRUE.equals(Settings.get().sendMissing);
    }

    /**
     * 訳のなかった文を 1 件ためる（30 秒ごとにまとめて送られる）。
     * names は文の中から {u} に置き換える名前（自分・まわりのプレイヤー）。null なら今ゲームから分かる名前を使う。
     */
    public static void note(Place place, String text, String quest, int index, String speaker, Collection<String> names) {
        if (!enabled() || place == null || text == null) return;
        try {
            MissingText m = shape(place, text, quest, index, speaker, names != null ? names : PlayerNames.current());
            if (m != null) SINK.offer(m);
        } catch (Throwable e) {
            LOG.debug("[wynntaro] 訳のない文をためられませんでした: {}", e.toString());
        }
    }

    /**
     * 送る 1 件の形にする（本文・クエスト名・話し手のどれも、名前を {u} に）。送らない方がよい文は null。
     * 話し手が名前そのもの（自分・プレイヤー一覧の人）なら {u}。
     */
    public static MissingText shape(Place place, String text, String quest, int index, String speaker, Collection<String> names) {
        String t = prepare(text, names);
        if (t == null) return null;
        String q = quest == null ? "" : hideNames(quest.strip(), names);
        return new MissingText(place, t, q, index, speakerForSend(speaker, names));
    }

    /** 送る話し手の名前（自分やほかのプレイヤーの名前なら {u}。名前を含むなら、その所を {u}） */
    public static String speakerForSend(String speaker, Collection<String> names) {
        if (speaker == null) return "";
        String s = speaker.strip();
        for (String n : names) if (n != null && n.equalsIgnoreCase(s)) return "{u}";
        return hideNames(s, names);
    }

    /** 文の中の名前（3 文字以上、語の途中でないもの）を {u} にする。長い名前から */
    public static String hideNames(String s, Collection<String> names) {
        List<String> sorted = new ArrayList<>();
        for (String n : names) if (n != null && n.length() >= 3) sorted.add(n);
        sorted.sort(Comparator.comparingInt(String::length).reversed());   // 長い名前から
        for (String n : sorted) {
            s = Pattern.compile("(?<![A-Za-z0-9_])" + Pattern.quote(n) + "(?![A-Za-z0-9_])", Pattern.CASE_INSENSITIVE)
                    .matcher(s).replaceAll("{u}");
        }
        return s;
    }

    /** 送る形にする: 名前を {u} に、数字を {~} に、アイコンを {#} に。送らない方がよい文は null。 */
    public static String prepare(String text, Collection<String> names) {
        String s = hideNames(text.strip(), names);
        s = Template.skeleton(s, null, null);
        if (s.length() > MAX_TEXT || !WORD.matcher(s).find()) return null;
        return s;
    }
}
