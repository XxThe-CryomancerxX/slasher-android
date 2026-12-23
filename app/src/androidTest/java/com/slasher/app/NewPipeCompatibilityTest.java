package com.slasher.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import java.time.LocalDateTime;
import org.junit.Test;
import org.schabi.newpipe.extractor.NewPipe;
import org.schabi.newpipe.extractor.localization.Localization;
import org.schabi.newpipe.extractor.localization.TimeAgoPatternsManager;

public final class NewPipeCompatibilityTest {
    @Test public void parsesRelativeDatesWithThePackagedKotlinRuntime() throws Exception {
        LocalDateTime now = LocalDateTime.of(2026, 12, 23, 12, 0);
        var parser = TimeAgoPatternsManager.getTimeAgoParserFor(new Localization("pt"), now);

        assertNotNull(parser);
        assertEquals(now.minusHours(2), parser.parse("há 2 horas").getLocalDateTime());
    }

    @Test public void extractorServiceSupportsTheAppBrazilianLocale() throws Exception {
        MediaResolver.initializeExtractor();
        var parser = NewPipe.getService("YouTube").getTimeAgoParser(new Localization("pt", "BR"));

        assertNotNull(parser.parse("há 2 horas"));
    }
}
