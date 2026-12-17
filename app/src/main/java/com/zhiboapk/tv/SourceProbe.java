package com.zhiboapk.tv;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Lightweight TV-side probe used when a channel is selected.
 *
 * It follows an HLS manifest (and the first variant for a master playlist) to
 * the first media segment, downloads a capped sample, and returns a simple
 * "how fast did this line deliver real media" score. The full playback URL is
 * still handled by ExoPlayer; this only decides which line to try first.
 */
public final class SourceProbe {
    private static final String UA =
            "Mozilla/5.0 (Linux; Android 10; SM-G975F) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36";
    private static final int CONNECT_TIMEOUT_MS = 2500;
    private static final int READ_TIMEOUT_MS = 2500;
    private static final int MAX_MANIFEST_BYTES = 64 * 1024;
    private static final int SEGMENT_SAMPLE_BYTES = 128 * 1024;
    private static final int MIN_SEGMENT_BYTES = 1024;
    private static final int MAX_REDIRECTS = 6;

    private SourceProbe() {
    }

    public static final class Result {
        public final int index;
        public final boolean ok;
        public final long totalMs;
        public final long segmentBytes;
        public final long speedBps;
        public final String detail;
        public final boolean likelyVideo;
        public final double score;

        Result(int index, boolean ok, long totalMs, long segmentBytes, long speedBps,
               String detail, boolean likelyVideo, double score) {
            this.index = index;
            this.ok = ok;
            this.totalMs = totalMs;
            this.segmentBytes = segmentBytes;
            this.speedBps = speedBps;
            this.detail = detail;
            this.likelyVideo = likelyVideo;
            this.score = score;
        }

        public String logText() {
            if (!ok) return "FAIL " + totalMs + "ms " + detail;
            return "OK " + totalMs + "ms " + (speedBps / 1000) + "kbps sample="
                    + segmentBytes + "B likelyVideo=" + likelyVideo;
        }
    }

    private static class Fetch {
        final boolean ok;
        final String message;
        final String finalUrl;
        final byte[] data;
        final int length;
        final long elapsedNs;

        Fetch(boolean ok, String message, String finalUrl, byte[] data, int length, long elapsedNs) {
            this.ok = ok;
            this.message = message;
            this.finalUrl = finalUrl;
            this.data = data;
            this.length = length;
            this.elapsedNs = elapsedNs;
        }
    }

    public static Result probe(int index, StreamSource source) {
        long started = System.nanoTime();
        boolean likelyVideo = !isLikelyAudio(source.url);
        try {
            Fetch manifest = fetch(source.url, source.headers, MAX_MANIFEST_BYTES);
            if (!manifest.ok) {
                return fail(index, started, "manifest: " + manifest.message, likelyVideo);
            }
            String text = new String(manifest.data, 0, manifest.length, StandardCharsets.UTF_8);
            if (!text.contains("#EXTM3U")) {
                return fail(index, started, "not m3u8", likelyVideo);
            }
            String mediaUrl = manifest.finalUrl;
            String mediaText = text;
            if (text.contains("#EXT-X-STREAM-INF")) {
                String variant = firstUriAfterStreamInf(text);
                if (variant == null) {
                    return fail(index, started, "master: no variant", likelyVideo);
                }
                Fetch variantFetch = fetch(resolve(mediaUrl, variant), source.headers, MAX_MANIFEST_BYTES);
                if (!variantFetch.ok) {
                    return fail(index, started, "variant: " + variantFetch.message, likelyVideo);
                }
                mediaText = new String(variantFetch.data, 0, variantFetch.length, StandardCharsets.UTF_8);
                if (!mediaText.contains("#EXTM3U")) {
                    return fail(index, started, "variant: not m3u8", likelyVideo);
                }
                mediaUrl = variantFetch.finalUrl;
            }
            String segment = firstUriLine(mediaText);
            if (segment == null) {
                return fail(index, started, "media: no segment", likelyVideo);
            }
            Fetch sample = fetch(resolve(mediaUrl, segment), source.headers, SEGMENT_SAMPLE_BYTES);
            if (!sample.ok) {
                return fail(index, started, "segment: " + sample.message, likelyVideo);
            }
            if (sample.length < MIN_SEGMENT_BYTES) {
                return fail(index, started, "segment: too small (" + sample.length + "B)", likelyVideo);
            }
            long totalNs = System.nanoTime() - started;
            long totalMs = totalNs / 1000000L;
            double seconds = Math.max(sample.elapsedNs / 1000000000.0, 0.001);
            long speedBps = (long) (sample.length * 8.0 / seconds);
            // High sustained speed matters most, with a penalty for a slow start.
            double score = speedBps / (1.0 + totalMs / 1000.0);
            return new Result(index, true, totalMs, sample.length, speedBps,
                    "OK", likelyVideo, score);
        } catch (Throwable t) {
            return fail(index, started, t.getClass().getSimpleName() + ": " + t.getMessage(), likelyVideo);
        }
    }

