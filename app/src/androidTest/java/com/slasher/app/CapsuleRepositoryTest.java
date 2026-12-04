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
 * Tests for CapsuleRepository - provides monthly playlists, recap sharing, and trends.
 */
public class CapsuleRepositoryTest {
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
    public void getAvailableMonthsReturnsValidStructure() throws Exception {
        CapsuleRepository repo = new CapsuleRepository(context, scope);

        JSONObject result = repo.getAvailableMonths();
        assertNotNull(result);
        assertTrue(result.has("months"));
        assertTrue(result.get("months") instanceof JSONArray);
    }

    @Test
    public void getCapsuleInvalidFormatReturnsError() throws Exception {
        CapsuleRepository repo = new CapsuleRepository(context, scope);

        JSONObject result = repo.getCapsule("invalid-format");
        assertNotNull(result);
        assertTrue(result.has("error"));
    }

    @Test
    public void getCapsuleValidFormatReturnsValidStructure() throws Exception {
        CapsuleRepository repo = new CapsuleRepository(context, scope);

        // Use a valid month format - it may not exist but should return valid structure
        JSONObject result = repo.getCapsule("2026-11");
        assertNotNull(result);
        assertTrue(result.has("month"));
        assertEquals("2026-11", result.optString("month"));
        assertTrue(result.has("exists"));
        assertTrue(result.has("totalMs"));
        assertTrue(result.has("trackCount"));
        assertTrue(result.has("artistCount"));
        assertTrue(result.has("topTracks"));
        assertTrue(result.has("topArtists"));
        assertTrue(result.has("trends"));
        assertTrue(result.has("generatedAt"));
    }

    @Test
    public void getCurrentCapsuleReturnsValidStructure() throws Exception {
        CapsuleRepository repo = new CapsuleRepository(context, scope);

        JSONObject result = repo.getCurrentCapsule();
        assertNotNull(result);
        assertTrue(result.has("month"));
        assertTrue(result.has("exists"));
        assertTrue(result.has("totalMs"));
        assertTrue(result.has("trackCount"));
        assertTrue(result.has("artistCount"));
        assertTrue(result.has("topTracks"));
        assertTrue(result.has("topArtists"));
        assertTrue(result.has("trends"));
        assertTrue(result.has("generatedAt"));
    }

    @Test
    public void capsuleReadsRecordedListeningBucketsAndAvailableMonths() throws Exception {
        String fixtureScope = AccountStore.scopeForSubject(java.util.UUID.randomUUID().toString());
        String track = "youtube:abcdefghijk";
        long when = java.time.Instant.parse("2026-11-15T12:00:00Z").toEpochMilli();
        new ListeningStore(context, fixtureScope).append("capsule-recording", track, when, 31_000, true);
        CapsuleRepository repo = new CapsuleRepository(context, fixtureScope);
        JSONObject month = repo.getCapsule("2026-11");
        assertTrue(month.getBoolean("exists"));
        assertEquals(31_000, month.getLong("totalMs"));
        assertEquals(1, month.getLong("totalPlays"));
        JSONObject topTrack = month.getJSONArray("topTracks").getJSONObject(0);
        assertEquals(track, topTrack.getString("trackKey"));
        assertEquals(31_000, topTrack.getLong("ms"));
        assertEquals("2026-11", repo.getAvailableMonths().getJSONArray("months").getString(0));
    }

    @Test
    public void generateMonthlyPlaylistReturnsValidStructure() throws Exception {
        CapsuleRepository repo = new CapsuleRepository(context, scope);

        JSONObject result = repo.generateMonthlyPlaylist("2026-11", 50);
        assertNotNull(result);
        assertTrue(result.has("ok"));
        // Either ok is true with playlistId, or ok is false with error
        if (result.optBoolean("ok")) {
            assertTrue(result.has("playlistId"));
            assertTrue(result.has("trackCount"));
            assertTrue(result.has("name"));
        } else {
            assertTrue(result.has("error"));
        }
    }

    @Test
    public void generateRecapReturnsValidStructure() throws Exception {
        CapsuleRepository repo = new CapsuleRepository(context, scope);

        JSONObject result = repo.generateRecap("2026-11");
        assertNotNull(result);
        assertTrue(result.has("ok"));
        if (result.optBoolean("ok")) {
            assertTrue(result.has("text"));
            assertTrue(result.has("month"));
            assertTrue(result.has("totalMs"));
            assertTrue(result.has("trackCount"));
        } else {
            assertTrue(result.has("error"));
        }
    }

    @Test
    public void capsuleFieldsHaveCorrectTypes() throws Exception {
        CapsuleRepository repo = new CapsuleRepository(context, scope);

        JSONObject capsule = repo.getCapsule("2026-11");

        // Verify field types
        assertTrue(capsule.optLong("totalMs") >= 0);
        assertTrue(capsule.optInt("totalPlays") >= 0);
        assertTrue(capsule.optInt("trackCount") >= 0);
        assertTrue(capsule.optInt("artistCount") >= 0);

        JSONArray topTracks = capsule.optJSONArray("topTracks");
        assertNotNull(topTracks);
        if (topTracks.length() > 0) {
            JSONObject track = topTracks.optJSONObject(0);
            assertNotNull(track);
            assertTrue(track.has("rank"));
            assertTrue(track.has("trackKey"));
            assertTrue(track.has("title"));
            assertTrue(track.has("artist"));
            assertTrue(track.has("artistId"));
            assertTrue(track.has("ms"));
            assertTrue(track.has("plays"));
        }

        JSONArray topArtists = capsule.optJSONArray("topArtists");
        assertNotNull(topArtists);
        if (topArtists.length() > 0) {
            JSONObject artist = topArtists.optJSONObject(0);
            assertNotNull(artist);
            assertTrue(artist.has("rank"));
            assertTrue(artist.has("artistId"));
            assertTrue(artist.has("artist"));
            assertTrue(artist.has("ms"));
            assertTrue(artist.has("plays"));
            assertTrue(artist.has("trackCount"));
        }

        JSONArray trends = capsule.optJSONArray("trends");
        assertNotNull(trends);
        // Trends can be empty, that's valid
    }
}
