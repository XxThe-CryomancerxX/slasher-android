package com.slasher.app;

import android.content.Context;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.After;
import org.junit.Test;
import static org.junit.Assert.*;

public class DriveAuthorizationTest {
    @After public void clearLease() { DriveSessionHolder.clearSession(); }

    @Test public void driveAccessCannotBeUsedForAnotherAccount() {
        long expiry = System.currentTimeMillis()+60000;
        assertThrows(SecurityException.class,()->DriveAuthorizer.bind("account-a","account-b","secret",expiry));
        DriveSessionHolder.setSession(DriveAuthorizer.bind("account-a","account-a","secret",expiry));
        assertNull(DriveSessionHolder.getValidSession("account-b"));
        assertNotNull(DriveSessionHolder.getValidSession("account-a"));
    }

    @Test public void tokensAreAbsentFromRecoveryMetadataAndAccountStatus() {
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        String scope=AccountStore.scopeForSubject("drive-test-a");
        String token="unique-drive-token-sentinel";
        DriveSessionHolder.setSession(DriveAuthorizer.bind("drive-test-a","drive-test-a",token,System.currentTimeMillis()+60000));
        assertFalse(new SyncCoordinator(context).status(scope).toString().contains(token));
        assertFalse(AccountStore.state(context).toString().contains(token));
    }
}
