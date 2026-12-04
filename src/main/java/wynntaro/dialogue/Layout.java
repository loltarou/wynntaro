package wynntaro.dialogue;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/**
 * 会話の枠の日本語の行の高さ。tools/会話のフォントを作る.cjs が Wynncraft のフォント定義から作った
 * assets/wynntaro/dialogue_layout.json（本文・選択肢の行の字の上端の高さ）を読み、設定（字の大きさ・行の間・上下の位置）から
 * 各行のずらし量を計算する。式は道具と同じ（変えるときは両方）。
 *
 * Minecraft の標準の字は字の上端が基準線より 7 上（ascent 7）。Wynncraft の本文 body_0 は 34 上にある。
 * 日本語のフォント（TrueType）は ascent を持たないので、shift（下へ正）で同じだけずらす:
 *   行 K のずらし = 上下の位置 + (7 − body_0 の上端) + K × 行の間
 *   選択肢 N のずらし = 上下の位置 + (7 − choice_N の上端)
 * 日本語の行の数 = 本文の場所の高さ（body_0 の上端 − 最後の行の上端 + 1 行の高さ）÷ 行の間（用意したフォントの数まで）
 */
public final class Layout {
    public final int standardTop;
    public final float[] body;
    public final float[] choice;
    public final int maxLines;
    public final float defaultSize;
    public final float defaultBase;
    public final int defaultGap;

    public Layout(int standardTop, float[] body, float[] choice, int maxLines, float defaultSize, float defaultBase, int defaultGap) {
        this.standardTop = standardTop;
        this.body = body;
        this.choice = choice;
        this.maxLines = maxLines;
        this.defaultSize = defaultSize;
        this.defaultBase = defaultBase;
        this.defaultGap = defaultGap;
    }

    private static volatile Layout current;

    /** jar の中の dialogue_layout.json。読めなければ Wynncraft の今の値（2026-12 に道具で読んだもの）。 */
    public static Layout get() {
        Layout l = current;
        if (l == null) {
            l = load();
            current = l;
        }
        return l;
    }

    static Layout load() {
        try (InputStream in = Layout.class.getResourceAsStream("/assets/wynntaro/dialogue_layout.json")) {
            if (in != null) return parse(JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)));
        } catch (Exception ignored) {
        }
        return new Layout(7, new float[]{34, 22, 10, -2, -14}, new float[]{110, 97, 84, 71}, 8, 9, 1, 12);
    }

    public static Layout parse(JsonElement root) {
        JsonObject o = root.getAsJsonObject();
        JsonObject d = o.getAsJsonObject("defaults");
        return new Layout(o.get("standardTop").getAsInt(), floats(o.getAsJsonArray("body")), floats(o.getAsJsonArray("choice")),
                o.get("maxLines").getAsInt(), d.get("size").getAsFloat(), d.get("base").getAsFloat(), d.get("gap").getAsInt());
    }

    private static float[] floats(JsonArray a) {
        float[] f = new float[a.size()];
        for (int i = 0; i < f.length; i++) f[i] = a.get(i).getAsFloat();
        return f;
    }

    /** 行の間 gap のときの日本語の行の数 */
    public int lineCount(int gap) {
        if (body.length < 2 || gap <= 0) return Math.max(1, body.length);
        float area = (body[0] - body[body.length - 1]) + (body[0] - body[1]);
        return Math.max(1, Math.min(maxLines, (int) Math.floor(area / gap + 1e-6)));
    }

    /** 日本語の行 k のずらし（下へ正） */
    public float lineShift(int k, float base, int gap) {
        return round(base + (standardTop - body[0]) + k * gap);
    }

    /** 日本語の選択肢 n のずらし */
    public float choiceShift(int n, float base) {
        if (n < 0 || n >= choice.length) return round(base);
        return round(base + (standardTop - choice[n]));
    }

    /** 履歴の画面などで使う、ふつうの高さの日本語の字のずらし */
    public float plainShift(float base) {
        return round(base);
    }

    private static float round(float v) {
        return Math.round(v * 1000f) / 1000f;
    }
}
