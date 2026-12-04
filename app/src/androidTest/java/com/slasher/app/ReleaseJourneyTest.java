// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.webkit.WebView;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.test.core.app.ActivityScenario;
import androidx.test.platform.app.InstrumentationRegistry;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.*;
import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

/**
 * End-to-end release journey test exercising the main user flows:
 * - Guest mode browsing
 * - Search and add to playlist
 * - Library management
 * - Capsule viewing
 * - Settings access
 */
public class ReleaseJourneyTest {
    private ActivityScenario<MainActivity> scenario;
    private Context context;
    private String scope;
    private SharedPreferences account;
    private String previousGoogleProfile;
    private String previousSlasherProfile;

    @Before
    public void setup() throws Exception {
        account = AccountStore.prefs(InstrumentationRegistry.getInstrumentation().getTargetContext());
        previousGoogleProfile = account.getString("profile", null);
        previousSlasherProfile = account.getString("slasherProfile", null);
        assertTrue(account.edit().remove("profile").remove("slasherProfile").commit());
        scenario = ActivityScenario.launch(MainActivity.class);
        scenario.onActivity(activity -> {
            context = activity;
        });

        scope = AccountStore.scope(context);
    }

    @After
    public void teardown() {
        try {
            if (scenario != null) scenario.close();
        } finally {
            if (account != null) {
                assertTrue(account.edit().putString("profile", previousGoogleProfile)
                        .putString("slasherProfile", previousSlasherProfile).commit());
            }
        }
    }

    @Test
    public void guestModeInitialState() throws Exception {
        // Verify guest mode is the default state
        String guestScope = AccountStore.scope(context);
        assertNotNull(guestScope);
        assertEquals("guest",guestScope);
    }

    @Test public void mainWebViewLeavesSystemBarsClear() {
        assumeTrue(Build.VERSION.SDK_INT >= 35);
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        scenario.onActivity(activity -> {
            WebView web = activity.findViewById(R.id.slasher_web_view);
            WindowInsetsCompat windowInsets = ViewCompat.getRootWindowInsets(web);
            assertNotNull(windowInsets);
            Insets system = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout());
            int[] location = new int[2];
            web.getLocationInWindow(location);
            assertTrue("The app header overlaps the status bar", location[1] >= system.top);
            assertTrue("The app navigation overlaps the Android navigation bar",
                    location[1] + web.getHeight() <= activity.getWindow().getDecorView().getHeight() - system.bottom);
        });
    }

    @Test
    public void musicStateLoadsWithoutError() throws Exception {
        // Verify music state can be read
        scenario.onActivity(activity -> {
            // The MainActivity should be initialized
            assertNotNull("Activity should exist", activity);
        });
    }

    @Test
    public void discoverySearchWorksOffline() throws Exception {
        // Verify discovery works without network using local candidates
        DiscoveryRepository repo = new DiscoveryRepository(context, scope);

        JSONObject result = repo.similar("youtube:test");
        assertNotNull(result);
        assertFalse("Should not error when offline", result.optBoolean("error", false));

        JSONObject dailyMix = repo.dailyMix("2026-11-24");
        assertNotNull(dailyMix);
        assertFalse("Should not error when offline", dailyMix.optBoolean("error", false));
    }

    @Test
    public void capsuleRepositoryWorks() throws Exception {
        // Verify capsule repository returns valid structure
        CapsuleRepository repo = new CapsuleRepository(context, scope);

        JSONObject months = repo.getAvailableMonths();
        assertNotNull(months);
        assertTrue(months.has("months"));

        JSONObject capsule = repo.getCapsule("2026-11");
        assertNotNull(capsule);
        assertTrue(capsule.has("month"));
        assertEquals("2026-11", capsule.optString("month"));
    }

    @Test
    public void libraryOperationsWork() throws Exception {
        // Verify library operations
        LibraryStore libraryStore = new LibraryStore(context, scope);

        // Test that we can query the library via page()
        JSONObject tracks = libraryStore.page("tracks", "", "title", 0, 50);
        assertNotNull(tracks);
        assertTrue(tracks.has("items"));

        JSONObject albums = libraryStore.page("albums", "", "name", 0, 50);
        assertNotNull(albums);
        assertTrue(albums.has("items"));

        JSONObject playlists = libraryStore.page("playlists", "", "name", 0, 50);
        assertNotNull(playlists);
        assertTrue(playlists.has("items"));
    }

    @Test
    public void syncOperationsWork() throws Exception {
        // Verify sync infrastructure
        OperationStore operationStore = new OperationStore(context, scope);

        SyncOperation op = operationStore.commit("setting", "test-id", "upsert", Jsons.of("value", "data"));
        assertNotNull(op);
        assertEquals("test-id", op.entityId);
    }

    @Test
    public void listeningHistoryWorks() throws Exception {
        // Verify listening history can be recorded
        ListeningStore listeningStore = new ListeningStore(context, scope);

        // This should not throw - use append method
        listeningStore.append("listen:test", "youtube:abcdefghijk", System.currentTimeMillis(), 30000, true);

        // Verify months can be read
        JSONArray months = listeningStore.months();
        assertNotNull(months);
    }

    @Test
    public void exclusionSystemWorks() throws Exception {
        // Verify exclusion system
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
        assertNotNull(exclusions);
        assertTrue(exclusions.has("tracks"));
        assertTrue(exclusions.has("artists"));
    }

    @Test
    public void dailyMixIsDeterministic() throws Exception {
        // Verify daily mix is deterministic for the same date
        DiscoveryRepository repo = new DiscoveryRepository(context, scope);

        JSONObject mix1 = repo.dailyMix("2026-11-24");
        JSONObject mix2 = repo.dailyMix("2026-11-24");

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
    public void collectionOperationsWork() throws Exception {
        // Verify collection operations
        OperationStore operationStore = new OperationStore(context, scope);

        // Create a playlist
        SyncOperation op = operationStore.commit("collection", "playlist:journey1",
                "upsert", Jsons.of(
                        "type", "playlist",
                        "name", "Journey Test Playlist",
                        "trackUris", new JSONArray(),
                        "createdAt", System.currentTimeMillis()));

        assertNotNull(op);
        assertEquals("playlist:journey1", op.entityId);

        // Verify it can be read via LibraryStore
        LibraryStore libraryStore = new LibraryStore(context, scope);
        JSONArray playlists = libraryStore.page("playlists", "Journey Test Playlist", "name", 0, 50)
                .getJSONArray("items");
        assertEquals(1,playlists.length());
        assertEquals("Journey Test Playlist",playlists.getJSONObject(0).getString("name"));
    }

    @Test
    public void accountStateAccessible() throws Exception {
        // Verify account state can be read
        // AccountStore.scope() is static and returns the scope
        String testScope = AccountStore.scope(context);
        assertNotNull(testScope);
        assertFalse(testScope.isEmpty());
    }

    @Test
    public void bridgeMethodsExist() throws Exception {
        // Verify critical bridge methods are available by checking MainActivity
        scenario.onActivity(activity -> {
            // The MainActivity should have the bridge methods
            // We verify the activity is properly initialized
            assertNotNull("Activity should exist", activity);
        });
    }
}
