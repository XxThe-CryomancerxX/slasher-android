// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;

import java.io.File;
import java.io.IOException;
import org.json.JSONArray;
import org.json.JSONObject;

/** Matches only finished, nonempty audio files to their original public video identity. */
final class DownloadedAudio {
    static String source(JSONObject row) {
        if (row == null) return "";
        try { return OnlineTrack.canonicalUri(row.optString("sourcePage")); }
        catch (IllegalArgumentException invalid) { return ""; }
    }

    static File file(JSONObject row, File directory) {
        if (row == null || directory == null || !"completed".equals(row.optString("status"))
                || !row.optString("mime").startsWith("audio/")) return null;
        String name = row.optString("fileName");
        if (name.isEmpty() || name.startsWith(".") || name.contains("/") || name.contains("\\")
                || name.endsWith(".part")) return null;
        try {
            File candidate = new File(directory, name);
            if (!candidate.getCanonicalFile().getParentFile().equals(directory.getCanonicalFile())
                    || !candidate.isFile() || candidate.length() == 0) return null;
            return candidate;
        } catch (IOException unavailable) { return null; }
    }

    static JSONObject find(JSONArray records, File directory, String uri) {
        if (!OnlineTrack.isOnlineUri(uri) || records == null) return null;
        // Newest successful download wins; an unfinished retry cannot mask the previous file.
        for (int i = records.length() - 1; i >= 0; i--) {
            JSONObject row = records.optJSONObject(i);
            if (uri.equals(source(row)) && file(row, directory) != null) return row;
        }
        return null;
    }
}
