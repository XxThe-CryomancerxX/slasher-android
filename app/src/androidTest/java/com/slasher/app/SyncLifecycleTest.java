// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;

import android.content.Context;
import android.content.SharedPreferences;
import androidx.test.core.app.ApplicationProvider;
import com.google.api.client.http.GenericUrl;
import com.google.api.client.json.gson.GsonFactory;
import com.google.api.client.testing.http.MockHttpTransport;
import com.google.api.client.testing.http.MockLowLevelHttpRequest;
import com.google.api.client.testing.http.MockLowLevelHttpResponse;
import com.google.api.client.util.DateTime;
import com.google.api.services.drive.Drive;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import static org.junit.Assert.*;

/** Legacy Drive coordinator with independent local databases and an in-memory Drive HTTP fixture. */
public final class SyncLifecycleTest {
    private static final String TRACK = "youtube:FixtureAb01";
    private static final String PLAYLIST = "test-playlist";
    private static final long LOGIN_LIFETIME_MS = 300_000;
    private final Context context = ApplicationProvider.getApplicationContext();
    private SharedPreferences account;
    private String previousGoogle;
    private String previousSlasher;
    private AuthorizedDriveSession previousSession;
    private FixtureDrive cloud;
    private SyncCoordinator coordinator;

    @Before public void setup() {
        // Production WorkManager must stay inert. The coordinator uses only the injected HTTP fixture.
        assertFalse("Use a test installation without Google OAuth configuration", AccountStore.configured());
        account = AccountStore.prefs(context);
        previousGoogle = account.getString("profile", null);
        previousSlasher = account.getString("slasherProfile", null);
        JSONObject profile = Jsons.object(previousGoogle == null ? "{}" : previousGoogle);
        previousSession = DriveSessionHolder.getValidSession(profile.optString("subject"));
        assertTrue(account.edit().remove("slasherProfile").commit());
        cloud = new FixtureDrive();
        coordinator = new SyncCoordinator(context, session -> cloud.client());
    }

    @After public void cleanup() {
        if (account == null) return;
        DriveSessionHolder.clearSession();
        DriveSessionHolder.setSession(previousSession);
        account.edit().putString("profile", previousGoogle).putString("slasherProfile", previousSlasher).commit();
    }

    @Test public void uploadRetryDoesNotLosePendingOps() throws Exception {
        Device device = device();
        SyncOperation playlist = playlist(device, "Retomar envio");
        cloud.loseUploadReply = true;

        SyncCoordinator.SyncResult failed = sync(device);
        assertFalse(failed.success);
        assertTrue(failed.retryable);
        assertEquals("upload_failed", failed.errorCode);
        assertEquals("pending", device.store.dao.operation(playlist.id()).status);
        assertEquals(1, cloud.files.size());

        assertTrue(sync(device).success);
        assertEquals("sent", device.store.dao.operation(playlist.id()).status);
        assertEquals(1, cloud.files.size());
        assertEquals("resending an acknowledged payload must not write another file", 1, cloud.writes);
    }

    @Test public void staleDownloadAfterLogoutDoesNotApplyToNewAccount() throws Exception {
        Device first = device();
        Device other = device();
        SyncOperation remote = publishFromAnotherDevice();
        cloud.afterDownload = () -> switchTo(other);

        SyncCoordinator.SyncResult result = sync(first);
        assertEquals("auth_failed", result.errorCode);
        assertNull(first.store.dao.operation(remote.id()));
        assertEquals("0", first.store.setting("lastRemoteRevision", "0"));
        assertEquals(other.scope, AccountStore.scope(context));
    }

    @Test public void offlineEditEventuallyConvergesOnTwoInstallations() {
        Device first = device();
        Device second = device();
        SyncOperation list = playlist(first, "Lista criada sem rede");
        SyncOperation favorite = second.store.commit("favorite", TRACK, "upsert",
                Jsons.of("trackKey", TRACK, "enabled", true));
        assertNull(first.store.dao.operation(favorite.id()));
        assertNull(second.store.dao.collection(PLAYLIST));

        assertTrue(sync(first).success);
        assertTrue(sync(second).success);
        assertTrue(sync(first).success);
        assertEquals("Lista criada sem rede", second.store.dao.collection(PLAYLIST).name);
        assertNotNull(first.store.dao.operation(favorite.id()));
        assertNotNull(second.store.dao.operation(list.id()));
    }

