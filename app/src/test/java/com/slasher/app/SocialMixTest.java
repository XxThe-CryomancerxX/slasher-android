package com.slasher.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

public final class SocialMixTest {
    @Test public void givesSharedMusicPriorityAndAlternatesBothPeople() {
        JSONArray own = new JSONArray().put(track("aaaaaaaaaaa")).put(track("bbbbbbbbbbb"))
                .put(track("ccccccccccc")).put(track("ddddddddddd"));
        JSONArray friend = new JSONArray().put(track("eeeeeeeeeee")).put(track("bbbbbbbbbbb"))
                .put(track("fffffffffff")).put(track("ggggggggggg"));
        JSONArray mix = SocialMix.sequence(own, friend, Set.of("youtube:ccccccccccc"));
        assertEquals(6, mix.length());
        assertEquals("youtube:bbbbbbbbbbb", mix.optJSONObject(0).optString("trackKey"));
        assertEquals("youtube:aaaaaaaaaaa", mix.optJSONObject(1).optString("trackKey"));
        assertEquals("youtube:eeeeeeeeeee", mix.optJSONObject(2).optString("trackKey"));
        assertFalse(mix.toString().contains("ccccccccccc"));
        assertTrue(mix.optJSONObject(1).optString("uri").startsWith("https://www.youtube.com/watch?v="));
    }

    @Test public void requiresMusicFromBothPeopleAndIgnoresNonPortableLinks() {
        JSONArray own = new JSONArray().put(track("aaaaaaaaaaa"));
        JSONArray invalid = new JSONArray().put(Jsons.of("trackKey", "file:local", "uri", "content://device"));
        assertEquals(0, SocialMix.sequence(own, invalid, Set.of()).length());
    }

    private static JSONObject track(String id) {
        return Jsons.of("trackKey", "youtube:" + id, "title", "Track " + id);
    }
}
