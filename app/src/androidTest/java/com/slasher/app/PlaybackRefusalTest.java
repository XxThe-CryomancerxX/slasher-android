package com.slasher.app;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.Uri;
import android.view.View;
import android.widget.Button;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry;
import androidx.test.runner.lifecycle.Stage;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.lang.reflect.Field;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

/** An owned loopback source refuses delivery without touching any external media server. */
public final class PlaybackRefusalTest {
    @Test public void officialPageRemainsAvailableWhenAudioDeliveryIsForbidden() throws Exception {
        try (PlaybackTestRig rig = new PlaybackTestRig(); RefusingSource origin = new RefusingSource()) {
            String scope = rig.profile("http-refusal");
            assertTrue(LegacyMigration.ensureImported(rig.context, scope).complete);
            String reference = "https://www.youtube.com/watch?v=Sl403Test01";
            JSONObject track = Jsons.of("uri", reference, "title", "Faixa de teste", "mime", "audio/mpeg");
            new MediaFileStore(rig.context).publish(TrackKeys.canonical(track), rig.uri(rig.fixture()), track);
            AtomicReference<MainActivity.Bridge> bridge = new AtomicReference<>();
            rig.activity.onActivity(activity -> bridge.set(activity.new Bridge()));
            assertTrue(new JSONObject(bridge.get().playOnlineTrack(track.toString())).optBoolean("ok"));
            PlaybackTestRig.until(() -> PlaybackService.nowPlaying().optBoolean("playing"), "approved local copy playing");
            PlaybackTestRig.until(() -> PlaybackTestRig.value(() -> currentPlayer() != null), "player opened");

            // Substitute only the decoder's transport, after the normal music entry point
            // has opened the player with an ordinary public page as its logical identity.
            Field live = PlaybackService.class.getDeclaredField("live");
            Field field = PlaybackService.class.getDeclaredField("engine");
            live.setAccessible(true);
            field.setAccessible(true);
            PlaybackEngine engine = (PlaybackEngine) field.get(live.get(null));
            PlaybackTestRig.main(() -> engine.setSource(origin.url(), 0, true));
            PlaybackTestRig.until(() -> {
                JSONObject state = PlaybackService.nowPlaying();
                return "error".equals(state.optString("status")) && !state.optString("error").isEmpty();
            }, "transport refusal delivered to music playback");

            JSONObject state = PlaybackService.nowPlaying();
            System.out.println("FIXTURE_HTTP_STATUS 403 requests=" + origin.requests.get());
            assertEquals("the refusal must not be retried", 1, origin.requests.get());
            assertTrue(state.optString("error"), state.optString("error").contains("HTTP 403"));
            assertEquals(reference, state.optString("uri"));

            Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
            IntentFilter destination = new IntentFilter(Intent.ACTION_VIEW);
            destination.addCategory(Intent.CATEGORY_BROWSABLE);
            destination.addDataScheme("https");
            destination.addDataAuthority("www.youtube.com", null);
            destination.addDataPath("/watch", android.os.PatternMatcher.PATTERN_LITERAL);
            Instrumentation.ActivityMonitor monitor = instrumentation.addMonitor(destination, null, true);
            try {
                Field source = PlayerUi.class.getDeclaredField("openSource");
                Field playerUi = PlayerActivity.class.getDeclaredField("ui");
                source.setAccessible(true);
                playerUi.setAccessible(true);
                PlaybackTestRig.until(() -> PlaybackTestRig.value(() -> {
                    var activity = currentPlayer();
                    if (activity == null) return false;
                    View error = activity.findViewById(R.id.player_error);
                    return error != null && error.isShown()
                            && activity.findViewById(R.id.player_retry).getVisibility() == View.GONE;
                }), "retry hidden on the visible error card");
                PlaybackTestRig.main(() -> {
                    try {
                        Button open = (Button) source.get(playerUi.get(currentPlayer()));
                        assertTrue(open.isShown());
                        assertTrue(open.performClick());
                    } catch (IllegalAccessException e) { throw new AssertionError(e); }
                });
                PlaybackTestRig.until(() -> monitor.getHits() == 1, "official watch page intent");
                assertEquals(1, origin.requests.get());
            } finally {
                instrumentation.removeMonitor(monitor);
            }
        }
    }

    private static PlayerActivity currentPlayer() {
        for (Activity activity : ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED)) {
            if (activity instanceof PlayerActivity player) return player;
        }
        return null;
    }

    private static final class RefusingSource implements AutoCloseable {
        final AtomicInteger requests = new AtomicInteger();
        private final ServerSocket server;

        RefusingSource() throws IOException {
            server = new ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"));
            Thread worker = new Thread(() -> {
                while (!server.isClosed()) try (Socket socket = server.accept()) {
                    BufferedReader reader = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.US_ASCII));
                    if (reader.readLine() == null) continue;
                    String line;
                    while ((line = reader.readLine()) != null && !line.isEmpty()) { /* Consume request headers only. */ }
                    requests.incrementAndGet();
                    socket.getOutputStream().write(("HTTP/1.1 403 Forbidden\r\n"
                            + "Content-Length: 0\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                } catch (IOException closed) {
                    if (server.isClosed()) return;
                }
            }, "http-refusal-fixture");
            worker.setDaemon(true);
            worker.start();
        }

        Uri url() { return Uri.parse("http://127.0.0.1:" + server.getLocalPort() + "/sample.mp3"); }
        @Override public void close() throws IOException { server.close(); }
    }
}
