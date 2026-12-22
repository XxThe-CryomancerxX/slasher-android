// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app.data;
import androidx.room.*;
import java.util.List;
@Dao
public interface AccountDao {
    @Upsert void putTrack(TrackRow row);
    @Upsert void putTracks(List<TrackRow> rows);
    @Query("SELECT * FROM tracks WHERE id=:id LIMIT 1") TrackRow track(String id);
    @Query("SELECT * FROM tracks WHERE id IN (:ids)") List<TrackRow> tracksById(List<String> ids);
    @Query("SELECT COUNT(*) FROM tracks") long trackCount();
    @Query("SELECT * FROM tracks ORDER BY titleFolded,id LIMIT :limit OFFSET :offset") List<TrackRow> tracksPage(int offset,int limit);
    @Insert(onConflict=OnConflictStrategy.REPLACE) void putSearch(TrackSearchRow row);
    @Query("DELETE FROM track_search WHERE trackId=:id") void deleteSearch(String id);
    @Query("SELECT tracks.* FROM tracks JOIN track_search ON tracks.id=track_search.trackId WHERE track_search MATCH :query ORDER BY tracks.titleFolded LIMIT :limit OFFSET :offset") List<TrackRow> search(String query,int offset,int limit);
    @Query("SELECT COUNT(*) FROM track_search WHERE track_search MATCH :query") long searchCount(String query);
    @Upsert void putCollection(CollectionRow row);
    @Query("SELECT * FROM collections WHERE id=:id LIMIT 1") CollectionRow collection(String id);
    @Query("SELECT * FROM collections WHERE deleted=0 ORDER BY name,id") List<CollectionRow> collections();
    @Upsert void putMember(MemberRow row);
    @Query("SELECT * FROM members WHERE collectionId=:collectionId AND deleted=0 ORDER BY rank,id LIMIT :limit OFFSET :offset") List<MemberRow> memberPage(String collectionId,int offset,int limit);
    @Query("SELECT * FROM members WHERE collectionId=:collectionId AND deleted=0 ORDER BY rank,id") List<MemberRow> members(String collectionId);
    @Upsert void putSetting(SettingRow row);
    @Query("SELECT * FROM settings WHERE `key`=:key LIMIT 1") SettingRow setting(String key);
    @Query("SELECT * FROM settings WHERE `key` LIKE :pattern AND value != '' ORDER BY `key` LIMIT :limit") List<SettingRow> settingsMatching(String pattern,int limit);
    @Upsert void putQueueEntry(QueueRow row);
    @Query("SELECT * FROM queue_entries WHERE queueId=:queueId ORDER BY rank,id LIMIT :limit OFFSET :offset") List<QueueRow> queuePage(String queueId,int offset,int limit);
    @Query("SELECT COUNT(*) FROM queue_entries WHERE queueId=:queueId") long queueCount(String queueId);
    @Query("DELETE FROM queue_entries WHERE queueId=:queueId") void clearQueue(String queueId);
    @Upsert void putListenBucket(ListenBucketRow row);
    @Query("SELECT * FROM listen_buckets WHERE id=:id LIMIT 1") ListenBucketRow listenBucket(String id);
    @Query("SELECT * FROM listen_buckets ORDER BY month DESC,writerId") List<ListenBucketRow> listenBuckets();
    @Query("SELECT DISTINCT month FROM listen_buckets WHERE month <= :current ORDER BY month DESC LIMIT 1200")
    List<String> listeningMonths(String current);
    @Query("SELECT * FROM listen_buckets WHERE month BETWEEN :first AND :last ORDER BY month DESC,writerId")
    List<ListenBucketRow> listenBucketsBetween(String first, String last);
    @Query("SELECT * FROM listen_buckets WHERE month >= :fromMonth ORDER BY month DESC,writerId")
    List<ListenBucketRow> recentListenBuckets(String fromMonth);
    @Insert(onConflict=OnConflictStrategy.ABORT) void insertOperation(SyncOpRow row);
    @Query("SELECT * FROM sync_ops WHERE id=:id LIMIT 1") SyncOpRow operation(String id);
    @Query("SELECT * FROM sync_ops WHERE status='pending' ORDER BY logicalCounter,writerId,sequence LIMIT :limit") List<SyncOpRow> pending(int limit);
    @Query("SELECT * FROM sync_ops ORDER BY logicalCounter,writerId,sequence") List<SyncOpRow> operations();
    class TransferRow {
        public long localRowId;
        @androidx.room.Embedded public SyncOpRow operation;
    }
    @Query("SELECT rowid AS localRowId, * FROM sync_ops WHERE rowid>:after AND status!='hosted' ORDER BY rowid LIMIT :limit")
    List<TransferRow> transferPage(long after, int limit);
    @Query("SELECT COUNT(*) FROM sync_ops WHERE rowid>:after AND status!='hosted'")
    long transferCount(long after);
    @Query("UPDATE sync_ops SET status='sent' WHERE id IN (:ids)") void acknowledge(List<String> ids);
    @Query("UPDATE sync_ops SET status='quarantined' WHERE id IN (:ids)") void quarantine(List<String> ids);
    @Query("UPDATE sync_ops SET epoch=:epoch WHERE epoch='initial' AND status='pending'")
    void moveFreshPendingToEpoch(String epoch);
    @Upsert void putLyric(LyricRow row);
    @Query("SELECT * FROM lyric_overrides WHERE trackKey=:trackKey LIMIT 1") LyricRow lyric(String trackKey);
    @Query("SELECT * FROM lyric_overrides ORDER BY trackKey") List<LyricRow> lyrics();
}
