// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.URI;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.json.JSONArray;
import org.schabi.newpipe.extractor.Image;
import org.schabi.newpipe.extractor.MediaFormat;
import org.schabi.newpipe.extractor.NewPipe;
import org.schabi.newpipe.extractor.stream.AudioStream;
import org.schabi.newpipe.extractor.stream.DeliveryMethod;
import org.schabi.newpipe.extractor.stream.StreamInfo;
import org.schabi.newpipe.extractor.stream.StreamType;

/** Resolves an online source at play time. No audio file, queue, or preferences are written. */
public final class OnlineAudioResolver {
    private OnlineAudioResolver() { }

    public static final class Result {
        public final String uri, url, mime, title, artist, album, artworkUrl;
        final JSONArray genreTags;
        final List<org.schabi.newpipe.extractor.InfoItem> related;
        final String uploaderUrl;
        public final long durationMs;
        public final int bitrate;
        public final Map<String, String> headers;
        private Result(String source, StreamInfo info, AudioStream audio) throws IOException {
            uri = source; url = checkedStreamUrl(audio.getContent()); mime = audio.getFormat().getMimeType();
            title = OnlineTrack.text(info.getName(), 300); artist = OnlineTrack.text(info.getUploaderName(), 160);
            uploaderUrl = OnlineTrack.text(info.getUploaderUrl(), 512);
            genreTags = new JSONArray();
            related = info.getRelatedItems();
            List<String> tags = info.getTags();
            if (tags != null) {
                for (int i = 0; i < Math.min(tags.size(), 64); i++) genreTags.put(tags.get(i));
            }
            album = ""; durationMs = Math.max(0, Math.min(Integer.MAX_VALUE / 1000L, info.getDuration())) * 1000;
            bitrate = bitrate(audio);
            String picture = ""; int width = -1;
            if (info.getThumbnails() != null) for (Image image : info.getThumbnails()) {
                if (image == null) continue;
                String candidate = OnlineTrack.artworkUrl(image.getUrl());
                if (!candidate.isEmpty() && (picture.isEmpty() || image.getWidth() > width)) {
                    picture = candidate; width = image.getWidth();
                }
            }
            artworkUrl = picture;
            LinkedHashMap<String, String> values = new LinkedHashMap<>();
            values.put("User-Agent", MediaResolver.userAgent()); values.put("Accept-Encoding", "identity");
            values.put("Referer", source); headers = Collections.unmodifiableMap(values);
        }
    }

    public static Result resolve(String raw) throws Exception {
        String source = OnlineTrack.canonicalUri(raw); checkCanceled();
        MediaResolver.initializeExtractor(); StreamInfo info = null;
        for (int attempt = 0; attempt < 2; attempt++) {
            checkCanceled();
            try { info = StreamInfo.getInfo(NewPipe.getServiceByUrl(source), source); break; }
            catch (Exception failure) {
                checkCanceled();
                MediaResolver.ResolutionException explained = MediaResolver.explainFailure(failure);
                String code = explained.getCode();
                if (attempt == 0 && ("NETWORK_TIMEOUT".equals(code) || "NETWORK_CONNECTION".equals(code)
                        || "YOUTUBE_BOOTSTRAP".equals(code))) {
                    try { Thread.sleep(250); }
                    catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); throw canceled(); }
                    continue;
                }
                throw explained;
            }
        }
        checkCanceled();
        if (info == null) throw new IOException("A origem não retornou informações desta música.");
        return fromInfo(source, info);
    }

    /** Kept package-visible so fixtures exercise the production policy without public media. */
    static Result fromInfo(String raw, StreamInfo info) throws IOException {
        String source = OnlineTrack.canonicalUri(raw); checkCanceled();
        if (info.getAgeLimit() > 0) throw new IOException("Esta música tem restrição de idade.");
        StreamType type = info.getStreamType();
        if (type != StreamType.VIDEO_STREAM && type != StreamType.AUDIO_STREAM
                && type != StreamType.POST_LIVE_STREAM && type != StreamType.POST_LIVE_AUDIO_STREAM) {
            throw new IOException("Transmissões ao vivo não estão disponíveis neste player.");
        }
        AudioStream audio = select(info.getAudioStreams());
        if (audio == null) throw new IOException("Esta música não oferece uma faixa de áudio compatível para reprodução direta. Tente outro resultado.");
        checkCanceled(); return new Result(source, info, audio);
    }

    static AudioStream select(List<AudioStream> streams) throws IOException {
        AudioStream best = null; long score = Long.MIN_VALUE;
        if (streams == null) return null;
        for (AudioStream stream : streams) {
            checkCanceled();
            if (stream == null || !stream.isUrl() || stream.getDeliveryMethod() != DeliveryMethod.PROGRESSIVE_HTTP) continue;
            MediaFormat format = stream.getFormat();
            if (format == null || !supported(format, stream.getCodec())) continue;
            try { checkedStreamUrl(stream.getContent()); } catch (IOException invalid) { continue; }
            long candidate = (format == MediaFormat.FLAC || format == MediaFormat.WAV ? 1_000_000_000L : 0) + bitrate(stream);
            // At the same real rate, prefer AAC/M4A for Android 8's widely available decoder.
            candidate = candidate * 2 + (format == MediaFormat.M4A ? 1 : 0);
            if (best == null || candidate > score) { best = stream; score = candidate; }
        }
        return best;
    }

    private static boolean supported(MediaFormat format, String codec) {
        if (format == MediaFormat.MP3 || format == MediaFormat.FLAC || format == MediaFormat.WAV) return true;
        if (format != MediaFormat.M4A) return false;
        String value = codec == null ? "" : codec.toLowerCase(Locale.ROOT);
        return value.isEmpty() || value.startsWith("mp4a") || value.startsWith("aac");
    }
    private static int bitrate(AudioStream stream) {
        long average = Math.max(0, stream.getAverageBitrate()) * 1000L;
        return (int) Math.min(Integer.MAX_VALUE, Math.max(Math.max(0, stream.getBitrate()), average));
    }
    private static String checkedStreamUrl(String input) throws IOException {
        if (input == null || input.isEmpty() || input.length() > 16 * 1024) throw invalidStream();
        for (int i = 0; i < input.length(); i++) if (input.charAt(i) <= 32 || input.charAt(i) == 127) throw invalidStream();
        try {
            URI uri = new URI(input); String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getRawUserInfo() != null || uri.getRawFragment() != null
                    || (uri.getPort() != -1 && uri.getPort() != 443)
                    || !(host.equals("googlevideo.com") || host.endsWith(".googlevideo.com"))) throw invalidStream();
            return uri.toASCIIString();
        } catch (IOException invalid) { throw invalid; }
        catch (Exception invalid) { throw invalidStream(); }
    }
    private static IOException invalidStream() { return new IOException("A origem retornou um endereço de áudio inválido."); }
    private static InterruptedIOException canceled() { return new InterruptedIOException("Reprodução cancelada."); }
    private static void checkCanceled() throws InterruptedIOException { if (Thread.currentThread().isInterrupted()) throw canceled(); }
}
