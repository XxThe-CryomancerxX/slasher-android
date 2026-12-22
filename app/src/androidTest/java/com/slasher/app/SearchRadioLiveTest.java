// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;

import androidx.test.platform.app.InstrumentationRegistry;
import java.util.concurrent.atomic.AtomicReference;
import org.json.*;
import org.junit.*;
import static org.junit.Assert.*;

/** Optional live smoke test. Uses the public music service only when explicitly requested. */
public class SearchRadioLiveTest {
    @Test public void searchAdvancesToRankedAudio() throws Exception {
        Assume.assumeTrue("true".equals(InstrumentationRegistry.getArguments().getString("liveRadio")));
        try (PlaybackTestRig rig=new PlaybackTestRig()) {
            String profile=rig.profile("radio-live");
            assertTrue(LegacyMigration.ensureImported(rig.context,profile).complete);
            JSONArray rows=MediaSearch.searchYoutube("Chris Grey WRONG Official Lyric Video").getJSONArray("items");
            JSONObject seed=Jsons.copy(rows.getJSONObject(0));
            String key=TrackKeys.canonical(seed);
            AtomicReference<MainActivity.Bridge> bridge=new AtomicReference<>();
            rig.activity.onActivity(activity->bridge.set(activity.new Bridge()));
            seed.put("radioCandidates",rows);
            long tapped=android.os.SystemClock.elapsedRealtime();
            assertTrue(new JSONObject(bridge.get().playOnlineTrack(seed.toString())).getBoolean("ok"));
            waitForSong(key,false);
            android.util.Log.i("RadioTest","Tap to playing ms="+(android.os.SystemClock.elapsedRealtime()-tapped));
            waitForSong(key,true);
            QueueStore store=new QueueStore(rig.context,profile);
            JSONArray queue=store.window(store.current().queueId,0,16);
            String next=queue.getJSONObject(1).getString("trackKey");
            assertNotEquals(key,next);
            android.util.Log.i("RadioTest","Queue: "+queue.length()+" next: "+queue.getJSONObject(1).optString("title"));
            PlaybackClient client=new PlaybackClient(rig.context,profile);
            try {
                PlaybackTestRig.main(()->client.connect(value->{}));
                PlaybackTestRig.until(()->PlaybackTestRig.value(()->client.snapshot().optBoolean("connected")),"connected");
                int duration=PlaybackService.nowPlaying().optInt("duration");
                assertTrue(duration>2000);
                PlaybackTestRig.main(()->client.command("seek",Jsons.of("positionMs",duration-18000)));
                waitForSong(next,false);
            } finally { PlaybackTestRig.main(client::close); }
        }
    }
    @Test public void measureOnlineSelections() throws Exception {
        Assume.assumeTrue("true".equals(InstrumentationRegistry.getArguments().getString("onlineBenchmark")));
        try (PlaybackTestRig rig = new PlaybackTestRig()) {
            String profile = rig.profile("online-latency");
            assertTrue(LegacyMigration.ensureImported(rig.context, profile).complete);
            JSONArray rows = MediaSearch.searchYoutube("Chris Grey WRONG Official Lyric Video").getJSONArray("items");
            java.util.List<JSONObject> choices = new java.util.ArrayList<>();
            java.util.Set<String> seen = new java.util.HashSet<>();
            for (int i = 0; i < rows.length() && choices.size() < 4; i++) {
                JSONObject track = rows.getJSONObject(i);
                if (seen.add(TrackKeys.canonical(track)) && track.optInt("durationSeconds") > 30) choices.add(track);
            }
            assertTrue("four distinct public tracks", choices.size() == 4);
            AtomicReference<MainActivity.Bridge> bridge = new AtomicReference<>();
            rig.activity.onActivity(activity -> bridge.set(activity.new Bridge()));
            long[] samples = new long[50];
            for (int i = -4; i < samples.length; i++) {
                JSONObject track = Jsons.copy(choices.get(Math.floorMod(i, choices.size())));
                track.put("radioCandidates", rows);
                String key = TrackKeys.canonical(track);
                long start = android.os.SystemClock.elapsedRealtime();
                assertTrue(new JSONObject(bridge.get().playOnlineTrack(track.toString())).getBoolean("ok"));
                waitForSong(key, false);
                if (i >= 0) {
                    samples[i] = android.os.SystemClock.elapsedRealtime() - start;
                    android.util.Log.i("RadioTest", "ONLINE_SAMPLE_MS " + i + " " + samples[i]);
                }
            }
            java.util.Arrays.sort(samples);
            android.util.Log.i("RadioTest", "ONLINE_P95_MS " + samples[47]);
        }
    }

    private boolean overlap;
    private void waitForSong(String key,boolean expanded)throws Exception{
        long end=android.os.SystemClock.elapsedRealtime()+70000;
        while(android.os.SystemClock.elapsedRealtime()<end){
            JSONObject now=PlaybackService.nowPlaying();
            if(now.optBoolean("crossfadeActive") && now.optBoolean("secondaryPlaying") && !overlap){
                overlap=true;
                android.util.Log.i("RadioTest","Both decoders playing");
            }
            assertTrue(now.optString("error"),now.optString("error").isEmpty());
            if(key.equals(now.optString("currentTrackKey")) && now.optBoolean("playing")
                    && (!expanded || now.optInt("queueTotal")>1))return;
            Thread.sleep(50);
        }
        fail("Expected playing track "+key+" expanded="+expanded);
    }
}
