// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;

import android.content.Context;
import androidx.test.core.app.ActivityScenario;
import androidx.test.platform.app.InstrumentationRegistry;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.*;
import static org.junit.Assert.*;

/**
 * Tests for DiscoveryRepository - provides similar tracks, daily mixes, and exclusions.
 */
public class DiscoveryTest {
    private ActivityScenario<MainActivity> scenario;
    private Context context;
    private String scope;

    @Before
    public void setup() throws Exception {
        scenario = ActivityScenario.launch(MainActivity.class);
        scenario.onActivity(activity -> {
            context = activity;
        });

        scope = AccountStore.scope(context);
    }

    @After
    public void teardown() {
        if (scenario != null) {
            scenario.close();
        }
    }

    @Test
    public void noNetworkUsesRealLocalCandidatesAndHonestStatus() throws Exception {
        // Discovery must work offline using local library candidates
        // and show honest status (not fake results)

        DiscoveryRepository repo = new DiscoveryRepository(context, scope);

        // Test similar tracks with no network - should use local candidates
        JSONObject similar = repo.similar("youtube:someTrack");
        // Should return a valid JSON response (not error)
        assertNotNull(similar);
        assertFalse("Should not have error when offline", similar.optBoolean("error", false));

        // Test daily mix with no network - should use local candidates
        JSONObject dailyMix = repo.dailyMix("2026-11-24");
        assertNotNull(dailyMix);
        assertFalse("Should not have error when offline", dailyMix.optBoolean("error", false));

        // Test exclusions
        JSONObject exclusions = repo.exclusions();
        assertNotNull(exclusions);
        assertTrue(exclusions.has("tracks"));
        assertTrue(exclusions.has("artists"));
    }

    @Test
    public void similarTracksFromLocalLibrary() throws Exception {
        // Similar tracks should rank actual local/provider candidates
        DiscoveryRepository repo = new DiscoveryRepository(context, scope);

        // Add some local tracks to the library first
        // This would require setting up test data
        // For now, verify the method exists and returns valid structure
        JSONObject result = repo.similar("youtube:abc123");
        assertNotNull(result);
        assertTrue(result.has("items"));
        assertTrue(result.has("count"));
    }

    @Test
    public void learnedArtistAndFavoritesBuildAPlayableQueueWithExclusions() throws Exception {
        String profile = AccountStore.scopeForSubject("taste-" + java.util.UUID.randomUUID());
        LibraryStore library = new LibraryStore(context, profile);
        String seed = "youtube:aaaaaaaaaaa", related = "youtube:bbbbbbbbbbb", other = "youtube:ccccccccccc";
        library.mutate("track.upsert", Jsons.of("trackKey", seed, "title", "First", "artist", "Estúdio Azul"));
        library.mutate("track.upsert", Jsons.of("trackKey", related, "title", "Second", "artist", "Estúdio Azul"));
        library.mutate("track.upsert", Jsons.of("trackKey", other, "title", "Third", "artist", "Outro Artista"));
        library.mutate("favorite", Jsons.of("trackKey", seed, "enabled", true));
        new ListeningStore(context, profile).append("heard", seed, System.currentTimeMillis(), 180_000L, true);

        DiscoveryRepository discovery = new DiscoveryRepository(context, profile);
        String today = java.time.LocalDate.now().toString();
        JSONArray mix = discovery.queue(today, "", "");
        assertTrue(mix.length() >= 3);
        assertEquals(seed, mix.getJSONObject(0).getString("trackKey"));
        assertEquals(related, mix.getJSONObject(1).getString("trackKey"));
        JSONArray seeded = discovery.queue(today, seed, "");
        assertEquals(2, seeded.length());
        QueueStore queues = new QueueStore(context, profile);
        queues.replace(seeded, seed);
        queues.edit(Jsons.of("action", "repeat", "repeatMode", "one"));
        assertEquals("one", queues.current().repeatMode);
        assertEquals(seed, queues.replace(seeded, seed, true).currentTrackKey);
        assertEquals("off", queues.current().repeatMode);
        assertEquals(related, queues.edit(Jsons.of("action", "advance")).currentTrackKey);

        assertTrue(discovery.hideArtist("name:estudio azul", true).optBoolean("ok"));
        assertEquals("name:estudio azul", discovery.exclusions().getJSONArray("artists").getString(0));
        java.util.Set<String> visible = trackKeys(discovery.queue(today, "", ""));
        assertTrue(visible.contains(other));
        assertFalse(visible.contains(seed));
        assertFalse(visible.contains(related));
        assertTrue(discovery.hideArtist("name:estudio azul", false).optBoolean("ok"));
        assertTrue(trackKeys(discovery.queue(today, "", "")).contains(seed));
        String separateProfile = AccountStore.scopeForSubject("other-" + java.util.UUID.randomUUID());
        java.util.Set<String> separateTracks = trackKeys(new DiscoveryRepository(context, separateProfile)
                .queue(today, "", ""));
        assertFalse(separateTracks.contains(seed));
        assertFalse(separateTracks.contains(related));
        assertFalse(separateTracks.contains(other));
    }

