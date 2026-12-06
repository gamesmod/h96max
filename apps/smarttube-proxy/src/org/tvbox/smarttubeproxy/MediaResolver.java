package org.tvbox.smarttubeproxy;

import java.io.IOException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONTokener;

/** Extracts direct anonymous playback URLs from YouTube's public watch page. */
final class MediaResolver {
    private static final String WATCH = "https://www.youtube.com/watch?v=";
    private static final String[] PUBLIC_VIDEOS = {"aqz-KE-bpKQ", "4xDzrJKXOOY"};
    private static final java.util.regex.Pattern PLAYER =
        java.util.regex.Pattern.compile("\\bytInitialPlayerResponse\\s*=\\s*");

    static String resolve(Gateway.Upstream upstream, int connect, int timeout) throws Exception {
        for (String id : PUBLIC_VIDEOS) {
            if (Thread.currentThread().isInterrupted()) throw new java.io.InterruptedIOException();
            try (ProxyChecker.Response response =
                    ProxyChecker.open(upstream, new URL(WATCH + id), "GET", "Cache-Control: no-cache\r\n", connect, timeout)) {
                if (response.status != 200) continue;
                byte[] body = response.body(2 * 1024 * 1024);
                return extract(new String(body, StandardCharsets.UTF_8));
            } catch (IOException | org.json.JSONException ignored) { }
        }
        throw new IOException("direct media URL absent");
    }

    static String extract(String page) throws IOException, org.json.JSONException {
        java.util.regex.Matcher assignment = PLAYER.matcher(page);
        if (!assignment.find()) throw new IOException("player response absent");
        Object parsed = new JSONTokener(page.substring(assignment.end())).nextValue();
        if (!(parsed instanceof JSONObject)) throw new IOException("invalid player response");
        JSONObject streaming = ((JSONObject) parsed).optJSONObject("streamingData");
        if (streaming == null) throw new IOException("streaming data absent");
        for (String group : new String[]{"formats", "adaptiveFormats"}) {
            JSONArray formats = streaming.optJSONArray(group);
            if (formats == null) continue;
            for (int i = 0; i < formats.length(); i++) {
                JSONObject format = formats.optJSONObject(i);
                if (format == null || !format.optString("mimeType").startsWith("video/")) continue;
                String url = format.optString("url");
                if (ProxyChecker.validMedia(url)) return url;
            }
        }
        throw new IOException("direct media URL absent");
    }
}
