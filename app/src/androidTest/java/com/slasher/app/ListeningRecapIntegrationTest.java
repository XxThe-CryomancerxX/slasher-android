package com.slasher.app;

import android.view.ViewGroup;
import android.webkit.WebView;
import androidx.test.core.app.ActivityScenario;
import java.time.Instant;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class ListeningRecapIntegrationTest {
    @Test public void recordedListeningCrossesYearsAndStaysWithItsAccount() throws Exception {
        try (PlaybackTestRig rig = new PlaybackTestRig(false)) {
            String scope = rig.profile("retrospective");
            OperationStore operations = new OperationStore(rig.context, scope);
            operations.setSetting("reportingTimezone", "America/Sao_Paulo");
            LibraryStore library = new LibraryStore(rig.context, scope);
            String key = "youtube:RecapTrack1";
            JSONObject track = Jsons.of("uri", "https://www.youtube.com/watch?v=RecapTrack1",
                    "title", "A Margem", "artist", "Estúdio Luz");
            assertTrue(library.mutate("track.upsert", track).getBoolean("ok"));
            ListeningStore store = new ListeningStore(rig.context, scope);
            long start = Instant.parse("2025-01-01T02:59:58Z").toEpochMilli();
            store.append("year boundary", key, start, 4_000, true);
            store.append("year boundary", key, start, 4_000, true);

            JSONObject december = store.recap("2024-12"), year = store.recap("2025");
            assertEquals(2_000, december.getLong("listenedMs"));
            assertEquals(1, december.getLong("plays"));
            assertEquals(2_000, year.getLong("listenedMs"));
            assertEquals(0, year.getLong("plays"));
            assertEquals("2025-01", year.getString("peakMonth"));
            assertEquals("A Margem", year.getJSONArray("topTracks").getJSONObject(0).getString("title"));
            assertTrue(year.getBoolean("closed"));
            JSONArray months = store.recap("").getJSONArray("months");
            assertTrue(months.toString().contains("2024-12"));
            assertTrue(months.toString().contains("2025-01"));
            openAnnualStory();

            String other = rig.profile("other-retrospective");
            assertEquals(0, new ListeningStore(rig.context, other).recap("2025").getLong("listenedMs"));
        }
    }

    private static void openAnnualStory() throws Exception {
        try (ActivityScenario<MainActivity> activity = ActivityScenario.launch(MainActivity.class)) {
            await(activity, "Boolean(window.SlasherUI && document.querySelector('#recap-open'))", "WebView ready");
            evaluate(activity, "location.hash='musica?tab=capsule'");
            await(activity, "!document.querySelector('#recap-open').disabled", "native periods");
            evaluate(activity, "document.querySelector('[data-recap-kind=year]').click();"
                    + "document.querySelector('#recap-period').value='2025';document.querySelector('#recap-open').click()");
            await(activity, "document.querySelector('.recap-period-display')?.textContent==='2025'", "annual story");
            evaluate(activity, "document.querySelector('#recap-next').click()");
            await(activity, "document.querySelector('.recap-time-value')?.textContent==='2s'", "native listening total");
            evaluate(activity, "document.querySelector('#recap-next').click()");
            await(activity, "document.querySelector('#recap-stage').textContent.includes('A Margem')", "native track title");
        }
    }

    private static void await(ActivityScenario<MainActivity> activity, String expression, String label) throws Exception {
        PlaybackTestRig.until(() -> {
            try { return "true".equals(evaluate(activity, expression)); }
            catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); throw new AssertionError(interrupted); }
        }, label);
    }

    private static String evaluate(ActivityScenario<MainActivity> activity, String expression) throws InterruptedException {
        AtomicReference<String> result = new AtomicReference<>();
        CountDownLatch done = new CountDownLatch(1);
        activity.onActivity(owner -> {
            ViewGroup root = owner.findViewById(android.R.id.content);
            WebView web = (WebView) root.getChildAt(0);
            web.evaluateJavascript(expression, value -> { result.set(value); done.countDown(); });
        });
        assertTrue("WebView evaluation completed", done.await(4, TimeUnit.SECONDS));
        return result.get();
    }
}
