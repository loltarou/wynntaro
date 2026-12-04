package wynntaro.match;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 1 つの場所（チャット・説明…）の訳の表。作ったあとは変えない（読み直すときは新しく作って入れ替える）。
 *
 * 探す順:
 *   1. ぴったり（鍵と同じ形。数字・アイコン・名前の穴は埋まっていてよい）
 *   2. 行頭の空白（字下げ）を外して → 訳の頭に同じ字下げを戻す
 *   3. 何行かに折れている文は、行をつないだ形で
 *   4. ゆるい形（引用符・空白・大文字小文字・末尾の句読点をそろえる）。違う訳がぶつかる形は使わない
 *   5. 詰めた形（空白をすべて抜き、アイコンを外し、小文字にした形）。今のアドオンの辞書（空白を抜いた鍵）を移したものはここで当たる。
 *      違う訳がぶつかる形は使わない。名前の穴（{u} {p}）に入った名前は、元の文から元の書き方を探して戻す
 * 各段で「穴の無い鍵の表 → 数字とアイコンだけの鍵の骨組みの表 → 名前などの穴のある鍵」の順に試す。
 * ゆるい形は、文字の部分に数字もアイコンも無く、穴が数字とアイコンだけの鍵に使う（名前の穴は小文字にすると名前が変わるので使わない）。
 */
public final class Dictionary {
    /** 1 件の訳 */
    public record Entry(Template template, String ja) {}

    /** どの段で当たったか */
    public enum Stage { EXACT, DEINDENT, JOINED, LOOSE, SQUASHED }

    /** 当たった結果。ja は穴を埋めたもの（色の指名 {c1}…{/} はそのまま残す。Template.stripColors で外せる） */
    public record Hit(String ja, Entry entry, Stage stage) {
        public String plain() {
            return Template.stripColors(ja);
        }
    }

    /** ゆるい形がぶつかった印 */
    private static final Entry AMBIGUOUS = new Entry(Template.parse(""), "");

    private final Map<String, Entry> literal = new HashMap<>();
    private final Map<String, Entry> skeletons = new HashMap<>();
    private final Map<String, Entry> loose = new HashMap<>();
    /** 名前などの穴のある鍵。最初の穴より前の頭 2 文字（小文字）で分ける。頭が 2 文字に満たない鍵は "" に */
    private final Map<String, List<Entry>> complex = new HashMap<>();
    /** 詰めた形（名前の穴の無い鍵）→ 訳 */
    private final Map<String, Entry> squashed = new HashMap<>();
    /** 詰めた形で、名前の穴のある鍵。詰めた頭 2 文字で分ける */
    private final Map<String, List<Squashed>> squashedComplex = new HashMap<>();
    private final int size;

    /** 詰めた形の照合に使う、名前の穴のある鍵 */
    private record Squashed(Entry entry, String head, Pattern regex, List<Template.Hole> holes) {}

    /** 詰めた形で当てるのに要る最低の長さ（何にでも当たらないように） */
    private static final int SQUASHED_MIN = 4;

    private Dictionary(List<Entry> entries) {
        Map<String, Entry> byKey = new LinkedHashMap<>();
        for (Entry e : entries) byKey.put(e.template().key, e);   // 同じ鍵はあとのものが勝つ
        for (Entry e : byKey.values()) {
            Template t = e.template();
            if (!t.hasHoles()) literal.put(t.key, e);
            if (t.simple) {
                skeletons.put(t.skeleton, e);
                addLoose(looseForm(t.skeleton), e);
            }
            if (!t.simple && t.hasHoles()) {
                complex.computeIfAbsent(bucket(t.head), k -> new ArrayList<>()).add(e);
            }
            addSquashed(e);
        }
        size = byKey.size();
    }

