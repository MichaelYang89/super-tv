package com.zhiboapk.tv;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/** One playable URL for a channel, with optional per-source HTTP headers. */
public class StreamSource {
    public final String url;
    public final Map<String, String> headers;

    public StreamSource(String url, Map<String, String> headers) {
        this.url = url;
        if (headers == null || headers.isEmpty()) {
            this.headers = Collections.emptyMap();
        } else {
            this.headers = Collections.unmodifiableMap(new HashMap<>(headers));
        }
    }
}
