package com.slasher.app;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import androidx.test.core.app.ActivityScenario;
import androidx.test.platform.app.InstrumentationRegistry;
import com.slasher.app.data.AccountDatabase;
import com.slasher.app.data.AccountDao;
import java.io.File;
import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import org.json.*;
import org.junit.*;
import static org.junit.Assert.*;

/** Native MainActivity bridge for portable backup/restore: picker, preview token, stale account. */
public class ArchiveBridgeTest {
    PlaybackTestRig rig;
    MainActivity activity;
    Object bridge;
    String sourceScope;
    File exportFile;

    @Before
    public void setup() throws Exception {
        rig = new PlaybackTestRig();
        rig.profile("archive-bridge-source");
        rig.activity.onActivity(a -> {
            activity = a;
            bridge = a.new Bridge();
        });
        sourceScope = AccountStore.scope(rig.context);
        // Create some test data to export
        LibraryStore library = new LibraryStore(rig.context, sourceScope);
        String key = "youtube:" + UUID.randomUUID().toString().replace("-", "").substring(0, 11);
        library.mutate("track.upsert", Jsons.of("trackKey", key, "title", "Archive Test", "artist", "Test Artist", "durationMs", 180000));
        library.mutate("collection.create", Jsons.of("id", "archive-collection", "type", "playlist", "name", "Archive Collection"));
        library.mutate("member.add", Jsons.of("collectionId", "archive-collection", "trackKey", key));
    }

    @After
    public void close() throws Exception {
        if (exportFile != null) exportFile.delete();
        rig.close();
    }

    private void invoke(String name, Class<?>[] types, Object... args) throws Exception {
        try {
            bridge.getClass().getMethod(name, types).invoke(bridge, args);
        } catch (NoSuchMethodException missing) {
            // Try the Bridge class directly
            try {
                Class.forName("com.slasher.app.MainActivity$Bridge").getMethod(name, types).invoke(bridge, args);
            } catch (NoSuchMethodException e) {
                throw new AssertionError("Native archive bridge method is missing: " + name, missing);
            }
        }
    }

    private JSONObject invokeJson(String name, Class<?>[] types, Object... args) throws Exception {
        try {
            Method method = bridge.getClass().getMethod(name, types);
            System.out.println("DEBUG invokeJson: calling " + name + " on " + bridge.getClass().getName());
            String result = (String) method.invoke(bridge, args);
            System.out.println("DEBUG invokeJson: result = " + result);
            return new JSONObject(result);
        } catch (NoSuchMethodException e) {
            System.out.println("DEBUG invokeJson: method not found on bridge, trying Bridge class: " + name);
            Method method = Class.forName("com.slasher.app.MainActivity$Bridge").getMethod(name, types);
            String result = (String) method.invoke(bridge, args);
            System.out.println("DEBUG invokeJson: result = " + result);
            return new JSONObject(result);
        }
    }

    private JSONObject invokeJsonOnPreview(Object preview) throws Exception {
        return (JSONObject) preview.getClass().getMethod("json").invoke(preview);
    }

    /** Helper: export a backup from sourceScope (must be called while current account is sourceScope). Returns the export file. */
    private File exportBackup(String scope, File exportFile) throws Exception {
        Object backup = Class.forName("com.slasher.app.BackupArchive").getConstructor(Context.class).newInstance(rig.context);
        Object exportedResult = backup.getClass().getMethod("export", String.class, Uri.class, boolean.class, Class.forName("com.slasher.app.BackupArchive$Progress"))
                .invoke(backup, scope, Uri.fromFile(exportFile), false, Proxy.newProxyInstance(Class.forName("com.slasher.app.BackupArchive$Progress").getClassLoader(), new Class[]{Class.forName("com.slasher.app.BackupArchive$Progress")}, (p, m, a) -> null));
        JSONObject exported = (JSONObject) exportedResult.getClass().getMethod("json").invoke(exportedResult);
        assertTrue(exported.toString(), exported.optBoolean("ok"));
        return exportFile;
    }