    private void addSquashed(Entry e) {
        Template t = e.template();
        boolean names = t.count(Template.Hole.USER) > 0 || t.count(Template.Hole.PLACE) > 0;
        if (!names) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < t.literals.size(); i++) {
                sb.append(squashForm(t.literals.get(i)));
                if (i < t.holes.size() && t.holes.get(i) == Template.Hole.NUMBER) sb.append("{~}");
            }
            String k = sb.toString();
            if (k.length() < SQUASHED_MIN) return;
            Entry old = squashed.get(k);
            if (old == null) squashed.put(k, e);
            else if (old != AMBIGUOUS && !old.ja().equals(e.ja())) squashed.put(k, AMBIGUOUS);
            return;
        }
        StringBuilder re = new StringBuilder();
        List<Template.Hole> holes = new ArrayList<>();
        int len = 0;
        for (int i = 0; i < t.literals.size(); i++) {
            String lit = squashForm(t.literals.get(i));
            len += lit.length();
            if (!lit.isEmpty()) re.append(Pattern.quote(lit));
            if (i < t.holes.size()) {
                Template.Hole h = t.holes.get(i);
                if (h == Template.Hole.ICON) continue;   // 詰めた形ではアイコンを外すので、穴も外す
                re.append(switch (h) {
                    case NUMBER -> "(\\{~\\})";
                    case USER -> "([a-z0-9_]{1,16})";
                    default -> "(.+?)";
                });
                holes.add(h);
            }
        }
        if (len < SQUASHED_MIN) return;
        String head = squashForm(t.literals.get(0));
        squashedComplex.computeIfAbsent(bucket(head), k -> new ArrayList<>())
                .add(new Squashed(e, head, Pattern.compile(re.toString(), Pattern.DOTALL), List.copyOf(holes)));
    }

    /** 詰めた形: 引用符をまっすぐに、… を ... に、アイコンと À（Wynncraft の空白）を外し、空白をすべて抜き、小文字に */
    static String squashForm(String s) {
        String t = s.replace("{#}", "").replaceAll("[‘’ʼ`]", "'").replaceAll("[“”]", "\"").replace("…", "...");
        StringBuilder sb = new StringBuilder(t.length());
        t.codePoints().forEach(cp -> {
            if (Character.isWhitespace(cp) || Template.isIcon(cp) || cp == 0xC0) return;
            sb.appendCodePoint(cp);
        });
        return sb.toString().toLowerCase(Locale.ROOT);
    }

    private Hit squashedComplex(List<Squashed> list, String sq, String original, List<String> nums, List<String> icons,
                                Function<String, String> terms) {
        if (list == null) return null;
        for (Squashed s : list) {
            if (!sq.startsWith(s.head())) continue;
            Matcher m = s.regex().matcher(sq);
            if (!m.matches()) continue;
            List<String> ns = new ArrayList<>(), users = new ArrayList<>(), places = new ArrayList<>();
            int nextNum = 0;
            boolean ok = true;
            for (int i = 0; i < s.holes().size() && ok; i++) {
                String v = m.group(i + 1);
                Template.Hole h = s.holes().get(i);
                if (h == Template.Hole.NUMBER) {
                    if (nextNum < nums.size()) ns.add(nums.get(nextNum++));
                    else ok = false;
                    continue;
                }
                // 名前の中に数字があれば、その分の数字も進める
                int inside = countNumbers(v);
                int from = Math.min(nextNum, nums.size()), to = Math.min(nextNum + inside, nums.size());
                String back = recover(v, original, nums.subList(from, to));
                nextNum += inside;
                (h == Template.Hole.USER ? users : places).add(back);
            }
            if (!ok) continue;
            String ja = fill(s.entry(), ns, icons, users, places, terms);
            if (ja != null) return new Hit(ja, s.entry(), Stage.SQUASHED);
        }
        return null;
    }

    private static int countNumbers(String v) {
        int n = 0, i = 0;
        while ((i = v.indexOf("{~}", i)) >= 0) {
            n++;
            i += 3;
        }
        return n;
    }

    /** 詰めた形で取り出した名前を、元の文の中の元の書き方（空白・大文字）に戻す。見つからなければ詰めた形のまま。 */
    static String recover(String squashedName, String original, List<String> numbers) {
        StringBuilder re = new StringBuilder();
        int k = 0;
        for (int i = 0; i < squashedName.length(); ) {
            if (re.length() > 0) re.append("[\\s\\x{E000}-\\x{F8FF}À]*");
            if (squashedName.startsWith("{~}", i)) {
                re.append(k < numbers.size() ? Pattern.quote(numbers.get(k)) : Template.NUMBER_RE);
                k++;
                i += 3;
                continue;
            }
            int cp = squashedName.codePointAt(i);
            String c = new String(Character.toChars(cp));
            re.append(switch (c) {
                case "'" -> "['‘’ʼ`]";
                case "\"" -> "[\"“”]";
                case "." -> "(?:\\.|…)";
                default -> Pattern.quote(c);
            });
            i += Character.charCount(cp);
        }
        try {
            Matcher m = Pattern.compile(re.toString(), Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE).matcher(original);
            return m.find() ? m.group() : squashedName;
        } catch (Exception e) {
            return squashedName;
        }
    }

    private void addLoose(String form, Entry e) {
        if (form.isEmpty()) return;
        Entry old = loose.get(form);
        if (old == null) loose.put(form, e);
        else if (old != AMBIGUOUS && !old.ja().equals(e.ja())) loose.put(form, AMBIGUOUS);
    }

    public static Dictionary of(List<Entry> entries) {
        return new Dictionary(entries);
    }

    public int size() {
        return size;
    }

    private static String bucket(String head) {
        return head.length() < 2 ? "" : head.substring(0, 2).toLowerCase(Locale.ROOT);
    }

    /** ゆるい形: 引用符をまっすぐに、… を ... に、空白を 1 つに、末尾の . ! ? ~ と句点を外し、小文字に */
    static String looseForm(String s) {
        String t = s.replaceAll("[‘’ʼ`]", "'")
                .replaceAll("[“”]", "\"")
                .replace("…", "...")
                .replaceAll("\\s+", " ")
                .trim()
                .replaceAll("[.!?~。！？]+$", "")
                .trim();
        return t.toLowerCase(Locale.ROOT);
    }

    /**
     * 文を探す。terms は {p} に入った名前を日本語にするもの（無ければ原文の名前を使う）。見つからなければ null。
     * 文は何行か（\n 区切り）でもよい。
     */
    public Hit lookup(String text, Function<String, String> terms) {
        if (text == null || text.isEmpty()) return null;
        // 1. ぴったり
        Hit h = exact(text, Stage.EXACT, terms);
        if (h != null) return h;
        // 2. 字下げを外す
        int a = 0;
        while (a < text.length() && Character.isWhitespace(text.charAt(a)) && text.charAt(a) != '\n') a++;
        String indent = text.substring(0, a);
        String body = text.substring(a);
        if (a > 0 || !body.equals(body.stripTrailing())) {
            h = exact(body.stripTrailing(), Stage.DEINDENT, terms);
            if (h != null) return new Hit(indent + h.ja(), h.entry(), h.stage());
        }
        // 3. 行をつなぐ
        String joined = body;
        if (body.indexOf('\n') >= 0) {
            StringBuilder sb = new StringBuilder();
            for (String line : body.split("\n")) {
                String l = line.strip();
                if (l.isEmpty()) continue;
                if (sb.length() > 0) sb.append(' ');
                sb.append(l);
            }
            joined = sb.toString();
            h = exact(joined, Stage.JOINED, terms);
            if (h != null) return new Hit(indent + h.ja(), h.entry(), h.stage());
        }
        // 4. ゆるい形
        List<String> nums = new ArrayList<>(), icons = new ArrayList<>();
        String sk = Template.skeleton(joined, nums, icons);
        Entry e = loose.get(looseForm(sk));
        if (e != null && e != AMBIGUOUS) {
            String ja = fill(e, nums, icons, List.of(), List.of(), terms);
            if (ja != null) return new Hit(indent + ja, e, Stage.LOOSE);
        }
        // 5. 詰めた形
        String sq = squashForm(sk);
        if (sq.length() < SQUASHED_MIN) return null;
        e = squashed.get(sq);
        if (e != null && e != AMBIGUOUS) {
            String ja = fill(e, nums, icons, List.of(), List.of(), terms);
            if (ja != null) return new Hit(indent + ja, e, Stage.SQUASHED);
        }
        h = squashedComplex(squashedComplex.get(bucket(sq)), sq, joined, nums, icons, terms);
        if (h == null) h = squashedComplex(squashedComplex.get(""), sq, joined, nums, icons, terms);
        if (h != null) return new Hit(indent + h.ja(), h.entry(), h.stage());
        return null;
    }

    /** ぴったりの段だけで探す（{p} の名前を同じ表で訳すときなど、深く探さないとき）。無ければ null。 */
    public Hit exactOnly(String text) {
        if (text == null || text.isEmpty()) return null;
        return exact(text, Stage.EXACT, null);
    }

    private Hit exact(String text, Stage stage, Function<String, String> terms) {
        Entry e = literal.get(text);
        if (e != null) return new Hit(e.ja(), e, stage);
        List<String> nums = new ArrayList<>(), icons = new ArrayList<>();
        String sk = Template.skeleton(text, nums, icons);
        e = skeletons.get(sk);
        if (e != null) {
            String ja = fill(e, nums, icons, List.of(), List.of(), terms);
            if (ja != null) return new Hit(ja, e, stage);
        }
        Hit h = complex(complex.get(bucket(text)), text, stage, terms);
        if (h == null) h = complex(complex.get(""), text, stage, terms);
        return h;
    }

    private Hit complex(List<Entry> list, String text, Stage stage, Function<String, String> terms) {
        if (list == null) return null;
        for (Entry e : list) {
            Template t = e.template();
            if (!text.startsWith(t.head)) continue;
            Matcher m = t.regex.matcher(text);
            if (!m.matches()) continue;
            List<String> nums = new ArrayList<>(), icons = new ArrayList<>(), users = new ArrayList<>(), places = new ArrayList<>();
            for (int i = 0; i < t.holes.size(); i++) {
                String v = m.group(i + 1);
                switch (t.holes.get(i)) {
                    case NUMBER -> nums.add(v);
                    case ICON -> icons.add(v);
                    case USER -> users.add(v);
                    case PLACE -> places.add(v);
                }
            }
            String ja = fill(e, nums, icons, users, places, terms);
            if (ja != null) return new Hit(ja, e, stage);
        }
        return null;
    }

    /** 訳文の穴を、出てきた順（番号付きなら番号の所）の値で埋める。足りなければ null。 */
    static String fill(Entry e, List<String> nums, List<String> icons, List<String> users, List<String> places,
                       Function<String, String> terms) {
        String ja = e.ja();
        Matcher m = Template.HOLE.matcher(ja);
        StringBuilder sb = new StringBuilder();
        int[] next = new int[Template.Hole.values().length];
        while (m.find()) {
            Template.Hole h = Template.Hole.of(m.group(1).charAt(0));
            List<String> src = switch (h) {
                case NUMBER -> nums;
                case ICON -> icons;
                case USER -> users;
                case PLACE -> places;
            };
            int i = m.group(2).isEmpty() ? next[h.ordinal()]++ : Integer.parseInt(m.group(2)) - 1;
            if (i < 0 || i >= src.size()) return null;
            String v = src.get(i);
            if (h == Template.Hole.PLACE && terms != null) {
                String t = terms.apply(v);
                if (t != null) v = t;
            }
            m.appendReplacement(sb, Matcher.quoteReplacement(v));
        }
        m.appendTail(sb);
        return sb.toString();
    }
}