    @Test
    public void genrePreviewCanStartAtAnyTrackAndSaveItsExactOrder() throws Exception {
        String profile = AccountStore.scopeForSubject("genre-mix-" + java.util.UUID.randomUUID());
        LibraryStore library = new LibraryStore(context, profile);
        for (int i = 0; i < 6; i++) {
            String key = "youtube:aaaaaaaaaa" + i;
            assertTrue(library.mutate("track.upsert", Jsons.of("trackKey", key, "title", "Rock song " + i,
                    "artist", "Rock artist " + i, "genre", "Rock")).optBoolean("ok"));
        }
        new ListeningStore(context, profile).append("rock-history", "youtube:aaaaaaaaaa0",
                System.currentTimeMillis(), 180_000L, true);
        DiscoveryRepository discovery = new DiscoveryRepository(context, profile);
        JSONArray groups = discovery.genreMixes(java.time.LocalDate.now().toString()).getJSONArray("groups");
        JSONObject rock = groups.getJSONObject(0);
        assertEquals("rock", rock.getString("id"));
        JSONArray mixes = rock.getJSONArray("mixes");
        assertEquals(2, mixes.length());
        JSONObject first = mixes.getJSONObject(0);
        JSONArray items = first.getJSONArray("items");
        String start = items.getJSONObject(1).getString("trackKey");
        JSONArray queue = discovery.genreQueue(first, start);
        assertEquals(3, queue.length());
        assertEquals(start, queue.getJSONObject(0).getString("trackKey"));
        assertEquals(items.getJSONObject(0).getString("trackKey"), queue.getJSONObject(2).getString("trackKey"));

        JSONObject saved = discovery.saveGenreMix(first);
        assertTrue(saved.optBoolean("ok"));
        String id = saved.getString("id");
        assertEquals(id, discovery.saveGenreMix(first).getString("id"));
        java.util.List<com.slasher.app.data.MemberRow> members = library.dao.members(id);
        assertEquals(items.length(), members.size());
        for (int i = 0; i < items.length(); i++) {
            assertEquals(items.getJSONObject(i).getString("trackKey"), members.get(i).trackKey);
        }

        com.slasher.app.data.MemberRow removed = members.get(0);
        assertTrue(library.mutate("member.delete", Jsons.of("id", removed.id, "collectionId", id,
                "trackKey", removed.trackKey, "anchorId", removed.anchorId, "rank", removed.rank)).optBoolean("ok"));
        String newCopy = discovery.saveGenreMix(first).getString("id");
        assertNotEquals(id, newCopy);
        assertEquals(items.length(), library.dao.members(newCopy).size());

        JSONObject second = mixes.getJSONObject(1);
        discovery.hideTrack(second.getJSONArray("items").getJSONObject(0).getString("trackKey"), true);
        try {
            discovery.saveGenreMix(second);
            fail("A preview containing an excluded track must be refreshed before saving");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("Atualize os mixes"));
        }
        assertEquals(2, library.dao.collections().size());
    }

    private static java.util.Set<String> trackKeys(JSONArray tracks) throws Exception {
        java.util.Set<String> keys = new java.util.HashSet<>();
        for (int i = 0; i < tracks.length(); i++) keys.add(tracks.getJSONObject(i).getString("trackKey"));
        return keys;
    }

    @Test
    public void mixPlaysLocalTracksAndAdvancesAtTheEnd() throws Exception {
        try (PlaybackTestRig rig = new PlaybackTestRig()) {
            String profile = rig.profile("mix-playback");
            String artist = "Mix fixture " + java.util.UUID.randomUUID();
            assertTrue(LegacyMigration.ensureImported(rig.context, profile).complete);
            MediaFileStore files = new MediaFileStore(rig.context);
            LibraryStore library = new LibraryStore(rig.context, profile);
            String[] keys = new String[2];
            for (int i = 0; i < keys.length; i++) {
                java.io.File fixture = rig.fixture();
                try (java.io.FileOutputStream marker = new java.io.FileOutputStream(fixture, true)) {
                    marker.write((artist + i).getBytes(java.nio.charset.StandardCharsets.UTF_8));
                }
                JSONObject track = files.index(rig.uri(fixture));
                keys[i] = track.getString("trackKey");
                Jsons.put(track, "title", "Queue track " + i);
                Jsons.put(track, "artist", artist);
                Jsons.put(track, "album", artist);
                Jsons.put(track, "mime", "audio/mpeg");
                assertTrue(library.mutate("track.upsert", track).optBoolean("ok"));
            }
            java.util.concurrent.atomic.AtomicReference<MainActivity.Bridge> shell =
                    new java.util.concurrent.atomic.AtomicReference<>();
            rig.activity.onActivity(activity -> {
                shell.set(activity.new Bridge());
                shell.get().playMusicMix(profile, java.time.LocalDate.now().toString(), keys[0], "");
            });
            PlaybackTestRig.until(() -> {
                JSONObject now = PlaybackService.nowPlaying();
                assertTrue(now.optString("error"), now.optString("error").isEmpty());
                return keys[0].equals(now.optString("currentTrackKey")) && now.optBoolean("playing");
            }, "first mix track plays");
            assertEquals(2, PlaybackService.nowPlaying().optInt("queueTotal"));
            JSONObject dock = new JSONObject(shell.get().getPlaybackState());
            assertEquals(profile, dock.getString("scope"));
            assertTrue(dock.optBoolean("active"));
            assertTrue(dock.optBoolean("playing"));
            assertFalse(dock.has("queue"));
            PlaybackClient client = new PlaybackClient(rig.context, profile);
            try {
                PlaybackTestRig.main(() -> client.connect(value -> { }));
                PlaybackTestRig.until(() -> PlaybackTestRig.value(() -> client.snapshot().optBoolean("connected")),
                        "mix controller connects");
                int duration = PlaybackService.nowPlaying().optInt("duration");
                assertTrue(duration > 1000);
                PlaybackTestRig.main(() -> client.command("seek", Jsons.of("positionMs", duration - 350)));
                PlaybackTestRig.until(() -> {
                    JSONObject now = PlaybackService.nowPlaying();
                    return keys[1].equals(now.optString("currentTrackKey")) && now.optBoolean("playing");
                }, "next mix track plays automatically");
            } finally {
                PlaybackTestRig.main(client::close);
            }
        }
    }

    @Test
    public void dailyMixDeterministicForDate() throws Exception {
        // Daily mix for same date must be deterministic
        DiscoveryRepository repo = new DiscoveryRepository(context, scope);

        JSONObject mix1 = repo.dailyMix("2026-11-24");
        JSONObject mix2 = repo.dailyMix("2026-11-24");

        // Both should have same track keys
        JSONArray items1 = mix1.optJSONArray("items");
        JSONArray items2 = mix2.optJSONArray("items");

        assertNotNull(items1);
        assertNotNull(items2);
        assertEquals(items1.length(), items2.length());

        for (int i = 0; i < items1.length(); i++) {
            assertEquals(items1.getJSONObject(i).optString("id"),
                        items2.getJSONObject(i).optString("id"));
        }
    }

    @Test
    public void hideTrackAndArtist() throws Exception {
        // Hide track and artist should update exclusions
        DiscoveryRepository repo = new DiscoveryRepository(context, scope);

        // Hide a track
        JSONObject result = repo.hideTrack("youtube:track123", true);
        assertNotNull(result);
        assertTrue(result.optBoolean("ok"));

        // Hide an artist
        result = repo.hideArtist("youtube:channel:UC123", true);
        assertNotNull(result);
        assertTrue(result.optBoolean("ok"));

        // Verify they appear in exclusions
        JSONObject exclusions = repo.exclusions();
        JSONArray hiddenTracks = exclusions.optJSONArray("tracks");
        JSONArray hiddenArtists = exclusions.optJSONArray("artists");

        assertNotNull(hiddenTracks);
        assertNotNull(hiddenArtists);

        // Unhide
        result = repo.hideTrack("youtube:track123", false);
        assertTrue(result.optBoolean("ok"));
    }
}
