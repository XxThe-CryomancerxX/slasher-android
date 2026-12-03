// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;

import org.json.JSONArray;
import org.json.JSONObject;
import org.schabi.newpipe.extractor.Image;
import org.schabi.newpipe.extractor.InfoItem;
import org.schabi.newpipe.extractor.NewPipe;
import org.schabi.newpipe.extractor.StreamingService;
import org.schabi.newpipe.extractor.linkhandler.SearchQueryHandler;
import org.schabi.newpipe.extractor.search.SearchExtractor.NothingFoundException;
import org.schabi.newpipe.extractor.search.SearchInfo;
import org.schabi.newpipe.extractor.stream.ContentAvailability;
import org.schabi.newpipe.extractor.stream.StreamInfoItem;
import org.schabi.newpipe.extractor.stream.StreamType;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.URI;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Search metadata only. Search never opens a watch page, resolves streams or starts playback. */
public final class MediaSearch {
    public static final int RESULT_LIMIT = 20;
    public static final int QUERY_LIMIT = 200;
    private MediaSearch() { }

    public static String checkedQuery(String input) throws IOException {
        if (input == null) throw invalidQuery();
        String query = input.trim();
        if (query.isEmpty() || query.codePointCount(0, query.length()) > QUERY_LIMIT
                || query.chars().anyMatch(c -> c < 32 || c == 127)) throw invalidQuery();
        return query.replaceAll(" +", " ");
    }

    private static IOException invalidQuery() {
        return new MediaResolver.ResolutionException("INVALID_SEARCH",
                "Digite uma busca de até 200 caracteres, sem quebras de linha.", null);
    }

    public static JSONObject searchYoutube(String input) throws Exception {
        String query = checkedQuery(input);
        checkCanceled();
        MediaResolver.initializeExtractor();
        StreamingService service = NewPipe.getService("YouTube");
        SearchQueryHandler handler = service.getSearchQHFactory()
                .fromQuery(query, Collections.singletonList("videos"), "");
        for (int attempt = 0; attempt < 2; attempt++) {
            try {
                checkCanceled();
                SearchInfo info = SearchInfo.getInfo(service, handler);
                checkCanceled();
                List<InfoItem> items = info.getRelatedItems();
                // The upstream Info wrapper can retain a failed item-page fetch as an error.
                // A parsing/network failure must not be mislabeled as an empty successful search.
                if ((items == null || items.isEmpty()) && info.getErrors() != null) {
                    for (Throwable error : info.getErrors()) {
                        if (!(error instanceof NothingFoundException)) throw MediaResolver.explainFailure(error);
                    }
                }
                return results(query, items, info.hasNextPage());
            } catch (NothingFoundException empty) {
                return results(query, Collections.emptyList(), false);
            } catch (Exception failure) {
                checkCanceled();
                String code = MediaResolver.explainFailure(failure).getCode();
                if (attempt == 0 && (code.equals("NETWORK_TIMEOUT") || code.equals("NETWORK_CONNECTION")
                        || code.equals("YOUTUBE_BOOTSTRAP"))) {
                    try { Thread.sleep(250); }
                    catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        throw new InterruptedIOException("Busca cancelada.");
                    }
                    continue;
                }
                throw MediaResolver.explainFailure(failure);
            }
        }
        throw new IOException("Não foi possível concluir a busca.");
    }

    /** Useful for the copy action as well: only canonical public YouTube video URLs leave here. */
    public static String checkedVideoUrl(String input) throws IOException {
        String canonical = MediaResolver.normalizeSourceUrl(input);
        if (!canonical.matches("https://www\\.youtube\\.com/watch\\?v=[A-Za-z0-9_-]{11}")) {
            throw new IOException("Este resultado não contém um link de vídeo válido do YouTube.");
        }
        return canonical;
    }

    static JSONObject results(String query, List<InfoItem> source, boolean nextPage) throws Exception {
        JSONArray items = new JSONArray();
        Set<String> urls = new HashSet<>();
        int accepted = 0;
        if (source != null) for (int index = 0; index < Math.min(source.size(), 200); index++) {
            checkCanceled();
            InfoItem item = source.get(index);
            if (!(item instanceof StreamInfoItem) || item.getServiceId() != 0) continue;
            StreamInfoItem stream = (StreamInfoItem) item;
            StreamType type = stream.getStreamType();
            if (type != StreamType.VIDEO_STREAM && type != StreamType.POST_LIVE_STREAM) continue;
            ContentAvailability availability = stream.getContentAvailability();
            if (availability == ContentAvailability.UPCOMING || availability == ContentAvailability.PAID
                    || availability == ContentAvailability.MEMBERSHIP) continue;
            String url;
            try { url = checkedVideoUrl(stream.getUrl()); } catch (IOException ignored) { continue; }
            if (!urls.add(url)) continue;
            accepted++;
            if (items.length() >= RESULT_LIMIT) continue;
            JSONObject result = new JSONObject().put("url", url)
                    .put("title", text(stream.getName(), 300))
                    .put("uploader", text(stream.getUploaderName(), 160));
            String uploaderUrl=stream.getUploaderUrl();if(uploaderUrl!=null)result.put("uploaderUrl",text(uploaderUrl,512));
            if (stream.getDuration() > 0) result.put("durationSeconds", stream.getDuration());
            if (stream.getViewCount() >= 0) result.put("viewCount", stream.getViewCount());
            String uploaded = text(stream.getTextualUploadDate(), 100);
            if (!uploaded.isEmpty()) result.put("uploaded", uploaded);
            String thumbnail = thumbnail(stream.getThumbnails());
            if (!thumbnail.isEmpty()) result.put("thumbnailUrl", thumbnail);
            items.put(result);
        }
        return new JSONObject().put("query", query).put("serviceName", "YouTube")
                .put("items", items).put("count", items.length()).put("limit", RESULT_LIMIT)
                .put("hasMore", nextPage || accepted > RESULT_LIMIT)
                .put("limited", accepted > RESULT_LIMIT);
    }

    private static String text(String input, int limit) {
        if (input == null) return "";
        String value = input.replaceAll("[\\p{Cntrl}]", " ").trim();
        int characters = value.codePointCount(0, value.length());
        return characters > limit ? value.substring(0, value.offsetByCodePoints(0, limit)) : value;
    }

    private static String thumbnail(List<Image> images) {
        if (images == null) return "";
        String selected = "";
        int bestDistance = Integer.MAX_VALUE;
        for (int index = 0; index < Math.min(images.size(), 12); index++) {
            Image image = images.get(index);
            if (image == null) continue;
            String url = checkedThumbnailUrl(image.getUrl());
            if (url.isEmpty()) continue;
            int width = image.getWidth();
            int distance = width > 0 ? Math.abs(width - 320) : 1000;
            if (distance < bestDistance) { selected = url; bestDistance = distance; }
        }
        return selected;
    }

    public static String checkedThumbnailUrl(String input) {
        if (input == null || input.length() > 4096 || input.chars().anyMatch(c -> c <= 32 || c == 127)) return "";
        try {
            URI uri = new URI(input);
            String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getRawUserInfo() != null
                    || (uri.getPort() != -1 && uri.getPort() != 443)
                    || !(host.matches("i[0-9]?\\.ytimg\\.com") || host.equals("img.youtube.com"))) return "";
            return uri.toASCIIString();
        } catch (Exception ignored) { return ""; }
    }

    private static void checkCanceled() throws InterruptedIOException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Busca cancelada.");
    }
}
