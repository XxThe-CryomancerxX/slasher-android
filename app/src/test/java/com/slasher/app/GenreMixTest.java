// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;

import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

public final class GenreMixTest {
    @Test public void publicOnlineAndPortableTracksKeepBoundedGenreMetadata() {
        JSONObject track = OnlineTrack.clean(Jsons.of("uri", "https://www.youtube.com/watch?v=aaaaaaaaaaa",
                "genre", "  Alternativo  ", "genreTags", new JSONArray(List.of("alternative rock", "chill"))));
        JSONObject portable = TrackKeys.portable(track);
        assertEquals("Alternativo", portable.optString("genre"));
        assertEquals("rock", portable.optJSONArray("genreTags").optString(0));
        assertEquals(1, portable.optJSONArray("genreTags").length());
    }

    @Test public void listeningOrdersStylesAndBuildsSeparateFamiliarAndDiscoveryPlaylists() {
        List<JSONObject> tracks = new ArrayList<>();
        for (int i = 0; i < 9; i++) tracks.add(track(i, "Rock artist " + (i < 4 ? "A" : i), "(17)", "Rock song " + i));
        for (int i = 9; i < 15; i++) tracks.add(track(i, "Pop artist " + i, "Indie pop", "Pop song " + i));
        Map<String, Double> history = Map.of(key(0), 10d, key(1), 8d, key(4), 5d);
        List<JSONObject> groups = mixes(tracks, history);
        assertEquals(List.of("rock", "pop"), List.of(groups.get(0).optString("id"), groups.get(1).optString("id")));
        JSONArray rock = groups.get(0).optJSONArray("mixes");
        assertEquals(2, rock.length());
        JSONObject familiar = rock.optJSONObject(0), exploration = rock.optJSONObject(1);
        assertEquals("history", familiar.optString("basis"));
        assertEquals("Para explorar", exploration.optString("variant"));
        JSONArray played = familiar.optJSONArray("items");
        assertEquals(key(0), played.optJSONObject(0).optString("trackKey"));
        assertNotEquals(played.optJSONObject(0).optString("artist"), played.optJSONObject(1).optString("artist"));
        assertTrue(Collections.disjoint(keys(played), keys(exploration.optJSONArray("items"))));
        assertTrue(Collections.disjoint(history.keySet(), keys(exploration.optJSONArray("items"))));
        Collections.reverse(tracks);
        assertEquals(new JSONArray(groups).toString(), new JSONArray(mixes(tracks, history)).toString());
    }

    @Test public void clearlyMarksFallbackAndAvoidsUnmarkedOrConflictingStyleGuesses() {
        List<JSONObject> tracks = List.of(
                track(0, "Banda A", "Rock", "Um"),
                track(1, "Banda A", "Indie rock", "Dois"),
                track(2, "Banda A", "", "Três"),
                track(3, "Banda B", "", "Quatro [Estilo: Rock]"),
                track(4, "Banda C", "", "Rock da minha vida"),
                track(5, "Banda E", "Rock; Hip-hop", "Cinco"),
                track(6, "Banda D", "", "Eletrônica do coração"));
        JSONObject group = mixes(tracks, Map.of()).get(0);
        JSONObject mix = group.optJSONArray("mixes").optJSONObject(0);
        assertEquals("rock", group.optString("id"));
        assertEquals("library", mix.optString("basis"));
        assertTrue(mix.optBoolean("approximate"));
        assertEquals(Set.of(key(0), key(1), key(2), key(3)), keys(mix.optJSONArray("items")));
        List<JSONObject> conflictingArtist = new ArrayList<>(tracks);
        conflictingArtist.add(track(7, "Banda A", "Pop", "Faixa de outro gênero"));
        assertFalse(keys(mixes(conflictingArtist, Map.of()).get(0)
                .optJSONArray("mixes").optJSONObject(0).optJSONArray("items")).contains(key(2)));
        List<JSONObject> fallbackTracks = List.of(tracks.get(2), tracks.get(4), tracks.get(6));
        assertEquals("library", mixes(fallbackTracks, Map.of()).get(0).optString("id"));
        assertTrue(mixes(fallbackTracks.subList(0, 2), Map.of()).isEmpty());
    }

    @Test public void excludesUnavailableHiddenAndDuplicateRecordingsBeforeCountingStyles() {
        List<JSONObject> tracks = List.of(
                track(0, "Cantora A", "Samba", "Canção"),
                track(1, "Cantora A", "Samba", "Canção"),
                track(2, "Cantor B", "Samba", "Outra"),
                track(3, "Cantor C", "Samba", "Terceira"),
                Jsons.put(track(4, "Cantor D", "Samba", "Quarta"), "missing", true),
                track(5, "Cantor E", "Samba", "Quinta"),
                track(6, "Cantor F", "Samba", "Sexta"));
        JSONArray groups = GenreMixes.build(tracks, Map.of(key(1), 5d, key(5), 20d),
                Set.of(key(5)), Set.of("name:cantor f"), "2026-12-07");
        JSONArray items = groups.optJSONObject(0).optJSONArray("mixes").optJSONObject(0).optJSONArray("items");
        assertEquals(Set.of(key(1), key(2), key(3)), keys(items));
    }

    @Test public void duplicateWithBetterMetadataRetainsAudibleHistory() {
        List<JSONObject> tracks = List.of(
                track(0, "Cantora A", "", "Canção"),
                track(1, "Cantora A", "Samba", "Canção"),
                track(2, "Cantor B", "Samba", "Outra"),
                track(3, "Cantor C", "Samba", "Terceira"));
        JSONObject mix = mixes(tracks, Map.of(key(0), 4d)).get(0).optJSONArray("mixes").optJSONObject(0);
        assertEquals("history", mix.optString("basis"));
        assertEquals(key(1), mix.optJSONArray("items").optJSONObject(0).optString("trackKey"));
    }

    private static List<JSONObject> mixes(List<JSONObject> tracks, Map<String, Double> history) {
        JSONArray data = GenreMixes.build(tracks, history, Set.of(), Set.of(), "2026-12-07");
        List<JSONObject> groups = new ArrayList<>();
        for (int i = 0; i < data.length(); i++) groups.add(data.optJSONObject(i));
        return groups;
    }

    private static Set<String> keys(JSONArray items) {
        Set<String> keys = new HashSet<>();
        for (int i = 0; i < items.length(); i++) keys.add(items.optJSONObject(i).optString("trackKey"));
        return keys;
    }

    private static JSONObject track(int id, String artist, String genre, String title) {
        String key = key(id);
        return Jsons.of("trackKey", key, "uri", "https://www.youtube.com/watch?v=" + key.substring(8),
                "artist", artist, "title", title, "genre", genre, "mime", "audio/*");
    }

    private static String key(int id) { return "youtube:aaaaaaaaa" + String.format(java.util.Locale.ROOT, "%02d", id); }
}
