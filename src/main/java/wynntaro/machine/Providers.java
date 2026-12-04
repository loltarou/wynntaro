package wynntaro.machine;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 訳し先それぞれの呼び方（今のアドオンの Providers・Server の Google を移したもの）。
 *
 * 1 回に 1 文だけ訳す。鍵は Keys から取り、その訳し先にだけ付けて送る。返事が変なら例外を投げる（呼ぶ側が Google に戻す）。
 * 例外の文に鍵が入らないよう、相手の返事を出すときは Keys.hide を通す。
 */
final class Providers {
    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();
    private static final String USER_AGENT = "wynntaro";

    static final String CLAUDE_MODEL = "claude-opus-5-5";
    static final String GEMINI_MODEL = "gemini-flash-latest";

    /** Claude・Gemini に渡す決まり */
    static final String RULES = """
            あなたは MMORPG「Wynncraft」の英語を日本語に訳す翻訳者です。
            - 自然でくだけすぎない日本語にする。プレイヤーどうしのチャットなら、話し言葉のまま短く訳す。
            - 人・場所・モンスター・アイテム・スキルの名前はカタカナにする。
            - {n1} のような波かっこの記号は、中身を変えずにそのまま残す。
            - 訳した文だけを返す。説明や引用符は付けない。""";

    private Providers() {}

    /** 訳し先が 200 以外を返した（status は返事の番号。Machine が休む長さを決めるのに使う） */
    static final class Refused extends IllegalStateException {
        final int status;

        Refused(String message, int status) {
            super(message);
            this.status = status;
        }
    }

    static String call(Engine e, String text, Keys keys) throws Exception {
        return switch (e) {
            case GOOGLE -> google(text);
            case DEEPL -> deepl(text, keys);
            case MICROSOFT -> microsoft(text, keys);
            case CLAUDE -> claude(text, keys);
            case GEMINI -> gemini(text, keys);
        };
    }

    // ---- Google（鍵なしの gtx） ----

