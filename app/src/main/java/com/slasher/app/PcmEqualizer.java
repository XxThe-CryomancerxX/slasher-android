// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;

import androidx.annotation.OptIn;
import androidx.media3.common.C;
import androidx.media3.common.audio.BaseAudioProcessor;
import androidx.media3.common.util.UnstableApi;
import java.nio.ByteBuffer;
import java.util.Arrays;

/** Applies Slasher's EQ to decoded music while leaving disabled PCM bit-for-bit intact. */
@OptIn(markerClass = UnstableApi.class)
final class PcmEqualizer extends BaseAudioProcessor {
    private static final int[] FLAT = new int[EqualizerFilter.bandCount()];
    private volatile int[] requested = FLAT;
    private int[] applied;
    private EqualizerFilter filter, previous;
    private int transitionFrames, fadeFrames;

    void setCurve(boolean enabled, int[] gains) {
        int[] next = enabled ? gains : FLAT;
        if (!Arrays.equals(requested, next)) requested = next.clone();
    }

    @Override protected AudioFormat onConfigure(AudioFormat format) throws UnhandledAudioFormatException {
        if (format.encoding != C.ENCODING_PCM_16BIT) throw new UnhandledAudioFormatException(format);
        return format;
    }

    @Override protected void onFlush(StreamMetadata metadata) {
        applied = null;
        filter = previous = null;
        transitionFrames = 0;
        fadeFrames = Math.max(1, inputAudioFormat.sampleRate / 100);
    }

    @Override public void queueInput(ByteBuffer input) {
        // Media3 may probe the processor with its shared empty buffer before PCM arrives.
        if (!input.hasRemaining()) return;
        ByteBuffer output = replaceOutputBuffer(input.remaining());
        int[] next = requested;
        if (applied != next) {
            previous = filter;
            filter = Arrays.equals(next, FLAT) ? null
                    : new EqualizerFilter(inputAudioFormat.sampleRate, inputAudioFormat.channelCount, next);
            transitionFrames = applied == null ? 0 : fadeFrames;
            applied = next;
        }
        while (input.remaining() >= inputAudioFormat.bytesPerFrame && (filter != null || transitionFrames > 0)) {
            double ready = transitionFrames > 0 ? 1 - transitionFrames / (double) fadeFrames : 1;
            for (int channel = 0; channel < inputAudioFormat.channelCount; channel++) {
                short sample = input.getShort();
                double value = filter == null ? sample : filter.apply(sample, channel);
                if (transitionFrames > 0) {
                    double before = previous == null ? sample : previous.apply(sample, channel);
                    value = before + (value - before) * ready;
                }
                output.putShort((short) Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, Math.round(value))));
            }
            if (transitionFrames > 0 && --transitionFrames == 0) previous = null;
        }
        output.put(input);
        output.flip();
    }
}
