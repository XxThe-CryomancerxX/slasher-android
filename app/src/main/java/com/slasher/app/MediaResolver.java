// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;

import org.json.JSONArray;
import org.json.JSONObject;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.schabi.newpipe.extractor.MediaFormat;
import org.schabi.newpipe.extractor.Image;
import org.schabi.newpipe.extractor.NewPipe;
import org.schabi.newpipe.extractor.StreamingService;
import org.schabi.newpipe.extractor.downloader.Downloader;
import org.schabi.newpipe.extractor.downloader.Request;
import org.schabi.newpipe.extractor.downloader.Response;
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException;
import org.schabi.newpipe.extractor.exceptions.AgeRestrictedContentException;
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException;
import org.schabi.newpipe.extractor.exceptions.ContentNotSupportedException;
import org.schabi.newpipe.extractor.exceptions.GeographicRestrictionException;
import org.schabi.newpipe.extractor.exceptions.PaidContentException;
import org.schabi.newpipe.extractor.exceptions.ParsingException;
import org.schabi.newpipe.extractor.exceptions.PrivateContentException;
import org.schabi.newpipe.extractor.exceptions.SignInConfirmNotBotException;
import org.schabi.newpipe.extractor.localization.Localization;
import org.schabi.newpipe.extractor.stream.AudioStream;
import org.schabi.newpipe.extractor.stream.DeliveryMethod;
import org.schabi.newpipe.extractor.stream.Stream;
import org.schabi.newpipe.extractor.stream.StreamInfo;
import org.schabi.newpipe.extractor.stream.StreamType;
import org.schabi.newpipe.extractor.stream.VideoStream;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.ConnectException;
import java.net.UnknownHostException;
import java.net.URI;
import java.net.URL;
import java.net.URLDecoder;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;
import javax.net.ssl.SSLException;

