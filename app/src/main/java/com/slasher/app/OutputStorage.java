// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;
import android.content.*;
import android.net.Uri;
import android.os.*;
import android.provider.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import org.json.*;
/** Completed, tagged bytes are copied before publication. The staged/original file is never deleted here. */
public final class OutputStorage {
 public interface Progress {void onProgress(Uri uri,long completed,long total)throws IOException;}
 public static final class Destination {
  public final String kind,relativePath,displayName,mime;public final Uri grantUri;
  public Destination(String kind,Uri grantUri,String relativePath,String displayName,String mime){
   String extension=mime==null?"":MediaFileFormat.extension(mime);
   if(!Arrays.asList("mediaStore","documentTree").contains(kind)||extension.isEmpty())
    throw new IllegalArgumentException("Escolha um formato de mídia e uma pasta compatíveis.");
   this.kind=kind;this.grantUri=grantUri;this.relativePath=relativePath==null?"":relativePath;
   String name=displayName==null?"":displayName.replaceAll("[\\p{Cntrl}/\\\\:*?\"<>|]","_").replaceAll("^\\.+","").trim();
   if(name.isEmpty())name="Slasher";
   while(name.getBytes(StandardCharsets.UTF_8).length>180)name=name.substring(0,name.offsetByCodePoints(name.length(),-1));
   if(!name.toLowerCase(Locale.ROOT).endsWith("."+extension))name+="."+extension;
   this.displayName=name;this.mime=mime;
  }
 }
 public static final class PublishedMedia {public final Uri uri;public final long bytes;public final String trackKey,availability;public final boolean availableOffline;PublishedMedia(Uri uri,long bytes,String key,boolean offline){this.uri=uri;this.bytes=bytes;trackKey=key;availableOffline=offline;availability=offline?"offline":"requiresNetwork";}}
 private static final ConcurrentHashMap<String,Object> LOCKS=new ConcurrentHashMap<>();private final Context context;private final Progress progress;private final boolean indexPublication;private final com.slasher.app.data.DeviceDao journal;
 public OutputStorage(Context context){this(context,(uri,done,total)->{});}
 public OutputStorage(Context context,Progress progress){this(context,progress,true);}
 OutputStorage(Context context,Progress progress,boolean indexPublication){this.context=context.getApplicationContext();this.progress=Objects.requireNonNull(progress);this.indexPublication=indexPublication;journal=com.slasher.app.data.DeviceDatabase.open(context).deviceDao();}
 private SharedPreferences preferences(){return context.getSharedPreferences("slasher_output_destination_v1",0);}
 public void saveTree(Uri uri)throws IOException{if(uri==null||!DocumentsContract.isTreeUri(uri))throw new IOException("Escolha uma pasta válida.");boolean granted=false;for(UriPermission permission:context.getContentResolver().getPersistedUriPermissions())if(uri.equals(permission.getUri())&&permission.isReadPermission()&&permission.isWritePermission())granted=true;if(!granted)throw new IOException("Autorize leitura e gravação na pasta escolhida.");String title="Pasta escolhida";try(android.database.Cursor row=context.getContentResolver().query(DocumentsContract.buildDocumentUriUsingTree(uri,DocumentsContract.getTreeDocumentId(uri)),new String[]{DocumentsContract.Document.COLUMN_DISPLAY_NAME},null,null,null)){if(row!=null&&row.moveToFirst()&&row.getString(0)!=null)title=OnlineTrack.text(row.getString(0),200);}if(!preferences().edit().putString("kind","documentTree").putString("uri",uri.toString()).putString("title",title).commit())throw new IOException("Não foi possível salvar a pasta.");}
 public void useDefault()throws IOException{if(Build.VERSION.SDK_INT<29)throw new IOException("Escolha uma pasta para salvar neste Android.");if(!preferences().edit().clear().commit())throw new IOException("Não foi possível restaurar a pasta padrão.");}
 public Destination destination(String name,String mime){SharedPreferences p=preferences();String kind=p.getString("kind",Build.VERSION.SDK_INT>=29?"mediaStore":"documentTree"),raw=p.getString("uri","");return new Destination(kind,raw.isEmpty()?null:Uri.parse(raw),"",name,mime);}
 public Destination localDestination(String name,String mime)throws IOException{if(Build.VERSION.SDK_INT>=29)return new Destination("mediaStore",null,"",name,mime);Destination destination=destination(name,mime);if(destination.grantUri==null||!MediaFileStore.provenLocalUri(context,destination.grantUri))throw new IOException("Escolha uma pasta no aparelho para disponibilizar offline. O arquivo concluído foi preservado.");return destination;}
 public JSONObject state(){SharedPreferences p=preferences();String kind=p.getString("kind",Build.VERSION.SDK_INT>=29?"mediaStore":"documentTree"),raw=p.getString("uri","");boolean available=kind.equals("mediaStore")&&Build.VERSION.SDK_INT>=29,local=available;if(kind.equals("documentTree")&&!raw.isEmpty()){Uri uri=Uri.parse(raw);for(UriPermission permission:context.getContentResolver().getPersistedUriPermissions())if(uri.equals(permission.getUri())&&permission.isReadPermission()&&permission.isWritePermission())available=true;local=MediaFileStore.provenLocalUri(context,uri);}return Jsons.of("kind",kind,"title",kind.equals("mediaStore")?"Música e vídeo · Slasher":p.getString("title","Escolha uma pasta"),"available",available,"local",local,"canUseMediaStore",Build.VERSION.SDK_INT>=29);}
 public PublishedMedia publish(File staged,String trackKey,Destination destination)throws IOException {
  if(staged==null||!staged.isFile()||staged.length()<=0)throw new IOException("O arquivo concluído não está disponível. Os arquivos originais foram preservados.");if(Looper.myLooper()==Looper.getMainLooper())throw new IllegalStateException("Salve o arquivo em uma thread de trabalho.");
  String hash=ResumeCheckpoint.hash(staged,0,staged.length()),key=trackKey==null||trackKey.isEmpty()?"file:"+hash:TrackKeys.canonical(Jsons.of("trackKey",trackKey));
  String token=Jsons.digest(staged.getCanonicalPath()+"|"+hash+"|"+destination.kind+"|"+destination.grantUri+"|"+destination.relativePath+"|"+destination.displayName+"|"+key);synchronized(LOCKS.computeIfAbsent(token,ignored->new Object())){
   com.slasher.app.data.DownloadRow record=journal.job("export:"+token);JSONObject previous=record==null?new JSONObject():Jsons.object(record.payload);String known=previous.optString("completeUri");if(!known.isEmpty()){Uri uri=Uri.parse(known);if(matches(uri,hash,staged.length()))return indexed(uri,staged.length(),hash,key,destination,previous.optBoolean("offline"));}
   boolean media=destination.kind.equals("mediaStore");MediaStoreOutput mediaStore=media?new MediaStoreOutput(context):null;DocumentTreeOutput documents=media?null:new DocumentTreeOutput(context,destination);boolean offline=media||documents.availableOffline();Uri target=null;
   String pending=previous.optString("pendingUri");if(!pending.isEmpty()){
    Uri candidate=Uri.parse(pending);if(matches(candidate,hash,staged.length())){if(media&&!mediaStore.isComplete(candidate))mediaStore.completeOwnedPending(candidate);Uri completed=media?candidate:documents.complete(candidate,destination.displayName);remember(token,completed,offline,true);return indexed(completed,staged.length(),hash,key,destination,offline);}
    if(media)mediaStore.removePending(candidate);else documents.removeCreated(candidate);
   }
   try{checkInterrupted();target=media?mediaStore.create(destination):documents.create(destination);remember(token,target,offline,false);copy(staged,target,media||offline);if(!matches(target,hash,staged.length()))throw new IOException("A cópia não corresponde ao arquivo original. Tente salvar novamente.");checkInterrupted();if(media)mediaStore.complete(target);else target=documents.complete(target,destination.displayName);remember(token,target,offline,true);return indexed(target,staged.length(),hash,key,destination,offline);
   }catch(IOException|RuntimeException failure){if(target!=null)try{if(media)mediaStore.removePending(target);else documents.removeCreated(target);}catch(Exception cleanup){failure.addSuppressed(cleanup);}if(failure instanceof IOException)throw (IOException)failure;throw new IOException("Não foi possível salvar na pasta escolhida. O arquivo concluído foi preservado; selecione a pasta novamente.",failure);}
  }
 }
 private PublishedMedia indexed(Uri uri,long bytes,String hash,String key,Destination destination,boolean offline){if(!indexPublication)return new PublishedMedia(uri,bytes,key,offline);JSONObject metadata=Jsons.of("sha256",hash,"size",bytes,"title",destination.displayName,"mime",destination.mime,"owned",true,"availableOffline",offline,"availability",offline?"offline":"requiresNetwork","storageKind",destination.kind);MediaFileStore files=new MediaFileStore(context);files.publish(key,uri,metadata);files.index(uri);return new PublishedMedia(uri,bytes,key,offline);}
 private void remember(String token,Uri uri,boolean offline,boolean complete)throws IOException{try{String id="export:"+token;com.slasher.app.data.DownloadRow row=journal.job(id);if(row==null){row=new com.slasher.app.data.DownloadRow();row.id=id;row.ownerScope="device:exports";row.createdAt=System.currentTimeMillis();}row.state=complete?"completed":"exporting";row.updatedAt=System.currentTimeMillis();row.payload=Jsons.of(complete?"completeUri":"pendingUri",uri.toString(),"offline",offline,"updatedAt",row.updatedAt).toString();journal.putJob(row);}catch(RuntimeException error){throw new IOException("Não foi possível registrar o salvamento. O arquivo concluído foi preservado.",error);}}

