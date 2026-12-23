package com.slasher.app;

import android.content.Context;
import android.util.Log;
import com.google.api.services.drive.Drive;
import java.util.Collections;
import java.util.List;
import org.junit.Test;
import org.mockito.MockedConstruction;
import org.mockito.MockedStatic;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

public final class DriveSyncBatchTest {
    @Test public void downloadsEveryNewSegmentFromNewestFirstListing() throws Exception {
        Context context = mock(Context.class);
        when(context.getApplicationContext()).thenReturn(context);
        Drive transport = mock(Drive.class);
        String scope = AccountStore.scopeForSubject("subject");
        AuthorizedDriveSession session = AuthorizedDriveSession.create(
                "subject", "token", System.currentTimeMillis() + 60000);
        SyncSegment newer = segment("newer", 2);
        SyncSegment older = segment("older", 1);
        List<DriveSegmentApi.Remote> listing = List.of(
                new DriveSegmentApi.Remote("newer", "newer-file", "", 200),
                new DriveSegmentApi.Remote("older", "older-file", "", 100));

        try (MockedConstruction<OperationStore> stores = mockConstruction(OperationStore.class,
                     (store, constructor) -> {
                         when(store.setting("driveConnected", "false")).thenReturn("true");
                         when(store.setting("driveFolderId", "")).thenReturn("");
                         when(store.setting("lastSync", "")).thenReturn("");
                         when(store.setting("lastRemoteRevision", "0")).thenReturn("0");
                     });
             MockedStatic<AccountStore> account = mockStatic(AccountStore.class);
             MockedStatic<DriveSessionHolder> sessions = mockStatic(DriveSessionHolder.class);
             MockedStatic<DriveSegmentApi> drive = mockStatic(DriveSegmentApi.class);
             MockedStatic<Log> logging = mockStatic(Log.class);
             MockedStatic<SyncMerge> merge = mockStatic(SyncMerge.class)) {
            account.when(() -> AccountStore.getSubject(context)).thenReturn("subject");
            account.when(() -> AccountStore.scope(context)).thenReturn(scope);
            account.when(() -> AccountStore.scopeForSubject("subject")).thenReturn(scope);
            sessions.when(() -> DriveSessionHolder.getValidSession("subject")).thenReturn(session);
            drive.when(() -> DriveSegmentApi.findSyncFolder(transport)).thenReturn("folder");
            drive.when(() -> DriveSegmentApi.list(transport, "folder", null))
                    .thenReturn(new DriveSegmentApi.Page(listing, null));
            drive.when(() -> DriveSegmentApi.download(transport, "newer-file")).thenReturn(newer);
            drive.when(() -> DriveSegmentApi.download(transport, "older-file")).thenReturn(older);
            merge.when(() -> SyncMerge.restore(context, scope, List.of(newer, older)))
                    .thenReturn(new SyncMerge.Result(0, 0, 0, "initial", 0, "writer"));

            SyncCoordinator.SyncResult result = new SyncCoordinator(context, ignored -> transport).syncNow(scope);
            assertTrue(result.success);
            assertEquals(2, result.downloaded);
            merge.verify(() -> SyncMerge.restore(context, scope, List.of(newer, older)));
        }
    }

    private static SyncSegment segment(String id, long index) {
        return new SyncSegment("initial", "writer", id, index, index, Collections.emptyList(), null);
    }
}
