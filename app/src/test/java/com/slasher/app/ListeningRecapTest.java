package com.slasher.app;

import java.time.YearMonth;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class ListeningRecapTest {
    private static final YearMonth CURRENT = YearMonth.of(2026, 2);

    @Test public void annualRankingCombinesAllTracksAcrossMonthsAndKeepsBucketTotals() throws Exception {
        JSONArray history = new JSONArray()
                .put(month("2025-01", 300_000, 4, Jsons.of("blue", listen(180_000, 1), "shore", listen(120_000, 3))))
                .put(month("2025-12", 290_000, 4, Jsons.of("shore", listen(120_000, 2), "else", listen(130_000, 1))))
                .put(month("2026-01", 900_000, 9, Jsons.of("blue", listen(900_000, 9))));
        JSONObject recap = ListeningRecap.summarize("2025", CURRENT, history, keys -> Map.of(
                "blue", track("Pista Azul", "Estúdio Luz"), "shore", track("A Margem", "ESTUDIO LUZ"),
                "else", track("Rua Vazia", "Duo Solar")));
        assertEquals(590_000, recap.getLong("listenedMs"));
        assertEquals(8, recap.getLong("plays"));
        assertEquals(3, recap.getInt("trackCount"));
        assertEquals(2, recap.getInt("artistCount"));
        assertEquals("shore", recap.getJSONArray("topTracks").getJSONObject(0).getString("trackKey"));
        assertEquals(420_000, recap.getJSONArray("topArtists").getJSONObject(0).getLong("listenedMs"));
        assertTrue(recap.getBoolean("closed"));
        assertEquals("2025-01", recap.getString("peakMonth"));
        assertEquals(12, recap.getJSONArray("months").length());
        assertEquals(0, recap.getJSONArray("months").getJSONObject(1).getLong("listenedMs"));
        assertTrue(recap.getBoolean("detailsIncomplete"));
    }

    @Test public void currentPeriodUsesOnlyRecordedAndElapsedMonths() throws Exception {
        JSONArray history = new JSONArray()
                .put(month("2026-01", 20_000, 1, Jsons.of("blue", listen(20_000, 1))))
                .put(month("2026-02", 35_000, 0, Jsons.of("blue", listen(35_000, 0))))
                .put(month("2026-03", 40_000, 1, Jsons.of("future", listen(40_000, 1))));
        JSONObject year = ListeningRecap.summarize("2026", CURRENT, history, keys -> Map.of());
        assertFalse(year.getBoolean("closed"));
        assertEquals(55_000, year.getLong("listenedMs"));
        assertEquals(2, year.getJSONArray("months").length());
        assertEquals(1, year.getInt("trackCount"));
        assertEquals(0, year.getJSONArray("topTracks").length());
        JSONObject month = ListeningRecap.summarize("2026-02", CURRENT, history,
                keys -> Map.of("blue", track("Pista Azul", "Estúdio Luz")));
        assertEquals(35_000, month.getLong("listenedMs"));
        assertEquals(0, month.getLong("plays"));
        assertFalse(month.getBoolean("closed"));
        assertFalse(month.getBoolean("detailsIncomplete"));
    }

    @Test public void emptyPeriodsAndInvalidDatesHaveExplicitResults() throws Exception {
        JSONObject recap = ListeningRecap.summarize("2025-06", CURRENT, new JSONArray(), keys -> Map.of());
        assertEquals(0, recap.getLong("listenedMs"));
        assertTrue(recap.getBoolean("closed"));
        assertEquals("", recap.getString("peakMonth"));
        assertFalse(recap.getBoolean("detailsIncomplete"));
        for (String invalid : new String[]{"25", "2026-13", "2026-03", "2027", "1969"}) {
            try {
                ListeningRecap.summarize(invalid, CURRENT, new JSONArray(), keys -> Map.of());
                fail("Invalid recap period " + invalid);
            } catch (IllegalArgumentException expected) {}
        }
    }

    private static JSONObject month(String key, long duration, long plays, JSONObject songs) {
        return Jsons.of("key", key, "listenedMs", duration, "plays", plays, "songsByKey", songs);
    }

    private static JSONObject listen(long duration, long plays) {
        return Jsons.of("listenedMs", duration, "plays", plays);
    }

    private static JSONObject track(String title, String artist) {
        return Jsons.of("title", title, "artist", artist);
    }
}
