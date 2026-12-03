// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app.data;
import android.content.Context;
import androidx.room.*;
import java.util.concurrent.ConcurrentHashMap;

/** Physical file and transfer records are device-local and never serialized into account sync. */
@Database(entities={MediaFileRow.class,DownloadRow.class,ChunkRow.class,OfflinePinRow.class,OfflineMemberRow.class},version=2,exportSchema=true)
public abstract class DeviceDatabase extends RoomDatabase {
    private static final ConcurrentHashMap<String,DeviceDatabase> OPEN=new ConcurrentHashMap<>();
    public static final androidx.room.migration.Migration MIGRATION_1_2=new androidx.room.migration.Migration(1,2){@Override public void migrate(androidx.sqlite.db.SupportSQLiteDatabase db){
        db.execSQL("CREATE TABLE IF NOT EXISTS offline_pins (id TEXT NOT NULL PRIMARY KEY, ownerScope TEXT NOT NULL, collectionId TEXT NOT NULL, pinned INTEGER NOT NULL, generation INTEGER NOT NULL, updatedAt INTEGER NOT NULL)");
        db.execSQL("CREATE INDEX IF NOT EXISTS index_offline_pins_ownerScope ON offline_pins(ownerScope)");
        db.execSQL("CREATE TABLE IF NOT EXISTS offline_members (pinId TEXT NOT NULL, trackKey TEXT NOT NULL, jobId TEXT NOT NULL, error TEXT NOT NULL, rank INTEGER NOT NULL, generation INTEGER NOT NULL, durationMs INTEGER NOT NULL, PRIMARY KEY(pinId,trackKey))");
        db.execSQL("CREATE INDEX IF NOT EXISTS index_offline_members_trackKey ON offline_members(trackKey)");
        db.execSQL("CREATE INDEX IF NOT EXISTS index_offline_members_jobId ON offline_members(jobId)");
    }};
    public abstract DeviceDao deviceDao();
    public static DeviceDatabase open(Context context){
        Context app=context.getApplicationContext();String name="slasher-device-v1.db",key=app.getDatabasePath(name).getAbsolutePath();
        return OPEN.computeIfAbsent(key,ignored->Room.databaseBuilder(app,DeviceDatabase.class,name)
            .addMigrations(MIGRATION_1_2).setJournalMode(JournalMode.WRITE_AHEAD_LOGGING).build());
    }
}
