// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;

import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.os.Build;
import java.io.File;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;

/** Copies original compressed video/AAC samples into MP4; it never upscales or changes frame rate. */
public final class Mp4Muxer {
    private static final int MAX_SAMPLE_BYTES = 32 * 1024 * 1024;
    private Mp4Muxer() { }
    public interface Progress { void onProgress(int percentage); }

    /** Call on an OS/background worker with a fresh partial output; the caller publishes atomically. */
    public static void mux(File video, File audio, File output, Progress progress) throws Exception {
        if (video == null || audio == null || output == null || !video.isFile() || !audio.isFile()
                || video.length() == 0 || audio.length() == 0) {
            throw new IOException("As faixas de vídeo e áudio não estão disponíveis.");
        }
        if (output.getCanonicalFile().equals(video.getCanonicalFile())
                || output.getCanonicalFile().equals(audio.getCanonicalFile())) {
            throw new IOException("O MP4 precisa de um arquivo de destino separado.");
        }
        if (output.exists() && output.length() > 0) throw new IOException("O arquivo de destino já existe.");
        File parent = output.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) throw new IOException("Não foi possível criar a pasta do MP4.");
        boolean complete = false;
        MediaExtractor videoExtractor = new MediaExtractor(), audioExtractor = new MediaExtractor();
        MediaMuxer muxer = null;
        boolean started = false;
        try {
            checkCanceled();
            videoExtractor.setDataSource(video.getAbsolutePath());
            audioExtractor.setDataSource(audio.getAbsolutePath());
            Track videoTrack = select(videoExtractor, true), audioTrack = select(audioExtractor, false);
            String videoMime = videoTrack.format.getString(MediaFormat.KEY_MIME);
            String audioMime = audioTrack.format.getString(MediaFormat.KEY_MIME);
            if (!"video/avc".equals(videoMime) && !"video/hevc".equals(videoMime)) {
                throw new IOException("Esta faixa de vídeo não é compatível com MP4 neste aparelho.");
            }
            if (!"audio/mp4a-latm".equals(audioMime)) throw new IOException("O MP4 precisa de uma faixa AAC compatível.");
            muxer = new MediaMuxer(output.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            if (videoTrack.format.containsKey(MediaFormat.KEY_ROTATION)) {
                int rotation = videoTrack.format.getInteger(MediaFormat.KEY_ROTATION);
                if (rotation == 0 || rotation == 90 || rotation == 180 || rotation == 270) muxer.setOrientationHint(rotation);
            }
            videoTrack.outputTrack = muxer.addTrack(videoTrack.format);
            audioTrack.outputTrack = muxer.addTrack(audioTrack.format);
            muxer.start(); started = true;
            int videoSamples = 0, audioSamples = 0;
            long duration = Math.max(duration(videoTrack.format), duration(audioTrack.format)), advanced = 0;
            if (progress != null) progress.onProgress(0);
            while (videoExtractor.getSampleTrackIndex() >= 0 || audioExtractor.getSampleTrackIndex() >= 0) {
                checkCanceled();
                long videoTime = videoExtractor.getSampleTime(), audioTime = audioExtractor.getSampleTime();
                // AAC priming samples can have negative timestamps. Track index, not time, signals EOF.
                boolean chooseVideo = videoExtractor.getSampleTrackIndex() >= 0
                        && (audioExtractor.getSampleTrackIndex() < 0 || videoTime <= audioTime);
                MediaExtractor extractor = chooseVideo ? videoExtractor : audioExtractor;
                Track track = chooseVideo ? videoTrack : audioTrack;
                long time = extractor.getSampleTime();
                if ((extractor.getSampleFlags() & MediaExtractor.SAMPLE_FLAG_ENCRYPTED) != 0) {
                    throw new IOException("Faixas protegidas não podem ser preparadas como MP4.");
                }
                if (Build.VERSION.SDK_INT >= 28) {
                    long size = extractor.getSampleSize();
                    if (size > MAX_SAMPLE_BYTES) throw new IOException("Uma amostra do vídeo é grande demais para este aparelho.");
                    if (size > track.buffer.capacity()) track.buffer = ByteBuffer.allocateDirect((int) size);
                }
                track.buffer.clear();
                int size = extractor.readSampleData(track.buffer, 0);
                if (size < 0) throw new IOException("A faixa de mídia terminou antes do esperado.");
                if (size > track.buffer.capacity()) throw new IOException("Uma amostra do vídeo é grande demais para este aparelho.");
                MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
                info.set(0, size, Math.max(0, time), (extractor.getSampleFlags() & MediaExtractor.SAMPLE_FLAG_SYNC) != 0 ? MediaCodec.BUFFER_FLAG_KEY_FRAME : 0);
                muxer.writeSampleData(track.outputTrack, track.buffer, info);
                if (chooseVideo) videoSamples++; else audioSamples++;
                advanced = Math.max(advanced, time);
                if (progress != null) progress.onProgress(duration > 0 ? (int) Math.min(99, advanced * 100 / duration) : 0);
                extractor.advance();
            }
            if (videoSamples == 0 || audioSamples == 0) throw new IOException("O MP4 não recebeu as duas faixas completas.");
            muxer.stop(); started = false;
            muxer.release(); muxer = null;
            checkCanceled();
            try (RandomAccessFile file = new RandomAccessFile(output, "rw")) { file.getFD().sync(); }
            verify(output, videoTrack.format);
            checkCanceled();
            if (progress != null) progress.onProgress(100);
            complete = true;
        } finally {
            if (muxer != null) {
                if (started) try { muxer.stop(); } catch (Exception ignored) { }
                try { muxer.release(); } catch (Exception ignored) { }
            }
            videoExtractor.release(); audioExtractor.release();
            if (!complete && output.exists()) output.delete();
        }
    }

