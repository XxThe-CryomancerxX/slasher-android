// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;

import android.content.Context;
import android.media.AudioFormat;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.os.Build;
import de.sciss.jump3r.mp3.BitStream;
import de.sciss.jump3r.mp3.GainAnalysis;
import de.sciss.jump3r.mp3.ID3Tag;
import de.sciss.jump3r.mp3.Lame;
import de.sciss.jump3r.mp3.LameGlobalFlags;
import de.sciss.jump3r.mp3.MPEGMode;
import de.sciss.jump3r.mp3.Presets;
import de.sciss.jump3r.mp3.Quantize;
import de.sciss.jump3r.mp3.QuantizePVT;
import de.sciss.jump3r.mp3.Reservoir;
import de.sciss.jump3r.mp3.Takehiro;
import de.sciss.jump3r.mp3.VBRTag;
import de.sciss.jump3r.mp3.VbrMode;
import de.sciss.jump3r.mp3.Version;
import de.sciss.jump3r.mpg.Common;
import de.sciss.jump3r.mpg.Interface;
import de.sciss.jump3r.mpg.MPGLib;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Independent local decode-to-PCM then MP3 encode pipeline. Always call off the UI thread. */
public final class Mp3Converter {
    private static final long CODEC_WAIT_US = 10_000;
    private static final long STALL_TIMEOUT_NS = 30_000_000_000L;

    // WAV decoding is implemented here and does not depend on Android's codec API level.
    private enum PcmEncoding { PCM_8, PCM_16, PCM_24, PCM_32, FLOAT_32 }

    private Mp3Converter() { }

    public interface Progress {
        void onProgress(int percentage);
    }

