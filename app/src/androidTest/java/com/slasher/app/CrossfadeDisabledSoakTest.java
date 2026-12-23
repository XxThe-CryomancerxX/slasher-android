// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;

import android.os.Looper;
import android.os.SystemClock;
import java.lang.reflect.Field;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

/** Real playback on a repeating queue of two owned local files. */
public final class CrossfadeDisabledSoakTest {
    @Test public void noFadeCallbacksDuringThirtyMinutesOfPlayback() throws Exception {
        try (PlaybackTestRig rig = new PlaybackTestRig()) {
            String scope = rig.profile("fade-disabled-soak");
            AudioSettings audio = new AudioSettings(rig.context);
            int previous = audio.crossfadeSeconds();
            audio.setCrossfadeSeconds(0);
            try (PlaybackClient client = new PlaybackClient(rig.context, scope)) {
                MediaFileStore files = new MediaFileStore(rig.context);
                JSONObject first = localTrack(rig, files, "SoakTrack01");
                JSONObject second = localTrack(rig, files, "SoakTrack02");
                QueueStore queue = new QueueStore(rig.context, scope);
                queue.replace(new JSONArray().put(first).put(second), first.getString("trackKey"));
                assertEquals(2, queue.current().total);
                queue.edit(Jsons.of("action", "repeat", "repeatMode", "all"));

                PlaybackTestRig.main(() -> client.connect(state -> {}));
                PlaybackTestRig.until(() -> PlaybackTestRig.snapshot(client).optBoolean("connected"), "controller connected");
                PlaybackTestRig.command(client, "play", new JSONObject());
                PlaybackTestRig.until(() -> PlaybackService.nowPlaying().optBoolean("playing")
                        && PlaybackService.nowPlaying().optInt("crossfadeSeconds", -1) == 0, "playing with crossfade disabled");

                Field live = PlaybackService.class.getDeclaredField("live");
                Field ticker = PlaybackService.class.getDeclaredField("fadeTicker");
                live.setAccessible(true);
                ticker.setAccessible(true);
                Object service = live.get(null);
                assertNotNull(service);
                String callback = ticker.get(service).toString();
                AtomicInteger callbacks = new AtomicInteger();
                PlaybackTestRig.main(() -> Looper.getMainLooper().setMessageLogging(line -> {
                    if (line.startsWith(">>>>> Dispatching") && line.contains(callback)) callbacks.incrementAndGet();
                }));

                long start = SystemClock.elapsedRealtime();
                long lastPlaying = start;
                String entry = "";
                int transitions = 0;
                try {
                    System.out.println("CROSSFADE_DISABLED_SOAK_STARTED");
                    while (SystemClock.elapsedRealtime() - start < TimeUnit.MINUTES.toMillis(30)) {
                        JSONObject state = PlaybackService.nowPlaying();
                        long now = SystemClock.elapsedRealtime();
                        assertSame("playback service changed", service, live.get(null));
                        assertEquals(0, state.optInt("crossfadeSeconds", -1));
                        assertFalse(state.optBoolean("crossfadeActive"));
                        assertEquals(0, callbacks.get());
                        if (state.optBoolean("playing")) {
                            lastPlaying = now;
                            String nextEntry = state.optString("currentEntryId");
                            if (!entry.isEmpty() && !entry.equals(nextEntry)) transitions++;
                            entry = nextEntry;
                        }
                        assertTrue("playback did not resume after a track transition", now - lastPlaying < 10_000);
                        SystemClock.sleep(1_000);
                    }
                } finally {
                    PlaybackTestRig.main(() -> Looper.getMainLooper().setMessageLogging(null));
                }
                assertTrue("the queue must advance during the sample", transitions >= 2);
                assertEquals(0, callbacks.get());
                System.out.println("CROSSFADE_DISABLED_SOAK durationMs=" + (SystemClock.elapsedRealtime() - start)
                        + " callbacks=" + callbacks.get() + " transitions=" + transitions);
            } finally {
                audio.setCrossfadeSeconds(previous);
            }
        }
    }

    private static JSONObject localTrack(PlaybackTestRig rig, MediaFileStore files, String id) throws Exception {
        JSONObject track = Jsons.of("uri", "https://www.youtube.com/watch?v=" + id,
                "title", id, "mime", "audio/mpeg", "trackKey", "youtube:" + id);
        files.publish(track.getString("trackKey"), rig.uri(rig.fixture()), track);
        return track;
    }
}
