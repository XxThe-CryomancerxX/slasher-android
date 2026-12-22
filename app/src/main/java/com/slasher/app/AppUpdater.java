package com.slasher.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.os.Build;
import android.os.SystemClock;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import org.json.JSONObject;

/** A single device-wide download, independent of activities and music accounts. */
final class AppUpdater {
    private static final long CHECK_INTERVAL = 6 * 60 * 60_000L;
    private static final int MAX_MANIFEST = 32 * 1024;
    private static AppUpdater singleton;

    static synchronized AppUpdater get(Context context) {
        if (singleton == null) singleton = new AppUpdater(context.getApplicationContext());
        return singleton;
    }

    private final PackageManager packages;
    private final String packageName;
    private final SharedPreferences prefs;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final File apk, partial;
    private String feed, status = "idle", error = "";
    private UpdateRelease release;
    private long downloaded;
    private long retryAfter;
    private boolean busy;

    private AppUpdater(Context context) {
        packages = context.getPackageManager();
        packageName = context.getPackageName();
        prefs = context.getSharedPreferences("slasher_updates_v1", Context.MODE_PRIVATE);
        File folder = new File(context.getFilesDir(), "app-updates");
        apk = new File(folder, "Slasher-update.apk");
        partial = new File(folder, "download.part.apk");
        feed = prefs.getString("feed", BuildConfig.UPDATE_FEED);
        String raw = prefs.getString("release", "");
        if (!feed.isEmpty() && !raw.isEmpty()) try {
            UpdateRelease saved = UpdateRelease.parse(raw, UpdateRelease.https(feed), packageName);
            if (saved.newerThan(BuildConfig.VERSION_CODE, Build.VERSION.SDK_INT)) {
                release = saved;
                status = "available";
                if (apk.isFile()) verifyCachedAsync(saved);
            }
        } catch (IllegalArgumentException ignored) {}
    }

    synchronized JSONObject state() {
        return Jsons.of("feed", feed, "status", status, "error", error, "downloaded", downloaded,
                "currentVersion", BuildConfig.VERSION_NAME, "release", release == null ? JSONObject.NULL : release.state());
    }

    synchronized JSONObject configure(String url) {
        if (busy) return Jsons.of("ok", false, "error", "Aguarde a operação atual.");
        String next;
        try {
            next = url == null || url.trim().isEmpty() ? BuildConfig.UPDATE_FEED : UpdateRelease.https(url).toString();
        } catch (IllegalArgumentException badUrl) {
            return Jsons.of("ok", false, "error", "Informe um endereço HTTPS válido.");
        }
        if (next.equals(feed)) return Jsons.of("ok", true);
        if (!prefs.edit().putString("feed", next).remove("release").remove("checkedAt").commit())
            return Jsons.of("ok", false, "error", "Não foi possível salvar o endereço.");
        feed = next; release = null; downloaded = 0; retryAfter = 0; error = ""; status = "idle";
        apk.delete(); partial.delete();
        return Jsons.of("ok", true);
    }

    synchronized Future<?> check(Context app, boolean manual) {
        if (busy || feed.isEmpty()) return null;
        if (!manual && SystemClock.elapsedRealtime() < retryAfter) return null;
        long age = System.currentTimeMillis() - prefs.getLong("checkedAt", 0);
        if (!manual && age >= 0 && age < CHECK_INTERVAL) {
            if (officialFeed() && release != null) notifyRelease(app, release);
            return null;
        }
        URI address = UpdateRelease.https(feed);
        busy = true; status = "checking"; error = "";
        return worker.submit(() -> {
            try {
                String raw = loadManifest(address);
                UpdateRelease answer = UpdateRelease.parse(raw, address, packageName);
                boolean keep = answer.newerThan(BuildConfig.VERSION_CODE, Build.VERSION.SDK_INT) && verifyCached(answer);
                synchronized (this) {
                    retryAfter = 0;
                    if (!keep) apk.delete();
                    downloaded = keep ? answer.size : 0;
                    if (answer.code <= BuildConfig.VERSION_CODE) { release = null; status = "current"; }
                    else if (answer.minSdk > Build.VERSION.SDK_INT) { release = null; status = "incompatible"; }
                    else { release = answer; status = keep ? "ready" : "available"; }
                    SharedPreferences.Editor saved = prefs.edit().putLong("checkedAt", System.currentTimeMillis());
                    if (release == null) saved.remove("release"); else saved.putString("release", raw);
                    saved.apply();
                }
                if (officialFeed()) notifyRelease(app, answer);
            } catch (Exception unavailable) {
                boolean verified = release != null && verifyCached(release);
                synchronized (this) {
                    retryAfter = SystemClock.elapsedRealtime() + 15 * 60_000L;
                    status = release == null ? "error" : verified ? "ready" : "available";
                    error = "Não foi possível consultar as atualizações. Confira a conexão e tente novamente.";
                }
            } finally { synchronized (this) { busy = false; } }
        });
    }

    private boolean officialFeed() {
        return feed.equals(UpdateNotifications.RELEASES + "/latest/download/slasher-update.json");
    }

    private static void notifyRelease(Context app, UpdateRelease answer) {
        try {
            if (answer.newerThan(BuildConfig.VERSION_CODE, Build.VERSION.SDK_INT)) UpdateNotifications.post(app, answer);
            else UpdateNotifications.clear(app);
        } catch (RuntimeException unavailable) {
            // Release checking still works if the system notification service is unavailable.
        }
    }

