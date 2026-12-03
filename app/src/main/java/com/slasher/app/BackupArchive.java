// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Looper;
import com.slasher.app.data.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import java.util.zip.*;
import org.json.*;
/** A versioned, credential-free snapshot. Files and database rows are always streamed. */
public final class BackupArchive {
 public interface Progress {void onProgress(long bytes,long items)throws IOException;}
 public static final class Result {
  public final boolean ok;public final Map<String,Long> counts;public final List<String> missingFiles;public final String error;
  Result(boolean ok,Map<String,Long> counts,List<String> missing,String error){this.ok=ok;this.counts=Collections.unmodifiableMap(new LinkedHashMap<>(counts));missingFiles=Collections.unmodifiableList(new ArrayList<>(missing));this.error=error;}
  public JSONObject json(){return Jsons.of("ok",ok,"counts",new JSONObject(counts),"missingFiles",new JSONArray(missingFiles),"error",error);}
 }
 static final class Meter {final Progress progress;long bytes,items;Meter(Progress p){progress=p;}void step(long n,boolean item)throws IOException{if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Operação interrompida; a biblioteca foi preservada.");bytes=Math.addExact(bytes,n);if(item)items++;if(progress!=null)progress.onProgress(bytes,items);}}
 static final class Work implements AutoCloseable {final File root;Work(Context context)throws IOException{root=new File(context.getCacheDir(),"portable-"+UUID.randomUUID());if(!root.mkdirs())throw new IOException("Sem espaço para preparar o backup.");}public void close(){remove(root);}static void remove(File f){File[] children=f.listFiles();if(children!=null)for(File child:children)remove(child);f.delete();}}
 final Context context;
 public BackupArchive(Context context){this.context=context.getApplicationContext();}
 public Result export(String scope,Uri destination,boolean includeMedia,Progress progress){Map<String,Long> counts=new LinkedHashMap<>();List<String> missing=new ArrayList<>();Meter meter=new Meter(progress);
  try(Work work=new Work(context)){
   worker();AccountDatabase.fileName(scope);if(!scope.equals(AccountStore.scope(context)))throw new IOException("A conta mudou. Abra o backup novamente.");OperationStore ops=new OperationStore(context,scope);File data=new File(work.root,"records.jsonl");
   try(OutputStream output=new BufferedOutputStream(new FileOutputStream(data))){ops.db.runInTransaction(()->{try{writeMetadata(ops,output,counts,meter);}catch(IOException e){throw new UncheckedIOException(e);}});}
   if(data.length()>ArchiveFormat.MAX_METADATA)throw new IOException("O backup ultrapassa o limite de256MiB de metadados.");File zipFile=new File(work.root,"backup.zip");JSONArray entries=new JSONArray();long[] total={data.length()};
   try(ZipOutputStream zip=new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(zipFile)))){
    add(zip,new FileInputStream(data),"data/records.jsonl",data.length(),"",entries,new JSONObject(),meter);
    if(includeMedia)writeMedia(ops,zip,entries,total,counts,missing,meter);
    JSONObject manifest=Jsons.of("format","slasher-portable","version",ArchiveFormat.VERSION,"owner",scope,"createdAt",System.currentTimeMillis(),"counts",new JSONObject(counts),"entries",entries,"totalBytes",total[0]);byte[] manifestBytes=manifest.toString().getBytes(StandardCharsets.UTF_8);if(manifestBytes.length>ArchiveFormat.MAX_MANIFEST)throw new IOException("O manifesto ultrapassa4MiB.");zip.putNextEntry(new ZipEntry("manifest.json"));zip.write(manifestBytes);zip.closeEntry();
   }
   if(!scope.equals(AccountStore.scope(context)))throw new IOException("A conta mudou; o backup não foi salvo.");try(InputStream in=new FileInputStream(zipFile);OutputStream out=context.getContentResolver().openOutputStream(destination,"wt")){if(out==null)throw new IOException("Não foi possível abrir o destino.");copy(in,out,ArchiveFormat.MAX_TOTAL,meter);out.flush();}return new Result(true,counts,missing,"");
  }catch(Exception error){return new Result(false,counts,missing,message(error));}
 }
 static void worker(){if(Looper.myLooper()==Looper.getMainLooper())throw new IllegalStateException("Execute o backup em uma thread de trabalho.");}
 static String message(Throwable error){while(error instanceof UncheckedIOException&&error.getCause()!=null)error=error.getCause();String m=error.getMessage();return m==null||m.isEmpty()?"Não foi possível concluir o backup. A biblioteca foi preservada.":m;}
 private void writeMetadata(OperationStore ops,OutputStream out,Map<String,Long> counts,Meter meter)throws IOException{
  String[][] tables={{"tracks","track","id"},{"collections","collection","id"},{"members","member","id"},{"lyric_overrides","lyric","id"},{"listen_buckets","listen","id"}};
  for(String[] table:tables)try(Cursor rows=ops.db.getOpenHelper().getReadableDatabase().query("SELECT * FROM "+table[0]+" ORDER BY "+table[2])){while(rows.moveToNext()){String id=rows.getString(rows.getColumnIndexOrThrow(table[2]));JSONObject p=Jsons.object(rows.getString(rows.getColumnIndexOrThrow("payload")));boolean deleted=rows.getColumnIndex("deleted")>=0&&rows.getInt(rows.getColumnIndexOrThrow("deleted"))!=0;record(out,table[1],id,deleted?"delete":"upsert",ArchiveFormat.payload(table[1],id,p),counts,meter);}}
  try(Cursor rows=ops.db.getOpenHelper().getReadableDatabase().query("SELECT `key`,value FROM settings WHERE `key` LIKE 'favorite:%' OR `key` LIKE 'exclusion:%' OR `key` IN ('setting:lyricsTextScale','setting:lyricsExpanded') ORDER BY `key`")){while(rows.moveToNext()){String key=rows.getString(0),type=key.substring(0,key.indexOf(':')),id=key.substring(key.indexOf(':')+1),value=rows.getString(1);record(out,type,id,value.isEmpty()?"delete":"upsert",ArchiveFormat.payload(type,id,Jsons.object(value)),counts,meter);}}
  String zone=ops.setting("reportingTimezone","");if(!zone.isEmpty()){java.time.ZoneId.of(zone);record(out,"timezone","reportingTimezone","upsert",Jsons.of("value",zone),counts,meter);}
  QueueSnapshot saved=new QueueSnapshot(Jsons.object(ops.setting("queueState","{}")));if(!saved.queueId.isEmpty()){
   JSONObject state=Jsons.of("currentEntryId",saved.currentEntryId,"globalIndex",saved.globalIndex,"positionMs",saved.positionMs,"repeatMode",saved.repeatMode,"speed",saved.speed,"shuffle",saved.shuffle,"total",saved.total,"wantsPlayback",false);record(out,"queueState","state","upsert",state,counts,meter);
   for(int offset=0;;offset+=200){List<QueueRow> page=ops.dao.queuePage(saved.queueId,offset,200);for(QueueRow row:page){JSONObject input=Jsons.object(row.payload),p=ArchiveFormat.track(input);Jsons.put(p,"entryId",row.id);Jsons.put(p,"rank",row.rank);Jsons.put(p,"sourceCollectionMemberId",input.optString("sourceCollectionMemberId"));record(out,"queue",row.id,"upsert",p,counts,meter);}if(page.size()<200)break;}
   JSONArray order=Jsons.array(ops.setting("queueBaseOrder","[]"));for(int i=0;i<order.length();i++)record(out,"queueOrder",order.optString(i),"upsert",Jsons.of("rank",i),counts,meter);
  }
 }
 static void record(OutputStream out,String type,String id,String kind,JSONObject payload,Map<String,Long> counts,Meter meter)throws IOException{if(meter.items>=ArchiveFormat.MAX_RECORDS)throw new IOException("O backup ultrapassa500mil registros.");byte[] bytes=Jsons.of("type",type,"id",id,"kind",kind,"payload",payload).toString().getBytes(StandardCharsets.UTF_8);if(meter.bytes+bytes.length+1>ArchiveFormat.MAX_METADATA)throw new IOException("Metadados acima de256MiB.");if(bytes.length>ArchiveFormat.MAX_LINE)throw new IOException("Um registro ultrapassa512KiB.");out.write(bytes);out.write('\n');String counter=counter(type);counts.put(counter,counts.getOrDefault(counter,0L)+1);meter.step(bytes.length+1,true);}
 static String counter(String type){switch(type){case "track":return "tracks";case "collection":return "collections";case "member":return "members";case "lyric":return "lyrics";case "listen":return "listeningBuckets";case "queue":return "queueEntries";default:return type;}}
 private void writeMedia(OperationStore ops,ZipOutputStream zip,JSONArray entries,long[] total,Map<String,Long> counts,List<String> missing,Meter meter)throws Exception{
  Set<String> paths=new HashSet<>();try(Cursor tracks=ops.db.getOpenHelper().getReadableDatabase().query("SELECT id,payload FROM tracks ORDER BY id")){while(tracks.moveToNext()){String key=tracks.getString(0);JSONObject variant=new MediaFileStore(context).preferred(key);if(variant==null){if(!key.startsWith("youtube:"))missing.add(key);continue;}String mime=variant.optString("mime");if(!mime.equals("audio/mpeg")&&!mime.equals("video/mp4")){missing.add(key);continue;}Uri uri=Uri.parse(variant.optString("uri"));String hash=hashUri(uri,meter);if(variant.optString("sha256").matches("[a-f0-9]{64}")&&!hash.equals(variant.optString("sha256")))throw new IOException("O arquivo mudou desde a indexação; atualize a biblioteca antes do backup.");String path="media/"+hash+(mime.equals("audio/mpeg")?".mp3":".mp4");if(paths.add(path)){long size=sizeUri(uri);total[0]=Math.addExact(total[0],size);limits(entries.length()+1,size,total[0]);add(zip,context.getContentResolver().openInputStream(uri),path,size,hash,entries,Jsons.of("trackKeys",new JSONArray().put(key),"mime",mime),meter);counts.put("mediaFiles",counts.getOrDefault("mediaFiles",0L)+1);}else{for(int i=0;i<entries.length();i++)if(entries.getJSONObject(i).optString("path").equals(path))entries.getJSONObject(i).getJSONArray("trackKeys").put(key);}}}
 }
 String hashUri(Uri uri,Meter meter)throws Exception{MessageDigest digest=MessageDigest.getInstance("SHA-256");try(InputStream in=context.getContentResolver().openInputStream(uri)){if(in==null)throw new IOException("Arquivo não disponível.");byte[] buffer=new byte[65536];long n=0;for(int read;(read=in.read(buffer))!=-1;){n+=read;if(n>ArchiveFormat.MAX_FILE)throw new IOException("Um arquivo ultrapassa4GiB.");digest.update(buffer,0,read);meter.step(read,false);}}return Jsons.hex(digest.digest());}
 long sizeUri(Uri uri)throws IOException{try(android.os.ParcelFileDescriptor fd=context.getContentResolver().openFileDescriptor(uri,"r")){if(fd==null||fd.getStatSize()<0)throw new IOException("O provedor não informou o tamanho do arquivo.");return fd.getStatSize();}}
 static void limits(int entries,long bytes,long total)throws IOException{if(entries>ArchiveFormat.MAX_ENTRIES-1||bytes<=0||bytes>ArchiveFormat.MAX_FILE||total>ArchiveFormat.MAX_TOTAL)throw new IOException("Limite do backup:10mil arquivos,4GiB por arquivo,16GiB no total.");}
 static void add(ZipOutputStream zip,InputStream input,String path,long size,String expected,JSONArray entries,JSONObject descriptor,Meter meter)throws Exception{if(input==null)throw new IOException("Arquivo não disponível.");MessageDigest digest=MessageDigest.getInstance("SHA-256");long n=0;zip.putNextEntry(new ZipEntry(path));try(InputStream in=input){byte[] buffer=new byte[65536];for(int read;(read=in.read(buffer))!=-1;){n+=read;if(n>size)throw new IOException("O arquivo mudou durante o backup.");zip.write(buffer,0,read);digest.update(buffer,0,read);meter.step(read,false);}}zip.closeEntry();String hash=Jsons.hex(digest.digest());if(n!=size||!expected.isEmpty()&&!expected.equals(hash))throw new IOException("O arquivo mudou durante o backup.");Jsons.put(descriptor,"path",path);Jsons.put(descriptor,"bytes",n);Jsons.put(descriptor,"sha256",hash);entries.put(descriptor);}
 static long copy(InputStream in,OutputStream out,long limit,Meter meter)throws IOException{byte[] buffer=new byte[65536];long n=0;for(int read;(read=in.read(buffer))!=-1;){n+=read;if(n>limit)throw new IOException("O arquivo ultrapassa o limite do backup.");out.write(buffer,0,read);meter.step(read,false);}return n;}
}