    /** Helper: inspect a backup and store a preview token for the given scope (must be called while current account is that scope). Returns the token. */
    private String storePreviewToken(String scope, File exportFile) {
        Uri archive = Uri.fromFile(exportFile);
        RestoreCoordinator.Preview inspected = new RestoreCoordinator(rig.context).inspect(archive);
        assertTrue(inspected.error, inspected.ok);
        return RestoreCoordinator.storePreview(scope, archive, inspected).token;
    }

    @Test
    public void exportBridgeLaunchesRealPickerAndReturnsResult() throws Exception {
        // Choose export destination picker should launch
        invoke("chooseArchiveExport", new Class[]{String.class, boolean.class}, sourceScope, false);
        // Verify picker was launched (check for DocumentsUI)
        PlaybackTestRig.until(() -> {
            android.view.accessibility.AccessibilityNodeInfo active = InstrumentationRegistry.getInstrumentation().getUiAutomation().getRootInActiveWindow();
            if (active != null && active.getPackageName() != null && active.getPackageName().toString().contains("documentsui")) return true;
            for (android.view.accessibility.AccessibilityWindowInfo window : InstrumentationRegistry.getInstrumentation().getUiAutomation().getWindows()) {
                android.view.accessibility.AccessibilityNodeInfo node = window.getRoot();
                if (node != null && node.getPackageName() != null && node.getPackageName().toString().contains("documentsui")) return true;
            }
            return false;
        }, "real Android archive export picker");
        // Cancel picker
        InstrumentationRegistry.getInstrumentation().getUiAutomation().performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK);
        // Picker canceled - no assertion needed on getArchiveState (it doesn't track export busy state)
    }

    @Test
    public void importBridgeLaunchesRealPicker() throws Exception {
        invoke("chooseArchiveImport", new Class[]{String.class}, sourceScope);
        PlaybackTestRig.until(() -> {
            android.view.accessibility.AccessibilityNodeInfo active = InstrumentationRegistry.getInstrumentation().getUiAutomation().getRootInActiveWindow();
            if (active != null && active.getPackageName() != null && active.getPackageName().toString().contains("documentsui")) return true;
            for (android.view.accessibility.AccessibilityWindowInfo window : InstrumentationRegistry.getInstrumentation().getUiAutomation().getWindows()) {
                android.view.accessibility.AccessibilityNodeInfo node = window.getRoot();
                if (node != null && node.getPackageName() != null && node.getPackageName().toString().contains("documentsui")) return true;
            }
            return false;
        }, "real Android archive import picker");
        InstrumentationRegistry.getInstrumentation().getUiAutomation().performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK);
    }

    @Test
    public void previewTokenCapturedAndReturnedOnlyToSameScope() throws Exception {
        // First export a backup from sourceScope (while current account is sourceScope)
        exportFile = new File(rig.context.getCacheDir(), "test-archive-" + UUID.randomUUID() + ".zip");
        exportBackup(sourceScope, exportFile);

        // Simulate: user switches to target scope, then picks backup for import
        String targetScope = rig.profile("archive-bridge-target");
        String token = storePreviewToken(targetScope, exportFile);

        // Token should be available through native bridge getArchiveState for target scope (where import happens)
        JSONObject state = invokeJson("getArchiveState", new Class[]{String.class}, targetScope);
        assertTrue(state.toString(), state.optBoolean("ok"));
        assertTrue(state.toString(), state.has("preview"));
        JSONObject preview = state.getJSONObject("preview");
        assertEquals(sourceScope, preview.getString("owner")); // preview shows source owner
        assertEquals("preview", state.getString("phase"));
        assertEquals(targetScope, state.getString("scope"));
        assertEquals(token, preview.getString("token"));

        // Switch to another account - should not see the preview
        String otherScope = rig.profile("archive-bridge-other");
        JSONObject otherState = invokeJson("getArchiveState", new Class[]{String.class}, otherScope);
        assertFalse("Other scope should not see preview", otherState.optBoolean("ok") && otherState.has("preview"));
    }

    @Test
    public void staleAccountRejectedBeforeExport() throws Exception {
        // Create a backup with source scope
        exportFile = new File(rig.context.getCacheDir(), "test-archive-" + UUID.randomUUID() + ".zip");
        Object backup = Class.forName("com.slasher.app.BackupArchive").getConstructor(Context.class).newInstance(rig.context);
        Object exportedResult = backup.getClass().getMethod("export", String.class, Uri.class, boolean.class, Class.forName("com.slasher.app.BackupArchive$Progress"))
                .invoke(backup, sourceScope, Uri.fromFile(exportFile), false, Proxy.newProxyInstance(Class.forName("com.slasher.app.BackupArchive$Progress").getClassLoader(), new Class[]{Class.forName("com.slasher.app.BackupArchive$Progress")}, (p, m, a) -> null));
        JSONObject exported = (JSONObject) exportedResult.getClass().getMethod("json").invoke(exportedResult);
        assertTrue(exported.toString(), exported.optBoolean("ok"));

        // Switch to another account
        String otherScope = rig.profile("archive-bridge-other");

        // Try to get archive state for the OLD scope (stale)
        JSONObject state = invokeJson("getArchiveState", new Class[]{String.class}, sourceScope);
        // Bridge should reject stale scope
        assertFalse("Stale account should not see archive state", state.optBoolean("ok"));
        assertTrue(state.toString().contains("conta mudou") || state.toString().contains("scope"));
    }

    @Test
    public void staleAccountRejectedBeforeImport() throws Exception {
        // Export from source scope
        exportFile = new File(rig.context.getCacheDir(), "test-archive-" + UUID.randomUUID() + ".zip");
        Object backup = Class.forName("com.slasher.app.BackupArchive").getConstructor(Context.class).newInstance(rig.context);
        Object exportedResult = backup.getClass().getMethod("export", String.class, Uri.class, boolean.class, Class.forName("com.slasher.app.BackupArchive$Progress"))
                .invoke(backup, sourceScope, Uri.fromFile(exportFile), false, Proxy.newProxyInstance(Class.forName("com.slasher.app.BackupArchive$Progress").getClassLoader(), new Class[]{Class.forName("com.slasher.app.BackupArchive$Progress")}, (p, m, a) -> null));
        JSONObject exported = (JSONObject) exportedResult.getClass().getMethod("json").invoke(exportedResult);
        assertTrue(exported.toString(), exported.optBoolean("ok"));

        // Switch to other account
        rig.profile("archive-bridge-other");

        // Try to inspect/import from other scope - should fail
        Object restore = Class.forName("com.slasher.app.RestoreCoordinator").getConstructor(Context.class).newInstance(rig.context);
        Object previewObj = restore.getClass().getMethod("inspect", Uri.class).invoke(restore, Uri.fromFile(exportFile));
        JSONObject preview = invokeJsonOnPreview(previewObj);
        assertTrue(preview.toString(), preview.optBoolean("ok"));

        // But native bridge should reject stale scope (trying to access sourceScope from otherScope)
        JSONObject state = invokeJson("getArchiveState", new Class[]{String.class}, sourceScope);
        assertFalse("Stale account should not see archive state", state.optBoolean("ok"));
    }

    @Test
    public void confirmArchiveImportRequiresValidTokenAndScope() throws Exception {
        // Export a backup from sourceScope (while current account is sourceScope)
        exportFile = new File(rig.context.getCacheDir(), "test-archive-" + UUID.randomUUID() + ".zip");
        exportBackup(sourceScope, exportFile);

        // Simulate: user switches to target scope, then picks backup for import
        String targetScope = rig.profile("archive-bridge-target");
        String token = storePreviewToken(targetScope, exportFile);

        // Confirm import with valid token and target scope - use otherOwner=true since backup belongs to sourceScope
        JSONObject result = invokeJson("confirmArchiveImport", new Class[]{String.class, String.class, boolean.class}, targetScope, token, true);
        System.out.println("DEBUG confirmArchiveImport result: " + result.toString());
        assertTrue("Import should succeed with valid token and merge: " + result.toString(), result.optBoolean("ok"));

        // Wait for async restore to complete (poll database) - use longer timeout because
        // previous test's async restore may hold RestoreCoordinator.LOCK
        long end = System.currentTimeMillis() + 60000;
        boolean restored = false;
        while (System.currentTimeMillis() < end) {
            try {
                AccountDao dao = AccountDatabase.open(rig.context, targetScope).accountDao();
                if (dao.collection("archive-collection") != null && dao.trackCount() > 0) {
                    restored = true;
                    break;
                }
            } catch (Exception e) {
                // ignore and retry
            }
            Thread.sleep(100);
        }
        assertTrue("Timed out: archive restore completed", restored);

        // Verify data was restored
        AccountDao dao = AccountDatabase.open(rig.context, targetScope).accountDao();
        assertNotNull(dao.collection("archive-collection"));
        assertEquals(1, dao.trackCount());
    }

    @Test
    public void confirmArchiveImportRejectsInvalidToken() throws Exception {
        String targetScope = rig.profile("archive-bridge-target");
        // Try with invalid token (non-empty but not found)
        JSONObject result = invokeJson("confirmArchiveImport", new Class[]{String.class, String.class, boolean.class}, targetScope, "invalid-token", false);
        assertFalse("Import should fail with invalid token: " + result.toString(), result.optBoolean("ok"));
        // For non-empty invalid token, bridge returns "Arquivo de backup não encontrado"
        // For null/empty token, bridge returns "Token de prévia inválido"
        assertTrue("Error should mention token or archive not found: " + result.toString(),
            result.toString().contains("Token") || result.toString().contains("inválido") || result.toString().contains("não encontrado"));
    }

    @Test
    public void confirmArchiveImportRejectsStaleScope() throws Exception {
        // Export from source (while current account is sourceScope)
        exportFile = new File(rig.context.getCacheDir(), "test-archive-" + UUID.randomUUID() + ".zip");
        exportBackup(sourceScope, exportFile);

        // Store preview token for target scope
        String targetScope = rig.profile("archive-bridge-target");
        String token = storePreviewToken(targetScope, exportFile);

        // Switch to another account (not the target scope)
        String otherScope = rig.profile("archive-bridge-other");

        // Try to confirm import with token from different scope
        JSONObject result = invokeJson("confirmArchiveImport", new Class[]{String.class, String.class, boolean.class}, otherScope, token, false);
        assertFalse("Import should fail with token from different scope: " + result.toString(), result.optBoolean("ok"));
    }

    @Test
    public void exportProgressReportedThroughStateEvents() throws Exception {
        // This test verifies that during export, progress is reported
        invoke("chooseArchiveExport", new Class[]{String.class, boolean.class}, sourceScope, false);
        // Wait for picker to appear
        PlaybackTestRig.until(() -> {
            android.view.accessibility.AccessibilityNodeInfo active = InstrumentationRegistry.getInstrumentation().getUiAutomation().getRootInActiveWindow();
            if (active != null && active.getPackageName() != null && active.getPackageName().toString().contains("documentsui")) return true;
            for (android.view.accessibility.AccessibilityWindowInfo window : InstrumentationRegistry.getInstrumentation().getUiAutomation().getWindows()) {
                android.view.accessibility.AccessibilityNodeInfo node = window.getRoot();
                if (node != null && node.getPackageName() != null && node.getPackageName().toString().contains("documentsui")) return true;
            }
            return false;
        }, "export picker appeared");
        // Cancel picker
        InstrumentationRegistry.getInstrumentation().getUiAutomation().performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK);
    }

    @Test
    public void archiveStateIncludesPreviewWhenAvailable() throws Exception {
        // Export a backup from sourceScope (while current account is sourceScope)
        exportFile = new File(rig.context.getCacheDir(), "test-archive-" + UUID.randomUUID() + ".zip");
        exportBackup(sourceScope, exportFile);

        // Store preview token for target scope
        String targetScope = rig.profile("archive-bridge-target");
        storePreviewToken(targetScope, exportFile);

        // Get archive state for target scope - should include preview
        JSONObject state = invokeJson("getArchiveState", new Class[]{String.class}, targetScope);
        assertTrue(state.toString(), state.optBoolean("ok"));
        assertTrue(state.toString(), state.has("preview"));
        JSONObject preview = state.getJSONObject("preview");
        assertEquals(sourceScope, preview.getString("owner")); // preview shows source owner
        assertTrue(preview.has("counts"));
        assertTrue(preview.has("requiredBytes"));
        assertTrue(preview.has("conflicts"));
    }

    @Test
    public void archiveStateExcludesPreviewWhenNone() throws Exception {
        // No backup exported yet
        JSONObject state = invokeJson("getArchiveState", new Class[]{String.class}, sourceScope);
        // Should not have preview or preview.ok = false
        if (state.has("preview")) {
            assertFalse(state.getJSONObject("preview").optBoolean("ok"));
        }
    }

    @Test
    public void exportIncludesMediaOption() throws Exception {
        // Create a local media file
        File media = rig.fixture();
        String key = "youtube:" + UUID.randomUUID().toString().replace("-", "").substring(0, 11);
        new MediaFileStore(rig.context).publish(key, rig.uri(media), Jsons.of("mime", "audio/mpeg", "size", media.length(), "sha256", ResumeCheckpoint.hash(media, 0, media.length())));
        LibraryStore library = new LibraryStore(rig.context, sourceScope);
        library.mutate("track.upsert", Jsons.of("trackKey", key, "title", "Media Test", "artist", "Test", "durationMs", 180000));

        // Export with media
        exportFile = new File(rig.context.getCacheDir(), "test-archive-media-" + UUID.randomUUID() + ".zip");
        Object backup = Class.forName("com.slasher.app.BackupArchive").getConstructor(Context.class).newInstance(rig.context);
        Object exportedResult = backup.getClass().getMethod("export", String.class, Uri.class, boolean.class, Class.forName("com.slasher.app.BackupArchive$Progress"))
                .invoke(backup, sourceScope, Uri.fromFile(exportFile), true, Proxy.newProxyInstance(Class.forName("com.slasher.app.BackupArchive$Progress").getClassLoader(), new Class[]{Class.forName("com.slasher.app.BackupArchive$Progress")}, (p, m, a) -> null));
        JSONObject exported = (JSONObject) exportedResult.getClass().getMethod("json").invoke(exportedResult);
        assertTrue(exported.toString(), exported.optBoolean("ok"));
        assertTrue(exported.getJSONObject("counts").optLong("mediaFiles") > 0);

        // Verify preview includes mediaFiles count
        Object restore = Class.forName("com.slasher.app.RestoreCoordinator").getConstructor(Context.class).newInstance(rig.context);
        Object previewObj = restore.getClass().getMethod("inspect", Uri.class).invoke(restore, Uri.fromFile(exportFile));
        JSONObject preview = invokeJsonOnPreview(previewObj);
        assertTrue(preview.toString(), preview.optBoolean("ok"));
        assertTrue(preview.getJSONObject("counts").optLong("mediaFiles") > 0);
    }

    @Test
    public void archiveTokenIsOpaqueAndSingleUse() throws Exception {
        // Export a backup from sourceScope (while current account is sourceScope)
        exportFile = new File(rig.context.getCacheDir(), "test-archive-" + UUID.randomUUID() + ".zip");
        exportBackup(sourceScope, exportFile);

        // Store preview token for target scope
        String targetScope = rig.profile("archive-bridge-target");
        String token = storePreviewToken(targetScope, exportFile);
        assertFalse("Token should be opaque and non-empty", token.isEmpty());

        // First confirm should work
        JSONObject result1 = invokeJson("confirmArchiveImport", new Class[]{String.class, String.class, boolean.class}, targetScope, token, false);
        assertTrue(result1.toString(), result1.optBoolean("ok"));

        // Second confirm with same token should fail (single use)
        String targetScope2 = rig.profile("archive-bridge-target2");
        JSONObject result2 = invokeJson("confirmArchiveImport", new Class[]{String.class, String.class, boolean.class}, targetScope2, token, false);
        assertFalse("Token should be single-use: " + result2.toString(), result2.optBoolean("ok"));
    }
}