    synchronized void download() {
        if (busy || release == null || "ready".equals(status)) return;
        UpdateRelease target = release;
        busy = true; status = "downloading"; error = ""; downloaded = 0;
        worker.execute(() -> {
            try {
                if (!apk.getParentFile().isDirectory() && !apk.getParentFile().mkdirs()) throw new IOException();
                transfer(target);
                synchronized (this) { status = "verifying"; }
                verifyPackage(partial, target);
                if (!partial.renameTo(apk)) throw new IOException();
                synchronized (this) { status = "ready"; }
            } catch (Exception failure) {
                partial.delete();
                synchronized (this) { status = "available"; error = "O download falhou ou o APK não pôde ser verificado."; }
            } finally { synchronized (this) { busy = false; } }
        });
    }

    synchronized void verifyForInstall(java.util.function.Consumer<File> result) {
        if (busy || !"ready".equals(status) || release == null) return;
        UpdateRelease target = release;
        busy = true; status = "verifying"; error = "";
        worker.execute(() -> {
            try {
                verifyCachedFile(target);
                result.accept(apk);
                synchronized (this) { status = "ready"; }
            } catch (Exception failure) {
                apk.delete();
                synchronized (this) { status = "available"; error = "O APK salvo está inválido. Baixe a atualização novamente."; }
            } finally { synchronized (this) { busy = false; } }
        });
    }

    private synchronized void verifyCachedAsync(UpdateRelease target) {
        busy = true;
        status = "verifying";
        worker.execute(() -> {
            boolean valid = verifyCached(target);
            synchronized (this) {
                downloaded = valid ? target.size : 0;
                status = valid ? "ready" : "available";
                if (!valid) error = "O APK salvo está inválido. Baixe a atualização novamente.";
                busy = false;
            }
        });
    }

    private boolean verifyCached(UpdateRelease target) {
        if (!apk.isFile()) return false;
        try {
            verifyCachedFile(target);
            return true;
        } catch (Exception invalid) {
            apk.delete();
            return false;
        }
    }

    private void verifyCachedFile(UpdateRelease target) throws Exception {
        if (apk.length() != target.size) throw new IOException("Invalid APK size");
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream input = new FileInputStream(apk)) {
            byte[] buffer = new byte[65536];
            for (int count; (count = input.read(buffer)) != -1;) digest.update(buffer, 0, count);
        }
        if (!target.sha256.equals(Jsons.hex(digest.digest()))) throw new IOException("Invalid APK checksum");
        verifyPackage(apk, target);
    }

    void verifyPackage(File file, UpdateRelease target) throws Exception {
        int flags = Build.VERSION.SDK_INT >= 28 ? PackageManager.GET_SIGNING_CERTIFICATES : PackageManager.GET_SIGNATURES;
        PackageInfo update = packages.getPackageArchiveInfo(file.toString(), flags);
        PackageInfo current = packages.getPackageInfo(packageName, flags);
        if (update == null || !packageName.equals(update.packageName) || version(update) != target.code
                || version(update) <= version(current) || !target.name.equals(update.versionName))
            throw new IOException("Invalid package or version");
        Set<Signature> installed = signers(current), candidate = signers(update);
        if (installed.isEmpty() || !installed.equals(candidate)) throw new IOException("Invalid APK signer");
    }

    private static long version(PackageInfo info) {
        return Build.VERSION.SDK_INT >= 28 ? info.getLongVersionCode() : info.versionCode;
    }

    private static Set<Signature> signers(PackageInfo info) {
        Signature[] list = Build.VERSION.SDK_INT >= 28
                ? info.signingInfo == null ? null : info.signingInfo.getApkContentsSigners() : info.signatures;
        return list == null ? new HashSet<>() : new HashSet<>(java.util.Arrays.asList(list));
    }

    private static String loadManifest(URI address) throws IOException {
        HttpURLConnection connection = open(address);
        long deadline = SystemClock.elapsedRealtime() + 30_000L;
        try (InputStream in = connection.getInputStream(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[4096];
            for (int count; (count = in.read(buffer)) != -1;) {
                if (out.size() + count > MAX_MANIFEST || SystemClock.elapsedRealtime() > deadline) throw new IOException();
                out.write(buffer, 0, count);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } finally { connection.disconnect(); }
    }

    private void transfer(UpdateRelease target) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        HttpURLConnection connection = open(target.url);
        long received = 0, deadline = SystemClock.elapsedRealtime() + 15 * 60_000L;
        try (InputStream input = connection.getInputStream(); FileOutputStream output = new FileOutputStream(partial)) {
            byte[] buffer = new byte[65536];
            for (int count; (count = input.read(buffer)) != -1;) {
                received += count;
                if (received > target.size || SystemClock.elapsedRealtime() > deadline) throw new IOException();
                output.write(buffer, 0, count); digest.update(buffer, 0, count);
                synchronized (this) { downloaded = received; }
            }
            output.getFD().sync();
        } finally { connection.disconnect(); }
        if (received != target.size || !target.sha256.equals(Jsons.hex(digest.digest()))) throw new IOException();
    }

    private static HttpURLConnection open(URI address) throws IOException {
        for (int redirects = 0; redirects <= 5; redirects++) {
            HttpURLConnection connection = (HttpURLConnection) address.toURL().openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(9000); connection.setReadTimeout(12000);
            connection.setRequestProperty("User-Agent", "Slasher/" + BuildConfig.VERSION_NAME);
            connection.setRequestProperty("Accept-Encoding", "identity");
            boolean accepted = false;
            try {
                int status = connection.getResponseCode();
                if (status == 200) { accepted = true; return connection; }
                String location = connection.getHeaderField("Location");
                if ((status != 301 && status != 302 && status != 303 && status != 307 && status != 308)
                        || location == null) throw new IOException("Update server HTTP " + status);
                address = UpdateRelease.https(address.resolve(location).toString());
            } finally { if (!accepted) connection.disconnect(); }
        }
        throw new IOException("Too many redirects");
    }
}
