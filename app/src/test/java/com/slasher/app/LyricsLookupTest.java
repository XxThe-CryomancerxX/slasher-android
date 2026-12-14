package com.slasher.app;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import static org.junit.Assert.*;

public class LyricsLookupTest {
    @Test public void cleansVideoAndFilenameMetadataWithoutStrippingRecordingVersion() {
        LyricsLookup.Track track = LyricsLookup.track("01 - João Silva — Noite Azul (Vídeo Oficial).mp3", "", "", 180000);
        assertEquals("João Silva", track.artist);
        assertEquals("Noite Azul", track.title);
        assertEquals("Noite Azul (Ao Vivo)", LyricsLookup.track("Noite Azul (Ao Vivo)", "João Silva", "", 180000).title);
    }

    @Test public void recognizesVideoFilenameAndUploaderCredits() {
        LyricsLookup.Track track = LyricsLookup.track(
                "03. João Silva—Noite Azul | Official Lyric Video.mp4", "João SilvaVEVO", "", 180000);
        assertEquals("João Silva", track.artist);
        assertEquals("Noite Azul", track.title);
    }

    @Test public void keepsAnUncreditedRecordingVersionInTheTitle() {
        LyricsLookup.Track track = LyricsLookup.track("Noite Azul — Ao Vivo (Vídeo Oficial)", "<unknown>", "", 180000);
        assertEquals("", track.artist);
        assertEquals("Noite Azul — Ao Vivo", track.title);
    }

    @Test public void returnsPlainLyricsForAnUncreditedTrackWithACloseDuration() throws Exception {
        LyricsLookup.Track track = LyricsLookup.track("Riscos na Areia", "<unknown>", "", 180000);
        JSONObject result = LyricsLookup.find(track, false, path -> {
            assertEquals("/api/search?track_name=Riscos+na+Areia", path);
            return new JSONArray()
                    .put(row("Riscos na Areia", "Lua", "Maré", 179))
                    .put(row("Riscos na Areia", "Outro Artista", "", 210))
                    .put(row("Riscos na Areia (Ao Vivo)", "Lua", "", 180));
        });
        assertNotNull(result);
        assertEquals("Lua", result.optString("artistName"));
        assertEquals("Synthetic line", result.optString("plainLyrics"));
        assertFalse(result.has("syncedLyrics"));
    }

    @Test public void rejectsUncreditedTracksWithCompetingArtistsOrNoDuration() throws Exception {
        LyricsLookup.Track track = LyricsLookup.track("Riscos na Areia", "", "", 180000);
        int[] requests = {0};
        assertNull(LyricsLookup.find(track, false, path -> {
            requests[0]++;
            return new JSONArray()
                    .put(row("Riscos na Areia", "Lua", "", 180))
                    .put(row("Riscos na Areia", "Outro Artista", "", 182));
        }));
        assertEquals(1, requests[0]);

        LyricsLookup.Track undated = LyricsLookup.track("Riscos na Areia", "", "", 0);
        assertNull(LyricsLookup.find(undated, false, path -> {
            fail("An uncredited track needs a measured duration before searching");
            return null;
        }));
    }

    @Test public void matchesAccentsAndGuestCreditsButRejectsAnotherRecording() {
        LyricsLookup.Track track = LyricsLookup.track("Noite Azul (feat. Lua)", "João Silva & Lua", "Maré", 180000);
        assertNotNull(LyricsLookup.select(new JSONArray().put(row("Noite Azul", "Joao Silva", "Maré", 181)), track, false));
        assertNull(LyricsLookup.select(new JSONArray().put(row("Noite Azul (Live)", "Joao Silva", "Maré", 180)), track, false));
        assertNull(LyricsLookup.select(new JSONArray().put(row("Noite Azul", "Outro Artista", "Maré", 180)), track, false));
    }

    @Test public void nearbyOrUnknownDurationUsesPlainLyricsAndRejectsAmbiguity() {
        LyricsLookup.Track track = LyricsLookup.track("Noite Azul", "João Silva", "", 180000);
        JSONObject fallback = LyricsLookup.select(new JSONArray().put(row("Noite Azul", "João Silva", "", 185)), track, false);
        assertNotNull(fallback);
        assertFalse(fallback.has("syncedLyrics"));
        assertEquals("Synthetic line", fallback.optString("plainLyrics"));
        assertNull(LyricsLookup.select(new JSONArray().put(row("Noite Azul", "João Silva", "", 220)), track, false));

        LyricsLookup.Track unknown = LyricsLookup.track("Noite Azul", "João Silva", "", 0);
        assertNotNull(LyricsLookup.select(new JSONArray().put(row("Noite Azul", "João Silva", "", 180)), unknown, false));
        assertNull(LyricsLookup.select(new JSONArray()
                .put(row("Noite Azul", "João Silva", "One", 180))
                .put(row("Noite Azul", "João Silva", "Two", 196)), unknown, false));
    }

