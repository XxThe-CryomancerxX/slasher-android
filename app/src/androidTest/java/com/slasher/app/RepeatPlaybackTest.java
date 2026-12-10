package com.slasher.app;

import android.content.Intent;
import android.net.Uri;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.widget.FrameLayout;
import java.io.ByteArrayOutputStream;
import java.io.File;
import android.view.View;
import androidx.test.core.app.ActivityScenario;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class RepeatPlaybackTest {
    @Test public void repeatButtonShowsEachModeAndLoopsOnlyTheCurrentTrack() throws Exception {
        try (PlaybackTestRig rig = new PlaybackTestRig()) {
            String scope = rig.profile("repeat");
            JSONArray tracks = new JSONArray();
            MediaFileStore files = new MediaFileStore(rig.context);
            File mp3 = rig.fixture();
            Bitmap cover = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888);
            Canvas picture = new Canvas(cover);
            picture.drawColor(Color.BLUE);
            Paint paint = new Paint();
            paint.setColor(Color.RED);
            picture.drawRect(0, 0, 32, 64, paint);
            ByteArrayOutputStream jpeg = new ByteArrayOutputStream();
            cover.compress(Bitmap.CompressFormat.JPEG, 92, jpeg);
            cover.recycle();
            Mp3Tags.write(mp3, "Faixa de teste", "Artista de teste", jpeg.toByteArray());
            for (String id : new String[]{"LoopTrack01", "LoopTrack02"}) {
                JSONObject track = Jsons.of("uri", "https://www.youtube.com/watch?v=" + id,
                        "title", id, "mime", "audio/mpeg", "durationMs", 60000);
                Uri fixture = rig.uri(tracks.length() == 0 ? mp3 : rig.fixture());
                files.publish(TrackKeys.canonical(track), fixture, track);
                tracks.put(track);
            }
            JSONObject item = tracks.getJSONObject(0);
            Intent intent = new Intent(rig.context, PlayerActivity.class)
                    .setData(Uri.parse(item.getString("uri"))).putExtra("accountScope", scope)
                    .putExtra("mime", "audio/mpeg").putExtra("queue", tracks.toString());
            try (ActivityScenario<PlayerActivity> screen = ActivityScenario.launch(intent)) {
                PlaybackTestRig.until(() -> PlaybackService.nowPlaying().optBoolean("playing"), "track starts");
                expectMode(screen, "off", "Repetição: desligada");
                PlaybackTestRig.until(() -> hasCoverBackdrop(screen), "artwork behind the player");
                tapRepeat(screen);
                expectMode(screen, "one", "Repetição: faixa atual");
                String entry = PlaybackService.nowPlaying().getString("currentEntryId");
                Object client = PlaybackTestRig.client(rig.context, scope);
                try {
                    PlaybackTestRig.connect(client);
                    PlaybackTestRig.until(() -> PlaybackTestRig.snapshot(client).optBoolean("connected"), "media controller");
                    int end = PlaybackService.nowPlaying().getInt("duration");
                    assertTrue(end > 2000);
                    PlaybackTestRig.command(client, "seek", Jsons.of("positionMs", end - 1400));
                    PlaybackTestRig.until(() -> PlaybackTestRig.snapshot(client).optLong("positionMs") > end - 1700,
                            "seek reaches end of first track");
                    PlaybackTestRig.until(() -> {
                        JSONObject state = PlaybackService.nowPlaying();
                        return state.optBoolean("playing") && state.optLong("positionMs") < 8000;
                    }, "same track restarts in the service");
                    PlaybackTestRig.until(() -> PlaybackTestRig.snapshot(client).optLong("positionMs") < 10000,
                            "media controller shows the restarted position");
                    assertEquals(entry, PlaybackTestRig.snapshot(client).getString("currentEntryId"));
                    tapRepeat(screen);
                    expectMode(screen, "all", "Repetição: fila");
                    tapRepeat(screen);
                    expectMode(screen, "off", "Repetição: desligada");
                } finally {
                    PlaybackTestRig.closeClient(client);
                }
            }
        }
    }

    private static boolean hasCoverBackdrop(ActivityScenario<PlayerActivity> screen) {
        boolean[] drawn = {false};
        screen.onActivity(activity -> {
            FrameLayout root = activity.findViewById(R.id.player_root);
            if (!(root.getChildAt(0) instanceof ArtworkBackdrop)) return;
            View backdrop = root.getChildAt(0);
            if (backdrop.getWidth() == 0) return;
            Bitmap result = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(result);
            canvas.scale(32f / backdrop.getWidth(), 32f / backdrop.getHeight());
            backdrop.draw(canvas);
            int pixel = result.getPixel(16, 10);
            drawn[0] = Color.alpha(pixel) == 255 && Color.red(pixel) > 20 && Color.blue(pixel) > 20;
            result.recycle();
        });
        return drawn[0];
    }

    private static void tapRepeat(ActivityScenario<PlayerActivity> screen) {
        screen.onActivity(activity -> assertTrue(activity.findViewById(R.id.player_repeat).performClick()));
    }

    private static void expectMode(ActivityScenario<PlayerActivity> screen, String mode, String label) throws Exception {
        PlaybackTestRig.until(() -> {
            boolean[] matches = {false};
            screen.onActivity(activity -> {
                View button = activity.findViewById(R.id.player_repeat);
                matches[0] = label.contentEquals(button.getContentDescription());
            });
            return matches[0] && mode.equals(PlaybackService.nowPlaying().optString("repeatMode"));
        }, label);
    }
}
