package com.slasher.app;

import java.net.URI;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/** Bounded per-navigation inventory. WebView interceptors run on worker threads. */
final class BrowserMedia {
    enum Kind { VIDEO, STREAM, AUDIO }
    static final class Item {
        final String url;
        final Kind kind;
        final int priority;

        Item(String url, Kind kind, int priority) {
            this.url = url;
            this.kind = kind;
            this.priority = priority;
        }
    }

    private static final int LIMIT = 32;
    private static final Pattern CHUNK = Pattern.compile(".*[.](ts|m4s|cmfv|cmfa|vtt|srt|key|jpg|jpeg|png|gif|svg|css|js)$|.*/(?:chunk|seg(?:ment)?|frag(?:ment)?|init)[-_]?[0-9]*[.](mp4|aac|m4a)$");
    private static final Pattern VIDEO = Pattern.compile(".*[.](mp4|webm|mov|mkv|3gp|m4v)$");
    private static final Pattern AUDIO = Pattern.compile(".*[.](mp3|m4a|opus|wav|flac|aac|ogg|oga|weba)$");
    private final Map<String, Item> entries = new LinkedHashMap<>();

    static Item classify(String raw, String hint, int priority) {
        if (raw == null || raw.length() > 4096) return null;
        int fragment = raw.indexOf('#');
        String url = fragment < 0 ? raw : raw.substring(0, fragment);
        URI uri;
        try { uri = URI.create(url); } catch (IllegalArgumentException invalid) { return null; }
        if (uri.getHost() == null || uri.getRawUserInfo() != null ||
                !("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))) return null;
        String path = uri.getPath().toLowerCase(Locale.ROOT);
        if (CHUNK.matcher(path).matches()) return null;
        String type = hint == null ? "" : hint.toLowerCase(Locale.ROOT);
        Kind kind;
        if (path.endsWith(".m3u8") || path.endsWith(".mpd") || type.contains("mpegurl") || type.contains("dash+xml")) kind = Kind.STREAM;
        else if (type.startsWith("audio")) kind = Kind.AUDIO;
        else if (type.startsWith("video") || VIDEO.matcher(path).matches()) kind = Kind.VIDEO;
        else if (AUDIO.matcher(path).matches()) kind = Kind.AUDIO;
        else return null;
        return new Item(url, kind, priority);
    }

    synchronized boolean add(Item item) {
        if (item == null) return false;
        Item old = entries.get(item.url);
        if (old != null && old.priority >= item.priority) return false;
        boolean first = entries.isEmpty();
        if (old == null && entries.size() == LIMIT) {
            Item weakest = null;
            for (Item entry : entries.values()) {
                if (weakest == null || rank(entry) < rank(weakest)) weakest = entry;
            }
            if (rank(weakest) > rank(item)) return false;
            entries.remove(weakest.url);
        }
        entries.put(item.url, item);
        return first;
    }

    private static int rank(Item item) {
        return item.priority + (item.kind == Kind.AUDIO ? 0 : 10);
    }

    synchronized List<Item> choices() {
        List<Item> items = new ArrayList<>(entries.values());
        items.sort(Comparator.comparingInt(BrowserMedia::rank).reversed());
        return items;
    }
}
