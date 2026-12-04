package wynntaro.collect;

import wynntaro.Place;

/**
 * 受け口に送る「訳のなかった文」1 件。
 * text は名前を {u} に、数字を {~} に、アイコンを {#} にした形（訳ファイルの鍵と同じ書き方）。
 * quest・speaker は分からなければ空、index は分からなければ -1。
 */
public record MissingText(Place place, String text, String quest, int index, String speaker) {}