    private static Track select(MediaExtractor extractor, boolean video) throws IOException {
        for (int index = 0; index < extractor.getTrackCount(); index++) {
            MediaFormat format = extractor.getTrackFormat(index);
            String mime = format.getString(MediaFormat.KEY_MIME);
            if (mime != null && mime.startsWith(video ? "video/" : "audio/")) {
                extractor.selectTrack(index);
                return new Track(format);
            }
        }
        throw new IOException(video ? "A origem não contém uma faixa de vídeo." : "A origem não contém uma faixa de áudio.");
    }
    private static long duration(MediaFormat format) { return format.containsKey(MediaFormat.KEY_DURATION) ? Math.max(0, format.getLong(MediaFormat.KEY_DURATION)) : 0; }
    private static void checkCanceled() throws InterruptedIOException { if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Preparação do MP4 cancelada."); }
    private static void verify(File output, MediaFormat originalVideo) throws IOException {
        MediaExtractor extractor = new MediaExtractor();
        try {
            extractor.setDataSource(output.getAbsolutePath());
            boolean video = false, audio = false;
            for (int index = 0; index < extractor.getTrackCount(); index++) {
                MediaFormat format = extractor.getTrackFormat(index); String mime = format.getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("video/")) {
                    for (String key : new String[]{MediaFormat.KEY_WIDTH, MediaFormat.KEY_HEIGHT}) {
                        if (originalVideo.containsKey(key) && (!format.containsKey(key) || format.getInteger(key) != originalVideo.getInteger(key))) throw new IOException("O MP4 não preservou a resolução da origem.");
                    }
                    video = true;
                }
                if ("audio/mp4a-latm".equals(mime)) audio = true;
                extractor.selectTrack(index);
                if (extractor.getSampleTrackIndex() < 0) throw new IOException("O MP4 contém uma faixa vazia.");
                extractor.unselectTrack(index);
            }
            if (!video || !audio || output.length() == 0) throw new IOException("O arquivo final não contém vídeo e áudio válidos.");
        } finally { extractor.release(); }
    }
    private static final class Track {
        final MediaFormat format;
        int outputTrack;
        ByteBuffer buffer;
        Track(MediaFormat format) {
            this.format = format;
            int requested = format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE) ? format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE) : 4 * 1024 * 1024;
            buffer = ByteBuffer.allocateDirect(Math.min(MAX_SAMPLE_BYTES, Math.max(256 * 1024, requested)));
        }
    }
}