    @Test public void resetEpochQuarantinesOldOfflineDevice() {
        Device device = device();
        playlist(device, "Backup existente");
        assertTrue(sync(device).success);
        SyncOperation old = playlist(device, "Antes da redefinição");
        String epoch = coordinator.getCurrentEpoch(device.scope);
        cloud.refuseDeletion = true;
        assertEquals("delete_failed", coordinator.deleteCloudData(device.scope).errorCode);
        assertEquals(epoch, coordinator.getCurrentEpoch(device.scope));
        assertEquals("pending", device.store.dao.operation(old.id()).status);
        assertEquals(1, cloud.files.size());

        cloud.refuseDeletion = false;
        assertTrue(coordinator.deleteCloudData(device.scope).success);
        assertNull(cloud.folderId);
        assertTrue(cloud.files.isEmpty());
        assertNotEquals(epoch, coordinator.getCurrentEpoch(device.scope));
        SyncOperation fresh = playlist(device, "Depois da redefinição");

        assertTrue(sync(device).success);
        assertEquals("quarantined", device.store.dao.operation(old.id()).status);
        assertEquals("sent", device.store.dao.operation(fresh.id()).status);
        assertEquals("Depois da redefinição", device.store.dao.collection(PLAYLIST).name);
    }

    @Test public void missingCloudRootAfterPriorConnectionRequiresChoiceNotSilentReupload() {
        Device device = device();
        assertTrue(sync(device).success);
        String originalFolder = cloud.folderId;
        assertEquals(originalFolder, device.store.setting("driveFolderId", ""));
        SyncOperation pending = playlist(device, "Só local");
        cloud.folderId = null;
        cloud.files.clear();

        SyncCoordinator.SyncResult result = sync(device);
        assertFalse(result.success);
        assertFalse(result.retryable);
        assertEquals("conflict", result.errorCode);
        assertEquals("pending", device.store.dao.operation(pending.id()).status);
        assertEquals(0, cloud.folderCreations);
        assertEquals(0, cloud.writes);
        cloud.folderId = "different-folder";
        assertEquals("conflict", sync(device).errorCode);
        assertEquals(0, cloud.writes);
        String epoch = coordinator.getCurrentEpoch(device.scope);
        assertEquals("conflict", coordinator.deleteCloudData(device.scope).errorCode);
        assertEquals(epoch, coordinator.getCurrentEpoch(device.scope));
        assertEquals("different-folder", cloud.folderId);
        assertEquals("pending", device.store.dao.operation(pending.id()).status);

        // The fixture models an explicit decision to reset the remote library.
        cloud.folderId = null;
        switchTo(device);
        assertTrue(coordinator.deleteCloudData(device.scope).success);
        SyncOperation afterReset = playlist(device, "Novo backup");
        assertTrue(sync(device).success);
        assertEquals(1, cloud.folderCreations);
        assertEquals("quarantined", device.store.dao.operation(pending.id()).status);
        assertEquals("sent", device.store.dao.operation(afterReset.id()).status);
    }

    @Test public void disconnectKeepsBothCopies() throws Exception {
        Device device = device();
        playlist(device, "Mantida nos dois lugares");
        assertTrue(sync(device).success);
        byte[] remote = cloud.files.values().iterator().next();
        int requestCount = cloud.requests;

        assertTrue(coordinator.disconnect(device.scope).success);
        assertFalse(DriveSessionHolder.hasSession());
        assertFalse(coordinator.status(device.scope).getBoolean("driveConnected"));
        assertEquals("Mantida nos dois lugares", device.store.dao.collection(PLAYLIST).name);
        assertEquals(requestCount, cloud.requests);
        assertEquals(1, cloud.files.size());
        assertArrayEquals(remote, cloud.files.values().iterator().next());
    }