    /**
     * Orders all source indices for a channel. Successful, non-penalized
     * video samples come first, followed by successful penalized samples, then
     * failed or not-yet-finished probes in their original order. The first
     * entry is therefore the best line to try first, and the remaining entries
     * form the fallback order.
     */
    public static List<Integer> rankIndices(int count, final List<Result> results,
                                            final boolean[] penalized) {
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < count; i++) order.add(i);
        Collections.sort(order, new Comparator<Integer>() {
            @Override
            public int compare(Integer left, Integer right) {
                Result a = findResult(results, left);
                Result b = findResult(results, right);
                boolean aOk = a != null && a.ok;
                boolean bOk = b != null && b.ok;
                if (aOk != bOk) return aOk ? -1 : 1;
                if (aOk) {
                    boolean aPenalized = penalized != null && left < penalized.length && penalized[left];
                    boolean bPenalized = penalized != null && right < penalized.length && penalized[right];
                    if (aPenalized != bPenalized) return aPenalized ? 1 : -1;
                    boolean aBetter = isBetter(a, b);
                    boolean bBetter = isBetter(b, a);
                    if (aBetter != bBetter) return aBetter ? -1 : 1;
                }
                return left < right ? -1 : (left > right ? 1 : 0);
            }
        });
        return order;
    }

    private static Result findResult(List<Result> results, int index) {
        if (results == null) return null;
        for (Result result : results) {
            if (result != null && result.index == index) return result;
        }
        return null;
    }

    private static boolean isBetter(Result candidate, Result current) {
        if (candidate.likelyVideo != current.likelyVideo) return candidate.likelyVideo;
        if (candidate.score != current.score) return candidate.score > current.score;
        if (candidate.totalMs != current.totalMs) return candidate.totalMs < current.totalMs;
        return candidate.index < current.index;
    }

    private static Result fail(int index, long startedNs, String detail, boolean likelyVideo) {
        long ms = (System.nanoTime() - startedNs) / 1000000L;
        return new Result(index, false, ms, 0, 0, detail, likelyVideo, -1);
    }

    private static boolean isLikelyAudio(String url) {
        String low = url.toLowerCase(Locale.US);
        int query = low.indexOf('?');
        if (query >= 0) low = low.substring(0, query);
        return low.contains("/audio/") || low.endsWith(".aac")
                || low.endsWith(".m4a") || low.endsWith(".mp3");
    }

    private static String firstUriAfterStreamInf(String text) {
        String[] lines = text.split("\\r?\\n");
        for (int i = 0; i < lines.length; i++) {
            if (lines[i].startsWith("#EXT-X-STREAM-INF")) {
                for (int j = i + 1; j < lines.length; j++) {
                    String line = lines[j].trim();
                    if (line.isEmpty()) continue;
                    if (!line.startsWith("#")) return line;
                    if (line.startsWith("#EXT-X-STREAM-INF")) break;
                }
            }
        }
        return null;
    }

    private static String firstUriLine(String text) {
        String[] lines = text.split("\\r?\\n");
        for (String line : lines) {
            line = line.trim();
            if (!line.isEmpty() && !line.startsWith("#")) return line;
        }
        return null;
    }

    private static String resolve(String base, String relative) {
        try {
            return new URL(new URL(base), relative).toString();
        } catch (Exception e) {
            return relative;
        }
    }

    private static Fetch fetch(String url, Map<String, String> headers, int maxBytes) {
        long startedNs = System.nanoTime();
        String current = url;
        String ua = headers != null && headers.containsKey("User-Agent") ? headers.get("User-Agent") : UA;
        String referer = headers == null ? null : headers.get("Referer");
        try {
            for (int redirect = 0; redirect < MAX_REDIRECTS; redirect++) {
                URL target = new URL(current);
                HttpURLConnection conn = (HttpURLConnection) target.openConnection();
                conn.setInstanceFollowRedirects(false);
                conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
                conn.setReadTimeout(READ_TIMEOUT_MS);
                conn.setRequestMethod("GET");
                conn.setRequestProperty("User-Agent", ua);
                conn.setRequestProperty("Accept", "*/*");
                conn.setRequestProperty("Accept-Encoding", "identity");
                if (referer != null && !referer.isEmpty()) conn.setRequestProperty("Referer", referer);
                int code = conn.getResponseCode();
                if (code >= 300 && code < 400) {
                    String location = conn.getHeaderField("Location");
                    conn.disconnect();
                    if (location == null || location.isEmpty()) {
                        return new Fetch(false, "redirect no location", current, new byte[0], 0,
                                System.nanoTime() - startedNs);
                    }
                    current = resolve(current, location);
                    continue;
                }
                if (code < 200 || code >= 300) {
                    conn.disconnect();
                    return new Fetch(false, "HTTP " + code, current, new byte[0], 0,
                            System.nanoTime() - startedNs);
                }
                InputStream in = conn.getInputStream();
                byte[] buffer = new byte[maxBytes];
                int length = 0;
                while (length < buffer.length) {
                    int read = in.read(buffer, length, buffer.length - length);
                    if (read < 0) break;
                    length += read;
                }
                in.close();
                conn.disconnect();
                return new Fetch(true, "OK", current, buffer, length, System.nanoTime() - startedNs);
            }
            return new Fetch(false, "too many redirects", current, new byte[0], 0,
                    System.nanoTime() - startedNs);
        } catch (Exception e) {
            return new Fetch(false, e.getClass().getSimpleName() + ": " + e.getMessage(), current,
                    new byte[0], 0, System.nanoTime() - startedNs);
        }
    }
}
