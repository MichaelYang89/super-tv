package com.zhiboapk.tv;

import java.util.ArrayList;
import java.util.List;

/** A channel with one or more fallback stream URLs. */
public class Channel {
    public final String id;
    public final String name;
    public final String group;
    public final List<StreamSource> sources = new ArrayList<>();
    public int preferredSourceIndex = 0;

    public Channel(String id, String name, String group) {
        this.id = id;
        this.name = name;
        this.group = group == null ? "" : group;
    }

    public void addSource(StreamSource source) {
        if (source == null || source.url == null || source.url.isEmpty()) return;
        for (StreamSource old : sources) {
            if (old.url.equals(source.url)) return;
        }
        sources.add(source);
    }

    public int sourceCount() {
        return sources.size();
    }
}