    @Test public void twoInstallationsAfterSyncTotalMs() {
        Device first = device();
        Device second = device();
        long instant = 1_765_713_600_000L;
        new ListeningStore(context, first.scope).append("first", TRACK, instant, 75_000, true);
        new ListeningStore(context, second.scope).append("second", TRACK, instant, 105_000, true);

        assertTrue(sync(first).success);
        assertTrue(sync(second).success);
        assertTrue(sync(first).success);
        assertTrue(sync(second).success);
        assertEquals(180_000L, listenedMillis(first));
        assertEquals(180_000L, listenedMillis(second));
        assertEquals(2, cloud.files.size());
    }

    @Test public void uploadsFromQuarantinedOldEpochZero() {
        Device device = device();
        SyncOperation stale = playlist(device, "Epoch antigo");
        coordinator.setNewEpoch(device.scope);

        assertTrue(sync(device).success);
        assertTrue(sync(device).success);
        assertEquals("quarantined", device.store.dao.operation(stale.id()).status);
        assertEquals(0, cloud.writes);
        assertTrue(cloud.files.isEmpty());
    }

    @Test public void accountBRowsImportedFromLateAccountAResultZero() throws Exception {
        Device first = device();
        Device other = device();
        publishFromAnotherDevice();
        playlist(other, "Privada de B");
        int before = other.store.dao.operations().size();
        cloud.afterDownload = () -> switchTo(other);

        assertEquals("auth_failed", sync(first).errorCode);
        assertEquals(before, other.store.dao.operations().size());
        assertEquals("Privada de B", other.store.dao.collection(PLAYLIST).name);
        assertEquals("0", other.store.setting("lastRemoteRevision", "0"));
    }

    private Device device() {
        String subject = "sync-test-" + UUID.randomUUID();
        String scope = AccountStore.scopeForSubject(subject);
        return new Device(subject, scope, new OperationStore(context, scope));
    }

    private void switchTo(Device device) {
        assertTrue(account.edit().putString("profile", Jsons.of("subject", device.subject).toString()).commit());
        assertEquals(device.scope, AccountStore.scope(context));
        DriveSessionHolder.setSession(AuthorizedDriveSession.create(device.subject, "fixture-token",
                System.currentTimeMillis() + LOGIN_LIFETIME_MS));
        device.store.setSetting("driveConnected", "true");
    }

    private SyncCoordinator.SyncResult sync(Device device) {
        switchTo(device);
        return coordinator.syncNow(device.scope);
    }

    private static SyncOperation playlist(Device device, String title) {
        return device.store.commit("collection", PLAYLIST, "upsert", Jsons.of("type", "playlist", "name", title));
    }

    private static long listenedMillis(Device device) {
        return device.store.dao.listenBuckets().stream()
                .mapToLong(row -> Jsons.object(row.payload).optLong("listenedMs")).sum();
    }

    private SyncOperation publishFromAnotherDevice() throws Exception {
        SyncOperation op = playlist(device(), "Origem remota");
        SyncSegment segment = SyncCoordinator.createSegment(op.epoch, List.of(op));
        cloud.files.put("segment-" + segment.segmentId + ".gz", SyncCodec.encode(segment));
        return op;
    }

    private static final class Device {
        final String subject;
        final String scope;
        final OperationStore store;

        Device(String subject, String scope, OperationStore store) {
            this.subject = subject;
            this.scope = scope;
            this.store = store;
        }
    }

    private static final class FixtureDrive {
        private final Map<String, byte[]> files = new LinkedHashMap<>();
        private final Map<String, Long> versions = new LinkedHashMap<>();
        private final Map<String, String> uploads = new LinkedHashMap<>();
        private String folderId = "folder-fixture";
        private int requests;
        private int writes;
        private int folderCreations;
        private boolean loseUploadReply;
        private boolean refuseDeletion;
        private Runnable afterDownload;

        Drive client() {
            return new Drive.Builder(new MockHttpTransport() {
                @Override public MockLowLevelHttpRequest buildRequest(String method, String url) {
                    return new MockLowLevelHttpRequest(url) {
                        @Override public MockLowLevelHttpResponse execute() throws IOException {
                            return respond(method, new GenericUrl(url), this);
                        }
                    };
                }
            }, GsonFactory.getDefaultInstance(), null).setApplicationName("Slasher test").build();
        }

