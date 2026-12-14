package com.slasher.app;

import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.view.View;
import android.widget.SeekBar;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.test.core.app.ActivityScenario;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.File;
import java.io.FileOutputStream;
import java.util.concurrent.atomic.AtomicBoolean;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class PlayerAppearanceTest {
    @Test public void musicUsesLightThemeAndKeepsTransportVisible() throws Exception {
        checkMusic(false);
    }

    @Test public void wideArtworkStaysCloseToControlsInDarkTheme() throws Exception {
        checkMusic(true);
    }

    private void checkMusic(boolean wide) throws Exception {
        try (PlaybackTestRig rig = new PlaybackTestRig()) {
            DownloadRepository settings = new DownloadRepository(rig.context);
            JSONObject original = settings.settings();
            String scope = rig.profile("appearance-audio");
            File file=rig.fixture();
            if(wide){
                Bitmap image=Bitmap.createBitmap(640,360,Bitmap.Config.ARGB_8888);
                android.graphics.Canvas canvas=new android.graphics.Canvas(image);
                canvas.drawColor(0xff101729);
                android.graphics.Paint brush=new android.graphics.Paint();
                brush.setColor(0xff345479);
                canvas.drawCircle(260,170,140,brush);
                brush.setColor(0xffdc8979);
                canvas.drawCircle(350,110,60,brush);
                java.io.ByteArrayOutputStream jpeg=new java.io.ByteArrayOutputStream();
                assertTrue(image.compress(Bitmap.CompressFormat.JPEG,95,jpeg));
                Mp3Tags.write(file,"Chris Grey - WRONG (Official Lyric Video)","Chris Grey",jpeg.toByteArray());
            }
            JSONObject track = new MediaFileStore(rig.context).index(rig.uri(file));
            QueueSnapshot queue = new QueueStore(rig.context, scope).replace(new JSONArray().put(track), track.getString("trackKey"));
            Object client = PlaybackTestRig.client(rig.context, scope);
            settings.saveSettings(new JSONObject().put("theme",wide?"dark":"light")
                    .put("reducedTransparency",false).put("accent","#55a7ff").toString());
            try {
                PlaybackTestRig.connect(client);
                PlaybackTestRig.command(client, "play", new JSONObject());
                PlaybackTestRig.until(() -> PlaybackTestRig.snapshot(client).optBoolean("playing"), "music session playing");
                Intent launch = new Intent(rig.context, PlayerActivity.class).setData(Uri.parse(track.getString("uri")))
                        .putExtra("accountScope", scope).putExtra("mime", "audio/mpeg")
                        .putExtra("queueId", queue.queueId).putExtra(PlaybackService.EXTRA_ATTACH, true)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                try (ActivityScenario<PlayerActivity> player = ActivityScenario.launch(launch)) {
                    if(wide && android.os.Build.VERSION.SDK_INT>=30){
                        player.onActivity(activity -> {
                            WindowCompat.setDecorFitsSystemWindows(activity.getWindow(),false);
                            ViewCompat.requestApplyInsets(activity.findViewById(R.id.player_root));
                        });
                        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
                    }
                    AtomicBoolean ready = new AtomicBoolean();
                    PlaybackTestRig.until(() -> {
                        player.onActivity(activity -> ready.set(((SeekBar) activity.findViewById(R.id.player_seek)).getMax() > 1));
                        return ready.get();
                    }, "music metadata loaded");
                    player.onActivity(activity -> {
                        Appearance palette = Appearance.get(activity);
                        View root = activity.findViewById(R.id.player_root);
                        assertEquals(palette.background, ((ColorDrawable) root.getBackground()).getColor());
                        SeekBar seek = activity.findViewById(R.id.player_seek);
                        assertEquals(palette.accent, seek.getProgressTintList().getDefaultColor());
                        assertVisible(activity.findViewById(R.id.player_play_pause));
                        assertVisible(activity.findViewById(R.id.player_lyrics));
                    });
                    if(wide){
                        PlaybackTestRig.until(() -> {
                            player.onActivity(activity -> {
                                View cover=activity.findViewById(R.id.player_cover);
                                if(activity.getResources().getConfiguration().screenHeightDp<580){
                                    ready.set(true);
                                    return;
                                }
                                android.widget.TextView title=activity.findViewById(R.id.player_title);
                                Rect art=new Rect(), label=new Rect();
                                ready.set("WRONG".contentEquals(title.getText()) && cover.getGlobalVisibleRect(art) && title.getGlobalVisibleRect(label)
                                        && Math.abs(art.width()*9f/16-art.height())<2
                                        && label.top>art.bottom && label.top-art.bottom<60*activity.getResources().getDisplayMetrics().density
                                        && field(field(field(activity,"ui"),"artworkBackdrop"),"prepared")!=null);
                            });
                            return ready.get();
                        },"wide artwork and compact controls");
                    }
                    player.onActivity(activity -> {
                        View island=(View)activity.findViewById(R.id.player_close).getParent();
                        WindowInsetsCompat insets=ViewCompat.getRootWindowInsets(island);
                        assertNotNull(insets);
                        int safeTop=insets.getInsets(WindowInsetsCompat.Type.statusBars()
                                | WindowInsetsCompat.Type.displayCutout()).top;
                        int[] location=new int[2];
                        island.getLocationInWindow(location);
                        int margin=Math.round(10*activity.getResources().getDisplayMetrics().density);
                        assertTrue("Island overlaps system area",location[1]>=safeTop+margin-1);
                        assertVisible(island);
                    });
                    capture(rig, wide?"slasher-31-wide.png":"slasher-31-music.png");
                }
            } finally {
                settings.saveSettings(original.toString());
                PlaybackTestRig.closeClient(client);
            }
        }
    }

    @Test public void videoToolsRemainReachableOnThePhone() throws Exception {
        try (PlaybackTestRig rig = new PlaybackTestRig(false);
             ActivityScenario<PlayerActivity> player = openVideo(rig)) {
            player.onActivity(activity -> {
                View quality = activity.findViewById(R.id.player_quality);
                View full = activity.findViewById(R.id.player_fullscreen);
                assertVisible(quality);
                assertVisible(full);
                assertVisible(activity.findViewById(R.id.player_subtitle_settings));
                assertVisible(activity.findViewById(R.id.player_pip));
                float density = activity.getResources().getDisplayMetrics().density;
                assertTrue(quality.getWidth() >= 44 * density - 1);
                assertTrue(full.getWidth() >= 44 * density - 1);
                assertEquals(Appearance.get(activity, true).accent,
                        ((SeekBar) activity.findViewById(R.id.player_seek)).getProgressTintList().getDefaultColor());
            });
            capture(rig, "slasher-31-video.png");
        }
    }

    @Test public void videoGlassSamplesOnlyWhileControlsAreShowing() throws Exception {
        try (PlaybackTestRig rig = new PlaybackTestRig(false)) {
            DownloadRepository settings = new DownloadRepository(rig.context);
            JSONObject original = settings.settings();
            settings.saveSettings("{\"theme\":\"dark\",\"reducedTransparency\":false}");
            try (ActivityScenario<PlayerActivity> player = openVideo(rig)) {
                PlaybackTestRig.until(() -> {
                    AtomicBoolean ready = new AtomicBoolean();
                    player.onActivity(activity -> {
                        Object frost = videoFrost(activity);
                        ready.set((Boolean) field(frost, "ready") || field(frost, "poster") != null);
                    });
                    return ready.get();
                }, "video frame sampled for the control panels");
                capture(rig, "slasher-42-video-glass.png");
                player.onActivity(activity -> {
                    PlayerUi ui = (PlayerUi) field(activity, "ui");
                    ui.setControlsVisible(false);
                    assertFalse((Boolean) field(videoFrost(activity), "ready"));
                    assertFalse((Boolean) field(videoFrost(activity), "active"));
                    ui.setControlsVisible(true);
                    assertTrue((Boolean) field(videoFrost(activity), "active"));
                });
            } finally {
                settings.saveSettings(original.toString());
            }
        }
    }

    @Test public void reducedTransparencyDisablesFrameSampling() throws Exception {
        try (PlaybackTestRig rig = new PlaybackTestRig(false)) {
            DownloadRepository settings = new DownloadRepository(rig.context);
            JSONObject original = settings.settings();
            settings.saveSettings("{\"reducedTransparency\":true}");
            try (ActivityScenario<PlayerActivity> player = openVideo(rig)) {
                player.onActivity(activity -> assertNull(videoFrost(activity)));
            } finally {
                settings.saveSettings(original.toString());
            }
        }
    }

    private static Object videoFrost(PlayerActivity player) {
        return field(player.findViewById(R.id.player_controls), "frost");
    }

    private static Object field(Object owner, String name) {
        try {
            java.lang.reflect.Field field = owner.getClass().getDeclaredField(name);
            field.setAccessible(true);
            return field.get(owner);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static ActivityScenario<PlayerActivity> openVideo(PlaybackTestRig rig) throws Exception {
        String scope = rig.profile("appearance-video");
        Intent launch = new Intent(rig.context, PlayerActivity.class).setData(rig.uri(rig.video()))
                .putExtra("accountScope", scope)
                .putExtra("title", "Ensaio em estúdio").putExtra("mime", "video/mp4")
                .putExtra("autoplay", false).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return ActivityScenario.launch(launch);
    }

    private static void assertVisible(View view) {
        Rect bounds = new Rect();
        assertTrue(view.getGlobalVisibleRect(bounds));
        // Global visible bounds may round a translated edge by one physical pixel.
        assertTrue("Control is clipped", bounds.height() >= view.getHeight() - 1);
    }

    private static void capture(PlaybackTestRig rig, String name) throws Exception {
        Bitmap screen = InstrumentationRegistry.getInstrumentation().getUiAutomation().takeScreenshot();
        assertNotNull(screen);
        try (FileOutputStream out = new FileOutputStream(new File(rig.context.getExternalFilesDir(null), name))) {
            assertTrue(screen.compress(Bitmap.CompressFormat.PNG, 100, out));
        } finally {
            screen.recycle();
        }
    }
}
