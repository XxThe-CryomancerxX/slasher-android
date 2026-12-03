package com.slasher.app;
import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.*;
import androidx.media3.common.Player;
import androidx.test.core.app.*;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.atomic.*;
import java.util.function.*;
import org.json.*;
import static org.junit.Assert.*;
/** Test-owned audio, loopback HTTP and real foreground activity. No public music or Google requests. */
final class PlaybackTestRig implements AutoCloseable {
 final Context context=ApplicationProvider.getApplicationContext();
 final ActivityScenario<MainActivity> activity;
 PlaybackTestRig(){this(true);}
 PlaybackTestRig(boolean foreground){activity=foreground?ActivityScenario.launch(MainActivity.class):null;}
 final List<File> files=new ArrayList<>();final List<PlaybackEngine> engines=new ArrayList<>();
 final SharedPreferences account=context.getSharedPreferences("slasher_account_v1",0);final String previous=account.getString("profile",null);
 static void main(Runnable action){InstrumentationRegistry.getInstrumentation().runOnMainSync(action);}
 static <T>T value(Supplier<T> read){AtomicReference<T> out=new AtomicReference<>();main(()->out.set(read.get()));return out.get();}
 static void until(BooleanSupplier condition,String label)throws Exception{long end=SystemClock.elapsedRealtime()+20000;while(SystemClock.elapsedRealtime()<end){if(condition.getAsBoolean())return;Thread.sleep(50);}fail("Timed out: "+label);}
 String profile(String name)throws Exception{account.edit().putString("profile",new JSONObject().put("subject","test-"+name+"-"+UUID.randomUUID()).toString()).commit();return AccountStore.scope(context);}
 File fixture()throws Exception{return asset("synthetic-player.mp3",".mp3");}
 File video()throws Exception{return asset("synthetic-video.mp4",".mp4");}
 File asset(String asset,String extension)throws Exception{File file=new File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS),"playback-test-"+UUID.randomUUID()+extension);file.getParentFile().mkdirs();try(InputStream in=InstrumentationRegistry.getInstrumentation().getContext().getAssets().open(asset);OutputStream out=new FileOutputStream(file)){byte[] b=new byte[65536];for(int n;(n=in.read(b))!=-1;)out.write(b,0,n);}files.add(file);return file;}
 Uri uri(File file){return SlasherFileProvider.uriFor(context,file);}
 PlaybackEngine engine(PlaybackEngine.Listener listener)throws Exception{
  PlaybackEngine engine=value(()->new PlaybackEngine(context,listener));engines.add(engine);
  try{assertTrue(engine.getClass().getMethod("media3Player").invoke(engine) instanceof Player);}catch(NoSuchMethodException missing){fail("Media3 playback engine is not implemented");}
  return engine;
 }
 static class Events implements PlaybackEngine.Listener {public void onPrepared(int duration,int width,int height){}public void onStateChanged(PlaybackEngine.State state){}public void onError(String message){}public void onCompletion(){}}
 static Object client(Context context,String scope)throws Exception{try{return Class.forName("com.slasher.app.PlaybackClient").getConstructor(Context.class,String.class).newInstance(context,scope);}catch(ClassNotFoundException missing){fail("Scoped Media3 controller is not implemented");return null;}}
 static void connect(Object client)throws Exception{Class<?> listener=Class.forName("com.slasher.app.PlaybackClient$Listener");Object callback=java.lang.reflect.Proxy.newProxyInstance(listener.getClassLoader(),new Class[]{listener},(p,m,a)->null);main(()->{try{client.getClass().getMethod("connect",listener).invoke(client,callback);}catch(Exception e){throw new RuntimeException(e);}});}
 static JSONObject snapshot(Object client){try{return value(()->{try{return (JSONObject)client.getClass().getMethod("snapshot").invoke(client);}catch(Exception e){throw new RuntimeException(e);}});}catch(Exception e){throw new RuntimeException(e);}}
 static void command(Object client,String name,JSONObject args){main(()->{try{client.getClass().getMethod("command",String.class,JSONObject.class).invoke(client,name,args);}catch(Exception e){throw new RuntimeException(e);}});}
 static void closeClient(Object client){if(client!=null)main(()->{try{client.getClass().getMethod("close").invoke(client);}catch(Exception e){throw new RuntimeException(e);}});}
 @Override public void close(){main(()->{for(PlaybackEngine engine:engines)engine.release();PlaybackService.stopExisting(context);});if(activity!=null)activity.close();for(File file:files)file.delete();if(previous==null)account.edit().remove("profile").commit();else account.edit().putString("profile",previous).commit();}
 static final class AudioServer implements AutoCloseable {
  final ServerSocket server;final Thread worker;final byte[] audio;final String filename;
  AudioServer(File file)throws Exception{this(file,"audio/mpeg","audio.mp3");}
  AudioServer(File file,String mime,String filename)throws Exception{this.filename=filename;audio=Files.readAllBytes(file.toPath());server=new ServerSocket(0,8,InetAddress.getByName("127.0.0.1"));worker=new Thread(()->{while(!server.isClosed())try(Socket socket=server.accept()){BufferedReader reader=new BufferedReader(new InputStreamReader(socket.getInputStream(),StandardCharsets.US_ASCII));String line=reader.readLine();if(line==null)continue;long start=0,end=audio.length-1;boolean range=false;while((line=reader.readLine())!=null&&!line.isEmpty()){if(line.toLowerCase(Locale.ROOT).startsWith("range: bytes=")){String[] bounds=line.substring(line.indexOf('=')+1).split("-",-1);start=Long.parseLong(bounds[0]);if(bounds.length>1&&!bounds[1].isEmpty())end=Math.min(end,Long.parseLong(bounds[1]));range=true;}}int count=(int)(end-start+1);OutputStream out=socket.getOutputStream();String headers="HTTP/1.1 "+(range?"206 Partial Content":"200 OK")+"\r\nContent-Type: "+mime+"\r\nETag: \"synthetic-v1\"\r\nAccept-Ranges: bytes\r\nContent-Length: "+count+"\r\n"+(range?"Content-Range: bytes "+start+"-"+end+"/"+audio.length+"\r\n":"")+"Connection: close\r\n\r\n";out.write(headers.getBytes(StandardCharsets.US_ASCII));out.write(audio,(int)start,count);out.flush();}catch(Exception closed){if(server.isClosed())break;}});worker.setDaemon(true);worker.start();}
  String url(){return "http://127.0.0.1:"+server.getLocalPort()+"/"+filename;}
  public void close()throws IOException{server.close();}
 }
}