        private MockLowLevelHttpResponse respond(String method, GenericUrl url, MockLowLevelHttpRequest request)
                throws IOException {
            requests++;
            String path = url.getRawPath();
            String query = String.valueOf(url.getFirst("q"));
            if ("GET".equals(method) && "/drive/v3/files".equals(path)) {
                if (query.contains("application/vnd.google-apps.folder")) {
                    return json(Jsons.of("files", folderId == null ? new JSONArray()
                            : new JSONArray().put(Jsons.of("id", folderId))));
                }
                JSONArray listing = new JSONArray();
                if (folderId != null && query.contains("'" + folderId + "' in parents")) {
                    List<String> newestFirst = new ArrayList<>(files.keySet());
                    Collections.reverse(newestFirst);
                    for (String name : newestFirst) {
                        if (!query.contains("name='") || query.contains("name='" + name + "'")) {
                            listing.put(metadata(name));
                        }
                    }
                }
                return json(Jsons.of("files", listing));
            }
            if ("POST".equals(method) && "/drive/v3/files".equals(path)) {
                folderCreations++;
                folderId = "folder-created-" + folderCreations;
                return json(Jsons.of("id", folderId));
            }
            if ("DELETE".equals(method) && path.startsWith("/drive/v3/files/")) {
                if (refuseDeletion) return new MockLowLevelHttpResponse().setStatusCode(503);
                String id = path.substring("/drive/v3/files/".length());
                if (id.equals(folderId)) {
                    assertTrue(files.isEmpty());
                    folderId = null;
                } else {
                    assertNotNull(files.remove(id));
                }
                return new MockLowLevelHttpResponse().setStatusCode(204);
            }
            if ("GET".equals(method) && path.startsWith("/download/drive/v3/files/")
                    && "media".equals(url.getFirst("alt"))) {
                String name = path.substring("/download/drive/v3/files/".length());
                byte[] content = files.get(name);
                assertNotNull(content);
                if (afterDownload != null) afterDownload.run();
                return new MockLowLevelHttpResponse().setStatusCode(200)
                        .setContentType("application/gzip").setContent(new ByteArrayInputStream(content));
            }
            if (path.startsWith("/upload/drive/v3/files") && "resumable".equals(url.getFirst("uploadType"))) {
                String name = Jsons.object(request.getContentAsString()).optString("name");
                assertTrue(name.startsWith("segment-"));
                String key = Integer.toString(uploads.size() + 1);
                uploads.put(key, name);
                return new MockLowLevelHttpResponse().setStatusCode(200)
                        .addHeader("Location", "https://www.googleapis.com/fixture-upload/" + key);
            }
            if ("PUT".equals(method) && path.startsWith("/fixture-upload/")) {
                String name = uploads.get(path.substring("/fixture-upload/".length()));
                assertNotNull(name);
                ByteArrayOutputStream body = new ByteArrayOutputStream();
                request.getStreamingContent().writeTo(body);
                files.put(name, body.toByteArray());
                versions.put(name, 1_765_713_600_000L + ++writes);
                if (loseUploadReply) {
                    loseUploadReply = false;
                    throw new IOException("fixture interrupted after saving bytes");
                }
                return json(metadata(name));
            }
            throw new AssertionError("Unexpected fixture request: " + method + " " + path);
        }

        private JSONObject metadata(String name) {
            try {
                byte[] digest = MessageDigest.getInstance("MD5").digest(files.get(name));
                StringBuilder checksum = new StringBuilder();
                for (byte value : digest) checksum.append(String.format(java.util.Locale.ROOT, "%02x", value));
                return Jsons.of("name", name, "id", name, "md5Checksum", checksum.toString(),
                        "modifiedTime", new DateTime(versions.getOrDefault(name, 1_765_713_600_000L)).toStringRfc3339());
            } catch (java.security.NoSuchAlgorithmException unavailable) {
                throw new AssertionError(unavailable);
            }
        }

        private static MockLowLevelHttpResponse json(JSONObject document) {
            return new MockLowLevelHttpResponse().setStatusCode(200).setContentType("application/json")
                    .setContent(document.toString());
        }
    }
}
