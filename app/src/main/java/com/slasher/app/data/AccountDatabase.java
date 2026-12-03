// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app.data;
import android.content.Context;
import androidx.room.*;
import java.util.concurrent.ConcurrentHashMap;

/** One physical database per verified account scope, including a separate guest store. */
@Database(entities={TrackRow.class,TrackSearchRow.class,CollectionRow.class,MemberRow.class,SettingRow.class,QueueRow.class,ListenBucketRow.class,SyncOpRow.class,LyricRow.class},version=1,exportSchema=true)
public abstract class AccountDatabase extends RoomDatabase {
    private static final ConcurrentHashMap<String,AccountDatabase> OPEN=new ConcurrentHashMap<>();
    public abstract AccountDao accountDao();
    public static String fileName(String scope){
        if(!("guest".equals(scope)||scope!=null&&scope.matches("(?:google|slasher)_[0-9a-f]{64}")))throw new IllegalArgumentException("Conta inválida.");
        return "slasher-account-v1-"+scope+".db";
    }
    public static AccountDatabase open(Context context,String scope){
        Context app=context.getApplicationContext();String name=fileName(scope),key=app.getDatabasePath(name).getAbsolutePath();
        return OPEN.computeIfAbsent(key,ignored->Room.databaseBuilder(app,AccountDatabase.class,name)
            .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING).build());
    }
}
