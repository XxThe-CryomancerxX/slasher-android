// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;
import android.content.Context;
import android.net.Uri;
import com.slasher.app.data.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import org.json.*;
/** Write-ahead ownership records: validated media is indexed only after the account transaction. */
final class ArchivePublicationJournal {
 private static final Set<String> ACTIVE=ConcurrentHashMap.newKeySet();
 final Context context;final String scope,token;final File directory;
 ArchivePublicationJournal(Context context,String scope)throws IOException{this.context=context;this.scope=scope;token=UUID.randomUUID().toString();directory=new File(base(context),token);if(!directory.mkdirs())throw new IOException("Não foi possível registrar a restauração.");ACTIVE.add(token);try{write(new File(directory,"header.json"),Jsons.of("scope",scope,"token",token));}catch(IOException error){ACTIVE.remove(token);BackupArchive.Work.remove(directory);throw error;}}
 private static File base(Context context){return new File(context.getFilesDir(),"archive-publications-v1");}
 void remember(Uri uri,String key,String hash,long bytes,String mime,String title,boolean offline)throws IOException{JSONObject p=Jsons.of("uri",uri.toString(),"trackKey",key,"sha256",hash,"size",bytes,"mime",mime,"title",title,"owned",true,"availableOffline",offline,"availability",offline?"offline":"requiresNetwork");write(new File(directory,Jsons.digest(uri.toString())+".json"),p);}
 void markCommitted(OperationStore ops){ops.setSetting("archiveCommit:"+token,"1");}
 void release(){ACTIVE.remove(token);}
 void finish(){release();recoverAll(context);}
 private static void write(File target,JSONObject data)throws IOException{File temp=new File(target.getParentFile(),target.getName()+".tmp");byte[] bytes=data.toString().getBytes(StandardCharsets.UTF_8);try(FileOutputStream out=new FileOutputStream(temp)){out.write(bytes);out.flush();out.getFD().sync();}if(!temp.renameTo(target))throw new IOException("Não foi possível salvar o registro da restauração.");}
 private static JSONObject read(File file)throws Exception{if(file.length()>16384)throw new IOException("Registro de recuperação inválido.");try(InputStream in=new FileInputStream(file)){byte[] buffer=new byte[(int)file.length()];int done=0;for(int n;done<buffer.length&&(n=in.read(buffer,done,buffer.length-done))>0;)done+=n;if(done!=buffer.length)throw new IOException("Registro incompleto.");return new JSONObject(new String(buffer,StandardCharsets.UTF_8));}}
 static synchronized void recoverAll(Context context){File[] dirs=base(context).listFiles();if(dirs==null)return;for(File dir:dirs){if(ACTIVE.contains(dir.getName())||!dir.getName().matches("[a-f0-9-]{36}"))continue;try{
  JSONObject header=read(new File(dir,"header.json"));String scope=header.getString("scope"),token=header.getString("token");AccountDatabase.fileName(scope);if(!token.equals(dir.getName()))continue;OperationStore ops=new OperationStore(context,scope);boolean committed=!ops.setting("archiveCommit:"+token,"").isEmpty(),complete=true;File[] files=dir.listFiles();if(files==null)continue;
  for(File file:files){if(!file.getName().matches("[a-f0-9]{64}\\.json"))continue;try{JSONObject p=read(file);String key=ArchiveFormat.key(p.getString("trackKey")),hash=p.getString("sha256");long length=p.getLong("size");Uri uri=Uri.parse(p.getString("uri"));if(!hash.matches("[a-f0-9]{64}")||length<=0||!uri.getScheme().equals("content"))throw new IOException("Registro de mídia inválido.");boolean match=matches(context,uri,hash,length);
   if(committed){if(!match){complete=false;continue;}new MediaFileStore(context).publish(key,uri,p);}
   else {if(match){context.getContentResolver().delete(uri,null,null);DeviceDatabase.open(context).deviceDao().removeMediaReference(uri.toString());}else if(android.os.Build.VERSION.SDK_INT>=29&&"media".equals(uri.getAuthority()))new MediaStoreOutput(context).removePending(uri);}
   file.delete();
  }catch(Exception unavailable){complete=false;}}
  if(complete){BackupArchive.Work.remove(dir);if(committed)ops.setSetting("archiveCommit:"+token,"");}
 }catch(Exception invalid){/* Keep proof and files for an explicit retry; never delete uncertain bytes. */}}}
 private static boolean matches(Context context,Uri uri,String hash,long length){try(InputStream in=context.getContentResolver().openInputStream(uri)){if(in==null)return false;MessageDigest digest=MessageDigest.getInstance("SHA-256");byte[] buffer=new byte[65536];long total=0;for(int n;(n=in.read(buffer))!=-1;){total+=n;if(total>length)return false;digest.update(buffer,0,n);}return total==length&&hash.equals(Jsons.hex(digest.digest()));}catch(Exception gone){return false;}}
}