    static String google(String text) throws Exception {
        String url = "https://translate.googleapis.com/translate_a/single?client=gtx&sl=en&tl=ja&dt=t&q="
                + URLEncoder.encode(text, StandardCharsets.UTF_8);
        HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(8))
                .header("User-Agent", USER_AGENT)
                .GET().build();
        HttpResponse<String> res = HTTP.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (res.statusCode() != 200) throw new Refused("Google " + res.statusCode(), res.statusCode());
        return parseGoogle(res.body());
    }

    /** gtx の返事（[[["訳","原文",...],...],...]）から訳をつなげる */
    static String parseGoogle(String body) {
        JsonArray root = JsonParser.parseString(body).getAsJsonArray();
        StringBuilder sb = new StringBuilder();
        if (!root.isEmpty() && root.get(0).isJsonArray()) {
            for (JsonElement seg : root.get(0).getAsJsonArray()) {
                if (!seg.isJsonArray()) continue;
                JsonArray a = seg.getAsJsonArray();
                if (!a.isEmpty() && a.get(0).isJsonPrimitive()) sb.append(a.get(0).getAsString());
            }
        }
        if (sb.isEmpty()) throw new IllegalStateException("Google の返事に訳がありません");
        return sb.toString();
    }

    // ---- DeepL ----

    private static final Pattern TOKEN = Pattern.compile("\\{n(\\d+)\\}");
    /** 返ってきた伏せた印。<x i="1"/> のほか、<x i="1"></x> や <x i='1' /> の形で返ってくることもある */
    private static final Pattern XML_TOKEN = Pattern.compile("<x\\s+i\\s*=\\s*[\"'](\\d+)[\"']\\s*(?:/>|>\\s*</x\\s*>)");

    static String deepl(String text, Keys keys) throws Exception {
        String k = keys.key(Engine.DEEPL);
        String host = k.endsWith(":fx") ? "https://api-free.deepl.com" : "https://api.deepl.com";
        // 置き換えた所（{n1} など）を DeepL が動かさないように、XML の印にして送る
        boolean tokens = TOKEN.matcher(text).find();
        String send = tokens ? TOKEN.matcher(escapeXml(text)).replaceAll("<x i=\"$1\"/>") : text;
        JsonObject b = new JsonObject();
        b.add("text", GSON.toJsonTree(List.of(send)));
        b.addProperty("target_lang", "JA");
        b.addProperty("source_lang", "EN");
        if (tokens) b.addProperty("tag_handling", "xml");
        HttpRequest req = HttpRequest.newBuilder(URI.create(host + "/v2/translate"))
                .timeout(Duration.ofSeconds(15))
                .header("content-type", "application/json")
                .header("User-Agent", USER_AGENT)
                .header("Authorization", "DeepL-Auth-Key " + k)
                .POST(HttpRequest.BodyPublishers.ofString(GSON.toJson(b), StandardCharsets.UTF_8)).build();
        HttpResponse<String> res = HTTP.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (res.statusCode() != 200) throw new Refused("DeepL " + res.statusCode() + " " + keys.hide(cut(res.body())), res.statusCode());
        JsonArray tr = JsonParser.parseString(res.body()).getAsJsonObject().getAsJsonArray("translations");
        if (tr == null || tr.size() != 1) throw new IllegalStateException("DeepL の返事の数が合いません");
        String out = s(tr.get(0).getAsJsonObject(), "text");
        if (tokens) out = restoreTokens(out);
        return out;
    }

    /** DeepL の返事の伏せた印を {n1} の形に戻し、XML のエスケープを戻す */
    static String restoreTokens(String out) {
        return unescapeXml(XML_TOKEN.matcher(out).replaceAll("{n$1}"));
    }

    static String escapeXml(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    static String unescapeXml(String s) {
        return s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&");
    }

    // ---- Microsoft Translator ----

    static String microsoft(String text, Keys keys) throws Exception {
        JsonArray b = new JsonArray();
        JsonObject o = new JsonObject();
        o.addProperty("Text", text);
        b.add(o);
        HttpRequest.Builder r = HttpRequest.newBuilder(URI.create(
                        "https://api.cognitive.microsofttranslator.com/translate?api-version=3.0&from=en&to=ja"))
                .timeout(Duration.ofSeconds(15))
                .header("content-type", "application/json")
                .header("User-Agent", USER_AGENT)
                .header("Ocp-Apim-Subscription-Key", keys.key(Engine.MICROSOFT));
        String region = keys.microsoftRegion == null ? "" : keys.microsoftRegion.strip();
        if (!region.isEmpty()) r.header("Ocp-Apim-Subscription-Region", region);
        HttpResponse<String> res = HTTP.send(r.POST(HttpRequest.BodyPublishers.ofString(GSON.toJson(b), StandardCharsets.UTF_8)).build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (res.statusCode() != 200) throw new Refused("Microsoft " + res.statusCode() + " " + keys.hide(cut(res.body())), res.statusCode());
        JsonArray arr = JsonParser.parseString(res.body()).getAsJsonArray();
        if (arr.size() != 1) throw new IllegalStateException("Microsoft の返事の数が合いません");
        return s(arr.get(0).getAsJsonObject().getAsJsonArray("translations").get(0).getAsJsonObject(), "text");
    }

    // ---- Claude ----

    static String claude(String text, Keys keys) throws Exception {
        String model = keys.claudeModel == null || keys.claudeModel.isBlank() ? CLAUDE_MODEL : keys.claudeModel.strip();
        JsonObject b = new JsonObject();
        b.addProperty("model", model);
        b.addProperty("max_tokens", 2000);
        b.addProperty("system", RULES);
        JsonArray msgs = new JsonArray();
        JsonObject m = new JsonObject();
        m.addProperty("role", "user");
        m.addProperty("content", "訳す文:\n\n" + text);
        msgs.add(m);
        b.add("messages", msgs);
        JsonObject oc = new JsonObject();
        oc.addProperty("effort", "low");   // 返事を早くする
        b.add("output_config", oc);
        // 安全のための断りが出たとき、別のモデルで答え直してもらう（Haiku は対応していないので付けない）
        boolean fallback = !model.contains("haiku");
        if (fallback) b.addProperty("fallbacks", "default");
        HttpResponse<String> res = HTTP.send(claudeRequest(b, fallback, keys), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (res.statusCode() == 400 && fallback) {
            b.remove("fallbacks");
            res = HTTP.send(claudeRequest(b, false, keys), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        }
        if (res.statusCode() != 200) throw new Refused("Claude " + res.statusCode() + " " + keys.hide(cut(res.body())), res.statusCode());
        JsonObject o = JsonParser.parseString(res.body()).getAsJsonObject();
        if ("refusal".equals(s(o, "stop_reason"))) throw new IllegalStateException("Claude が訳すのを断りました");
        StringBuilder out = new StringBuilder();
        for (JsonElement e : o.getAsJsonArray("content")) {
            JsonObject c = e.getAsJsonObject();
            if ("text".equals(s(c, "type"))) out.append(s(c, "text"));
        }
        return out.toString().strip();
    }

    private static HttpRequest claudeRequest(JsonObject b, boolean fallback, Keys keys) {
        HttpRequest.Builder r = HttpRequest.newBuilder(URI.create("https://api.anthropic.com/v1/messages"))
                .timeout(Duration.ofSeconds(30))
                .header("content-type", "application/json")
                .header("User-Agent", USER_AGENT)
                .header("x-api-key", keys.key(Engine.CLAUDE))
                .header("anthropic-version", "2026-10-21");
        if (fallback) r.header("anthropic-beta", "server-side-fallback-2026-07-01");
        return r.POST(HttpRequest.BodyPublishers.ofString(GSON.toJson(b), StandardCharsets.UTF_8)).build();
    }

    // ---- Gemini ----

    static String gemini(String text, Keys keys) throws Exception {
        String model = keys.geminiModel == null || keys.geminiModel.isBlank() ? GEMINI_MODEL : keys.geminiModel.strip();
        JsonObject b = new JsonObject();
        JsonObject sys = new JsonObject();
        JsonArray sysParts = new JsonArray();
        JsonObject sp = new JsonObject();
        sp.addProperty("text", RULES);
        sysParts.add(sp);
        sys.add("parts", sysParts);
        b.add("systemInstruction", sys);
        JsonArray contents = new JsonArray();
        JsonObject c = new JsonObject();
        c.addProperty("role", "user");
        JsonArray parts = new JsonArray();
        JsonObject p = new JsonObject();
        p.addProperty("text", "訳す文:\n\n" + text);
        parts.add(p);
        c.add("parts", parts);
        contents.add(c);
        b.add("contents", contents);
        JsonObject gc = new JsonObject();
        gc.addProperty("temperature", 0.3);
        JsonObject think = new JsonObject();
        think.addProperty("thinkingBudget", 0);
        gc.add("thinkingConfig", think);
        b.add("generationConfig", gc);
        String url = "https://generativelanguage.googleapis.com/v1beta/models/" + URLEncoder.encode(model, StandardCharsets.UTF_8) + ":generateContent";
        HttpResponse<String> res = HTTP.send(geminiRequest(url, b, keys), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (res.statusCode() == 400) {   // 考える時間 0 を受け付けないモデル
            gc.remove("thinkingConfig");
            res = HTTP.send(geminiRequest(url, b, keys), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        }
        if (res.statusCode() != 200) throw new Refused("Gemini " + res.statusCode() + " " + keys.hide(cut(res.body())), res.statusCode());
        JsonObject o = JsonParser.parseString(res.body()).getAsJsonObject();
        StringBuilder out = new StringBuilder();
        JsonArray cands = o.getAsJsonArray("candidates");
        if (cands != null && !cands.isEmpty()) {
            JsonObject content = cands.get(0).getAsJsonObject().getAsJsonObject("content");
            if (content != null && content.has("parts")) {
                for (JsonElement e : content.getAsJsonArray("parts")) out.append(s(e.getAsJsonObject(), "text"));
            }
        }
        return out.toString().strip();
    }

    private static HttpRequest geminiRequest(String url, JsonObject b, Keys keys) {
        return HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(20))
                .header("content-type", "application/json")
                .header("User-Agent", USER_AGENT)
                .header("x-goog-api-key", keys.key(Engine.GEMINI))
                .POST(HttpRequest.BodyPublishers.ofString(GSON.toJson(b), StandardCharsets.UTF_8)).build();
    }

    // ---- 小物 ----

    private static String s(JsonObject o, String k) {
        try {
            JsonElement e = o.get(k);
            return e == null || e.isJsonNull() ? "" : e.getAsString();
        } catch (Exception ex) {
            return "";
        }
    }

    private static String cut(String s) {
        return s == null ? "" : s.length() > 300 ? s.substring(0, 300) : s;
    }
}
