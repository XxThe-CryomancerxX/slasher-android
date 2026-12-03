package com.slasher.app;

import android.content.Context;
import java.lang.reflect.Method;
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
                         when(store.setting("epoch", "initial")).thenReturn("initial");
                         when(store.setting("lastRemoteCounter", "0")).thenReturn("0");
                         when(store.setting("lastRemoteRevision", "0")).thenReturn("0");
                     });
             MockedStatic<AccountStore> account = mockStatic(AccountStore.class);
             MockedStatic<DriveSessionHolder> sessions = mockStatic(DriveSessionHolder.class);
             MockedStatic<DriveSegmentApi> drive = mockStatic(DriveSegmentApi.class);
             MockedStatic<SyncMerge> merge = mockStatic(SyncMerge.class)) {
            account.when(() -> AccountStore.getSubject(context)).thenReturn("subject");
            account.when(() -> AccountStore.scopeForSubject("subject")).thenReturn(scope);
            sessions.when(() -> DriveSessionHolder.getValidSession("subject")).thenReturn(session);
            drive.when(() -> DriveSegmentApi.download(session, "newer-file")).thenReturn(newer);
            drive.when(() -> DriveSegmentApi.download(session, "older-file")).thenReturn(older);
            merge.when(() -> SyncMerge.restore(context, scope, List.of(newer, older)))
                    .thenReturn(new SyncMerge.Result(0, 0, 0, "initial", 0, "writer"));

            Method download = SyncCoordinator.class.getDeclaredMethod("downloadAndApplyRemoteSegments",
                    AuthorizedDriveSession.class, String.class, List.class);
            download.setAccessible(true);
            SyncCoordinator.SyncResult result = (SyncCoordinator.SyncResult) download.invoke(
                    new SyncCoordinator(context), session, scope, listing);
            assertTrue(result.success);
            assertEquals(2, result.downloaded);
            merge.verify(() -> SyncMerge.restore(context, scope, List.of(newer, older)));
        }
    }

    private static SyncSegment segment(String id, long index) {
        return new SyncSegment("initial", "writer", id, index, index, Collections.emptyList(), null);
    }
}
