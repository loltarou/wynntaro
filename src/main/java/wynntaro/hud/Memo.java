package wynntaro.hud;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Function;

/**
 * 訳した結果の覚え（毎フレーム訳さないため）。原文 → 訳（訳さないものは原文そのもの）。
 * stamp（訳ファイルの読み直しの回数や、結果を変える設定）が変わったら全部捨てる。
 * いちばん最近に引いた原文は、同じものなら（== で）表を引かずに返す。
 */
public final class Memo<K, V> {
    private final Map<K, V> map;
    private int stamp = Integer.MIN_VALUE;
    private K lastKey;
    private V lastValue;

    public Memo(int max) {
        map = new LinkedHashMap<>(64, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<K, V> e) {
                return size() > max;
            }
        };
    }

    /** stamp に、結果を変える設定（オン・オフ）を混ぜた印。設定を切り替えたら覚えを捨てるため */
    public static int with(int stamp, boolean flag) {
        return stamp * 2 + (flag ? 1 : 0);
    }

    public synchronized V get(K key, int stamp, Function<K, V> make) {
        if (stamp != this.stamp) {
            map.clear();
            lastKey = null;
            lastValue = null;
            this.stamp = stamp;
        }
        if (key == lastKey && lastKey != null) return lastValue;
        V v = map.get(key);
        if (v == null) {
            v = make.apply(key);
            if (v != null) map.put(key, v);
        }
        lastKey = key;
        lastValue = v;
        return v;
    }

    public synchronized void clear() {
        map.clear();
        lastKey = null;
        lastValue = null;
    }

    public synchronized int size() {
        return map.size();
    }
}
