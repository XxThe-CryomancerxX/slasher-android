// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;

import com.google.api.client.googleapis.javanet.GoogleNetHttpTransport;
import com.google.api.client.http.AbstractInputStreamContent;
import com.google.api.client.http.ByteArrayContent;
import com.google.api.client.json.gson.GsonFactory;
import com.google.api.services.drive.Drive;
import com.google.api.services.drive.model.File;
import com.google.api.services.drive.model.FileList;
import com.google.auth.http.HttpCredentialsAdapter;
import com.google.auth.oauth2.AccessToken;
import com.google.auth.oauth2.GoogleCredentials;
import java.io.IOException;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Drive segment API for listing and uploading sync segments.
 * Uses the appData folder for storage.
 */
public final class DriveSegmentApi {
    private static final String MIME_TYPE = "application/gzip";
    private static final String FOLDER_NAME = "slasher-sync";
    private static final String SEGMENT_PREFIX = "segment-";
    private static final int MAX_PAGE_SIZE = 100;

    private DriveSegmentApi() { }

    /**
     * Result of listing segments from Drive.
     */
    public static final class Page {
        public final List<Remote> records;
        public final String nextCursor;

        public Page(List<Remote> records, String nextCursor) {
            this.records = records != null ? Collections.unmodifiableList(new ArrayList<>(records)) : Collections.emptyList();
            this.nextCursor = nextCursor;
        }
    }

    /**
     * Remote segment reference.
     */
    public static final class Remote {
        public final String segmentId;
        public final String fileId;
        public final String hash;
        public final long revision;

        public Remote(String segmentId, String fileId, String hash, long revision) {
            this.segmentId = segmentId;
            this.fileId = fileId;
            this.hash = hash;
            this.revision = revision;
        }
    }

    /**
     * Creates a Drive service from the authorized session.
     */
    static Drive createDriveService(AuthorizedDriveSession session)
            throws GeneralSecurityException, IOException {
        GoogleCredentials credentials = GoogleCredentials.create(new AccessToken(session.accessToken, null));
        return new Drive.Builder(
            GoogleNetHttpTransport.newTrustedTransport(),
            GsonFactory.getDefaultInstance(),
            new HttpCredentialsAdapter(credentials))
            .setApplicationName("Slasher")
            .build();
    }

    /**
     * Gets or creates the appData folder for sync segments.
     */
    static String getOrCreateSyncFolder(Drive drive) throws IOException {
        String folder = findSyncFolder(drive);
        return folder != null ? folder : createSyncFolder(drive);
    }

    static String findSyncFolder(Drive drive) throws IOException {
        FileList list = drive.files().list()
            .setSpaces("appDataFolder")
            .setQ("name='" + FOLDER_NAME + "' and mimeType='application/vnd.google-apps.folder' and trashed=false")
            .setFields("files(id,name)")
            .execute();

        if (list.getFiles() != null && !list.getFiles().isEmpty()) {
            return list.getFiles().get(0).getId();
        }

        return null;
    }

    static String createSyncFolder(Drive drive) throws IOException {
        File folder = new File();
        folder.setName(FOLDER_NAME);
        folder.setMimeType("application/vnd.google-apps.folder");
        folder.setParents(Collections.singletonList("appDataFolder"));
        File created = drive.files().create(folder).setFields("id").execute();
        return created.getId();
    }

    /**
     * Lists sync segments from Drive.
     * @param session Authorized Drive session
     * @param cursor Pagination cursor (page token), or null for first page
     * @return Page of remote segments
     */
    public static Page list(AuthorizedDriveSession session, String cursor) throws IOException {
        if (session == null) {
            throw new IllegalArgumentException("Session cannot be null");
        }
        if (session.isExpired()) {
            throw new IllegalStateException("Session expired");
        }

        try {
            return list(createDriveService(session), cursor);
        } catch (GeneralSecurityException failure) {
            throw new IOException("Could not initialize Drive", failure);
        }
    }

    static Page list(Drive drive, String cursor) throws IOException {
        return list(drive, getOrCreateSyncFolder(drive), cursor);
    }

    static Page list(Drive drive, String folderId, String cursor) throws IOException {
        Drive.Files.List request = drive.files().list()
            .setSpaces("appDataFolder")
            .setQ("'" + folderId + "' in parents and name contains '" + SEGMENT_PREFIX + "' and trashed=false")
            .setFields("nextPageToken,files(id,name,md5Checksum,modifiedTime)")
            .setPageSize(MAX_PAGE_SIZE)
            .setOrderBy("modifiedTime desc");

        if (cursor != null && !cursor.isEmpty()) {
            request.setPageToken(cursor);
        }

        FileList result = request.execute();

        List<Remote> records = new ArrayList<>();
        if (result.getFiles() != null) {
            for (File file : result.getFiles()) {
                // Extract segmentId from filename (format: segment-{segmentId}.gz)
                String name = file.getName();
                String segmentId = name;
                if (name.startsWith(SEGMENT_PREFIX) && name.endsWith(".gz")) {
                    segmentId = name.substring(SEGMENT_PREFIX.length(), name.length() - 3);
                }

                long revision = 0;
                try {
                    if (file.getModifiedTime() != null) {
                        revision = file.getModifiedTime().getValue();
                    }
                } catch (Exception ignored) { }

                records.add(new Remote(segmentId, file.getId(), file.getMd5Checksum(), revision));
            }
        }

        return new Page(records, result.getNextPageToken());
    }

