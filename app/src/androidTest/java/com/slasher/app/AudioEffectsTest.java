package com.slasher.app;

import androidx.media3.common.C;
import androidx.media3.common.audio.AudioProcessor;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

/** Verifies real PCM transformation and the active service's settings path. */
public class AudioEffectsTest {
    @Test public void pcmChangesWhenEnabledAndReturnsToExactBypass() throws Exception {
        PcmEqualizer equalizer = new PcmEqualizer();
        equalizer.configure(new AudioProcessor.AudioFormat(48000, 2, C.ENCODING_PCM_16BIT));
        equalizer.flush(AudioProcessor.StreamMetadata.DEFAULT);
        equalizer.queueInput(AudioProcessor.EMPTY_BUFFER);
        assertFalse(equalizer.getOutput().hasRemaining());
        ByteBuffer original = tone();

        equalizer.queueInput(original.duplicate().order(ByteOrder.nativeOrder()));
        assertEquals(original, equalizer.getOutput());

        equalizer.setCurve(true, new int[]{600, 0, 0, 0, 0});
        equalizer.queueInput(original.duplicate().order(ByteOrder.nativeOrder()));
        ByteBuffer filtered = equalizer.getOutput();
        assertEquals(original.remaining(), filtered.remaining());
        assertNotEquals(original, filtered);

        equalizer.setCurve(false, new int[EqualizerFilter.bandCount()]);
        equalizer.queueInput(original.duplicate().order(ByteOrder.nativeOrder()));
        ByteBuffer turningOff = equalizer.getOutput();
        int afterFadeBytes = 480 * 4;
        original.position(afterFadeBytes);
        turningOff.position(afterFadeBytes);
        assertEquals(original, turningOff);
    }

    @Test public void editsAndNamedCurvesReachThePlayingService() throws Exception {
        try (PlaybackTestRig rig = new PlaybackTestRig()) {
            rig.context.getSharedPreferences(AudioSettings.PREFERENCES, 0).edit().clear().commit();
            String scope = rig.profile("music-equalizer");
            JSONObject row = new MediaFileStore(rig.context).index(rig.uri(rig.fixture()));
            new QueueStore(rig.context, scope).replace(new JSONArray().put(row), row.optString("trackKey"));
            Object client = PlaybackTestRig.client(rig.context, scope);
            try {
                PlaybackTestRig.connect(client);
                PlaybackTestRig.command(client, "play", new JSONObject());
                PlaybackTestRig.until(() -> PlaybackTestRig.snapshot(client).optBoolean("playing"), "music for EQ");

                PlaybackTestRig.command(client, "audio", Jsons.of("equalizerEnabled", true, "band", 0, "level", 900));
                PlaybackTestRig.until(() -> band(client, true, 900), "first band applied");
                assertTrue(new AudioSettings(rig.context).savePreset("Fones"));

                PlaybackTestRig.command(client, "audio", Jsons.of("preset", 0));
                PlaybackTestRig.until(() -> band(client, true, 0), "flat preset applied");
                new AudioSettings(rig.context).loadPreset("Fones");
                PlaybackTestRig.until(() -> band(client, true, 900), "named curve restored");

                PlaybackTestRig.command(client, "audio", Jsons.of("equalizerEnabled", false));
                PlaybackTestRig.until(() -> band(client, false, 900), "disabled with saved gains intact");
                assertTrue(PlaybackTestRig.snapshot(client).optBoolean("playing"));
                new AudioSettings(rig.context).removePreset("Fones");
                assertEquals(0, new AudioSettings(rig.context).customNames().length());
            } finally {
                PlaybackTestRig.closeClient(client);
                rig.context.getSharedPreferences(AudioSettings.PREFERENCES, 0).edit().clear().commit();
            }
        }
    }

    private static boolean band(Object client, boolean enabled, int gain) {
        JSONObject eq = PlaybackTestRig.snapshot(client).optJSONObject("equalizer");
        if (eq == null || !eq.optBoolean("available") || eq.optBoolean("enabled") != enabled) return false;
        JSONArray bands = eq.optJSONArray("bands");
        JSONObject first = bands == null ? null : bands.optJSONObject(0);
        return first != null && first.optInt("level") == gain;
    }

    private static ByteBuffer tone() {
        ByteBuffer samples = ByteBuffer.allocateDirect(4800 * 4).order(ByteOrder.nativeOrder());
        for (int frame = 0; frame < 4800; frame++) {
            samples.putShort((short)(12000 * Math.sin(2 * Math.PI * 60 * frame / 48000)));
            samples.putShort((short)(12000 * Math.sin(2 * Math.PI * 3600 * frame / 48000)));
        }
        samples.flip();
        return samples;
    }
}
