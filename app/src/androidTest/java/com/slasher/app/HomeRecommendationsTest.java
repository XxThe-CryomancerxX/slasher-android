// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;

import android.webkit.WebView;
import androidx.test.core.app.ActivityScenario;
import java.util.concurrent.atomic.AtomicBoolean;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

/** Exercise the actual Home buttons, bridge, scoped queue and decoder with offline audio. */
public class HomeRecommendationsTest {
    @Test public void secondPickStartsItsOwnTrackAndKeepsTheMix() throws Exception {
        try (PlaybackTestRig rig = new PlaybackTestRig(false)) {
            String scope = rig.profile("home-picks");
            assertTrue(LegacyMigration.ensureImported(rig.context, scope).complete);
            LibraryStore library = new LibraryStore(rig.context, scope);
            MediaFileStore files = new MediaFileStore(rig.context);
            for (String id : new String[]{"HomePick001", "HomePick002"}) {
                JSONObject song = Jsons.of("uri", "https://www.youtube.com/watch?v=" + id,
                        "title", "Faixa " + id, "artist", "Artista " + id, "durationMs", 60000, "mime", "audio/mpeg");
                files.publish(TrackKeys.canonical(song), rig.uri(rig.fixture()), song);
                assertTrue(library.mutate("track.upsert", song).getBoolean("ok"));
            }
            assertTrue(library.mutate("favorite", Jsons.of("trackKey", "youtube:HomePick001", "enabled", true)).getBoolean("ok"));
            try (ActivityScenario<MainActivity> activity = ActivityScenario.launch(MainActivity.class)) {
                AtomicBoolean clicked = new AtomicBoolean();
                PlaybackTestRig.until(() -> {
                    if (!clicked.get()) activity.onActivity(owner -> {
                        WebView web = owner.findViewById(R.id.slasher_web_view);
                        web.evaluateJavascript("(() => {"
                                + "const picks=document.querySelectorAll('#home-recommendations-list [data-track-key]');"
                                + "if (picks[1]?.dataset.trackKey !== 'youtube:HomePick002' || !picks[1].offsetWidth) return false;"
                                + "if (!window.qaClicked) { window.qaClicked=true; picks[1].click(); } return true; })()",
                                value -> { if ("true".equals(value)) clicked.set(true); });
                    });
                    return clicked.get();
                }, "second track visible and clicked on Home");
                PlaybackTestRig.until(() -> {
                    JSONObject playing = PlaybackService.nowPlaying();
                    return playing.optBoolean("playing")
                            && "youtube:HomePick002".equals(playing.optString("currentTrackKey"))
                            && playing.optInt("queueTotal") >= 2;
                }, "selected offline audio playing with the rest of the mix");
            }
        }
    }
}
