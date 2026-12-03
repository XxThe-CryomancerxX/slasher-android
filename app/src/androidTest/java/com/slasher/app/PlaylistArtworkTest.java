package com.slasher.app;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.net.Uri;
import android.webkit.WebResourceResponse;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class PlaylistArtworkTest {
    @Test public void loadsEmbeddedArtworkForALocalLeadOnFirstDisplay() throws Exception {
        try (PlaybackTestRig rig = new PlaybackTestRig(false)) {
            String scope = rig.profile("playlist-embedded-cover");
            MusicRepository music = new MusicRepository(rig.context, scope);
            String id = music.createCollection("playlist", "Faixa local").getString("id");
            Uri audio = rig.uri(rig.fixture());
            assertTrue(music.addToCollection(id, audio.toString()).getBoolean("ok"));
            JSONObject first = firstPlaylist(new LibraryStore(rig.context, scope)).getJSONObject("firstTrack");
            WebResourceResponse art = ArtworkStore.intercept(rig.context, Uri.parse(first.getString("artworkPath")));
            assertEquals(200, art.getStatusCode());
            try (InputStream input = art.getData()) {
                Bitmap bitmap = BitmapFactory.decodeStream(input);
                assertNotNull(bitmap);
                bitmap.recycle();
            }
        }
    }

    @Test public void automaticCoverFollowsSavedOrderAndRestoresAfterRemovingCustomCover() throws Exception {
        try (PlaybackTestRig rig = new PlaybackTestRig(false)) {
            String scope = rig.profile("playlist-auto-cover");
            LibraryStore library = new LibraryStore(rig.context, scope);
            MusicRepository music = new MusicRepository(rig.context, scope);
            String id = music.createCollection("playlist", "Ordem salva").getString("id");
            String noArt = "https://www.youtube.com/watch?v=aaaaaaaaaaa";
            String art = "https://www.youtube.com/watch?v=bbbbbbbbbbb";
            String thumbnail = "https://slasher.local/thumbnail/bbbbbbbbbbb";
            library.mutate("track.upsert", Jsons.of("uri", noArt, "title", "Sem capa"));
            library.mutate("track.upsert", Jsons.of("uri", art, "title", "Com capa", "thumbnailPath", thumbnail));
            assertEquals("", autoThumbnail(library));
            assertTrue(music.addToCollection(id, noArt).getBoolean("ok"));
            assertTrue(music.addToCollection(id, art).getBoolean("ok"));
            assertEquals("", autoThumbnail(library));
            assertTrue(music.moveCollectionTrack(id, art, -1).getBoolean("ok"));
            assertEquals(thumbnail, autoThumbnail(library));
            PlaylistArtwork.save(rig.context, scope, id, image(rig, Color.BLUE));
            assertFalse(firstPlaylist(library).getString("coverPath").isEmpty());
            PlaylistArtwork.remove(rig.context, scope, id);
            assertEquals(thumbnail, autoThumbnail(library));
            assertTrue(music.removeFromCollection(id, art).getBoolean("ok"));
            assertEquals("", autoThumbnail(library));
        }
    }

    private static JSONObject firstPlaylist(LibraryStore library) throws Exception {
        return library.page("playlists", "", "name", 0, 1).getJSONArray("items").getJSONObject(0);
    }

    private static String autoThumbnail(LibraryStore library) throws Exception {
        JSONObject first = firstPlaylist(library).optJSONObject("firstTrack");
        return first == null ? "" : first.optString("thumbnailPath");
    }

    @Test public void coverAndDescriptionPersistAndCoverIsScopedToItsAccount() throws Exception {
        try (PlaybackTestRig rig = new PlaybackTestRig(false)) {
            String scope = rig.profile("playlist-cover");
            MusicRepository music = new MusicRepository(rig.context, scope);
            String id = music.createCollection("playlist", "Estação Noturna").getString("id");
            assertTrue(music.customizePlaylist(id, "Estação Noturna", "Gravações para a viagem").getBoolean("ok"));
            Uri original = image(rig, Color.BLUE);
            PlaylistArtwork.save(rig.context, scope, id, original);
            JSONObject reopened = new MusicRepository(rig.context, scope).page("playlists", "", "name", 0, 10)
                    .getJSONArray("items").getJSONObject(0);
            assertEquals("Gravações para a viagem", reopened.getString("description"));
            Uri url = Uri.parse(reopened.getString("coverPath"));
            assertEquals(200, PlaylistArtwork.intercept(rig.context, url).getStatusCode());
            assertCover(rig, url, true);

            try {
                PlaylistArtwork.save(rig.context, scope, id, rig.uri(rig.fixture()));
                fail("Audio files cannot replace playlist art");
            } catch (IOException expected) {}
            assertCover(rig, url, true);
            PlaylistArtwork.save(rig.context, scope, id, image(rig, Color.RED));
            assertCover(rig, Uri.parse(PlaylistArtwork.url(rig.context, scope, id)), false);

            try {
                rig.profile("playlist-cover-other");
                assertEquals(404, PlaylistArtwork.intercept(rig.context, url).getStatusCode());
                try {
                    PlaylistArtwork.requirePlaylist(rig.context, scope, id);
                    fail("An old account's cover picker cannot write after switching accounts");
                } catch (IllegalArgumentException expected) {}
            } finally {
                PlaylistArtwork.remove(rig.context, scope, id);
            }
            assertEquals("", PlaylistArtwork.url(rig.context, scope, id));
        }
    }

    private static Uri image(PlaybackTestRig rig, int color) throws Exception {
        File image = new File(rig.fixture().getParentFile(), "cover-test-" + color + ".png");
        rig.files.add(image);
        Bitmap bitmap = Bitmap.createBitmap(1200, 800, Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(color);
        try (FileOutputStream output = new FileOutputStream(image)) {
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output));
        } finally {
            bitmap.recycle();
        }
        return rig.uri(image);
    }

    private static void assertCover(PlaybackTestRig rig, Uri url, boolean blue) throws Exception {
        WebResourceResponse response = PlaylistArtwork.intercept(rig.context, url);
        try (InputStream stream = response.getData()) {
            Bitmap cover = BitmapFactory.decodeStream(stream);
            assertNotNull(cover);
            assertTrue(cover.getWidth() <= 1024);
            int sample = cover.getPixel(10, 10);
            assertEquals(blue, Color.blue(sample) > Color.red(sample));
            cover.recycle();
        }
    }
}