 private void copy(File source,Uri target,boolean requireSync)throws IOException{long total=source.length(),done=0;progress.onProgress(target,0,total);try(InputStream in=new FileInputStream(source)){ParcelFileDescriptor descriptor=context.getContentResolver().openFileDescriptor(target,"w");if(descriptor==null)throw new IOException("A pasta não aceita gravação.");try(ParcelFileDescriptor.AutoCloseOutputStream out=new ParcelFileDescriptor.AutoCloseOutputStream(descriptor)){byte[] buffer=new byte[65536];long reportAt=0;for(int n;(n=in.read(buffer))!=-1;){checkInterrupted();out.write(buffer,0,n);done+=n;if(done-reportAt>=256*1024){progress.onProgress(target,done,total);reportAt=done;}}out.flush();try{out.getFD().sync();}catch(SyncFailedException unavailable){if(requireSync)throw unavailable;}if(done!=total)throw new IOException("O arquivo original mudou durante a cópia.");progress.onProgress(target,done,total);}}}
 private boolean matches(Uri uri,String hash,long length){try(InputStream in=context.getContentResolver().openInputStream(uri)){if(in==null)return false;MessageDigest digest=MessageDigest.getInstance("SHA-256");byte[] buffer=new byte[65536];long total=0;for(int n;(n=in.read(buffer))!=-1;){checkInterrupted();total+=n;if(total>length)return false;digest.update(buffer,0,n);}return total==length&&hash.equals(Jsons.hex(digest.digest()));}catch(Exception unavailable){return false;}}
 private static void checkInterrupted()throws InterruptedIOException{if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Salvamento pausado; o arquivo concluído foi preservado.");}
}
