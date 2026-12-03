package com.slasher.app;

import static org.junit.Assert.*;

import android.content.Context;
import android.content.SharedPreferences;
import androidx.test.core.app.ApplicationProvider;
import com.slasher.app.data.AccountDatabase;
import org.junit.Test;

public class SlasherAccountScopeTest {
    @Test public void verifiedSlasherAccountsUseDistinctLibrariesAndPreserveTheLegacyWorkspace() {
        Context context = ApplicationProvider.getApplicationContext();
        SharedPreferences prefs = context.getSharedPreferences("slasher_account_v1", Context.MODE_PRIVATE);
        String previousLegacy = prefs.getString("profile", null);
        String previousSlasher = prefs.getString("slasherProfile", null);
        try {
            String origin = "https://slasher.example.ts.net";
            String email = "listener@example.org";
            prefs.edit().putString("profile", Jsons.of("subject", "old-identity", "email", email).toString())
                    .remove("slasherProfile").commit();
            String legacy = AccountStore.scope(context);
            assertTrue(legacy.startsWith("google_"));
            assertFalse(AccountStore.state(context).optBoolean("authenticated"));
            assertTrue(AccountStore.acceptSlasher(context, origin, Jsons.of("id", "A".repeat(32), "email", email)));
            String first = AccountStore.scope(context);
            assertTrue(first.startsWith("slasher_"));
            assertNotEquals(AccountDatabase.fileName(first), AccountDatabase.fileName(legacy));
            assertNull(AccountStore.getSubject(context));
            assertTrue(AccountStore.acceptSlasher(context, origin, Jsons.of("id", "B".repeat(32), "email", email)));
            String second = AccountStore.scope(context);
            assertNotEquals(first, second);
            assertFalse(AccountStore.acceptSlasher(context, origin, Jsons.of("id", "../legacy", "email", email)));
            assertEquals(second, AccountStore.scope(context));
            assertTrue(AccountStore.signOutSlasher(context));
            assertEquals(legacy, AccountStore.scope(context));
        } finally {
            prefs.edit().putString("profile", previousLegacy).putString("slasherProfile", previousSlasher).commit();
        }
    }
}