    @Test public void breaksTiesWithAlbumAndKeepsUsablePlainTextFromMalformedLrc() throws Exception {
        LyricsLookup.Track track = LyricsLookup.track("Noite Azul", "João Silva", "Maré", 180000);
        JSONObject other = row("Noite Azul", "João Silva", "Other", 180).put("id", 8);
        JSONObject album = row("Noite Azul", "João Silva", "Maré", 180).put("id", 9);
        assertEquals(9, LyricsLookup.select(new JSONArray().put(other).put(album), track, false).optInt("id"));
        album.put("syncedLyrics", "Invalid timing");
        album.put("plainLyrics", "Synthetic fallback");
        assertEquals("Synthetic fallback",
                LyricsLookup.select(new JSONArray().put(album), track, false).optString("plainLyrics"));
    }

    @Test public void searchesUsingVideoCreditsWhenUploaderDoesNotMatch() throws Exception {
        LyricsLookup.Track track = LyricsLookup.track("João Silva — Noite Azul (Vídeo Oficial)",
                "Fan Channel", "", 180000);
        java.util.List<String> requests = new java.util.ArrayList<>();
        JSONObject result = LyricsLookup.find(track, true, path -> {
            requests.add(path);
            if (path.startsWith("/api/search?q=")) {
                return new JSONArray().put(row("Noite Azul", "Joao Silva", "", 180));
            }
            return null;
        });
        assertNotNull(result);
        assertEquals(3, requests.size());
        assertTrue(requests.get(0).startsWith("/api/get?track_name=Noite+Azul&artist_name=Jo"));
        assertFalse(requests.get(1).contains("Fan+Channel"));
        assertEquals("/api/search?q=joao+silva+noite+azul", requests.get(2));
    }

    @Test public void videoCreditsFindTimedResultWithoutQueryingUploader() throws Exception {
        LyricsLookup.Track track = LyricsLookup.track("Lua_-_Noite_Azul | Letra | HD.mp3", "Fan Channel", "", 180000);
        int[] calls = {0};
        JSONObject result = LyricsLookup.find(track, true, path -> {
            calls[0]++;
            assertTrue(path.contains("track_name=Noite+Azul&artist_name=Lua"));
            return row("Noite Azul", "Lua", "", 180);
        });
        assertEquals(1, calls[0]);
        assertTrue(result.has("syncedLyrics"));
    }

    @Test public void strippedCreditsRecoverSyncedLyricsWithoutMixingVersions() throws Exception {
        LyricsLookup.Track track = LyricsLookup.track("Noite Azul (feat. Sol) [Visualizer]", "Lua & Sol", "", 180000);
        JSONObject result = LyricsLookup.find(track, false, path -> {
            if (!path.equals("/api/search?track_name=Noite+Azul&artist_name=Lua")) return null;
            return new JSONArray().put(row("Noite Azul (Live)", "Lua", "", 180))
                    .put(row("Noite Azul", "Lua", "", 181));
        });
        assertTrue(result.has("syncedLyrics"));
        assertEquals(181, result.getInt("duration"));
    }

    @Test public void keepsVerifiedPlainLyricsWhenSearchIsUnavailable() throws Exception {
        LyricsLookup.Track track = LyricsLookup.track("Mar", "Lua", "", 180000);
        JSONObject result = LyricsLookup.find(track, false, path -> {
            if (path.startsWith("/api/get?")) return Jsons.of("trackName","Mar","artistName","Lua",
                    "duration",180,"plainLyrics","Texto de teste");
            throw new IOException("offline");
        });
        assertEquals("Texto de teste", result.getString("plainLyrics"));
    }

    @Test public void rejectsConflictingTextEvenWithIdenticalDurations() throws Exception {
        LyricsLookup.Track track = LyricsLookup.track("Mar", "Lua", "", 180000);
        assertNull(LyricsLookup.select(new JSONArray().put(row("Mar","Lua","",180))
                .put(row("Mar","Lua","",180).put("syncedLyrics","[00:02.00] Outra letra")), track, false));
    }

    @Test public void usesOneRequestWhenTheExactRecordingHasSyncedLyrics() throws Exception {
        LyricsLookup.Track track = LyricsLookup.track("Noite Azul", "João Silva", "", 180000);
        JSONObject result = LyricsLookup.find(track, false, path -> {
            assertTrue(path.startsWith("/api/get?"));
            return row("Noite Azul", "João Silva", "", 180);
        });
        assertNotNull(result);
        assertTrue(result.has("syncedLyrics"));
    }

