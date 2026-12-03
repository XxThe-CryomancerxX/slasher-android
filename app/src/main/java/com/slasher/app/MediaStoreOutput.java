// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;
import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;
import java.io.*;
/** Android 10+ pending media rows; completed files remain in shared storage after uninstall. */
final class MediaStoreOutput {
 private final Context context;private final ContentResolver resolver;MediaStoreOutput(Context context)throws IOException{this.context=context;resolver=context.getContentResolver();if(Build.VERSION.SDK_INT<29)throw new IOException("Escolha uma pasta para salvar neste Android.");}
 Uri create(OutputStorage.Destination destination)throws IOException{boolean audio=destination.mime.equals("audio/mpeg");String base=audio?"Music/Slasher/":"Movies/Slasher/",relative=destination.relativePath.isEmpty()?base:destination.relativePath;if(!relative.endsWith("/"))relative+="/";if(!relative.startsWith(base)||relative.contains("..")||relative.chars().anyMatch(c->c<32||c==127)||relative.length()>512)throw new IOException("Escolha uma pasta dentro de "+base+" ou use o seletor de pastas.");ContentValues values=new ContentValues();values.put(MediaStore.MediaColumns.DISPLAY_NAME,destination.displayName);values.put(MediaStore.MediaColumns.MIME_TYPE,destination.mime);values.put(MediaStore.MediaColumns.RELATIVE_PATH,relative);values.put(MediaStore.MediaColumns.IS_PENDING,1);Uri collection=audio?MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY):MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);Uri uri=resolver.insert(collection,values);if(uri==null)throw new IOException("Não foi possível criar o arquivo compartilhado.");return uri;}
 void complete(Uri uri)throws IOException{ContentValues values=new ContentValues();values.put(MediaStore.MediaColumns.IS_PENDING,0);if(resolver.update(uri,values,null,null)!=1)throw new IOException("Não foi possível publicar o arquivo concluído.");}
 void completeOwnedPending(Uri uri)throws IOException{try(Cursor row=resolver.query(uri,new String[]{MediaStore.MediaColumns.IS_PENDING,MediaStore.MediaColumns.OWNER_PACKAGE_NAME},null,null,null)){if(row==null||!row.moveToFirst()||row.getInt(0)!=1||!context.getPackageName().equals(row.getString(1)))throw new IOException("O arquivo pendente não pertence a este salvamento.");}complete(uri);}
 boolean isComplete(Uri uri){try(Cursor row=resolver.query(uri,new String[]{MediaStore.MediaColumns.IS_PENDING,MediaStore.MediaColumns.OWNER_PACKAGE_NAME},null,null,null)){return row!=null&&row.moveToFirst()&&row.getInt(0)==0&&context.getPackageName().equals(row.getString(1));}catch(Exception unavailable){return false;}}
 void removePending(Uri uri){try(Cursor row=resolver.query(uri,new String[]{MediaStore.MediaColumns.IS_PENDING,MediaStore.MediaColumns.OWNER_PACKAGE_NAME},null,null,null)){if(row!=null&&row.moveToFirst()&&row.getInt(0)==1&&context.getPackageName().equals(row.getString(1)))resolver.delete(uri,null,null);}}
}
