package wynntaro.chat;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * 止めたチャットの行を、来た順のまま出すための列。
 *
 * 1 行でも止めている間は、あとから来た行（訳の要らない行も）を全部この列の後ろに並べる。
 * 出すのは先頭から: 先頭が「出せる」（訳が届いた・待つ時間を過ぎた・もともと待たない行）なら出し、次を見る。
 * 先頭がまだなら、その後ろが出せても出さない（順番が乱れないように）。
 * どのスレッドから使うかは呼ぶ側で 1 つに決めること（ゲームのいちばん元のスレッド）。
 */
public final class Ordered<T> {
    /** 列の 1 行 */
    public interface Slot<T> {
        /** 訳が届いたか（待たない行はいつも true） */
        boolean ready();

        /** 届いたときに出すもの */
        T done();

        /** 待つ時間を過ぎたときに出すもの（ふつうは原文のまま） */
        T timedOut();
    }

    private record Entry<T>(Slot<T> slot, long deadline) {}

    /** これより多くたまったら、待たずに全部出す（何かがおかしいとき用） */
    static final int LIMIT = 50;

    private final ArrayDeque<Entry<T>> queue = new ArrayDeque<>();

    public void add(Slot<T> slot, long deadline) {
        queue.addLast(new Entry<>(slot, deadline));
    }

    public boolean isEmpty() {
        return queue.isEmpty();
    }

    public int size() {
        return queue.size();
    }

    /** いま出せるものを、来た順に取り出す。 */
    public List<T> drain(long now) {
        List<T> out = new ArrayList<>();
        boolean flood = queue.size() > LIMIT;
        while (!queue.isEmpty()) {
            Entry<T> e = queue.peekFirst();
            if (e.slot().ready()) out.add(e.slot().done());
            else if (flood || now >= e.deadline()) out.add(e.slot().timedOut());
            else break;
            queue.pollFirst();
        }
        return out;
    }
}