/** Resolves public media URLs. Call on a worker thread, never on the Android main thread. */
public final class MediaResolver {
    private static final int TIMEOUT_MS = 15_000;
    private static final int MAX_REDIRECTS = 6;
    private static final int MAX_DOCUMENT_BYTES = 16 * 1024 * 1024;
    private static final int MAX_PAGE_BYTES = 1024 * 1024;
    private static final int MAX_PAGE_CANDIDATES = 8;
    private static final int MAX_PAGE_PROBES = 4;
    private static final String USER_AGENT =
            // NewPipe's WEB-client bootstrap parses desktop HTML. A mobile default can redirect
            // its search fallback to m.youtube.com and return a different response shape.
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:153.0) Gecko/20100101 Firefox/153.0";
    private static boolean initialized;

    private MediaResolver() { }

    /** Keep public media transfer requests consistent with the metadata request. */
    public static String userAgent() { return USER_AGENT; }

    public static JSONObject resolve(String input) throws Exception {
        return resolve(input, false);
    }

    static JSONObject resolveForPlayback(String input) throws Exception {
        return resolve(input, true);
    }

    private static JSONObject resolve(String input, boolean playback) throws Exception {
        checkedUrl(input);
        String original = input.trim();
        String source = normalizeSourceUrl(original);
        requirePublicSource(source);
        initializeExtractor();
        StreamingService service = null;
        try {
            service = NewPipe.getServiceByUrl(source);
        } catch (Exception ignored) {
            // A valid HTTP URL is not necessarily a supported streaming-service URL.
        }
        if (service != null) {
            JSONObject result = resolveService(service, source);
            // Callbacks match the exact user request; canonicalization is an extractor input only.
            return result.put("sourceUrl", original).put("canonicalUrl", source)
                    .put("extraction", "service").put("serviceName", service.getServiceInfo().getName());
        }
        return resolveDirect(source, playback).put("sourceUrl", original);
    }

    /** Use the same public media sources as downloads, without creating a file or job. */
    static JSONObject playbackVideo(JSONObject result) throws IOException {
        JSONArray formats = result.optJSONArray("formats");
        if (formats != null) for (int i = 0; i < formats.length(); i++) {
            JSONObject format = formats.optJSONObject(i);
            if (format == null || !format.optString("mime").startsWith("video/")) continue;
            String conversion = format.optString("conversion");
            String audio = format.optString("audioUrl");
            if ((!conversion.isEmpty() || !audio.isEmpty())
                    && !("mp4".equals(conversion) && !audio.isEmpty())) continue;
            checkedUrl(format.optString("url"));
            if (!audio.isEmpty()) checkedUrl(audio);
            return format;
        }
        throw new ResolutionException("NO_PLAYABLE_VIDEO",
                "Este link não oferece um vídeo compatível para assistir online.", null);
    }

    /** Normalize documented YouTube video link forms without guessing a video ID or another host. */
    public static String normalizeSourceUrl(String input) throws IOException {
        URL url = checkedUrl(input);
        String host = url.getHost().toLowerCase(Locale.ROOT);
        boolean shortHost = host.equals("youtu.be") || host.equals("www.youtu.be");
        boolean youtube = host.equals("youtube.com") || host.equals("www.youtube.com")
                || host.equals("m.youtube.com") || host.equals("music.youtube.com");
        boolean embedded = host.equals("youtube-nocookie.com") || host.equals("www.youtube-nocookie.com");
        if (!shortHost && !youtube && !embedded) return url.toExternalForm();
        if (url.getPort() != -1 && url.getPort() != 443 && url.getPort() != 80) {
            throw new ResolutionException("INVALID_LINK", "O link do YouTube usa uma porta inválida.", null);
        }
        String path = url.getPath();
        String id = null;
        if (shortHost) {
            String[] segments = path.split("/");
            if (segments.length > 1) id = segments[1];
        } else if (!embedded && (path.equals("/watch") || path.equals("/watch/"))) {
            String query = url.getQuery();
            if (query != null) for (String part : query.split("&")) {
                int equals = part.indexOf('=');
                if (equals > 0 && part.substring(0, equals).equals("v")) {
                    id = URLDecoder.decode(part.substring(equals + 1), "UTF-8");
                    break;
                }
            }
        } else {
            String format = embedded ? "embed" : "(?:shorts|embed|live|v)";
            Matcher matcher = Pattern.compile("^/" + format + "/([A-Za-z0-9_-]{11})/?$").matcher(path);
            if (matcher.matches()) id = matcher.group(1);
        }
        if (id == null || !id.matches("[A-Za-z0-9_-]{11}")) {
            throw new ResolutionException("INVALID_VIDEO_LINK",
                    "Esse endereço não contém um vídeo válido do YouTube. Copie o link do vídeo, não o de um canal ou playlist.", null);
        }
        return "https://www.youtube.com/watch?v=" + id;
    }

    static synchronized void initializeExtractor() {
        if (!initialized) {
            NewPipe.init(new PublicDownloader(), new Localization("pt", "BR"));
            initialized = true;
        }
    }

    private static JSONObject resolveService(StreamingService service, String source) throws Exception {
        StreamInfo fetched = null;
        // Retry only interrupted transport or the observed transient public-client bootstrap parse.
        // This never retries typed access restrictions, sign-in or verification failures.
        for (int attempt = 0; attempt < 2; attempt++) {
            try {
                fetched = StreamInfo.getInfo(service, source);
                break;
            } catch (Exception e) {
                if (attempt == 0 && (transientNetworkFailure(e) || transientBootstrapFailure(e))) {
                    try { Thread.sleep(250); }
                    catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); throw new IOException("Consulta cancelada.", interrupted); }
                    continue;
                }
                throw explainFailure(e);
            }
        }
        final StreamInfo info = fetched;
        if (info == null) throw new ResolutionException("EXTRACTOR_EMPTY", "A origem não retornou informações deste vídeo.", null);
        StreamType type = info.getStreamType();
        if (type == StreamType.LIVE_STREAM || type == StreamType.AUDIO_LIVE_STREAM) {
            throw new ResolutionException("LIVE_UNSUPPORTED", "Transmissões ao vivo não podem ser baixadas nesta versão.", null);
        }
        if (info.getAgeLimit() > 0) {
            throw new ResolutionException("AGE_RESTRICTED", "Este conteúdo tem restrição de idade. O Slasher não baixa conteúdo restrito.", null);
        }
        JSONArray formats=selectServiceFormats(info);
        String artwork="";int largest=-1;
        if(info.getThumbnails()!=null)for(Image image:info.getThumbnails()){
            if(image==null)continue;
            try{URL candidate=checkedUrl(image.getUrl());if(!"https".equalsIgnoreCase(candidate.getProtocol()))continue;
                int width=image.getWidth();
                if(artwork.isEmpty()||width>largest){artwork=candidate.toExternalForm();largest=width;}
            }catch(Exception ignored){}
        }
        for(int i=0;i<formats.length();i++){
            JSONObject format=formats.getJSONObject(i);format.put("mediaTitle",info.getName()).put("artist",info.getUploaderName()).put("sourcePage",source);
            if(!artwork.isEmpty())format.put("artworkUrl",artwork);
        }
        JSONObject answer=result(source,info.getName(),formats).put("artist",info.getUploaderName());
        if(!artwork.isEmpty())answer.put("artworkUrl",artwork);return answer;
    }

    /** Select real source streams; do not synthesize resolution, frame rate or audio quality. */
    private static JSONArray selectServiceFormats(StreamInfo info) throws Exception {
        AudioStream mp3Source = null, mp4Audio = null;
        for (AudioStream stream : info.getAudioStreams()) {
            if (!canTransfer(stream)) continue;
            if (mp3Source == null || audioPreference(stream) > audioPreference(mp3Source)) mp3Source = stream;
            MediaFormat format = stream.getFormat();
            if (format != null && "audio/mp4".equals(format.getMimeType())
                    && (mp4Audio == null || audioPreference(stream) > audioPreference(mp4Audio))) mp4Audio = stream;
        }
        ArrayList<JSONObject> videos = new ArrayList<>();
        VideoStream mp3VideoSource = null;
        Set<String> urls = new HashSet<>();
        for (VideoStream stream : info.getVideoStreams()) {
            if (!canTransfer(stream) || stream.isVideoOnly()) continue;
            if (mp3VideoSource == null) mp3VideoSource = stream;
            JSONObject candidate = mp4Choice(stream, null);
            if (candidate != null && urls.add(candidate.getString("url"))) videos.add(candidate);
        }
        if (mp4Audio != null) for (VideoStream stream : info.getVideoOnlyStreams()) {
            JSONObject candidate = mp4Choice(stream, mp4Audio);
            if (candidate != null && urls.add(candidate.getString("url"))) videos.add(candidate);
        }
        videos.sort((left, right) -> compareVideoQuality(right, left));
        JSONArray formats = new JSONArray();
        Set<String> qualities = new HashSet<>();
        for (JSONObject video : videos) {
            // Keep the highest-bitrate rendition of a known resolution/frame rate.
            String quality = video.optInt("qualityHeight") + ":" + video.optInt("fps");
            if (video.optInt("qualityHeight") > 0 && !qualities.add(quality)) continue;
            video.put("recommended", formats.length() == 0);
            formats.put(video);
        }
        if (mp3Source != null) {
            MediaFormat format = mp3Source.getFormat();
            appendMp3(formats, mp3Source.getContent(),
                    format == null ? "audio/mp4" : format.getMimeType(),
                    format == null ? "m4a" : format.getSuffix(), audioBitrate(mp3Source));
        } else if (mp3VideoSource != null) {
            MediaFormat format = mp3VideoSource.getFormat();
            appendMp3(formats, mp3VideoSource.getContent(),
                    format == null ? "video/mp4" : format.getMimeType(),
                    format == null ? "mp4" : format.getSuffix());
        }
        if (formats.length() == 0) throw new ResolutionException("NO_PROGRESSIVE_MEDIA",
                "Este link não oferece MP4 com áudio ou uma origem compatível para MP3. Use outro link público.", null);
        return formats;
    }

    private static JSONObject mp4Choice(VideoStream stream, AudioStream audio) throws Exception {
        MediaFormat format = stream.getFormat();
        if (!canTransfer(stream) || format == null || !"video/mp4".equals(format.getMimeType())) return null;
        int height = videoHeight(stream), qualityHeight = videoQualityHeight(stream), fps = videoFps(stream);
        if (qualityHeight > 1080 || fps > 60) return null;
        boolean merge = stream.isVideoOnly();
        if (merge && audio == null) return null;
        String codec = stream.getCodec();
        // Android 8's MP4 mux path supports AVC/AAC. Avoid advertising an AV1-only pair there.
        if (merge && codec != null && !codec.isEmpty()
                && !codec.toLowerCase(Locale.ROOT).startsWith("avc")
                && !codec.toLowerCase(Locale.ROOT).startsWith("h264")) return null;
        String label = "MP4" + (qualityHeight > 0 ? " · " + qualityHeight + "p" : " · Original")
                + (fps > 0 ? " · " + fps + " fps" : "");
        JSONObject candidate = new JSONObject().put("id", "mp4-" + stream.getId())
                .put("label", label).put("mime", "video/mp4").put("extension", "mp4")
                .put("url", checkedUrl(stream.getContent()).toExternalForm())
                .put("height", height).put("width", Math.max(0, stream.getWidth())).put("qualityHeight", qualityHeight)
                .put("fps", fps).put("videoBitrate", Math.max(0, stream.getBitrate()));
        if (merge) candidate.put("conversion", "mp4").put("sourceMime", "video/mp4")
                .put("sourceExtension", "mp4").put("audioUrl", checkedUrl(audio.getContent()).toExternalForm())
                .put("audioMime", "audio/mp4").put("audioExtension", "m4a")
                .put("audioBitrate", audioBitrate(audio));
        return candidate;
    }

    private static int videoHeight(VideoStream stream) {
        if (stream.getHeight() > 0) return stream.getHeight();
        Matcher resolution = Pattern.compile("(\\d{2,4})p", Pattern.CASE_INSENSITIVE).matcher(stream.getResolution() == null ? "" : stream.getResolution());
        return resolution.find() ? Integer.parseInt(resolution.group(1)) : 0;
    }

    private static int videoQualityHeight(VideoStream stream) {
        if (stream.getWidth() > 0 && stream.getHeight() > 0) return Math.min(stream.getWidth(), stream.getHeight());
        Matcher resolution = Pattern.compile("(\\d{2,4})p", Pattern.CASE_INSENSITIVE)
                .matcher(stream.getResolution() == null ? "" : stream.getResolution());
        return resolution.find() ? Integer.parseInt(resolution.group(1)) : videoHeight(stream);
    }

    private static int videoFps(VideoStream stream) {
        if (stream.getFps() > 0) return stream.getFps();
        Matcher fps = Pattern.compile("\\d+p(\\d{2,3})", Pattern.CASE_INSENSITIVE).matcher(stream.getResolution() == null ? "" : stream.getResolution());
        return fps.find() ? Integer.parseInt(fps.group(1)) : 0;
    }

    private static int compareVideoQuality(JSONObject left, JSONObject right) {
        int compared = Integer.compare(left.optInt("qualityHeight", left.optInt("height")), right.optInt("qualityHeight", right.optInt("height")));
        if (compared == 0) compared = Integer.compare(left.optInt("fps"), right.optInt("fps"));
        if (compared == 0) compared = Integer.compare(left.optInt("videoBitrate"), right.optInt("videoBitrate"));
        if (compared == 0) compared = Boolean.compare(!left.has("audioUrl"), !right.has("audioUrl"));
        return compared;
    }

    private static boolean canTransfer(Stream stream) {
        if (!stream.isUrl() || stream.getDeliveryMethod() != DeliveryMethod.PROGRESSIVE_HTTP) return false;
        try { checkedUrl(stream.getContent()); return true; } catch (IOException e) { return false; }
    }

    private static int audioBitrate(AudioStream stream) {
        return Math.max(Math.max(0, stream.getBitrate()), Math.max(0, stream.getAverageBitrate()) * 1000);
    }

    private static long audioPreference(AudioStream stream) {
        MediaFormat format = stream.getFormat();
        String mime = format == null ? "audio/mp4" : format.getMimeType();
        // Lossless source first; otherwise use the best actual source rate, including Opus/WebM.
        long lossless = mime.equals("audio/flac") || mime.equals("audio/wav") || mime.equals("audio/alac") ? 1_000_000_000L : 0;
        return lossless + audioBitrate(stream);
    }

    private static void appendMp3(JSONArray formats, String sourceUrl, String sourceMime, String sourceExtension) throws Exception {
        appendMp3(formats, sourceUrl, sourceMime, sourceExtension, 0);
    }

    private static void appendMp3(JSONArray formats, String sourceUrl, String sourceMime, String sourceExtension, int sourceBitrate) throws Exception {
        String url = checkedUrl(sourceUrl).toExternalForm();
        if ("audio/mpeg".equals(sourceMime)) {
            // Preserve original MP3 bytes; increasing its label/bitrate cannot recover lost source detail.
            for (int i = 0; i < formats.length(); i++) if (url.equals(formats.getJSONObject(i).optString("url"))
                    && "audio/mpeg".equals(formats.getJSONObject(i).optString("mime"))) return;
            JSONObject original = new JSONObject().put("id", "mp3-original").put("label", "MP3 · Original"
                    + (sourceBitrate > 0 ? " · " + sourceBitrate / 1000 + " kbps" : ""))
                    .put("mime", "audio/mpeg").put("extension", "mp3").put("url", url);
            if (sourceBitrate > 0) original.put("bitrate", sourceBitrate / 1000);
            formats.put(original);
            return;
        }
        formats.put(new JSONObject().put("id", "mp3-320").put("label", "MP3 · 320 kbps")
                .put("mime", "audio/mpeg").put("extension", "mp3").put("conversion", "mp3").put("bitrate", 320)
                .put("sourceMime", sourceMime).put("sourceExtension", sourceExtension)
                .put("sourceBitrate", sourceBitrate).put("url", url));
    }

    public static final class ResolutionException extends IOException {
        private final String code;
        final String openUrl, serviceName;
        ResolutionException(String code, String message, Throwable cause) { this(code, message, cause, null, null); }
        private ResolutionException(String code, String message, Throwable cause, String openUrl, String serviceName) {
            super(message, cause); this.code = code; this.openUrl = openUrl; this.serviceName = serviceName;
        }
        public String getCode() { return code; }
    }

    private static void requirePublicSource(String url) throws ResolutionException {
        String provider = StreamingLinks.provider(url);
        if (provider != null) throw new ResolutionException("SUBSCRIPTION_SERVICE",
                "Use o aplicativo do " + provider + " para assistir e baixar os títulos disponíveis para uso offline.",
                null, url, provider);
    }

    /** Friendly categories retain the actual exception chain for tests/support, never request secrets. */
    public static ResolutionException explainFailure(Throwable failure) {
        if (failure instanceof ResolutionException) return (ResolutionException) failure;
        if (hasCause(failure, SignInConfirmNotBotException.class) || hasCause(failure, ReCaptchaException.class)) {
            return new ResolutionException("SOURCE_VERIFICATION", "A origem pediu uma verificação ou limitou esta conexão. Não foi possível continuar agora; tente mais tarde.", failure);
        }
        if (hasCause(failure, AgeRestrictedContentException.class)) return new ResolutionException("AGE_RESTRICTED", "Este vídeo tem restrição de idade e não está disponível para download no Slasher.", failure);
        if (hasCause(failure, PrivateContentException.class)) return new ResolutionException("PRIVATE_CONTENT", "Este vídeo é privado. Use um link de vídeo público.", failure);
        if (hasCause(failure, PaidContentException.class)) return new ResolutionException("PAID_CONTENT", "Este conteúdo exige acesso pago e não está disponível para download no Slasher.", failure);
        if (hasCause(failure, GeographicRestrictionException.class)) return new ResolutionException("REGION_RESTRICTED", "Este vídeo não está disponível na região desta conexão.", failure);
        if (hasCause(failure, UnknownHostException.class)) return new ResolutionException("NETWORK_DNS", "Não foi possível localizar o servidor. Confira a conexão com a internet e tente novamente.", failure);
        if (hasCause(failure, SSLException.class)) return new ResolutionException("NETWORK_TLS", "Não foi possível estabelecer uma conexão segura. Confira a data e a hora do aparelho e tente outra rede.", failure);
        if (hasCause(failure, SocketTimeoutException.class)) return new ResolutionException("NETWORK_TIMEOUT", "A origem demorou para responder. Confira sua conexão e tente novamente.", failure);
        if (hasCause(failure, ConnectException.class)) return new ResolutionException("NETWORK_CONNECTION", "Não foi possível conectar à origem. Confira a rede e tente novamente.", failure);
        if (hasCause(failure, ContentNotAvailableException.class)) return new ResolutionException("CONTENT_UNAVAILABLE", "Este vídeo está indisponível, foi removido ou não pode ser acessado por esta conexão.", failure);
        if (hasCause(failure, ContentNotSupportedException.class)) return new ResolutionException("UNSUPPORTED_LINK", "Este tipo de link ainda não é suportado. Use o link público de um vídeo ou um arquivo de mídia direto.", failure);
        if (transientBootstrapFailure(failure)) return new ResolutionException("YOUTUBE_BOOTSTRAP", "Não foi possível iniciar a consulta pública ao YouTube. Tente novamente; se persistir, confira a rede ou atualize o Slasher.", failure);
        if (hasCause(failure, ParsingException.class)) return new ResolutionException("EXTRACTOR_CHANGED", "A origem respondeu, mas não foi possível interpretar os formatos deste vídeo. O serviço pode ter mudado; tente outro vídeo ou uma atualização do Slasher.", failure);
        return new ResolutionException("SOURCE_FAILURE", "A consulta à origem falhou. Confira a conexão e tente novamente; se persistir, informe o link e o erro ao suporte.", failure);
    }

    private static boolean transientNetworkFailure(Throwable failure) {
        return hasCause(failure, SocketTimeoutException.class) || hasCause(failure, ConnectException.class);
    }

    private static boolean transientBootstrapFailure(Throwable failure) {
        if (hasCause(failure, ReCaptchaException.class) || hasCause(failure, SignInConfirmNotBotException.class)
                || hasCause(failure, ContentNotAvailableException.class) || hasCause(failure, PaidContentException.class)) return false;
        Throwable current = failure;
        for (int depth = 0; current != null && depth < 20; depth++, current = current.getCause()) {
            String message = current.getMessage();
            if (current instanceof ParsingException && message != null
                    && (message.equals("Could not get ytInitialData")
                    || message.startsWith("Could not extract YouTube WEB InnerTube client version"))) return true;
        }
        return false;
    }

    private static boolean hasCause(Throwable failure, Class<? extends Throwable> type) {
        Throwable current = failure;
        for (int depth = 0; current != null && depth < 20; depth++, current = current.getCause()) {
            if (type.isInstance(current)) return true;
            for (Throwable suppressed : current.getSuppressed()) if (type.isInstance(suppressed)) return true;
        }
        return false;
    }

    private static void appendStream(JSONArray formats, Set<String> urls, Stream stream,
                                     String label, String mime, String suffix) throws Exception {
        if (!stream.isUrl() || stream.getDeliveryMethod() != DeliveryMethod.PROGRESSIVE_HTTP) return;
        String url = stream.getContent();
        try {
            url = checkedUrl(url).toExternalForm();
        } catch (IOException e) {
            return;
        }
        if (!urls.add(url)) return;
        formats.put(new JSONObject()
                .put("id", "stream-" + formats.length())
                .put("label", label)
                .put("mime", mime)
                .put("extension", suffix)
                .put("url", url));
    }

    private static JSONObject resolveDirect(String source, boolean playback) throws Exception {
        Metadata metadata = inspectMedia(source);
        if (metadata.status < 200 || metadata.status >= 300) throw httpFailure(metadata.status);
        // A public short link may redirect to a registered service's canonical page.
        if (!metadata.url.equals(source)) {
            String finalSource = normalizeSourceUrl(metadata.url);
            StreamingService redirectedService = null;
            try { redirectedService = NewPipe.getServiceByUrl(finalSource); } catch (Exception ignored) { }
            if (redirectedService != null) {
                return resolveService(redirectedService, finalSource).put("canonicalUrl", finalSource)
                        .put("extraction", "service")
                        .put("serviceName", redirectedService.getServiceInfo().getName());
            }
        }
        if (isHtml(metadata.mime)) return resolvePage(source, metadata.url);
        JSONArray formats = new JSONArray();
        String manifest = manifestType(metadata.mime, metadata.filename);
        if (playback && !manifest.isEmpty()) {
            formats.put(new JSONObject().put("mime", "video/stream").put("manifestMime", manifest)
                    .put("url", metadata.url));
            // Keep playlists out of result(), which validates downloadable files.
            return new JSONObject().put("sourceUrl", source).put("title", metadata.filename)
                    .put("formats", formats).put("extraction", "stream");
        }
        appendDirect(formats, metadata, "direct");
        JSONObject original = formats.getJSONObject(0);
        appendMp3(formats, original.getString("url"), original.getString("mime"), original.getString("extension"));
        return result(source, metadata.filename.isEmpty() ? "Mídia" : metadata.filename, formats)
                .put("extraction", "direct").put("canonicalUrl", metadata.url);
    }

    private static Metadata inspectMedia(String source) throws IOException {
        return inspectMedia(source, 0);
    }

    private static Metadata inspectMedia(String source, long deadline) throws IOException {
        Metadata metadata = inspectDirect(source, false, deadline);
        if (metadata.status == 400 || metadata.status == 403 || metadata.status == 405 || metadata.status == 501
                || (metadata.status >= 200 && metadata.status < 300 && metadata.mime.isEmpty())) {
            metadata = inspectDirect(source, true, deadline);
        }
        return metadata;
    }

    private static ResolutionException httpFailure(int status) {
        if (status == 401 || status == 403) return new ResolutionException("SOURCE_ACCESS",
                "A origem recusou o acesso público (HTTP " + status + "). Abra a página no navegador ou use outro link público.", null);
        if (status == 429) return new ResolutionException("SOURCE_VERIFICATION",
                "A origem limitou os pedidos (HTTP 429). Aguarde antes de tentar novamente.", null);
        return new ResolutionException("HTTP_ERROR", "O servidor recusou o arquivo (HTTP " + status
                + "). Tente um link público atualizado.", null);
    }

    private static boolean isHtml(String mime) {
        return mime.equals("text/html") || mime.equals("application/xhtml+xml");
    }

    static String manifestType(String mime, String filename) {
        String ext = extension(filename);
        if (mime.contains("mpegurl") || ext.equals("m3u8")) return "application/x-mpegURL";
        if (mime.contains("dash+xml") || ext.equals("mpd")) return "application/dash+xml";
        return "";
    }

    private static void appendDirect(JSONArray formats, Metadata metadata, String id) throws Exception {
        if (metadata.status < 200 || metadata.status >= 300) throw httpFailure(metadata.status);
        String mime = canonicalMime(metadata.mime);
        String extension = extension(metadata.filename);
        String inferred = mimeForExtension(extension);
        if (!manifestType(mime, metadata.filename).isEmpty()) {
            throw new ResolutionException("SEGMENTED_MEDIA", "Este streaming não pode ser baixado. No navegador, escolha Assistir no Slasher.", null);
        }
        if (mime.equals("application/octet-stream") || mime.isEmpty() || mime.equals("binary/octet-stream")) mime = inferred;
        if (!mime.startsWith("audio/") && !mime.startsWith("video/")) {
            throw new ResolutionException("NO_PUBLIC_MEDIA", "Não encontrei um arquivo público de áudio ou vídeo nesse endereço. Abra a página no navegador ou use um link direto.", null);
        }
        String outputExtension = MediaFileFormat.extension(mime);
        if (!outputExtension.isEmpty()) extension = outputExtension;
        else if (extension.isEmpty() || inferred.isEmpty() || !canonicalMime(inferred).equals(mime)) extension = extensionForMime(mime);
        formats.put(new JSONObject().put("id", id)
                .put("label", "audio/mpeg".equals(mime) ? "MP3 · Original"
                        : "video/mp4".equals(mime) ? "MP4 · Original"
                        : (mime.startsWith("audio/") ? "Áudio" : "Vídeo") + " · " + extension.toUpperCase(Locale.ROOT))
                .put("mime", mime).put("extension", extension).put("size", metadata.length).put("url", metadata.url));
    }

    /** Public HTML media declarations only; no account cookies, script execution or iframe crawling. */
    private static JSONObject resolvePage(String original, String pageUrl) throws Exception {
        long deadline = System.nanoTime() + 30_000_000_000L;
        Page page = fetchPage(pageUrl, deadline);
        Document document = Jsoup.parse(page.body, page.url);
        Set<String> candidates = new LinkedHashSet<>();
        // A base element follows normal document URL resolution, but every result is still validated.
        for (Element element : document.select("video[src],audio[src],video source[src],audio source[src]")) {
            addPageCandidate(candidates, element.absUrl("src"));
        }
        for (Element element : document.select("meta[property],meta[name]")) {
            String key = element.hasAttr("property") ? element.attr("property") : element.attr("name");
            if (key.matches("(?i)og:(?:video|audio)(?::(?:url|secure_url))?")) {
                addPageCandidate(candidates, absoluteUrl(page.url, element.attr("content")));
            }
        }
        for (Element element : document.select("script[type=application/ld+json]")) {
            if (element.data().length() > 128 * 1024) continue;
            String json = element.data().trim();
            try {
                Object value = json.startsWith("[") ? new JSONArray(json) : new JSONObject(json);
                collectJsonMedia(value, page.url, candidates, 0);
            } catch (Exception ignored) { /* Invalid structured data must not hide valid HTML sources. */ }
        }
        for (Element element : document.select("a[download][href],link[itemprop=contentUrl][href],a[itemprop=contentUrl][href]")) {
            addPageCandidate(candidates, element.absUrl("href"));
        }
        JSONArray formats = new JSONArray();
        Set<String> accepted = new HashSet<>();
        int probes = 0;
        for (String candidate : candidates) {
            if (probes++ >= MAX_PAGE_PROBES || System.nanoTime() >= deadline) break;
            if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Consulta cancelada.");
            try {
                Metadata media = inspectMedia(candidate, deadline);
                if (accepted.contains(media.url)) continue;
                appendDirect(formats, media, "page-" + formats.length());
                accepted.add(media.url);
            } catch (InterruptedIOException interrupted) {
                if (Thread.currentThread().isInterrupted()) throw interrupted;
            } catch (IOException ignored) { /* One dead/HTML/segmented candidate does not hide the rest. */ }
        }
        if (formats.length() == 0) throw new ResolutionException("NO_PUBLIC_MEDIA",
                "Esta página não expôs um arquivo público de áudio ou vídeo compatível. Abra no navegador ou cole o link direto do arquivo.", null);
        // Prefer a separate audio resource for conversion; otherwise use the first muxed source.
        JSONObject source = formats.getJSONObject(0);
        for (int i = 0; i < formats.length(); i++) {
            JSONObject candidate = formats.getJSONObject(i);
            if (candidate.getString("mime").startsWith("audio/")) { source = candidate; break; }
        }
        appendMp3(formats, source.getString("url"), source.getString("mime"), source.getString("extension"));
        String title = document.title();
        Element metaTitle = document.selectFirst("meta[property=og:title]");
        if (metaTitle != null && !metaTitle.attr("content").trim().isEmpty()) title = metaTitle.attr("content");
        if (title.trim().isEmpty()) title = pathFilename(checkedUrl(page.url));
        return result(original, title.length() > 300 ? title.substring(0, 300) : title, formats)
                .put("canonicalUrl", page.url).put("extraction", "page");
    }

    private static String absoluteUrl(String base, String value) {
        try { return new URL(new URL(base), value).toExternalForm(); } catch (Exception ignored) { return ""; }
    }

    private static void addPageCandidate(Set<String> candidates, String value) {
        if (candidates.size() >= MAX_PAGE_CANDIDATES || value == null || value.trim().isEmpty()) return;
        try {
            String candidate = checkedUrl(value).toExternalForm();
            String path = checkedUrl(candidate).getPath().toLowerCase(Locale.ROOT);
            if (!path.endsWith(".m3u8") && !path.endsWith(".mpd")) candidates.add(candidate);
        } catch (IOException ignored) { }
    }

    private static void collectJsonMedia(Object value, String base, Set<String> candidates, int depth) {
        if (depth > 12 || candidates.size() >= MAX_PAGE_CANDIDATES) return;
        if (value instanceof JSONArray) {
            JSONArray array = (JSONArray) value;
            for (int i = 0; i < Math.min(array.length(), 100); i++) collectJsonMedia(array.opt(i), base, candidates, depth + 1);
        } else if (value instanceof JSONObject) {
            JSONObject object = (JSONObject) value;
            Object type = object.opt("@type");
            // contentUrl is a standard MediaObject field; embedUrl often points to another HTML player.
            if (isMediaObject(type)) {
                Object content = object.opt("contentUrl");
                if (content instanceof String) addPageCandidate(candidates, absoluteUrl(base, (String) content));
                else if (content instanceof JSONArray) {
                    JSONArray urls = (JSONArray) content;
                    for (int i = 0; i < Math.min(urls.length(), 8); i++) {
                        if (urls.opt(i) instanceof String) addPageCandidate(candidates, absoluteUrl(base, urls.optString(i)));
                    }
                }
            }
            java.util.Iterator<String> keys = object.keys();
            for (int i = 0; keys.hasNext() && i < 100; i++) {
                Object child = object.opt(keys.next());
                if (child instanceof JSONObject || child instanceof JSONArray) collectJsonMedia(child, base, candidates, depth + 1);
            }
        }
    }

    private static boolean isMediaObject(Object type) {
        if (type instanceof String) return ((String) type).matches("(?:https?://schema\\.org/|schema:)?(?:VideoObject|AudioObject|MediaObject)");
        if (type instanceof JSONArray) {
            JSONArray types = (JSONArray) type;
            for (int i = 0; i < Math.min(types.length(), 8); i++) if (isMediaObject(types.opt(i))) return true;
        }
        return false;
    }

    private static Page fetchPage(String input, long deadline) throws IOException {
        URL url = checkedUrl(input);
        for (int redirect = 0; redirect <= MAX_REDIRECTS; redirect++) {
            requirePublicSource(url.toExternalForm());
            HttpURLConnection connection = connection(url);
            long remaining = (deadline - System.nanoTime()) / 1_000_000;
            if (remaining <= 0) throw new SocketTimeoutException("Consulta da página expirou.");
            int timeout = (int) Math.max(1, Math.min(10_000, remaining));
            connection.setConnectTimeout(timeout); connection.setReadTimeout(timeout);
            try {
                int status = connection.getResponseCode();
                if (isRedirect(status)) {
                    String location = connection.getHeaderField("Location");
                    if (location == null) throw new IOException("Redirecionamento inválido.");
                    url = checkedUrl(new URL(url, location).toExternalForm());
                    continue;
                }
                if (status < 200 || status >= 300) throw httpFailure(status);
                String mime = connection.getContentType();
                if (mime != null && !isHtml(mime.split(";", 2)[0].trim().toLowerCase(Locale.ROOT))) {
                    throw new IOException("A página mudou de formato durante a consulta. Tente o link novamente.");
                }
                InputStream stream = connection.getInputStream();
                if ("gzip".equalsIgnoreCase(connection.getContentEncoding())) stream = new GZIPInputStream(stream);
                try (InputStream body = stream; ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                    byte[] buffer = new byte[8192];
                    int count;
                    while ((count = body.read(buffer)) != -1) {
                        if (System.nanoTime() >= deadline) throw new SocketTimeoutException("Consulta da página expirou.");
                        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Consulta cancelada.");
                        if (output.size() + count > MAX_PAGE_BYTES) throw new ResolutionException("PAGE_TOO_LARGE", "A página é grande demais para consultar. Use o link direto da mídia.", null);
                        output.write(buffer, 0, count);
                    }
                    Charset charset = StandardCharsets.UTF_8;
                    if (mime != null) {
                        Matcher match = Pattern.compile("charset=([A-Za-z0-9._-]+)", Pattern.CASE_INSENSITIVE).matcher(mime);
                        if (match.find()) try { charset = Charset.forName(match.group(1)); } catch (Exception ignored) { }
                    }
                    return new Page(url.toExternalForm(), new String(output.toByteArray(), charset));
                }
            } finally { connection.disconnect(); }
        }
        throw new IOException("O site redirecionou muitas vezes.");
    }

    private static final class Page {
        final String url, body;
        Page(String url, String body) { this.url = url; this.body = body; }
    }

    private static JSONObject result(String source, String title, JSONArray formats) throws Exception {
        JSONArray outputs = new JSONArray();
        for (int i = 0; i < formats.length(); i++) {
            JSONObject format = formats.getJSONObject(i);
            String mime = format.optString("mime"), extension = format.optString("extension");
            if (MediaFileFormat.extension(mime).equals(extension) && !extension.isEmpty()) outputs.put(format);
        }
        if (outputs.length() == 0) throw new ResolutionException("NO_SUPPORTED_OUTPUT",
                "Não encontrei um formato de áudio ou vídeo compatível nesse link.", null);
        return new JSONObject().put("sourceUrl", source)
                .put("title", title == null || title.trim().isEmpty() ? "Mídia" : title)
                .put("formats", outputs);
    }

    private static Metadata inspectDirect(String source, boolean rangeGet, long deadline) throws IOException {
        URL url = checkedUrl(source);
        for (int redirect = 0; redirect <= MAX_REDIRECTS; redirect++) {
            requirePublicSource(url.toExternalForm());
            HttpURLConnection connection = connection(url);
            if (deadline > 0) {
                long remaining = (deadline - System.nanoTime()) / 1_000_000;
                if (remaining <= 0) throw new SocketTimeoutException("Consulta de mídia expirou.");
                int timeout = (int) Math.max(1, Math.min(4_000, remaining));
                connection.setConnectTimeout(timeout); connection.setReadTimeout(timeout);
            }
            try {
                connection.setRequestMethod(rangeGet ? "GET" : "HEAD");
                if (rangeGet) connection.setRequestProperty("Range", "bytes=0-1023");
                int status = connection.getResponseCode();
                if (isRedirect(status)) {
                    String location = connection.getHeaderField("Location");
                    if (location == null) throw new IOException("O servidor enviou um redirecionamento inválido.");
                    url = checkedUrl(new URL(url, location).toExternalForm());
                    continue;
                }
                String type = connection.getContentType();
                String mime = type == null ? "" : type.split(";", 2)[0].trim().toLowerCase(Locale.ROOT);
                String filename = filenameFromHeaders(connection.getHeaderField("Content-Disposition"));
                if (filename.isEmpty()) filename = pathFilename(url);
                long length = connection.getHeaderFieldLong("Content-Length", -1);
                if (rangeGet) {
                    String contentRange = connection.getHeaderField("Content-Range");
                    if (contentRange != null && contentRange.matches(".*\\/[0-9]+$")) {
                        try { length = Long.parseLong(contentRange.substring(contentRange.lastIndexOf('/') + 1)); }
                        catch (NumberFormatException ignored) { length = -1; }
                    }
                    // Headers are sufficient; close without consuming the server's media body.
                }
                return new Metadata(url.toExternalForm(), status, mime, filename, length);
            } finally {
                connection.disconnect();
            }
        }
        throw new IOException("O link redirecionou muitas vezes. Use o endereço final do arquivo.");
    }

    private static HttpURLConnection connection(URL url) throws IOException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Consulta cancelada.");
        HttpURLConnection result = (HttpURLConnection) url.openConnection();
        result.setConnectTimeout(TIMEOUT_MS);
        result.setReadTimeout(TIMEOUT_MS);
        result.setInstanceFollowRedirects(false);
        result.setRequestProperty("User-Agent", USER_AGENT);
        result.setRequestProperty("Accept-Encoding", "identity");
        return result;
    }

    private static URL checkedUrl(String input) throws IOException {
        if (input == null || input.trim().isEmpty()) throw new IOException("Cole um link de áudio ou vídeo.");
        String value = input.trim();
        if (value.length() > 8192 || value.chars().anyMatch(c -> c < 32 || c == 127)) {
            throw new IOException("Este link é inválido ou muito longo.");
        }
        try {
            URI uri = new URI(value);
            String scheme = uri.getScheme();
            if (scheme == null || (!scheme.equalsIgnoreCase("http") && !scheme.equalsIgnoreCase("https"))
                    || uri.getHost() == null || uri.getHost().isEmpty() || uri.getRawUserInfo() != null
                    || uri.getPort() < -1 || uri.getPort() > 65535) {
                throw new IOException("Use um link público http:// ou https:// sem usuário e senha.");
            }
            return new URL(uri.toASCIIString());
        } catch (java.net.URISyntaxException | IllegalArgumentException e) {
            throw new IOException("Este link não é válido. Confira o endereço e tente novamente.", e);
        }
    }

    private static boolean isRedirect(int status) {
        return status == 301 || status == 302 || status == 303 || status == 307 || status == 308;
    }

    private static String filenameFromHeaders(String disposition) {
        if (disposition == null) return "";
        Matcher encoded = Pattern.compile("(?i)filename\\*=UTF-8''([^;]+)").matcher(disposition);
        if (encoded.find()) {
            try { return cleanFilename(URLDecoder.decode(encoded.group(1).trim(), "UTF-8")); }
            catch (Exception ignored) { }
        }
        Matcher quoted = Pattern.compile("(?i)filename=\"([^\"]+)\"|filename=([^;]+)").matcher(disposition);
        if (quoted.find()) return cleanFilename(quoted.group(1) != null ? quoted.group(1) : quoted.group(2));
        return "";
    }

    private static String pathFilename(URL url) {
        String path = url.getPath();
        if (path == null || path.endsWith("/")) return "";
        try { return cleanFilename(URLDecoder.decode(path.substring(path.lastIndexOf('/') + 1), "UTF-8")); }
        catch (Exception e) { return ""; }
    }

    private static String cleanFilename(String name) {
        String safe = name.replaceAll("[\\\\/\\p{Cntrl}]", "_").trim();
        return safe.length() > 200 ? safe.substring(0, 200) : safe;
    }

    private static String extension(String filename) {
        int dot = filename.lastIndexOf('.');
        return dot < 0 ? "" : filename.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    private static String mimeForExtension(String ext) {
        switch (ext) {
            case "mp4": case "m4v": return "video/mp4";
            case "webm": return "video/webm";
            case "3gp": return "video/3gpp";
            case "mkv": return "video/x-matroska";
            case "mov": return "video/quicktime";
            case "mp3": return "audio/mpeg";
            case "m4a": case "aac": return ext.equals("aac") ? "audio/aac" : "audio/mp4";
            case "ogg": case "oga": case "opus": return "audio/ogg";
            case "wav": return "audio/wav";
            case "flac": return "audio/flac";
            default: return "";
        }
    }

    private static String canonicalMime(String mime) {
        switch (mime) {
            case "audio/x-wav": return "audio/wav";
            case "audio/x-flac": return "audio/flac";
            case "audio/x-m4a": return "audio/mp4";
            case "audio/mp3": return "audio/mpeg";
            case "audio/opus": return "audio/ogg";
            case "application/mp4": case "video/x-m4v": return "video/mp4";
            case "video/matroska": return "video/x-matroska";
            default: return mime;
        }
    }

    private static String extensionForMime(String mime) {
        switch (mime) {
            case "video/mp4": return "mp4";
            case "video/webm": return "webm";
            case "video/3gpp": return "3gp";
            case "video/x-matroska": return "mkv";
            case "video/quicktime": return "mov";
            case "audio/mpeg": return "mp3";
            case "audio/mp4": case "audio/x-m4a": return "m4a";
            case "audio/webm": return "webm";
            case "audio/aac": return "aac";
            case "audio/ogg": case "audio/opus": return "ogg";
            case "audio/wav": case "audio/x-wav": return "wav";
            case "audio/flac": case "audio/x-flac": return "flac";
            default: return mime.startsWith("audio/") ? "audio" : "video";
        }
    }

    private static final class Metadata {
        final String url;
        final int status;
        final String mime;
        final String filename;
        final long length;
        Metadata(String url, int status, String mime, String filename, long length) {
            this.url = url; this.status = status; this.mime = mime; this.filename = filename; this.length = length;
        }
    }

    /** Public, stateless HTTP adapter. Does not import browser cookies or account credentials. */
    private static final class PublicDownloader extends Downloader {
        @Override public Response execute(Request request) throws IOException, ReCaptchaException {
            URL url = checkedUrl(request.url());
            String method = request.httpMethod();
            byte[] body = request.dataToSend();
            boolean sameOrigin = true;
            for (int redirect = 0; redirect <= MAX_REDIRECTS; redirect++) {
                if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Consulta cancelada.");
                HttpURLConnection connection = connection(url);
                try {
                    connection.setRequestMethod(method);
                    for (Map.Entry<String, List<String>> header : request.headers().entrySet()) {
                        String key = header.getKey();
                        if (!sameOrigin && (key.equalsIgnoreCase("Authorization") || key.equalsIgnoreCase("Cookie"))) continue;
                        if (key.equalsIgnoreCase("Accept-Encoding")) continue;
                        boolean first = true;
                        for (String value : header.getValue()) {
                            if (first) connection.setRequestProperty(key, value);
                            else connection.addRequestProperty(key, value);
                            first = false;
                        }
                    }
                    if (body != null && !method.equals("GET") && !method.equals("HEAD")) {
                        connection.setDoOutput(true);
                        connection.setFixedLengthStreamingMode(body.length);
                        try (java.io.OutputStream output = connection.getOutputStream()) { output.write(body); }
                    }
                    int status = connection.getResponseCode();
                    if (isRedirect(status)) {
                        String location = connection.getHeaderField("Location");
                        if (location == null) throw new IOException("Redirecionamento inválido.");
                        URL next = checkedUrl(new URL(url, location).toExternalForm());
                        sameOrigin = sameOrigin && url.getProtocol().equals(next.getProtocol())
                                && url.getHost().equals(next.getHost()) && url.getPort() == next.getPort();
                        url = next;
                        if ((status == 303 && !method.equals("HEAD")) || ((status == 301 || status == 302) && method.equals("POST"))) {
                            method = "GET"; body = null;
                        }
                        continue;
                    }
                    if (status == 429) throw new ReCaptchaException("O site limitou os pedidos. Tente mais tarde.", url.toExternalForm());
                    String responseBody = "";
                    InputStream stream = status < 400 ? connection.getInputStream() : connection.getErrorStream();
                    if (stream != null && !method.equals("HEAD")) {
                        if ("gzip".equalsIgnoreCase(connection.getContentEncoding())) stream = new GZIPInputStream(stream);
                        try (InputStream input = stream; ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                            byte[] buffer = new byte[8192]; int count;
                            while ((count = input.read(buffer)) != -1) {
                                if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Consulta cancelada.");
                                if (output.size() + count > MAX_DOCUMENT_BYTES) throw new IOException("A resposta do site é grande demais.");
                                output.write(buffer, 0, count);
                            }
                            Charset charset = StandardCharsets.UTF_8;
                            String contentType = connection.getContentType();
                            if (contentType != null) {
                                Matcher match = Pattern.compile("charset=([A-Za-z0-9._-]+)", Pattern.CASE_INSENSITIVE).matcher(contentType);
                                if (match.find()) { try { charset = Charset.forName(match.group(1)); } catch (Exception ignored) { } }
                            }
                            responseBody = new String(output.toByteArray(), charset);
                        }
                    } else if (stream != null) {
                        stream.close();
                    }
                    Map<String, List<String>> headers = new LinkedHashMap<>(connection.getHeaderFields());
                    return new Response(status, connection.getResponseMessage(), headers, responseBody, url.toExternalForm());
                } finally {
                    connection.disconnect();
                }
            }
            throw new IOException("O site redirecionou muitas vezes.");
        }
    }
}
