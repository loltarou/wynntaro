package wynntaro.hud;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.IntFunction;

/**
 * 書き換えた文の控え（空中の文字・名札。Minecraft は使わない）。番号（エンティティの番号）ごとに、原文と訳を覚える。
 *
 * サーバーは変わらない名札を送り直さないので、設定を切り替えたとき・原文を見るキーを押したときは、ここに覚えた原文から自分で書き戻す。
 * いま出ているのが「こちらが出したはずのもの」と違えば（サーバーが別の文に変えた・エンティティが消えた）、その控えは捨てる
 * （人の文を上書きしない）。applied は、いま訳を出しているか。
 * 訳の無かった文も（訳してよいものなら）translated を null にして控える。あとで訳ファイルに訳が足されたとき、
 * サーバーが送り直さなくても読み直しのときに訳を出せるように（2026-12-04、遊びながら訳を足すようにしたため）。
 */
public final class RewriteBook<T> {
    /** 1 件: 原文と訳（訳が無ければ translated は null） */
    public record Entry<T>(T original, T translated) {}

    private final Map<Integer, Entry<T>> map = new LinkedHashMap<>();
    private boolean applied = true;
    private final int max;

    public RewriteBook(int max) {
        this.max = max;
    }

    public synchronized boolean applied() {
        return applied;
    }

    public synchronized int size() {
        return map.size();
    }

    public synchronized Entry<T> get(int id) {
        return map.get(id);
    }

    /** 届いた文を控える（訳の無い文は translated に null）。いま出すべきもの（訳か原文）を返す。 */
    public synchronized T put(int id, T original, T translated) {
        return put(id, original, translated, false);
    }

    /**
     * 届いた文を控える。keepUntranslated が true なら、訳の無い文も控える（あとで訳が足されたら retranslate で出す）。
     * false なら訳の無い文の控えは消す（訳してはいけない文: プレイヤーの名札など）。いま出すべきもの（訳か原文）を返す。
     */
    public synchronized T put(int id, T original, T translated, boolean keepUntranslated) {
        map.remove(id);
        if (translated == null && !keepUntranslated) return original;
        map.put(id, new Entry<>(original, translated));
        if (map.size() > max) {
            Iterator<Integer> it = map.keySet().iterator();
            it.next();
            it.remove();
        }
        return applied && translated != null ? translated : original;
    }

    public synchronized void remove(int id) {
        map.remove(id);
    }

    public synchronized void clear() {
        map.clear();
    }

    /**
     * 出すものを切り替える（translated が true なら訳、false なら原文）。
     * current は番号のいま出ている文（エンティティが無ければ null）。書き換えるもの（番号 → 新しい文）を返す。
     */
    public synchronized Map<Integer, T> switchTo(boolean translated, IntFunction<T> current) {
        Map<Integer, T> out = new LinkedHashMap<>();
        boolean was = applied;
        applied = translated;
        Iterator<Map.Entry<Integer, Entry<T>>> it = map.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Integer, Entry<T>> e = it.next();
            T now = current.apply(e.getKey());
            Entry<T> v = e.getValue();
            T expect = was ? shown(v) : v.original();
            if (now == null || !Objects.equals(now, expect)) {
                it.remove();
                continue;
            }
            if (was != translated && v.translated() != null) out.put(e.getKey(), translated ? v.translated() : v.original());
        }
        return out;
    }

    /**
     * 訳ファイルを読み直したとき: 原文から訳を作り直す（訳が無くなったものは原文に戻す。訳の無かったものに訳ができたら出す）。
     * いま訳を出していれば、書き換えるもの（番号 → 新しい文）を返す。
     */
    public synchronized Map<Integer, T> retranslate(Function<T, T> translate, IntFunction<T> current) {
        Map<Integer, T> out = new LinkedHashMap<>();
        Iterator<Map.Entry<Integer, Entry<T>>> it = map.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Integer, Entry<T>> e = it.next();
            Entry<T> old = e.getValue();
            T now = current.apply(e.getKey());
            T expect = applied ? shown(old) : old.original();
            if (now == null || !Objects.equals(now, expect)) {
                it.remove();
                continue;
            }
            T ja = translate.apply(old.original());
            if (ja == null) {
                // 訳が無くなった（または今も無い）: 原文の控えとして残す
                e.setValue(new Entry<>(old.original(), null));
                if (applied && old.translated() != null) out.put(e.getKey(), old.original());
                continue;
            }
            e.setValue(new Entry<>(old.original(), ja));
            if (applied && !Objects.equals(ja, old.translated())) out.put(e.getKey(), ja);
        }
        return out;
    }

    /** 訳を出しているときに見えているはずのもの（訳が無ければ原文） */
    private static <T> T shown(Entry<T> e) {
        return e.translated() != null ? e.translated() : e.original();
    }

    /** 番号のエンティティがもう無いものを捨てる */
    public synchronized void prune(IntFunction<Boolean> alive) {
        map.keySet().removeIf(id -> !Boolean.TRUE.equals(alive.apply(id)));
    }
}
