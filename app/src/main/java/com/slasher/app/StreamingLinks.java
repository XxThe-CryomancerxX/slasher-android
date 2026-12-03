package com.slasher.app;

import java.net.URI;
import java.util.Locale;

/** Identifies official streaming pages for viewing in their own apps or browsers. */
final class StreamingLinks {
    private StreamingLinks() {}

    static String provider(String url) {
        try {
            URI uri = URI.create(url);
            String host = uri.getHost();
            int port = uri.getPort();
            if (host == null || uri.getRawUserInfo() != null
                    || !("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))
                    || (port != -1 && port != 80 && port != 443)) return null;
            host = host.toLowerCase(Locale.ROOT);
            if (host.endsWith(".")) host = host.substring(0, host.length() - 1);
            if (isDomain(host, "netflix.com")) return "Netflix";
            if (isDomain(host, "disneyplus.com")) return "Disney+";
            if (isDomain(host, "primevideo.com")) return "Prime Video";
            String path = uri.getPath();
            if (host.matches("(?:[a-z0-9-]+\\.)*amazon\\.(?:com(?:\\.(?:br|au|mx|tr|sg|be))?|co\\.(?:uk|jp)|ca|de|fr|it|es|nl|in|se|pl)")
                    && (path.equals("/gp/video") || path.startsWith("/gp/video/") || path.startsWith("/Amazon-Video/")))
                return "Prime Video";
        } catch (IllegalArgumentException | NullPointerException invalid) {
            return null;
        }
        return null;
    }

    private static boolean isDomain(String host, String domain) {
        return host.equals(domain) || host.endsWith("." + domain);
    }
}
