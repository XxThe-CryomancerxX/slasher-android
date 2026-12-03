// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;

import com.google.api.client.http.HttpRequest;
import com.google.api.services.drive.Drive;
import com.google.api.client.googleapis.json.GoogleJsonResponseException;
import com.google.api.client.json.gson.GsonFactory;
import com.google.api.client.testing.http.MockHttpTransport;
import com.google.api.client.testing.http.MockLowLevelHttpRequest;
import com.google.api.client.testing.http.MockLowLevelHttpResponse;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.security.MessageDigest;
import org.junit.Test;
import static org.junit.Assert.*;

/**
 * Tests for Google Drive transport behavior.
 * Verifies: duplicate upload deduped by segmentId, pagination and 403 API disabled are actionable.
 */
public class DriveTransportTest {
    @Test
    public void buildsAnAuthenticatedAppDataRequestOnAndroid() throws Exception {
        AuthorizedDriveSession session = AuthorizedDriveSession.create(
                "fixture-account", "fixture-token", System.currentTimeMillis() + 60000);
        Drive drive = DriveSegmentApi.createDriveService(session);
        HttpRequest request = drive.files().list().setSpaces("appDataFolder").buildHttpRequest();
        assertEquals("Bearer fixture-token", request.getHeaders().getAuthorization());
        assertEquals("https", request.getUrl().getScheme());
        assertTrue(request.getUrl().build().contains("spaces=appDataFolder"));
    }

    private static final String FOLDER = "{\"files\":[{\"id\":\"folder\"}]}";

    private static Drive fixture(List<String> requests, String... responses) {
        MockHttpTransport transport = new MockHttpTransport() {
            @Override public MockLowLevelHttpRequest buildRequest(String method, String url) {
                int index = requests.size();
                requests.add(method + " " + url);
                String body = responses[index];
                return new MockLowLevelHttpRequest(url).setResponse(new MockLowLevelHttpResponse()
                        .setContentType("application/json").setContent(body)
                        .setStatusCode(body.contains("accessNotConfigured") ? 403 : 200));
            }
        };
        return new Drive.Builder(transport, GsonFactory.getDefaultInstance(), null)
                .setApplicationName("Slasher test").build();
    }

    @Test public void identicalSegmentDoesNotRequestAnotherUpload() throws Exception {
        SyncOperation op = new SyncOperation("initial", "writer", 1, 1, "setting",
                "sample", "upsert", Jsons.of("value", "fixture"));
        SyncSegment segment = SyncCoordinator.createSegment("initial", Collections.singletonList(op));
        StringBuilder checksum = new StringBuilder();
        for (byte value : MessageDigest.getInstance("MD5").digest(SyncCodec.encode(segment))) {
            checksum.append(String.format("%02x", value));
        }
        List<String> requests = new ArrayList<>();
        Drive drive = fixture(requests, FOLDER, "{\"files\":[{\"id\":\"existing\",\"md5Checksum\":\"" + checksum + "\"}]}");
        assertEquals("existing", DriveSegmentApi.upload(drive, segment).fileId);
        assertEquals(2, requests.size());
        assertTrue(requests.get(1).startsWith("GET "));
        assertTrue(requests.get(1).contains(segment.segmentId));
    }

    @Test public void listUsesPageTokensAndPropagatesApiErrors() throws Exception {
        List<String> requests = new ArrayList<>();
        Drive drive = fixture(requests, FOLDER, "{\"files\":[{\"id\":\"first\",\"name\":\"segment-one.gz\"}],\"nextPageToken\":\"page2\"}",
                FOLDER, "{\"files\":[]}", FOLDER,
                "{\"error\":{\"code\":403,\"message\":\"accessNotConfigured\"}}");
        DriveSegmentApi.Page first = DriveSegmentApi.list(drive, null);
        assertEquals("one", first.records.get(0).segmentId);
        assertEquals("page2", first.nextCursor);
        assertNull(DriveSegmentApi.list(drive, first.nextCursor).nextCursor);
        assertTrue(requests.get(3).contains("pageToken=page2"));
        try {
            DriveSegmentApi.list(drive, null);
            fail("Expected an API error");
        } catch (GoogleJsonResponseException failure) {
            assertEquals(403, failure.getStatusCode());
        }
    }
}
