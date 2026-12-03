// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;

import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

/** Reads bounded unsynchronized lyrics from common ID3v2 tags on local audio. */
final class EmbeddedLyrics {
    private static final int MAX_TAG_BYTES = 8 * 1024 * 1024;

    private EmbeddedLyrics() {}

    static String read(InputStream input) throws IOException {
        DataInputStream stream = new DataInputStream(input);
        byte[] header = new byte[10];
        try {
            stream.readFully(header);
            if (header[0] != 'I' || header[1] != 'D' || header[2] != '3') return "";
            int version = header[3];
            if (version < 2 || version > 4 || (header[5] & 0x80) != 0) return "";
            int remaining = size(header, 6, 4, true);
            if (remaining <= 0 || remaining > MAX_TAG_BYTES) return "";
            if ((header[5] & 0x40) != 0) {
                if (version == 2 || remaining < 4) return "";
                byte[] extended = new byte[4];
                stream.readFully(extended);
                int bytes = size(extended, 0, 4, version == 4);
                if (version == 4) bytes -= 4;
                if (bytes < 0 || bytes > remaining - 4 || stream.skipBytes(bytes) != bytes) return "";
                remaining -= 4 + bytes;
            }
            return frames(stream, version, remaining);
        } catch (EOFException truncated) {
            return "";
        }
    }

    private static String frames(DataInputStream stream, int version, int remaining) throws IOException {
        int nameBytes = version == 2 ? 3 : 4;
        byte[] header = new byte[version == 2 ? 6 : 10];
        while (remaining >= header.length) {
            stream.readFully(header);
            if (header[0] == 0) return "";
            int bytes = size(header, nameBytes, nameBytes, version == 4);
            remaining -= header.length;
            if (bytes <= 0 || bytes > remaining) return "";
            boolean supported = version == 2 || header[9] == 0;
            String name = new String(header, 0, nameBytes, StandardCharsets.US_ASCII);
            if (supported && ("USLT".equals(name) || "ULT".equals(name))
                    && bytes <= LyricsDocument.MAX_BYTES + 1024) {
                byte[] frame = new byte[bytes];
                stream.readFully(frame);
                String text = decode(frame);
                if (!text.isEmpty()) return text;
            } else if (stream.skipBytes(bytes) != bytes) {
                return "";
            }
            remaining -= bytes;
        }
        return "";
    }

    private static int size(byte[] data, int start, int length, boolean synchsafe) {
        long value = 0;
        for (int i = start; i < start + length; i++) {
            int next = data[i] & 0xff;
            if (synchsafe && next > 127) return -1;
            value = (value << (synchsafe ? 7 : 8)) | next;
        }
        return value > Integer.MAX_VALUE ? -1 : (int) value;
    }

    private static String decode(byte[] frame) {
        if (frame.length < 5) return "";
        Charset encoding;
        switch (frame[0]) {
            case 0: encoding = StandardCharsets.ISO_8859_1; break;
            case 1: encoding = StandardCharsets.UTF_16; break;
            case 2: encoding = StandardCharsets.UTF_16BE; break;
            case 3: encoding = StandardCharsets.UTF_8; break;
            default: return "";
        }
        boolean wide = frame[0] == 1 || frame[0] == 2;
        int width = wide ? 2 : 1;
        int end = 4; // Skip the encoding byte and the three-letter language code.
        while (end + width <= frame.length && !terminator(frame, end, wide)) end += width;
        int start = end + width;
        if (start >= frame.length) return "";

        // Some files omit the second BOM. Reuse the description's byte order in that case.
        if (frame[0] == 1 && !littleEndianBom(frame, start) && !bigEndianBom(frame, start)
                && littleEndianBom(frame, 4)) encoding = StandardCharsets.UTF_16LE;
        end = frame.length;
        while (end - width >= start && terminator(frame, end - width, wide)) end -= width;
        String text = new String(frame, start, end - start, encoding);
        try {
            return LyricsDocument.parse(text).plainLyrics;
        } catch (IllegalArgumentException invalid) {
            return "";
        }
    }

    private static boolean terminator(byte[] bytes, int at, boolean wide) {
        return bytes[at] == 0 && (!wide || bytes[at + 1] == 0);
    }

    private static boolean littleEndianBom(byte[] bytes, int at) {
        return at + 1 < bytes.length && (bytes[at] & 0xff) == 0xff && (bytes[at + 1] & 0xff) == 0xfe;
    }

    private static boolean bigEndianBom(byte[] bytes, int at) {
        return at + 1 < bytes.length && (bytes[at] & 0xff) == 0xfe && (bytes[at + 1] & 0xff) == 0xff;
    }
}
