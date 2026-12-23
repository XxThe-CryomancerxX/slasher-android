// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;

import android.util.Base64;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.platform.app.InstrumentationRegistry;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;
import static org.junit.Assume.assumeNotNull;

/** Login, manual synchronization and recovery across isolated Android installations. */
public final class HostedSyncJourneyTest {
    private static final String OWNER = "fixture-sync.owner";
    private static final String OTHER = "fixture-sync.other";
    private static final String PASSWORD = "slasher synthetic fixture password";
    private static final String TITLE = "Sync fixture playlist";
    private static final String VIDEO_ID = "SyncLocal01";
    private static final String TRACK = "youtube:" + VIDEO_ID;
    private static final String PAGE = "https://www.youtube.com/watch?v=" + VIDEO_ID;

    @Test public void syncViaAccountScreen() throws Exception {
        String stage = InstrumentationRegistry.getArguments().getString("hostedFixtureStage");
        assumeNotNull(stage); // Requires the local HTTPS fixture and two isolated Android users.
        assertTrue(BuildConfig.DEBUG && BuildConfig.STAGING_ACCOUNT_ENABLED);
        String config = new String(Base64.decode(BuildConfig.SLASHER_ACCOUNT_CONNECTION, Base64.DEFAULT),
                StandardCharsets.UTF_8);
        assertEquals("https://localhost:8443", new JSONObject(config).getString("origin"));

        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            var context = InstrumentationRegistry.getInstrumentation().getTargetContext();
            if (!AccountStore.hasUsername(context)) login(scenario, OWNER);
            PlaybackTestRig.until(() -> username(context).equals(OWNER), "fixture owner authenticated");
            String scope = AccountStore.scope(context);
            OperationStore store = new OperationStore(context, scope);
            PlaybackTestRig.until(() -> !store.setting("hostedCompletedAt", "0").equals("0"), "initial hosted sync");

            if ("first".equals(stage)) {
                stagePlaylist(scenario);
                new ListeningStore(context, scope).append("fixture-first", TRACK, 1_765_713_600_000L, 75_000, true);
                long before = Long.parseLong(store.setting("hostedPushCursor", "0"));
                openAccount(scenario);
                click(scenario, "Sincronizar biblioteca");
                awaitText(scenario, "Não foi possível sincronizar.");
                assertEquals(before, Long.parseLong(store.setting("hostedPushCursor", "0")));
                assertTrue(store.dao.transferCount(before) > 0);
                assertPlaylist(store);
                manualSync(scenario);
                assertEquals(0, store.dao.transferCount(Long.parseLong(store.setting("hostedPushCursor", "0"))));
            } else if ("second".equals(stage)) {
                assertPlaylist(store);
                assertEquals(75_000, listenedMillis(store));
                new ListeningStore(context, scope).append("fixture-second", TRACK, 1_765_713_600_000L, 105_000, true);
                openAccount(scenario);
                manualSync(scenario);
                assertEquals(180_000, listenedMillis(store));
                click(scenario, "Sair");
                login(scenario, OTHER);
                PlaybackTestRig.until(() -> username(context).equals(OTHER), "separate fixture account authenticated");
                OperationStore other = new OperationStore(context, AccountStore.scope(context));
                PlaybackTestRig.until(() -> !other.setting("hostedCompletedAt", "0").equals("0"), "independent hosted sync");
                assertNull(other.dao.track(TRACK));
                assertEquals(0, listenedMillis(other));
                assertPlaylist(store);
            } else if ("verify".equals(stage)) {
                assertPlaylist(store);
                openAccount(scenario);
                manualSync(scenario);
                assertEquals(180_000, listenedMillis(store));
                assertPlaylist(store);
            } else fail("Unknown fixture stage");
        }
    }

    private static String username(android.content.Context context) {
        JSONObject user = AccountStore.state(context).optJSONObject("user");
        return user == null ? "" : user.optString("username");
    }

    private static void stagePlaylist(ActivityScenario<MainActivity> scenario) {
        AtomicReference<MainActivity.Bridge> access = new AtomicReference<>();
        scenario.onActivity(activity -> access.set(activity.new Bridge()));
        MainActivity.Bridge bridge = access.get();
        JSONObject track = Jsons.of("uri", PAGE, "title", "Fixture local");
        assertTrue(Jsons.object(bridge.registerOnlineTrack(track.toString())).optBoolean("ok"));
        JSONObject list = Jsons.object(bridge.createCollection("playlist", TITLE));
        assertTrue(list.optBoolean("ok"));
        assertTrue(Jsons.object(bridge.addToCollection(list.optString("id"), PAGE)).optBoolean("ok"));
        assertTrue(Jsons.object(bridge.libraryAction(Jsons.of("action", "favorite",
                "trackKey", TRACK, "enabled", true).toString())).optBoolean("ok"));
    }

    private static void assertPlaylist(OperationStore store) {
        var list = store.dao.collections().stream().filter(row -> TITLE.equals(row.name)).findFirst().orElse(null);
        assertNotNull(list);
        assertEquals(1, store.dao.members(list.id).size());
        assertEquals(TRACK, store.dao.members(list.id).get(0).trackKey);
        assertTrue(Jsons.object(store.setting("favorite:" + TRACK, "{}")).optBoolean("enabled"));
    }

    private static long listenedMillis(OperationStore store) {
        return store.dao.listenBuckets().stream()
                .mapToLong(row -> Jsons.object(row.payload).optLong("listenedMs")).sum();
    }

    private static void login(ActivityScenario<MainActivity> scenario, String username) throws Exception {
        PlaybackTestRig.until(() -> present(scenario, view -> labels(view, "Nome de usuário")), "login form");
        scenario.onActivity(activity -> {
            View root = activity.getWindow().getDecorView();
            field(root, "Nome de usuário").setText(username);
            field(root, "Senha").setText(PASSWORD);
        });
        click(scenario, "Entrar");
    }

    private static boolean labels(View view, String text) {
        return view instanceof TextView label && label.getLabelFor() != View.NO_ID
                && text.contentEquals(label.getText());
    }

    private static EditText field(View root, String text) {
        View label = find(root, view -> labels(view, text));
        assertNotNull(text, label);
        return root.findViewById(label.getLabelFor());
    }

    private static void openAccount(ActivityScenario<MainActivity> scenario) throws Exception {
        scenario.onActivity(activity -> activity.new Bridge().openSlasherAccount());
        awaitText(scenario, "Sincronizar biblioteca");
    }

    private static void manualSync(ActivityScenario<MainActivity> scenario) throws Exception {
        click(scenario, "Sincronizar biblioteca");
        awaitText(scenario, "Biblioteca sincronizada.");
    }

    private static void awaitText(ActivityScenario<MainActivity> scenario, String text) throws Exception {
        PlaybackTestRig.until(() -> present(scenario, view -> view instanceof TextView label
                && label.getText().toString().contains(text)), text);
    }

    private static void click(ActivityScenario<MainActivity> scenario, String text) throws Exception {
        Predicate<View> button = view -> view instanceof TextView label && view.isClickable() && view.isEnabled()
                && text.contentEquals(label.getText());
        PlaybackTestRig.until(() -> present(scenario, button), text);
        scenario.onActivity(activity -> assertTrue(find(activity.getWindow().getDecorView(), button).performClick()));
    }

    private static boolean present(ActivityScenario<MainActivity> scenario, Predicate<View> predicate) {
        AtomicReference<View> found = new AtomicReference<>();
        scenario.onActivity(activity -> found.set(find(activity.getWindow().getDecorView(), predicate)));
        return found.get() != null;
    }

    private static View find(View view, Predicate<View> predicate) {
        if (predicate.test(view)) return view;
        if (view instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) {
            View match = find(group.getChildAt(i), predicate);
            if (match != null) return match;
        }
        return null;
    }
}
