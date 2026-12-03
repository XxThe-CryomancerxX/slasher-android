package com.slasher.app;
import android.content.*;
import android.database.sqlite.SQLiteDatabase;
import androidx.room.Room;
import androidx.test.platform.app.InstrumentationRegistry;
import com.slasher.app.data.*;
import java.io.*;
import java.util.*;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;
public class OfflineMigrationTest {
 @Test public void schemaOneUpgradePreservesMediaJobsAndDurableIntervals()throws Exception{try(PlaybackTestRig rig=new PlaybackTestRig(false)){String name="owned-migration-"+UUID.randomUUID()+".db";JSONObject schema;try(InputStream in=InstrumentationRegistry.getInstrumentation().getContext().getAssets().open("device-schema-v1.json")){schema=new JSONObject(new String(in.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8)).getJSONObject("database");}File original=rig.fixture();byte[] bytes=java.nio.file.Files.readAllBytes(original.toPath());rig.context.getDatabasePath(name).getParentFile().mkdirs();try(SQLiteDatabase old=SQLiteDatabase.openOrCreateDatabase(rig.context.getDatabasePath(name),null)){JSONArray entities=schema.getJSONArray("entities");for(int i=0;i<entities.length();i++){JSONObject entity=entities.getJSONObject(i);old.execSQL(entity.getString("createSql").replace("${TABLE_NAME}",entity.getString("tableName")));JSONArray indices=entity.getJSONArray("indices");for(int n=0;n<indices.length();n++)old.execSQL(indices.getJSONObject(n).getString("createSql").replace("${TABLE_NAME}",entity.getString("tableName")));}JSONArray setup=schema.getJSONArray("setupQueries");for(int i=0;i<setup.length();i++)old.execSQL(setup.getString(i));old.execSQL("INSERT INTO download_jobs(id,ownerScope,trackKey,state,attemptId,payload) VALUES('owned-job','guest','youtube:abcdefghijk','paused','owned-attempt','{}')");old.execSQL("INSERT INTO download_chunks(id,jobId,checksum,payload,startByte,endByte,durableBytes) VALUES('owned-chunk','owned-job:video','proof','{}',0,1023,1024)");old.setVersion(1);}DeviceDatabase upgraded=Room.databaseBuilder(rig.context,DeviceDatabase.class,name).addMigrations(DeviceDatabase.MIGRATION_1_2).build();try{assertEquals("paused",upgraded.deviceDao().job("owned-job").state);assertEquals(1024,upgraded.deviceDao().chunks("owned-job:video").get(0).durableBytes);assertNull(upgraded.deviceDao().pin("unconfigured"));assertArrayEquals(bytes,java.nio.file.Files.readAllBytes(original.toPath()));}finally{upgraded.close();rig.context.deleteDatabase(name);}}}
}
