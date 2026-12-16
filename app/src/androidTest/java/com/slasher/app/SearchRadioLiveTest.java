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
