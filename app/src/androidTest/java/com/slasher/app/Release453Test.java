package com.slasher.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Looper;
import android.os.SystemClock;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.File;
import java.io.RandomAccessFile;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.util.concurrent.atomic.AtomicInteger;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public final class Release453Test {
    @Test public void librarySurvivesInPlaceUpdate() throws Exception {
        String stage = InstrumentationRegistry.getArguments().getString("upgradeStage");
        org.junit.Assume.assumeTrue("seed".equals(stage) || "check".equals(stage));
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        LibraryStore library = new LibraryStore(context, AccountStore.scope(context));
        String key = "youtube:Proof453001";
        long installed = context.getPackageManager().getPackageInfo(context.getPackageName(), 0).getLongVersionCode();
        if ("seed".equals(stage)) {
            assertEquals(452, installed);
            assertTrue(library.mutate("track.upsert", Jsons.of("trackKey", key, "title", "Sentinela 453")).optBoolean("ok"));
            assertTrue(library.mutate("favorite", Jsons.of("trackKey", key, "enabled", true)).optBoolean("ok"));
            assertTrue(library.mutate("collection.create", Jsons.of("id", "release-proof-453",
                    "type", "playlist", "name", "Playlist de verificação")).optBoolean("ok"));
            assertTrue(library.mutate("member.add", Jsons.of("collectionId", "release-proof-453", "trackKey", key)).optBoolean("ok"));
            new ListeningStore(context, AccountStore.scope(context)).append("release-proof-453", key,
                    System.currentTimeMillis(), 30_000, true);
        } else {
            assertEquals(453, installed);
            assertNotNull(library.operations.dao.collection("release-proof-453"));
            assertEquals("Sentinela 453", library.track(key).optString("title"));
            assertTrue(library.track(key).optBoolean("favorite"));
            assertTrue(new ListeningStore(context, AccountStore.scope(context)).tasteWeights().containsKey(key));
        }
    }

    @Test public void sameSizeCorruptCacheNeverBecomesReady() throws Exception {
        try (PlaybackTestRig rig = new PlaybackTestRig(false)) {
            Context context = rig.context;
            File folder = new File(context.getFilesDir(), "app-updates");
            assertTrue(folder.isDirectory() || folder.mkdirs());
            File apk = new File(folder, "Slasher-update.apk");
            SharedPreferences prefs = context.getSharedPreferences("slasher_updates_v1", 0);
            File original = new File(folder, "release453-test-original.apk");
            boolean existed = apk.exists();
            if (existed) assertTrue(apk.renameTo(original));
            String previous = prefs.getString("release", null);
            String feed = prefs.getString("feed", null);
            try {
                byte[] bytes = new byte[4096];
                Files.write(apk.toPath(), bytes);
                String url = "https://example.test/slasher-update.json";
                assertTrue(prefs.edit().putString("feed", url).putString("release",
                        Jsons.of("schema", 1, "packageName", context.getPackageName(),
                                "versionCode", BuildConfig.VERSION_CODE + 1, "versionName", "9.0",
                                "minSdk", 26, "size", bytes.length, "sha256", "a".repeat(64),
                                "apk", "https://example.test/Slasher-9.0.apk").toString()).commit());
                var constructor = AppUpdater.class.getDeclaredConstructor(Context.class);
                constructor.setAccessible(true);
                AppUpdater updater = constructor.newInstance(context);
                assertNotEquals("ready", updater.state().optString("status"));
                PlaybackTestRig.until(() -> "available".equals(updater.state().optString("status")),
                        "invalid cache is available for redownload");
                assertFalse(apk.exists());
            } finally {
                assertTrue(prefs.edit().putString("release", previous).putString("feed", feed).commit());
                apk.delete();
                if (existed) assertTrue(original.renameTo(apk));
            }
        }
    }

    @Test public void truncatedArchiveDoesNotTouchCollection() throws Exception {
        try (PlaybackTestRig rig = new PlaybackTestRig(false)) {
            String scope = rig.profile("zip-validation");
            LibraryStore library = new LibraryStore(rig.context, scope);
            assertTrue(library.mutate("collection.create", Jsons.of("id", "keep",
                    "type", "playlist", "name", "Minha fila")).optBoolean("ok"));
            File zip = File.createTempFile("slasher-test-", ".zip", rig.context.getCacheDir());
            try {
                Uri uri = Uri.fromFile(zip);
                assertTrue(new BackupArchive(rig.context).export(scope, uri, false, null).ok);
                RestoreCoordinator restore = new RestoreCoordinator(rig.context);
                assertTrue(restore.inspect(uri).ok);
                try (RandomAccessFile broken = new RandomAccessFile(zip, "rw")) {
                    broken.setLength(broken.length() / 2);
                }
                assertFalse(restore.inspect(uri).ok);
                assertEquals("Minha fila", new JSONObject(library.operations.dao.collection("keep").payload).optString("name"));
            } finally {
                zip.delete();
            }
        }
    }

    @Test public void interruptedHostedSyncRecoversProfileWithoutDuplicates() throws Exception {
        try (PlaybackTestRig rig = new PlaybackTestRig(false)) {
            String source = rig.profile("sync-source");
            LibraryStore first = new LibraryStore(rig.context, source);
            String track = "youtube:SyncTest001";
            assertTrue(first.mutate("track.upsert", Jsons.of("trackKey", track, "title", "Faixa")).optBoolean("ok"));
            assertTrue(first.mutate("favorite", Jsons.of("trackKey", track, "enabled", true)).optBoolean("ok"));
            assertTrue(first.mutate("collection.create", Jsons.of("id", "sync-list", "type", "playlist",
                    "name", "Minha playlist")).optBoolean("ok"));
            assertTrue(first.mutate("member.add", Jsons.of("collectionId", "sync-list", "trackKey", track)).optBoolean("ok"));
            new ListeningStore(rig.context, source).append("fixture-sync", track, System.currentTimeMillis(), 20_000, true);
            java.util.Map<String, JSONObject> server = new java.util.LinkedHashMap<>();
            AtomicInteger calls = new AtomicInteger();
            HostedLibrary.Exchange exchange = request -> {
                JSONArray sent = request.getJSONArray("operations");
                for (int i = 0; i < sent.length(); i++) {
                    JSONObject operation = sent.getJSONObject(i);
                    server.putIfAbsent(SyncOperation.from(operation).id(), operation);
                }
                if (calls.getAndIncrement() == 0) throw new java.io.IOException("connection interrupted after upload");
                JSONArray received = new JSONArray();
                int index = 0;
                for (JSONObject operation : server.values())
                    if (index++ >= request.getLong("cursor")) received.put(operation);
                return Jsons.of("cursor", server.size(), "operations", received, "more", false, "rejected", 0);
            };
            HostedLibrary firstSync = new HostedLibrary(rig.context, source);
            assertThrows(java.io.IOException.class, () -> firstSync.synchronize(exchange, () -> {}));
            assertEquals("", first.operations.setting("hostedCompletedAt", ""));
            assertTrue(firstSync.synchronize(exchange, () -> {}));
            assertTrue(Long.parseLong(first.operations.setting("hostedCompletedAt", "0")) > 0);
            String recipient = rig.profile("sync-recipient");
            HostedLibrary secondSync = new HostedLibrary(rig.context, recipient);
            assertTrue(secondSync.synchronize(exchange, () -> {}));
            assertTrue(secondSync.synchronize(exchange, () -> {}));
            LibraryStore restored = new LibraryStore(rig.context, recipient);
            assertNotNull(restored.operations.dao.collection("sync-list"));
            assertTrue(restored.track(track).optBoolean("favorite"));
            assertEquals(1, restored.operations.dao.recentListenBuckets("2000-01").size());
            assertTrue(new ListeningStore(rig.context, recipient).tasteWeights().containsKey(track));
        }
    }

    @Test public void measureCrossfadeCallbacksAtRest() throws Exception {
        var args = InstrumentationRegistry.getArguments();
        long sample = Long.parseLong(args.getString("fadeSampleMs", "10000"));
        boolean baseline = "true".equals(args.getString("baseline"));
        try (PlaybackTestRig rig = new PlaybackTestRig()) {
            String scope = rig.profile("fade-idle");
            AudioSettings audio = new AudioSettings(rig.context);
            audio.setCrossfadeSeconds(2);
            JSONObject track = new MediaFileStore(rig.context).index(rig.uri(rig.fixture()));
            new QueueStore(rig.context, scope).replace(new JSONArray().put(track), TrackKeys.canonical(track));
            try (PlaybackClient client = new PlaybackClient(rig.context, scope)) {
                PlaybackTestRig.main(() -> client.connect(value -> {}));
                PlaybackTestRig.until(() -> PlaybackTestRig.value(() -> client.snapshot().optBoolean("connected")), "connected");
                PlaybackTestRig.main(() -> client.command("play", new JSONObject()));
                PlaybackTestRig.until(() -> PlaybackService.nowPlaying().optBoolean("playing"), "fixture playing");
                Field live = PlaybackService.class.getDeclaredField("live");
                Field pulse = PlaybackService.class.getDeclaredField("fadeTicker");
                live.setAccessible(true);
                pulse.setAccessible(true);
                String callback = pulse.get(live.get(null)).getClass().getName() + "@";
                PlaybackTestRig.main(() -> client.command("pause", new JSONObject()));
                PlaybackTestRig.until(() -> !PlaybackService.nowPlaying().optBoolean("playing"), "fixture paused");
                int paused = sample(callback, sample);
                PlaybackTestRig.main(() -> client.command("audio", Jsons.of("crossfadeSeconds", 0)));
                PlaybackTestRig.main(() -> client.command("play", new JSONObject()));
                PlaybackTestRig.until(() -> PlaybackService.nowPlaying().optBoolean("playing")
                        && PlaybackService.nowPlaying().optInt("crossfadeSeconds", -1) == 0, "playing with fade disabled");
                int disabled = sample(callback, sample);
                System.out.println("FADE_CALLBACKS " + sample + " ms paused=" + paused + " disabled=" + disabled);
                if (baseline) {
                    assertTrue(paused > 0 && disabled > 0);
                } else {
                    assertEquals(0, paused);
                    assertEquals(0, disabled);
                }
            } finally {
                audio.setCrossfadeSeconds(2);
            }
        }
    }

    @Test public void measureLocalCommandToAudio() throws Exception {
        try (PlaybackTestRig rig = new PlaybackTestRig()) {
            String scope = rig.profile("local-command-latency");
            new AudioSettings(rig.context).setCrossfadeSeconds(0);
            MediaFileStore media = new MediaFileStore(rig.context);
            JSONArray tracks = new JSONArray();
            for (String id : new String[]{"BenchTrackA", "BenchTrackB"}) {
                JSONObject track = Jsons.of("uri", "https://www.youtube.com/watch?v=" + id,
                        "title", id, "mime", "audio/mpeg", "durationMs", 60_000);
                media.publish(TrackKeys.canonical(track), rig.uri(rig.fixture()), track);
                tracks.put(track);
            }
            QueueStore queues = new QueueStore(rig.context, scope);
            QueueSnapshot initial = queues.replace(tracks, "youtube:BenchTrackA");
            JSONArray entries = queues.window(initial.queueId, 0, 2);
            try (PlaybackClient client = new PlaybackClient(rig.context, scope)) {
                PlaybackTestRig.main(() -> client.connect(value -> {}));
                PlaybackTestRig.until(() -> PlaybackTestRig.value(() -> client.snapshot().optBoolean("connected")), "connected");
                PlaybackTestRig.main(() -> client.command("play", new JSONObject()));
                PlaybackTestRig.until(() -> PlaybackService.nowPlaying().optBoolean("playing"), "fixture playing");
                Field live = PlaybackService.class.getDeclaredField("live");
                Field engineField = PlaybackService.class.getDeclaredField("engine");
                live.setAccessible(true);
                engineField.setAccessible(true);
                PlaybackEngine engine = (PlaybackEngine) engineField.get(live.get(null));
                long[] samples = new long[50];
                for (int i = -5; i < samples.length; i++) {
                    JSONObject target = entries.getJSONObject(Math.floorMod(i, 2));
                    long start = SystemClock.elapsedRealtime();
                    PlaybackTestRig.main(() -> client.command("select", Jsons.of("entryId", target.optString("entryId"))));
                    long deadline = start + 8_000;
                    while (SystemClock.elapsedRealtime() < deadline) {
                        JSONObject now = PlaybackService.nowPlaying();
                        if (target.optString("entryId").equals(now.optString("currentEntryId"))
                                && PlaybackTestRig.value(() -> engine.isAudiblePlayback() && engine.getPosition() >= 10)) break;
                        SystemClock.sleep(5);
                    }
                    long elapsed = SystemClock.elapsedRealtime() - start;
                    assertTrue("local decoder advanced before timeout", elapsed < 8_000);
                    if (i >= 0) samples[i] = elapsed;
                }
                java.util.Arrays.sort(samples);
                System.out.println("LOCAL_COMMAND_TO_POSITION_MS " + java.util.Arrays.toString(samples));
                System.out.println("LOCAL_P95_MS " + samples[47]);
            } finally {
                new AudioSettings(rig.context).setCrossfadeSeconds(2);
            }
        }
    }

    private static int sample(String callback, long duration) {
        AtomicInteger count = new AtomicInteger();
        PlaybackTestRig.main(() -> Looper.getMainLooper().setMessageLogging(line -> {
            if (line.startsWith(">>>>>") && line.contains(callback)) count.incrementAndGet();
        }));
        try {
            SystemClock.sleep(duration);
        } finally {
            PlaybackTestRig.main(() -> Looper.getMainLooper().setMessageLogging(null));
        }
        return count.get();
    }
}
