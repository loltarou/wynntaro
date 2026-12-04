package wynntaro.collect;

/**
 * 訳のなかった文を受け取って送るもの。ふつう版だけにある（wynntaro.send.Sender）。送らない版には無い。
 */
public interface MissingSink {
    /** 1 件ためる（同じ文は数をまとめる）。すぐには送らない。 */
    void offer(MissingText text);

    /** 送らずにためているものを捨てる（送るのをやめたとき）。 */
    void clear();

    /** 受け口が DeepL で訳して配っている訳（/v2/machine）を、数分ごとに取りに行き始める（ふつう版だけ） */
    default void startShared() {}
}
