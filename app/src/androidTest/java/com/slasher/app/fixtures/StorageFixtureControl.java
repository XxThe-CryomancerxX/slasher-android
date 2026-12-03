package com.slasher.app.fixtures;
import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.os.*;
/** Restricted test-APK control channel; its own UID grants only synthetic fixture trees. */
public final class StorageFixtureControl extends ContentProvider {
 @Override public boolean onCreate(){return true;}
 @Override public Bundle call(String method,String arg,Bundle extras){int caller=Binder.getCallingUid();try{int target=getContext().getPackageManager().getApplicationInfo(StorageDocumentsFixture.TARGET,0).uid;if(caller!=target&&caller!=android.os.Process.myUid()&&caller!=2000&&caller!=0)throw new SecurityException("Fixture caller only");}catch(android.content.pm.PackageManager.NameNotFoundException absent){throw new SecurityException(absent);}long identity=Binder.clearCallingIdentity();try{return getContext().getContentResolver().call(Uri.parse("content://"+StorageDocumentsFixture.AUTHORITY),method,arg,extras);}finally{Binder.restoreCallingIdentity(identity);}}
 @Override public Cursor query(Uri uri,String[] projection,String selection,String[] args,String sort){throw new UnsupportedOperationException();}
 @Override public String getType(Uri uri){return null;}
 @Override public Uri insert(Uri uri,ContentValues values){throw new UnsupportedOperationException();}
 @Override public int update(Uri uri,ContentValues values,String selection,String[] args){throw new UnsupportedOperationException();}
 @Override public int delete(Uri uri,String selection,String[] args){throw new UnsupportedOperationException();}
}