    /**
     * Uploads a sync segment to Drive.
     * Deduplicates by segmentId - if a segment with the same ID exists, it will be updated.
     * @param session Authorized Drive session
     * @param segment Sync segment to upload
     * @return Remote reference to the uploaded segment
     */
    public static Remote upload(AuthorizedDriveSession session, SyncSegment segment) throws IOException {
        if (session == null) {
            throw new IllegalArgumentException("Session cannot be null");
        }
        if (session.isExpired()) {
            throw new IllegalStateException("Session expired");
        }
        if (segment == null) {
            throw new IllegalArgumentException("Segment cannot be null");
        }
        if (!segment.verifyHash()) {
            throw new IllegalArgumentException("Segment hash verification failed");
        }

        try {
            return upload(createDriveService(session), segment);
        } catch (GeneralSecurityException failure) {
            throw new IOException("Could not initialize Drive", failure);
        }
    }

    static Remote upload(Drive drive, SyncSegment segment) throws IOException {
        return upload(drive, getOrCreateSyncFolder(drive), segment);
    }

    static Remote upload(Drive drive, String folderId, SyncSegment segment) throws IOException {
        // Encode segment to compressed JSON
        byte[] segmentData;
        try {
            segmentData = SyncCodec.encode(segment);
        } catch (Exception e) {
            throw new IOException("Failed to encode segment", e);
        }
        String fileName = SEGMENT_PREFIX + segment.segmentId + ".gz";

        // Check if segment already exists (by segmentId in filename)
        FileList existing = drive.files().list()
            .setSpaces("appDataFolder")
            .setQ("'" + folderId + "' in parents and name='" + fileName + "' and trashed=false")
            .setFields("files(id,md5Checksum)")
            .execute();

        File fileMetadata = new File();
        fileMetadata.setName(fileName);
        fileMetadata.setMimeType(MIME_TYPE);

        File uploaded;
        AbstractInputStreamContent mediaContent = new ByteArrayContent(MIME_TYPE, segmentData);
        if (existing.getFiles() != null && !existing.getFiles().isEmpty()) {
            // Update existing file
            String existingId = existing.getFiles().get(0).getId();
            String existingHash = existing.getFiles().get(0).getMd5Checksum();
            String newHash = computeMd5(segmentData);

            if (existingHash != null && existingHash.equals(newHash)) {
                // Identical content - deduplicate
                return new Remote(segment.segmentId, existingId, existingHash, System.currentTimeMillis());
            }

            uploaded = drive.files().update(existingId, fileMetadata, mediaContent)
                .setFields("id,md5Checksum,modifiedTime")
                .execute();
        } else {
            // Drive accepts parents in create metadata only.
            fileMetadata.setParents(Collections.singletonList(folderId));
            uploaded = drive.files().create(fileMetadata, mediaContent)
                .setFields("id,md5Checksum,modifiedTime")
                .execute();
        }

        long revision = 0;
        try {
            if (uploaded.getModifiedTime() != null) {
                revision = uploaded.getModifiedTime().getValue();
            }
        } catch (Exception ignored) { }

        return new Remote(segment.segmentId, uploaded.getId(), uploaded.getMd5Checksum(), revision);
    }

    /**
     * Downloads a segment from Drive by file ID.
     */
    public static SyncSegment download(AuthorizedDriveSession session, String fileId) throws IOException {
        if (session == null) {
            throw new IllegalArgumentException("Session cannot be null");
        }
        if (session.isExpired()) {
            throw new IllegalStateException("Session expired");
        }
        if (fileId == null || fileId.isEmpty()) {
            throw new IllegalArgumentException("File ID cannot be empty");
        }

        try {
            return download(createDriveService(session), fileId);
        } catch (GeneralSecurityException e) {
            throw new IOException("Failed to download segment", e);
        }
    }

    static SyncSegment download(Drive drive, String fileId) throws IOException {
        com.google.api.client.http.HttpResponse response = drive.files().get(fileId)
                .setAlt("media").executeMedia();
        try {
            return SyncCodec.decode(response.getContent());
        } catch (org.json.JSONException malformed) {
            throw new IOException("Failed to decode segment", malformed);
        } finally {
            response.disconnect();
        }
    }

    private static String computeMd5(byte[] data) {
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("MD5");
            byte[] hash = md.digest(data);
            StringBuilder sb = new StringBuilder();
            for (byte b : hash) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            return null;
        }
    }

}