    @Test public void usesSecondaryPlainLyricsIfPrimaryFails() throws Exception {
        LyricsLookup.Track track = LyricsLookup.track("Noite & Mar (feat. Lua)", "João / Ana", "", 180000);
        JSONObject result = LyricsLookup.find(track, false, path -> {
            throw new IOException("Unavailable");
        }, path -> {
            assertEquals("/v1/Jo%C3%A3o%20%2F%20Ana/Noite%20%26%20Mar", path);
            return Jsons.of("lyrics", "[00:04.00] Plain fallback");
        });
        assertNotNull(result);
        assertEquals("Plain fallback", result.optString("plainLyrics"));
        assertEquals("lyrics.ovh", result.optString("source"));
        assertFalse(result.has("syncedLyrics"));
    }

    @Test public void retainsPrimaryMatchAndStopsOnInterruption() throws Exception {
        LyricsLookup.Track track = LyricsLookup.track("Noite Azul", "Lua", "", 180000);
        LyricsLookup.Provider unexpected = path -> {
            fail("Secondary provider should be skipped");
            return null;
        };
        JSONObject result = LyricsLookup.find(track, false,
                path -> row("Noite Azul", "Lua", "", 180), unexpected);
        assertTrue(result.has("syncedLyrics"));
        assertEquals("LRCLIB", result.optString("source"));
        assertThrows(InterruptedException.class, () -> LyricsLookup.find(track, false, path -> {
            throw new InterruptedException();
        }, unexpected));
    }

    @Test public void skipsSecondarySearchForUnidentifiedTracks() throws Exception {
        LyricsLookup.Track track = LyricsLookup.track("Noite Azul", "", "", 180000);
        assertNull(LyricsLookup.find(track, false, path -> null, path -> {
            fail("Secondary provider requires an artist");
            return null;
        }));
    }

    @Test public void recognizesUtf8AndUtf16EmbeddedLyrics() throws Exception {
        byte[] utf8 = id3Lyrics(4, 3, "Writer", "Synthetic lyric\nAnother line");
        byte[] utf16 = id3Lyrics(3, 1, "Writer", "Canção sintética");
        assertEquals("Synthetic lyric\nAnother line", EmbeddedLyrics.read(new ByteArrayInputStream(utf8)));
        assertEquals("Canção sintética", EmbeddedLyrics.read(new ByteArrayInputStream(utf16)));
    }

    @Test public void discardsTruncatedLyricsAndKeepsEmbeddedTagsUnsychronized() throws Exception {
        byte[] valid = id3Lyrics(4, 3, "", "[00:04.00] Embedded line");
        assertEquals("Embedded line", EmbeddedLyrics.read(new ByteArrayInputStream(valid)));
        assertEquals("", EmbeddedLyrics.read(new ByteArrayInputStream(java.util.Arrays.copyOf(valid, valid.length - 2))));
        assertEquals("", EmbeddedLyrics.read(new ByteArrayInputStream(new byte[10])));
    }

    private static byte[] id3Lyrics(int version, int encoding, String description, String lyrics) throws Exception {
        ByteArrayOutputStream frame = new ByteArrayOutputStream();
        frame.write(new byte[] {(byte) encoding, 'p', 'o', 'r'});
        if (encoding == 1) {
            frame.write(description.getBytes(StandardCharsets.UTF_16));
            frame.write(new byte[] {0, 0});
            frame.write(lyrics.getBytes(StandardCharsets.UTF_16));
        } else {
            frame.write(description.getBytes(StandardCharsets.UTF_8));
            frame.write(0);
            frame.write(lyrics.getBytes(StandardCharsets.UTF_8));
        }
        ByteArrayOutputStream tag = new ByteArrayOutputStream();
        tag.write(new byte[] {'I', 'D', '3', (byte) version, 0, 0, 0, 0,
                (byte) ((10 + frame.size()) >> 7), (byte) ((10 + frame.size()) & 0x7f)});
        tag.write(new byte[] {'U', 'S', 'L', 'T', 0, 0, 0, (byte) frame.size(), 0, 0});
        frame.writeTo(tag);
        return tag.toByteArray();
    }

    private static JSONObject row(String title, String artist, String album, int seconds) {
        return Jsons.of("trackName", title, "artistName", artist, "albumName", album,
                "duration", seconds, "syncedLyrics", "[00:04.00] Synthetic line");
    }
}
