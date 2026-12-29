package app.morphe.extension.tiktok.plus.video;

import android.util.JsonReader;
import android.util.JsonToken;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import javax.net.ssl.HttpsURLConnection;

/** Caption tracks supplied by the current post. No speech recording, crawling or disk cache. */
final class CaptionTrack {
    private static final int MAX_BYTES = 1_048_576;
    final String language;
    private final URI source;

    private CaptionTrack(String language, URI source) {
        this.language = language;
        this.source = source;
    }

    static URI allowed(String raw) {
        if (raw == null || raw.length() > 8192) return null;
        try {
            URI uri = URI.create(raw);
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null
                    || uri.getUserInfo() != null || (uri.getPort() != -1 && uri.getPort() != 443)
                    || uri.getFragment() != null) return null;
            String host = uri.getHost().toLowerCase(Locale.ROOT);
            if (host.endsWith(".tiktokcdn.com") || host.endsWith(".tiktokcdn-eu.com")
                    || host.endsWith(".tiktokcdn-us.com") || host.endsWith(".tiktokv.com")) return uri;
        } catch (IllegalArgumentException ignored) { }
        return null;
    }

    static List<CaptionTrack> tracks(Object aweme) {
        List<CaptionTrack> tracks = new ArrayList<>();
        Object model = Model.read(Model.read(aweme, "video"), "captionModel");
        Object captions = Model.read(model, "captionList");
        if (!(captions instanceof List)) return tracks;
        List<?> list = (List<?>) captions;
        for (int i = 0; i < Math.min(list.size(), 48); i++) {
            Object line = list.get(i);
            String language = Model.string(line, "languageCode", "languageName", "lang");
            URI uri = allowed(Model.string(line, "url"));
            Object urls = Model.read(line, "urlList", "urls");
            if (uri == null && urls instanceof List) {
                for (Object url : (List<?>) urls) {
                    if (url instanceof String && (uri = allowed((String) url)) != null) break;
                }
            }
            if (uri != null) {
                if (language.isEmpty() || language.length() > 40) language = "#" + (tracks.size() + 1);
                tracks.add(new CaptionTrack(language, uri));
            }
        }
        return tracks;
    }

    static Transcript embedded(Object aweme) {
        Transcript result = new Transcript();
        Object caption = Model.read(aweme, "captionStruct", "caption");
        Object lines = Model.read(caption, "utterances");
        if (lines instanceof List) {
            List<?> entries = (List<?>) lines;
            for (int i = 0; i < Math.min(Transcript.LIMIT, entries.size()); i++) {
                Object entry = entries.get(i);
                result.add(Model.number(entry, "startTime", "startTimeMs"),
                        Model.number(entry, "endTime", "endTimeMs"), Model.string(entry, "text"));
            }
        }
        return result.ordered();
    }

    /** Called only after the user explicitly selects a track in the dialog. */
    Transcript load() throws IOException {
        HttpsURLConnection connection = (HttpsURLConnection) source.toURL().openConnection();
        connection.setUseCaches(false);
        connection.setConnectTimeout(5000);
        connection.setReadTimeout(5000);
        connection.setInstanceFollowRedirects(false);
        connection.setRequestProperty("Accept", "text/vtt, application/x-subrip, application/json, text/plain");
        connection.setRequestProperty("Cookie", "");
        try {
            if (connection.getResponseCode() != 200 || connection.getContentLength() > MAX_BYTES)
                throw new IOException("Caption track unavailable");
            try (InputStream input = connection.getInputStream()) {
                return parse(readBody(input));
            }
        } finally {
            connection.disconnect();
        }
    }

    static String readBody(InputStream input) throws IOException {
        long started = System.nanoTime();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int n;
        while ((n = input.read(buffer)) != -1) {
            if (n + out.size() > MAX_BYTES || System.nanoTime() - started > 10_000_000_000L
                    || Thread.currentThread().isInterrupted()) throw new IOException("Caption limit exceeded");
            out.write(buffer, 0, n);
        }
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    static Transcript parse(String text) throws IOException {
        String body = text.replace("\uFEFF", "").trim();
        if (!body.startsWith("{") && !body.startsWith("[")) return Transcript.parseTimedText(body);
        Transcript result = new Transcript();
        try (JsonReader in = new JsonReader(new StringReader(body))) {
            if (in.peek() == JsonToken.BEGIN_OBJECT) {
                in.beginObject();
                while (in.hasNext()) {
                    if ("utterances".equals(in.nextName())) break;
                    in.skipValue();
                }
            }
            if (in.peek() != JsonToken.BEGIN_ARRAY) return result;
            in.beginArray();
            for (int i = 0; i < Transcript.LIMIT && in.hasNext(); i++) {
                if (in.peek() != JsonToken.BEGIN_OBJECT) { in.skipValue(); continue; }
                long start = -1, end = -1;
                String caption = "";
                in.beginObject();
                while (in.hasNext()) {
                    String field = in.nextName();
                    if (in.peek() == JsonToken.NULL) { in.skipValue(); continue; }
                    switch (field) {
                        case "start_time": case "startTime": start = in.nextLong(); break;
                        case "end_time": case "endTime": end = in.nextLong(); break;
                        case "text": caption = in.nextString(); break;
                        default: in.skipValue();
                    }
                }
                in.endObject();
                result.add(start, end, caption);
            }
        }
        return result.ordered();
    }
}
