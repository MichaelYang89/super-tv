package com.zhiboapk.tv;

import android.content.Context;
import android.os.Handler;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStreamWriter;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Hidden diagnostic mode: deep-probes every stream URL from the TV itself and writes scan.log.
 * Triggered with: adb shell am start -n com.zhiboapk.tv/.MainActivity --ez scan_sources true
 */
public final class SourceScanner {
    private static final String TAG = "zhiboScan";
    private static final String UA =
            "Mozilla/5.0 (Linux; Android 10; SM-G975F) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36";

    public interface Callback {
        void onProgress(int done, int total);
        void onFinished(String summary);
    }

    private SourceScanner() {
    }

    private static class Task {
        final Channel channel;
        final int index;
        final StreamSource source;

        Task(Channel channel, int index, StreamSource source) {
            this.channel = channel;
            this.index = index;
            this.source = source;
        }
    }

    private static class Fetch {
        final boolean ok;
        final String message;
        final String finalUrl;
        final byte[] data;
        final int length;

        Fetch(boolean ok, String message, String finalUrl, byte[] data, int length) {
            this.ok = ok;
            this.message = message;
            this.finalUrl = finalUrl;
            this.data = data;
            this.length = length;
        }
    }

    public static void scan(final Context context, List<Channel> channels, final Handler ui, final Callback callback) {
        final List<Task> tasks = new ArrayList<>();
        for (Channel c : channels) {
            for (int i = 0; i < c.sources.size(); i++) {
                tasks.add(new Task(c, i, c.sources.get(i)));
            }
        }
        final int total = tasks.size();
        final File logFile = new File(context.getFilesDir(), "scan.log");
        new Thread(new Runnable() {
            @Override
            public void run() {
                final String[] lines = new String[total];
                final AtomicInteger done = new AtomicInteger(0);
                ExecutorService pool = Executors.newFixedThreadPool(12);
                for (int i = 0; i < total; i++) {
                    final int index = i;
                    final Task task = tasks.get(i);
                    pool.execute(new Runnable() {
                        @Override
                        public void run() {
                            long start = System.currentTimeMillis();
                            String result;
                            try {
                                String probe = deepProbe(task.source);
                                long ms = System.currentTimeMillis() - start;
                                if (probe.startsWith("OK ")) {
                                    result = "OK\t" + ms + "\t" + task.channel.group + "\t" + task.channel.name
                                            + "\t" + (task.index + 1) + "/" + task.channel.sourceCount()
                                            + "\t" + probe.substring(3) + "\t" + task.source.url;
                                } else {
                                    result = "FAIL\t" + ms + "\t" + task.channel.group + "\t" + task.channel.name
                                            + "\t" + (task.index + 1) + "/" + task.channel.sourceCount()
                                            + "\t" + probe + "\t" + task.source.url;
                                }
                            } catch (Throwable t) {
                                result = "FAIL\t" + (System.currentTimeMillis() - start) + "\t" + task.channel.group
                                        + "\t" + task.channel.name + "\t" + (task.index + 1) + "/" + task.channel.sourceCount()
                                        + "\t" + t.getClass().getSimpleName() + ": " + t.getMessage() + "\t" + task.source.url;
                            }
                            lines[index] = result;
                            int d = done.incrementAndGet();
                            if (d % 5 == 0 || d == total) {
                                final int progress = d;
                                ui.post(new Runnable() {
                                    @Override
                                    public void run() {
                                        callback.onProgress(progress, total);
                                    }
                                });
                            }
                        }
                    });
                }
                pool.shutdown();
                try {
                    while (!pool.awaitTermination(1, TimeUnit.SECONDS)) {
                        // wait for all probes
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                int ok = 0;
                for (String line : lines) {
                    if (line != null && line.startsWith("OK")) ok++;
                }
                String summary = "channels=" + channels.size() + " sources=" + total + " ok=" + ok + " fail=" + (total - ok);
                try {
                    FileOutputStream out = new FileOutputStream(logFile, false);
                    OutputStreamWriter writer = new OutputStreamWriter(out, StandardCharsets.UTF_8);
                    writer.write("#scan " + new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date()) + "\n");
                    writer.write("#" + summary + "\n");
                    for (int i = 0; i < total; i++) {
                        writer.write(lines[i] == null ? "FAIL\t0\t\t\t\tno result\t" : lines[i]);
                        writer.write("\n");
                    }
                    writer.write("#end\n");
                    writer.close();
                    out.close();
                } catch (Exception e) {
                    Log.e(TAG, "write scan.log failed", e);
                }
                final String finalSummary = summary;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        callback.onFinished(finalSummary);
                    }
                });
            }
        }, "zhibo-source-scan").start();
    }

    private static String deepProbe(StreamSource source) {
        Fetch manifest = fetch(source.url, source.headers);
        if (!manifest.ok) return "manifest: " + manifest.message;
        String text = new String(manifest.data, 0, manifest.length, StandardCharsets.UTF_8);
        if (!text.contains("#EXTM3U")) return "not m3u8";
        String mediaUrl = manifest.finalUrl;
        String mediaText = text;
        if (text.contains("#EXT-X-STREAM-INF")) {
            String variant = firstUriAfterStreamInf(text);
            if (variant == null) return "master: no variant";
            Fetch v = fetch(resolve(mediaUrl, variant), source.headers);
            if (!v.ok) return "variant: " + v.message;
            mediaText = new String(v.data, 0, v.length, StandardCharsets.UTF_8);
            if (!mediaText.contains("#EXTM3U")) return "variant: not m3u8";
            mediaUrl = v.finalUrl;
        }
        String segment = firstUriLine(mediaText);
        if (segment == null) return "media: no segment";
        Fetch s = fetch(resolve(mediaUrl, segment), source.headers);
        if (!s.ok) return "segment: " + s.message;
        if (s.length <= 0) return "segment: empty";
        String kind = "OTHER";
        if (s.data[0] == 0x47) kind = "TS";
        else if (s.length >= 3 && s.data[0] == 'F' && s.data[1] == 'L' && s.data[2] == 'V') kind = "FLV";
        return "OK " + s.length + "B " + kind;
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

    private static Fetch fetch(String url, Map<String, String> headers) {
        String current = url;
        String ua = headers != null && headers.containsKey("User-Agent") ? headers.get("User-Agent") : UA;
        String referer = headers == null ? null : headers.get("Referer");
        try {
            for (int redirect = 0; redirect < 6; redirect++) {
                URL target = new URL(current);
                HttpURLConnection conn = (HttpURLConnection) target.openConnection();
                conn.setInstanceFollowRedirects(false);
                conn.setConnectTimeout(8000);
                conn.setReadTimeout(8000);
                conn.setRequestMethod("GET");
                conn.setRequestProperty("User-Agent", ua);
                conn.setRequestProperty("Accept", "*/*");
                conn.setRequestProperty("Accept-Encoding", "identity");
                if (referer != null && !referer.isEmpty()) conn.setRequestProperty("Referer", referer);
                int code = conn.getResponseCode();
                if (code >= 300 && code < 400) {
                    String location = conn.getHeaderField("Location");
                    conn.disconnect();
                    if (location == null || location.isEmpty()) return new Fetch(false, "redirect no location", current, new byte[0], 0);
                    current = resolve(current, location);
                    continue;
                }
                if (code < 200 || code >= 300) {
                    conn.disconnect();
                    return new Fetch(false, "HTTP " + code, current, new byte[0], 0);
                }
                InputStream in = conn.getInputStream();
                byte[] buffer = new byte[65536];
                int length = 0;
                while (length < buffer.length) {
                    int n = in.read(buffer, length, buffer.length - length);
                    if (n < 0) break;
                    length += n;
                }
                in.close();
                conn.disconnect();
                return new Fetch(true, "OK", current, buffer, length);
            }
            return new Fetch(false, "too many redirects", current, new byte[0], 0);
        } catch (Exception e) {
            return new Fetch(false, e.getClass().getSimpleName() + ": " + e.getMessage(), current, new byte[0], 0);
        }
    }
}
