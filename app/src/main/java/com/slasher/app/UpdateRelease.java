package com.slasher.app;

import java.net.URI;
import org.json.JSONObject;

/** The release feed describes an APK. It grants no authority to install it. */
final class UpdateRelease {
    static final long MAX_BYTES = 256L * 1024 * 1024;
    final String name, sha256, notes;
    final long code, size, minSdk;
    final URI url;

    static UpdateRelease parse(String raw, URI feed, String packageName) {
        JSONObject record = Jsons.object(raw);
        if (integer(record, "schema", 1) != 1 || !packageName.equals(record.optString("packageName")))
            throw new IllegalArgumentException("O catálogo não é do Slasher.");
        return new UpdateRelease(record, feed);
    }

    private UpdateRelease(JSONObject record, URI feed) {
        code = integer(record, "versionCode", Integer.MAX_VALUE);
        size = integer(record, "size", MAX_BYTES);
        minSdk = integer(record, "minSdk", 1000);
        name = record.optString("versionName");
        sha256 = record.optString("sha256");
        notes = record.optString("notes");
        String link = record.optString("apk");
        if (!name.matches("[0-9A-Za-z][0-9A-Za-z._+-]{0,47}") || !sha256.matches("[0-9a-f]{64}")
                || link.trim().isEmpty() || notes.length() > 4000)
            throw new IllegalArgumentException("Os dados da versão estão incompletos.");
        url = https(feed.resolve(link).toString());
    }

    boolean newerThan(long currentCode, int sdk) { return code > currentCode && minSdk <= sdk; }

    JSONObject state() { return Jsons.of("versionName", name, "versionCode", code, "size", size, "notes", notes); }

    static URI https(String raw) {
        if (raw == null || raw.length() > 4096) throw new IllegalArgumentException("Use um endereço HTTPS válido.");
        URI address = URI.create(raw.trim());
        if (!"https".equalsIgnoreCase(address.getScheme()) || address.getHost() == null
                || address.getRawUserInfo() != null || address.getRawFragment() != null
                || address.getPort() == 0 || address.getPort() > 65535)
            throw new IllegalArgumentException("Use um endereço HTTPS válido.");
        return address;
    }

    private static long integer(JSONObject value, String key, long max) {
        Object raw = value.opt(key);
        if (!(raw instanceof Integer || raw instanceof Long) || ((Number) raw).longValue() < 1
                || ((Number) raw).longValue() > max)
            throw new IllegalArgumentException("Versão de atualização inválida.");
        return ((Number) raw).longValue();
    }
}
