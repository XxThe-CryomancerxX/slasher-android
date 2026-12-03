package com.slasher.app;

/** Containers Slasher can publish as complete media files. */
final class MediaFileFormat {
    private MediaFileFormat() {}

    static String extension(String mime) {
        switch (mime) {
            case "audio/mpeg": return "mp3";
            case "video/mp4": return "mp4";
            case "video/webm": return "webm";
            case "video/x-matroska": return "mkv";
            case "video/quicktime": return "mov";
            case "video/3gpp": return "3gp";
            default: return "";
        }
    }
}
