package com.slasher.app;

import android.content.Context;
import android.database.Cursor;
import androidx.room.RoomDatabase;
import androidx.sqlite.db.SupportSQLiteDatabase;
import androidx.test.core.app.ApplicationProvider;
import java.util.ArrayList;
import java.util.Locale;
import java.util.UUID;
import org.junit.After;
import org.junit.Test;
import static org.junit.Assert.*;

/** Real SQLite/Room behavior. Only fresh randomized test account databases are used. */
public final class DataStoreTest {
    private final ArrayList<RoomDatabase> opened=new ArrayList<>();
    private RoomDatabase account() throws Exception {
        String unique=UUID.randomUUID().toString().replace("-","");
        try {
            Class<?> type=Class.forName("com.slasher.app.data.AccountDatabase");
            RoomDatabase database=(RoomDatabase)type.getMethod("open",Context.class,String.class)
                .invoke(null,ApplicationProvider.getApplicationContext(),"google_"+unique+unique);
            opened.add(database);return database;
        } catch(ClassNotFoundException missing) {
            fail("Account-scoped indexed storage is not implemented");return null;
        }
    }
    private static long count(SupportSQLiteDatabase db,String table) {
        try(Cursor cursor=db.query("SELECT COUNT(*) FROM "+table)){assertTrue(cursor.moveToFirst());return cursor.getLong(0);}
    }
    @After public void close(){for(RoomDatabase db:opened)db.close();}

    @Test public void accountCollectionsArePhysicallySeparated() throws Exception {
        SupportSQLiteDatabase first=account().getOpenHelper().getWritableDatabase();
        SupportSQLiteDatabase other=account().getOpenHelper().getWritableDatabase();
        first.execSQL("INSERT INTO collections(id,type,name,payload) VALUES ('private-list','playlist','Mine','{}')");
        assertEquals(1,count(first,"collections"));assertEquals(0,count(other,"collections"));
    }

    @Test public void fiftyThousandTracksRemainAccessibleThroughDifferentPages() throws Exception {
        RoomDatabase database=account();SupportSQLiteDatabase db=database.getOpenHelper().getWritableDatabase();
        database.runInTransaction(()->{
            for(int i=0;i<50000;i++){
                String key=String.format(Locale.ROOT,"track-%05d",i);
                db.execSQL("INSERT INTO tracks(id,title,titleFolded,artist,artistFolded,album,payload) VALUES (?,?,?,?,?,?,?)",
                    new Object[]{key,key,key,"Artist","artist","Album","{}"});
            }
        });
        assertEquals(50000,count(db,"tracks"));
        try(Cursor first=db.query("SELECT id FROM tracks ORDER BY titleFolded LIMIT 50 OFFSET 0");
            Cursor next=db.query("SELECT id FROM tracks ORDER BY titleFolded LIMIT 50 OFFSET 50")){
            assertEquals(50,first.getCount());assertEquals(50,next.getCount());
            assertTrue(first.moveToFirst());assertTrue(next.moveToFirst());
            assertEquals("track-00000",first.getString(0));assertEquals("track-00050",next.getString(0));
        }
    }

    @Test public void failedMutationRollsBackEntityAndSyncOutboxTogether() throws Exception {
        RoomDatabase database=account();SupportSQLiteDatabase db=database.getOpenHelper().getWritableDatabase();
        try {
            database.runInTransaction(()->{
                db.execSQL("INSERT INTO collections(id,type,name,payload) VALUES ('unsaved','playlist','Unsaved','{}')");
                db.execSQL("INSERT INTO sync_ops(id,epoch,writerId,sequence,logicalCounter,entityType,entityId,kind,payload,status) VALUES ('writer:1','epoch','writer',1,1,'collection','unsaved','create','{}','pending')");
                throw new IllegalStateException("Simulated interrupted mutation");
            });
            fail("The simulated interrupted mutation must fail");
        } catch(IllegalStateException expected){assertEquals("Simulated interrupted mutation",expected.getMessage());}
        assertEquals(0,count(db,"collections"));assertEquals(0,count(db,"sync_ops"));
    }
}
