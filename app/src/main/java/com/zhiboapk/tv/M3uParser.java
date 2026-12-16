package com.zhiboapk.tv;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Parses standard M3U playlists and merges duplicate channel entries into fallback sources. */
public final class M3uParser {
    private static final Pattern GROUP = Pattern.compile("group-title=\"([^\"]*)\"", Pattern.CASE_INSENSITIVE);
    private static final Pattern REFERRER = Pattern.compile("http-referrer=\"([^\"]*)\"", Pattern.CASE_INSENSITIVE);

    private M3uParser() {
    }

    public static List<Channel> parse(InputStream input) throws IOException {
        LinkedHashMap<String, Channel> map = new LinkedHashMap<>();
        BufferedReader reader = new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8));
        String line;
        String title = null;
        String group = null;
        Map<String, String> pendingHeaders = new LinkedHashMap<>();
        try {
            while ((line = reader.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty()) continue;
                if (line.startsWith("\uFEFF")) line = line.substring(1).trim();
                if (line.startsWith("#EXTINF")) {
                    pendingHeaders.clear();
                    group = find(GROUP, line);
                    String referer = find(REFERRER, line);
                    if (referer != null && !referer.isEmpty()) pendingHeaders.put("Referer", referer);
                    int comma = line.lastIndexOf(',');
                    title = comma >= 0 ? line.substring(comma + 1).trim() : "";
                    continue;
                }
                if (line.startsWith("#EXTVLCOPT:")) {
                    String opt = line.substring("#EXTVLCOPT:".length()).trim();
                    int eq = opt.indexOf('=');
                    if (eq > 0) {
                        String key = opt.substring(0, eq).trim().toLowerCase(Locale.US);
                        String value = opt.substring(eq + 1).trim();
                        if ("http-referrer".equals(key) || "http-referer".equals(key)) {
                            pendingHeaders.put("Referer", value);
                        } else if ("http-user-agent".equals(key)) {
                            pendingHeaders.put("User-Agent", value);
                        }
                    }
                    continue;
                }
                if (line.startsWith("#")) continue;
                if (title == null) continue;

                String url = line;
                Map<String, String> headers = new LinkedHashMap<>(pendingHeaders);
                int pipe = url.indexOf('|');
                if (pipe >= 0) {
                    String options = url.substring(pipe + 1);
                    url = url.substring(0, pipe);
                    for (String part : options.split("&")) {
                        int eq = part.indexOf('=');
                        if (eq <= 0) continue;
                        String key = part.substring(0, eq).trim().toLowerCase(Locale.US);
                        String value = part.substring(eq + 1).trim();
                        if ("user-agent".equals(key) || "ua".equals(key)) {
                            headers.put("User-Agent", value);
                        } else if ("referer".equals(key) || "referrer".equals(key)) {
                            headers.put("Referer", value);
                        }
                    }
                }
                url = url.trim();
                if (!url.startsWith("http://") && !url.startsWith("https://")) {
                    title = null;
                    continue;
                }
                String cleanGroup = group == null || group.trim().isEmpty() ? "其他" : group.trim();
                String cleanName = title.isEmpty() ? "未命名频道" : title;
                String key = cleanGroup + "|" + cleanName;
                Channel channel = map.get(key);
                if (channel == null) {
                    channel = new Channel(key, cleanName, cleanGroup);
                    map.put(key, channel);
                }
                channel.addSource(new StreamSource(url, headers));
                title = null;
            }
        } finally {
            try {
                reader.close();
            } catch (Exception ignored) {
            }
        }
        return new ArrayList<>(map.values());
    }

    private static String find(Pattern pattern, String text) {
        Matcher m = pattern.matcher(text);
        return m.find() ? m.group(1) : null;
    }
}
