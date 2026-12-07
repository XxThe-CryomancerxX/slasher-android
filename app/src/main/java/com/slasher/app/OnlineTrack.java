// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import org.json.JSONException;
import org.json.JSONObject;

/** Stable public source identity and bounded metadata. Never stores a signed media URL. */
public final class OnlineTrack {
    private OnlineTrack() { }

    /** Accept known HTTPS video link forms, then discard tracking/playlist/time parameters. */
    public static String canonicalUri(String input) {
        if (input == null || input.isEmpty() || input.length() > 4096) throw invalid();
        for (int i = 0; i < input.length(); i++) if (input.charAt(i) <= 32 || input.charAt(i) == 127) throw invalid();
        try {
            URI uri = new URI(input);
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getRawUserInfo() != null
                    || (uri.getPort() != -1 && uri.getPort() != 443)) throw invalid();
            String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
            boolean shortHost = host.equals("youtu.be") || host.equals("www.youtu.be");
            if (!shortHost && !(host.equals("www.youtube.com") || host.equals("youtube.com")
                    || host.equals("m.youtube.com") || host.equals("music.youtube.com"))) throw invalid();
            String path = uri.getRawPath(), id = null;
            if (shortHost) {
                if (path != null && path.matches("/[A-Za-z0-9_-]{11}/?")) id = path.substring(1, 12);
            } else if ("/watch".equals(path) || "/watch/".equals(path)) {
                if (uri.getRawQuery() != null) for (String pair : uri.getRawQuery().split("&")) {
                    int equal = pair.indexOf('=');
                    if (equal > 0 && pair.substring(0, equal).equals("v")) {
                        if (id != null) throw invalid();
                        id = URLDecoder.decode(pair.substring(equal + 1), StandardCharsets.UTF_8.name());
                    }
                }
            } else if (path != null && path.matches("/(?:shorts|embed|live)/[A-Za-z0-9_-]{11}/?")) {
                id = path.substring(path.lastIndexOf('/', path.length() - (path.endsWith("/") ? 2 : 1)) + 1);
                if (id.endsWith("/")) id = id.substring(0, id.length() - 1);
            }
            if (id == null || !id.matches("[A-Za-z0-9_-]{11}")) throw invalid();
            return "https://www.youtube.com/watch?v=" + id;
        } catch (IllegalArgumentException invalid) { throw invalid; }
        catch (Exception invalid) { throw invalid(); }
    }

    /** Collection/queue references must already use the one stable identity. */
    public static boolean isOnlineUri(String input) {
        try { return input != null && input.equals(canonicalUri(input)); }
        catch (IllegalArgumentException invalid) { return false; }
    }

    public static JSONObject clean(JSONObject input) {
        if (input == null) throw invalid();
        String uri = canonicalUri(input.optString("uri", input.optString("url")));
        String id = uri.substring(uri.length() - 11);
        JSONObject track = new JSONObject();
        put(track, "id", "youtube:" + id); put(track, "uri", uri);
        String title = text(input.optString("title"), 300);
        put(track, "title", title.isEmpty() ? "Música" : title);
        put(track, "artist", text(input.optString("artist", input.optString("uploader")), 160));
        put(track, "album", text(input.optString("album"), 160));
        String artistId=input.optString("artistId"),uploader=input.optString("uploaderUrl");
        if(!artistId.matches("youtube:channel:UC[A-Za-z0-9_-]{22}"))try{
            URI channel=new URI(uploader);String host=channel.getHost();
            if("https".equals(channel.getScheme())&&channel.getRawUserInfo()==null&&("www.youtube.com".equals(host)||"youtube.com".equals(host))&&channel.getPath().matches("/channel/UC[A-Za-z0-9_-]{22}/?"))artistId="youtube:channel:"+channel.getPath().substring(9).replace("/","");
        }catch(Exception invalidChannel){}
        if(artistId.matches("youtube:channel:UC[A-Za-z0-9_-]{22}"))put(track,"artistId",artistId);
        GenreMetadata.copy(input, track);
        put(track, "mime", "audio/*"); put(track, "source", "youtube");
        put(track, "remote", true); put(track, "requiresNetwork", true);
        long duration = input.optLong("durationMs", -1);
        if (duration < 0) {
            long seconds = Math.max(0, Math.min(Integer.MAX_VALUE / 1000L, input.optLong("durationSeconds", 0)));
            duration = seconds * 1000;
        }
        put(track, "durationMs", Math.max(0, Math.min(Integer.MAX_VALUE, duration)));
        put(track, "size", -1); put(track, "addedAt", Math.max(0, input.optLong("addedAt", 0)));
        String artwork = artworkUrl(input.optString("artworkUrl", input.optString("thumbnailUrl")));
        if (!artwork.isEmpty()) put(track, "artworkUrl", artwork);
        String path = "https://slasher.local/thumbnail/" + id;
        if (path.equals(input.optString("thumbnailPath"))) put(track, "thumbnailPath", path);
        return track;
    }

    /** Only the same bounded public thumbnail hosts used by native YouTube search. */
    public static String artworkUrl(String input) {
        if (input == null || input.isEmpty() || input.length() > 2048) return "";
        for (int i = 0; i < input.length(); i++) if (input.charAt(i) <= 32 || input.charAt(i) == 127) return "";
        try {
            URI uri = new URI(input);
            String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getRawUserInfo() != null
                    || (uri.getPort() != -1 && uri.getPort() != 443)
                    || !(host.matches("i[0-9]?\\.ytimg\\.com") || host.equals("img.youtube.com"))) return "";
            return uri.toASCIIString();
        } catch (Exception invalid) { return ""; }
    }

    public static String text(String raw, int limit) {
        if (raw == null) return "";
        StringBuilder result = new StringBuilder(); int points = 0;
        for (int i = 0; i < raw.length() && points < limit;) {
            int cp = raw.codePointAt(i); i += Character.charCount(cp);
            if (cp >= 0xD800 && cp <= 0xDFFF) continue;
            result.appendCodePoint(Character.isISOControl(cp) ? ' ' : cp); points++;
        }
        return result.toString().trim();
    }

    private static IllegalArgumentException invalid() {
        return new IllegalArgumentException("Esta música não contém um link público válido do YouTube.");
    }
    private static void put(JSONObject object, String name, Object value) {
        try { object.put(name, value); } catch (JSONException impossible) { throw new IllegalStateException(impossible); }
    }
}
