// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;

import java.util.ArrayList;

/** Five peaking filters with separate history per PCM channel. Gains use millibels. */
final class EqualizerFilter {
    private static final int[] FREQUENCIES = {60, 230, 910, 3600, 14000};
    private static final double Q = 0.9;
    static final int MAX_LEVEL = 1200;

    private final Band[] bands;
    private final double headroom;

    static int bandCount() { return FREQUENCIES.length; }
    static int frequency(int index) { return FREQUENCIES[index]; }
    static int clamp(int gain) { return Math.max(-MAX_LEVEL, Math.min(MAX_LEVEL, gain)); }

    EqualizerFilter(int sampleRate, int channels, int[] levels) {
        ArrayList<Band> enabled = new ArrayList<>();
        boolean boost = false;
        for (int i = 0; i < FREQUENCIES.length; i++) {
            int level = clamp(levels[i]);
            if (level == 0 || FREQUENCIES[i] >= sampleRate * 0.49) continue;
            enabled.add(new Band(FREQUENCIES[i], sampleRate, channels, level));
            boost |= level > 0;
        }
        bands = enabled.toArray(new Band[0]);
        headroom = boost ? 1 / peakGain(sampleRate) : 1;
    }

    double apply(double sample, int channel) {
        double next = sample * headroom;
        for (Band band : bands) next = band.apply(next, channel);
        return next;
    }

    private double peakGain(int sampleRate) {
        double maximum = 1;
        double ratio = Math.pow(sampleRate / 40.0, 1 / 64.0);
        double frequency = 20;
        for (int i = 0; i <= 64; i++, frequency *= ratio) {
            maximum = Math.max(maximum, gainSquared(frequency, sampleRate));
        }
        for (int center : FREQUENCIES) {
            if (center < sampleRate / 2) maximum = Math.max(maximum, gainSquared(center, sampleRate));
        }
        return Math.sqrt(maximum);
    }

    private double gainSquared(double frequency, int sampleRate) {
        double theta = -2 * Math.PI * frequency / sampleRate;
        double cos = Math.cos(theta), sin = Math.sin(theta);
        double cos2 = Math.cos(2 * theta), sin2 = Math.sin(2 * theta);
        double response = 1;
        for (Band band : bands) {
            double realNum = band.b0 + band.b1 * cos + band.b2 * cos2;
            double imaginaryNum = band.b1 * sin + band.b2 * sin2;
            double realDen = 1 + band.a1 * cos + band.a2 * cos2;
            double imaginaryDen = band.a1 * sin + band.a2 * sin2;
            response *= (realNum * realNum + imaginaryNum * imaginaryNum)
                    / (realDen * realDen + imaginaryDen * imaginaryDen);
        }
        return response;
    }

    private static final class Band {
        private final double b0, b1, b2, a1, a2;
        private final double[] z1, z2;

        Band(int frequency, int sampleRate, int channels, int gain) {
            double theta = 2 * Math.PI * frequency / sampleRate;
            double amplitude = Math.pow(10, gain / 4000.0);
            double alpha = Math.sin(theta) / (2 * Q);
            double a0 = 1 + alpha / amplitude;
            b0 = (1 + alpha * amplitude) / a0;
            b1 = a1 = -2 * Math.cos(theta) / a0;
            b2 = (1 - alpha * amplitude) / a0;
            a2 = (1 - alpha / amplitude) / a0;
            z1 = new double[channels];
            z2 = new double[channels];
        }

        double apply(double input, int channel) {
            double output = b0 * input + z1[channel];
            z1[channel] = b1 * input - a1 * output + z2[channel];
            z2[channel] = b2 * input - a2 * output;
            return output;
        }
    }
}
