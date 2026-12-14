package com.slasher.app;

import static org.junit.Assert.*;
import org.junit.Test;

public class BrowserMediaTest {
    @Test public void deduplicatesFragmentsAndKeepsSignedQueryAndActiveVideo() {
        BrowserMedia inventory = new BrowserMedia();
        String link = "https://example.org/movie?sig=a%2Fb";
        assertTrue(inventory.add(BrowserMedia.classify(link, "video/mp4", 0)));
        inventory.add(BrowserMedia.classify("https://example.org/other.mp4", "", 0));
        inventory.add(BrowserMedia.classify(link + "#t=3", "video", 3));
        inventory.add(BrowserMedia.classify("https://example.org/song.mp3", "audio", 3));
        assertEquals(3, inventory.choices().size());
        assertEquals(link, inventory.choices().get(0).url);
        assertEquals(BrowserMedia.Kind.AUDIO, inventory.choices().get(2).kind);
    }

    @Test public void onlyRecognizesWholeHttpMedia() {
        for (String url : new String[]{"blob:https://example.org/test", "file:///movie.mp4",
                "https://a:b@example.org/movie.mp4", "https://example.org/seg-24.mp4",
                "https://example.org/a.ts", "https://example.org/frag.m4s", "https://example.org/img.png"}) {
            assertNull(url, BrowserMedia.classify(url, "video", 1));
        }
        assertNull(BrowserMedia.classify("https://example.org/page?q=.mp4", "", 0));
    }

    @Test public void recognizesPlaylistsWithoutTurningThemIntoDownloads() {
        assertEquals(BrowserMedia.Kind.STREAM, BrowserMedia.classify("https://example.org/master.M3U8?v=3", "", 0).kind);
        assertEquals(BrowserMedia.Kind.STREAM, BrowserMedia.classify("https://example.org/live", "application/dash+xml", 0).kind);
        assertEquals("application/x-mpegURL", MediaResolver.manifestType("application/vnd.apple.mpegurl", "live"));
        assertEquals("application/dash+xml", MediaResolver.manifestType("application/octet-stream", "test.MPD"));
        assertEquals("", MediaResolver.manifestType("video/mp4", "file.mp4"));
    }

    @Test public void boundedInventoryKeepsVideoDuringAudioFlood() {
        BrowserMedia inventory = new BrowserMedia();
        inventory.add(BrowserMedia.classify("https://example.org/live.m3u8", "", 0));
        for (int i=0; i<100; i++) inventory.add(BrowserMedia.classify("https://example.org/"+i+".mp3", "", 0));
        assertEquals(32, inventory.choices().size());
        assertEquals(BrowserMedia.Kind.STREAM, inventory.choices().get(0).kind);
    }
}