    /**
     * Converts one local media file to genuine 320 kbps CBR MP3. The first audio track is used.
     * The caller owns destination naming and final atomic rename. On failure/cancellation only
     * the incomplete output is removed; the downloaded input is retained for retry.
     */
    public static void convert(Context context, File input, File output, Progress progress)
            throws Exception {
        if (input == null || output == null || !input.isFile() || input.length() == 0) {
            throw new IOException("O arquivo de áudio para conversão está indisponível.");
        }
        if (input.getCanonicalFile().equals(output.getCanonicalFile())) {
            throw new IOException("A conversão precisa de um arquivo de destino separado.");
        }
        if (output.exists() && output.length() != 0) {
            throw new IOException("O arquivo de destino já existe.");
        }
        File parent = output.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            throw new IOException("Não foi possível criar a pasta do MP3.");
        }
        boolean complete = false;
        try {
            checkCanceled();
            notifyProgress(progress, 0);
            if (isPcmWave(input)) convertWave(input, output, progress);
            else convertEncoded(input, output, progress);
            checkCanceled();
            verifyMp3(output);
            complete = true;
            notifyProgress(progress, 100);
        } finally {
            if (!complete && output.exists()) output.delete();
        }
    }

    private static void convertEncoded(File input, File output, Progress progress) throws Exception {
        MediaExtractor extractor = new MediaExtractor();
        MediaCodec codec = null;
        PcmEncoder encoder = null;
        boolean codecStarted = false;
        try {
            extractor.setDataSource(input.getAbsolutePath());
            int audioTrack = -1;
            MediaFormat source = null;
            for (int i = 0; i < extractor.getTrackCount(); i++) {
                MediaFormat candidate = extractor.getTrackFormat(i);
                String mime = candidate.getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("audio/")) {
                    audioTrack = i;
                    source = candidate;
                    break;
                }
            }
            if (audioTrack < 0 || source == null) {
                throw new IOException("Este arquivo não contém uma faixa de áudio para converter.");
            }
            extractor.selectTrack(audioTrack);
            long durationUs = source.containsKey(MediaFormat.KEY_DURATION)
                    ? source.getLong(MediaFormat.KEY_DURATION) : -1;
            source.setInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT);
            codec = MediaCodec.createDecoderByType(source.getString(MediaFormat.KEY_MIME));
            codec.configure(source, null, null, 0);
            codec.start();
            codecStarted = true;
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            boolean inputEnded = false;
            boolean outputEnded = false;
            long lastAdvance = System.nanoTime();
            int lastPercent = 0;
            MediaFormat decodedFormat = null;
            while (!outputEnded) {
                checkCanceled();
                boolean advanced = false;
                if (!inputEnded) {
                    int index = codec.dequeueInputBuffer(CODEC_WAIT_US);
                    if (index >= 0) {
                        ByteBuffer buffer = codec.getInputBuffer(index);
                        if (buffer == null) throw new IOException("O decodificador não disponibilizou o buffer de áudio.");
                        int size = extractor.readSampleData(buffer, 0);
                        if (size < 0) {
                            codec.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inputEnded = true;
                        } else {
                            codec.queueInputBuffer(index, 0, size, Math.max(0, extractor.getSampleTime()), 0);
                            extractor.advance();
                        }
                        advanced = true;
                    }
                }
                int index = codec.dequeueOutputBuffer(info, CODEC_WAIT_US);
                if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    decodedFormat = codec.getOutputFormat();
                    if (encoder != null) throw new IOException("O formato do áudio mudou durante a conversão.");
                    advanced = true;
                } else if (index >= 0) {
                    try {
                        if (info.size > 0 && (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                            if (encoder == null) {
                                if (decodedFormat == null) decodedFormat = codec.getOutputFormat();
                                int pcmEncoding = decodedFormat.containsKey(MediaFormat.KEY_PCM_ENCODING)
                                        ? decodedFormat.getInteger(MediaFormat.KEY_PCM_ENCODING)
                                        : AudioFormat.ENCODING_PCM_16BIT;
                                encoder = new PcmEncoder(output,
                                        decodedFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE),
                                        decodedFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT),
                                        androidPcmEncoding(pcmEncoding));
                            }
                            ByteBuffer buffer = codec.getOutputBuffer(index);
                            if (buffer == null) throw new IOException("O áudio decodificado não está disponível.");
                            buffer.position(info.offset);
                            buffer.limit(info.offset + info.size);
                            encoder.write(buffer);
                            int percent = durationUs > 0
                                    ? (int) Math.min(99, Math.max(0, info.presentationTimeUs * 100 / durationUs)) : 0;
                            if (percent > lastPercent) {
                                lastPercent = percent;
                                notifyProgress(progress, percent);
                            }
                        }
                        outputEnded = (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                    } finally {
                        codec.releaseOutputBuffer(index, false);
                    }
                    advanced = true;
                }
                if (advanced) lastAdvance = System.nanoTime();
                else if (System.nanoTime() - lastAdvance > STALL_TIMEOUT_NS) {
                    throw new IOException("A decodificação do áudio parou de responder. Tente outro formato.");
                }
            }
            if (encoder == null) throw new IOException("O arquivo não produziu amostras de áudio válidas.");
            encoder.finish();
        } catch (IllegalArgumentException | IllegalStateException ex) {
            throw new IOException("O formato de áudio não pode ser convertido neste aparelho.", ex);
        } finally {
            if (encoder != null) encoder.close();
            if (codec != null) {
                if (codecStarted) {
                    try { codec.stop(); } catch (Exception ignored) { }
                }
                codec.release();
            }
            extractor.release();
        }
    }

    private static boolean isPcmWave(File input) throws IOException {
        try (RandomAccessFile file = new RandomAccessFile(input, "r")) {
            return file.length() >= 12 && file.readInt() == 0x52494646
                    && file.skipBytes(4) == 4 && file.readInt() == 0x57415645;
        }
    }

    private static PcmEncoding androidPcmEncoding(int encoding) throws IOException {
        if (encoding == AudioFormat.ENCODING_PCM_16BIT) return PcmEncoding.PCM_16;
        if (encoding == AudioFormat.ENCODING_PCM_8BIT) return PcmEncoding.PCM_8;
        if (encoding == AudioFormat.ENCODING_PCM_FLOAT) return PcmEncoding.FLOAT_32;
        if (Build.VERSION.SDK_INT >= 31) {
            if (encoding == AudioFormat.ENCODING_PCM_24BIT_PACKED) return PcmEncoding.PCM_24;
            if (encoding == AudioFormat.ENCODING_PCM_32BIT) return PcmEncoding.PCM_32;
        }
        throw new IOException("O aparelho produziu um formato PCM não suportado.");
    }

    /** PCM WAV needs no Android decoder and provides a deterministic offline test fixture. */
    private static void convertWave(File input, File output, Progress progress) throws Exception {
        try (RandomAccessFile file = new RandomAccessFile(input, "r")) {
            file.seek(12);
            int channels = 0;
            int sampleRate = 0;
            PcmEncoding encoding = null;
            long dataAt = -1;
            long dataSize = 0;
            while (file.getFilePointer() + 8 <= file.length()) {
                int kind = file.readInt();
                long length = Integer.toUnsignedLong(Integer.reverseBytes(file.readInt()));
                long start = file.getFilePointer();
                if (length > file.length() - start) throw new IOException("O arquivo WAV está incompleto.");
                if (kind == 0x666d7420 && length >= 16) {
                    int format = Short.toUnsignedInt(Short.reverseBytes(file.readShort()));
                    channels = Short.toUnsignedInt(Short.reverseBytes(file.readShort()));
                    sampleRate = Integer.reverseBytes(file.readInt());
                    file.skipBytes(6);
                    int bits = Short.toUnsignedInt(Short.reverseBytes(file.readShort()));
                    if (format == 1 && bits == 16) encoding = PcmEncoding.PCM_16;
                    else if (format == 1 && bits == 8) encoding = PcmEncoding.PCM_8;
                    else if (format == 1 && bits == 24) encoding = PcmEncoding.PCM_24;
                    else if (format == 1 && bits == 32) encoding = PcmEncoding.PCM_32;
                    else if (format == 3 && bits == 32) encoding = PcmEncoding.FLOAT_32;
                    else throw new IOException("Este WAV usa uma codificação PCM não suportada.");
                } else if (kind == 0x64617461) {
                    dataAt = start;
                    dataSize = length;
                }
                file.seek(start + length + (length & 1));
            }
            if (dataAt < 0 || dataSize == 0 || sampleRate <= 0 || channels <= 0 || encoding == null) {
                throw new IOException("O arquivo WAV não contém áudio PCM válido.");
            }
            file.seek(dataAt);
            try (PcmEncoder encoder = new PcmEncoder(output, sampleRate, channels, encoding)) {
                byte[] buffer = new byte[16_384];
                long consumed = 0;
                int lastPercent = 0;
                while (consumed < dataSize) {
                    checkCanceled();
                    int count = file.read(buffer, 0, (int) Math.min(buffer.length, dataSize - consumed));
                    if (count < 0) throw new IOException("O arquivo WAV terminou antes do esperado.");
                    encoder.write(ByteBuffer.wrap(buffer, 0, count));
                    consumed += count;
                    int percent = (int) Math.min(99, consumed * 100 / dataSize);
                    if (percent > lastPercent) {
                        lastPercent = percent;
                        notifyProgress(progress, percent);
                    }
                }
                encoder.finish();
            }
        }
    }

    private static void checkCanceled() throws InterruptedIOException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Conversão cancelada.");
    }

    private static void notifyProgress(Progress progress, int percent) {
        if (progress != null) progress.onProgress(percent);
    }

    private static void verifyMp3(File output) throws IOException {
        try (RandomAccessFile file = new RandomAccessFile(output, "r")) {
            if (file.length() < 4) throw new IOException("O codificador não produziu um MP3 válido.");
            int header = file.readInt();
            if ((header & 0xffe00000) != 0xffe00000 || ((header >>> 17) & 3) != 1
                    || ((header >>> 12) & 15) == 0 || ((header >>> 12) & 15) == 15) {
                throw new IOException("O arquivo convertido não contém frames MP3 válidos.");
            }
        }
    }

    /** Uses only jump3r's Java-base encoder classes, never its desktop AudioFormat wrapper. */
    private static final class PcmEncoder implements AutoCloseable {
        private final Lame lame;
        private final LameGlobalFlags flags;
        private final FileOutputStream output;
        private final int channels;
        private final PcmEncoding encoding;
        private final int bytesPerSample;
        private final int[] left = new int[4096];
        private final int[] right = new int[4096];
        private final byte[] encoded = new byte[32_768];
        private byte[] remainder = new byte[0];
        private long totalFrames;
        private boolean finished;
        private boolean closed;

        PcmEncoder(File file, int rate, int channels, PcmEncoding encoding) throws IOException {
            if (channels != 1 && channels != 2) throw new IOException("Escolha uma faixa de áudio mono ou estéreo.");
            if (rate < 8000 || rate > 192000) throw new IOException("A frequência desse áudio não é suportada.");
            this.channels = channels;
            this.encoding = encoding;
            if (encoding == PcmEncoding.PCM_16) bytesPerSample = 2;
            else if (encoding == PcmEncoding.PCM_8) bytesPerSample = 1;
            else if (encoding == PcmEncoding.PCM_24) bytesPerSample = 3;
            else if (encoding == PcmEncoding.PCM_32 || encoding == PcmEncoding.FLOAT_32) bytesPerSample = 4;
            else throw new IOException("O aparelho produziu um formato PCM não suportado.");

            lame = new Lame();
            GainAnalysis gain = new GainAnalysis();
            BitStream bits = new BitStream();
            Presets presets = new Presets();
            QuantizePVT quantizePrivate = new QuantizePVT();
            Quantize quantize = new Quantize();
            VBRTag tags = new VBRTag();
            Version version = new Version();
            ID3Tag id3 = new ID3Tag();
            Reservoir reservoir = new Reservoir();
            Takehiro takehiro = new Takehiro();
            MPGLib decoder = new MPGLib();
            Interface decoderInterface = new Interface();
            Common common = new Common();
            lame.setModules(gain, bits, presets, quantizePrivate, quantize, tags, version, id3, decoder);
            bits.setModules(gain, decoder, version, tags);
            presets.setModules(lame);
            quantize.setModules(bits, reservoir, quantizePrivate, takehiro);
            quantizePrivate.setModules(takehiro, reservoir, lame.enc.psy);
            reservoir.setModules(bits);
            takehiro.setModules(quantizePrivate);
            tags.setModules(lame, bits, version);
            id3.setModules(bits, version);
            decoder.setModules(decoderInterface, common);
            decoderInterface.setModules(tags, common);
            flags = lame.lame_init();
            flags.num_channels = channels;
            flags.in_samplerate = rate;
            flags.out_samplerate = rate == 48000 ? 48000 : 44100;
            flags.mode = channels == 1 ? MPEGMode.MONO : MPEGMode.JOINT_STEREO;
            flags.brate = 320;
            flags.VBR = VbrMode.vbr_off;
            // The pinned LAME port defines 0 as its highest encoder quality setting.
            flags.quality = 0;
            flags.findReplayGain = false;
            flags.decode_on_the_fly = false;
            flags.bWriteVbrTag = false;
            flags.write_id3tag_automatic = false;
            id3.id3tag_init(flags);
            int result = lame.lame_init_params(flags);
            if (result < 0) {
                lame.lame_close(flags);
                throw new IOException("Não foi possível configurar o MP3 (" + result + ").");
            }
            try {
                output = new FileOutputStream(file);
            } catch (IOException ex) {
                lame.lame_close(flags);
                throw ex;
            }
        }

        void write(ByteBuffer source) throws IOException {
            if (finished || closed) throw new IOException("O codificador de MP3 já foi encerrado.");
            byte[] joined = new byte[remainder.length + source.remaining()];
            System.arraycopy(remainder, 0, joined, 0, remainder.length);
            source.get(joined, remainder.length, joined.length - remainder.length);
            int frameBytes = channels * bytesPerSample;
            int complete = joined.length - joined.length % frameBytes;
            ByteBuffer pcm = ByteBuffer.wrap(joined, 0, complete).order(ByteOrder.LITTLE_ENDIAN);
            while (pcm.remaining() >= frameBytes) {
                checkCanceled();
                int frames = Math.min(left.length, pcm.remaining() / frameBytes);
                for (int i = 0; i < frames; i++) {
                    left[i] = sample(pcm);
                    right[i] = channels == 2 ? sample(pcm) : left[i];
                }
                int count = lame.lame_encode_buffer_int(flags, left, right, frames, encoded, 0, encoded.length);
                if (count < 0) throw new IOException("Falha ao codificar o áudio MP3 (" + count + ").");
                output.write(encoded, 0, count);
                totalFrames += frames;
            }
            remainder = new byte[joined.length - complete];
            System.arraycopy(joined, complete, remainder, 0, remainder.length);
        }

        private int sample(ByteBuffer pcm) {
            if (encoding == PcmEncoding.PCM_16) return pcm.getShort() << 16;
            if (encoding == PcmEncoding.PCM_8) return ((pcm.get() & 255) - 128) << 24;
            if (encoding == PcmEncoding.PCM_24) {
                return (pcm.get() & 255) << 8 | (pcm.get() & 255) << 16 | pcm.get() << 24;
            }
            if (encoding == PcmEncoding.PCM_32) return pcm.getInt();
            float value = pcm.getFloat();
            if (!Float.isFinite(value)) return 0;
            return (int) Math.round(Math.max(-1d, Math.min(1d, value)) * Integer.MAX_VALUE);
        }

        void finish() throws IOException {
            checkCanceled();
            if (finished) return;
            if (remainder.length != 0 || totalFrames == 0) throw new IOException("O áudio PCM está incompleto.");
            int count = lame.lame_encode_flush(flags, encoded, 0, encoded.length);
            if (count < 0) throw new IOException("Não foi possível finalizar o MP3 (" + count + ").");
            output.write(encoded, 0, count);
            output.flush();
            output.getFD().sync();
            finished = true;
        }

        @Override public void close() throws IOException {
            if (closed) return;
            closed = true;
            try { output.close(); } finally { lame.lame_close(flags); }
        }
    }
}
