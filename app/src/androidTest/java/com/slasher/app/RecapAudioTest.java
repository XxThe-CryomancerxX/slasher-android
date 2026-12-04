package com.slasher.app;

import android.os.Handler;
import android.os.Looper;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.Assert.*;

public class RecapAudioTest {
    @Test public void leavingPreviewResumesTheOriginalQueueAndPosition() throws Exception {
        try (PlaybackTestRig rig = new PlaybackTestRig()) {
            String scope = rig.profile("recap-audio");
            JSONObject music = new MediaFileStore(rig.context).index(rig.uri(rig.fixture()));
            new QueueStore(rig.context, scope).replace(new JSONArray().put(music), music.getString("trackKey"));
            Object client = PlaybackTestRig.client(rig.context, scope);
            ExecutorService worker = Executors.newSingleThreadExecutor();
            AtomicReference<String> preview = new AtomicReference<>();
            RecapAudio audio = new RecapAudio(rig.context, new Handler(Looper.getMainLooper()), worker, preview::set);
            try {
                PlaybackTestRig.connect(client);
                PlaybackTestRig.command(client, "play", new JSONObject());
                PlaybackTestRig.until(() -> PlaybackService.nowPlaying().optLong("positionMs") > 300, "music advancing");
                JSONObject before = PlaybackTestRig.snapshot(client);
                JSONObject soundtrack = Jsons.of("uri",rig.uri(rig.fixture()).toString());
                PlaybackTestRig.main(() -> audio.start(scope, soundtrack));
                PlaybackTestRig.until(() -> "playing".equals(preview.get()), "recap audio");
                assertFalse(PlaybackTestRig.snapshot(client).optBoolean("playing"));
                long pausedPosition = PlaybackService.nowPlaying().getLong("positionMs");
                assertTrue(pausedPosition > 300);
                PlaybackTestRig.main(() -> audio.mute(true));
                assertEquals("muted", preview.get());
                PlaybackTestRig.main(audio::stop);
                PlaybackTestRig.until(() -> PlaybackTestRig.snapshot(client).optBoolean("playing"), "original playback resumed");
                JSONObject after = PlaybackTestRig.snapshot(client);
                assertEquals(before.getString("queueId"), after.getString("queueId"));
                assertEquals(before.getString("currentEntryId"), after.getString("currentEntryId"));
                // The controller estimates position between updates. Use the service's decoder position.
                long resumedPosition = PlaybackService.nowPlaying().getLong("positionMs");
                assertTrue("Playback resumed before its paused position", resumedPosition >= pausedPosition);
            } finally {
                PlaybackTestRig.main(audio::stop);
                PlaybackTestRig.closeClient(client);
                worker.shutdownNow();
            }
        }
    }
}
