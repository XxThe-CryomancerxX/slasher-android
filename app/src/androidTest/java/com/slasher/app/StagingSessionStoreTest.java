package com.slasher.app;

import static org.junit.Assert.*;

import android.content.Context;
import android.content.SharedPreferences;
import androidx.test.core.app.ApplicationProvider;
import org.junit.Test;

public class StagingSessionStoreTest {
    @Test public void credentialSurvivesRecreationAndIsBoundToTheConfiguredServer() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        SharedPreferences preferences = context.getSharedPreferences("staging-session-test", Context.MODE_PRIVATE);
        String first = "https://preview-one.example.ts.net:8443";
        String second = "https://preview-two.example.ts.net:8443";
        String credential = "A".repeat(43);
        StagingSessionStore store = new StagingSessionStore(preferences);
        store.clear();
        try {
            store.save(first, credential);
            assertFalse(preferences.getAll().toString().contains(credential));
            StagingSessionStore reopened = new StagingSessionStore(preferences);
            assertEquals(credential, reopened.read(first));
            assertNull(reopened.read(second));
            assertNull(reopened.read(first));
            reopened.save(second, credential);
            reopened.clear();
            assertNull(store.read(second));
        } finally {
            store.clear();
        }
    }
}
