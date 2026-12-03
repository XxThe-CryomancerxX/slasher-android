// QA only: real Android service/session/bridge using original MP3 fixtures. Not shipped in Slasher.
package com.slasher.qa;
import android.app.*;import android.content.*;import android.media.session.*;import android.net.Uri;import android.os.*;import android.service.notification.StatusBarNotification;
import com.slasher.app.*;import java.io.*;import java.lang.reflect.*;import org.json.*;

public final class NotificationNextInstrumentation extends Instrumentation {
    static final String A="https://www.youtube.com/watch?v=jNQXAC9IVRw",B="https://www.youtube.com/watch?v=abcdefghijk";
    Context context;PlaybackService service;JSONArray checks=new JSONArray();
    final ServiceConnection connection=new ServiceConnection(){public void onServiceConnected(ComponentName n,IBinder b){service=((PlaybackService.LocalBinder)b).getService();}public void onServiceDisconnected(ComponentName n){service=null;}};
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    void check(boolean yes,String name)throws Exception{checks.put(new JSONObject().put("name",name).put("result",yes?"PASS":"FAIL"));if(!yes)throw new AssertionError(name);}
    void waitFor(java.util.concurrent.Callable<Boolean> condition,String name)throws Exception{long until=SystemClock.elapsedRealtime()+20000;while(SystemClock.elapsedRealtime()<until){if(condition.call())return;Thread.sleep(100);}throw new AssertionError("Timed out: "+name+" "+PlaybackService.nowPlaying());}
    Object field(String name)throws Exception{Field f=PlaybackService.class.getDeclaredField(name);f.setAccessible(true);return f.get(service);}
    MediaController controller()throws Exception{return ((MediaSession)field("session")).getController();}
    JSONObject track(String uri,String title)throws Exception{return new JSONObject().put("uri",uri).put("title",title).put("artist","Slasher QA").put("mime","audio/*");}
    boolean nextSupported()throws Exception{return (controller().getPlaybackState().getActions()&PlaybackState.ACTION_SKIP_TO_NEXT)!=0;}
    Notification media(){for(StatusBarNotification row:context.getSystemService(NotificationManager.class).getActiveNotifications())if(row.getNotification().extras.containsKey(Notification.EXTRA_MEDIA_SESSION))return row.getNotification();return null;}
    void capture(File folder)throws Exception{
        try(ParcelFileDescriptor fd=getUiAutomation().executeShellCommand("dumpsys media_session");InputStream input=new ParcelFileDescriptor.AutoCloseInputStream(fd);OutputStream output=new FileOutputStream(new File(folder,"media-session.txt"))){byte[] buffer=new byte[8192];int n;while((n=input.read(buffer))!=-1)output.write(buffer,0,n);}
        getUiAutomation().executeShellCommand("cmd statusbar expand-settings").close();
        waitFor(()->{android.view.accessibility.AccessibilityNodeInfo root=getUiAutomation().getRootInActiveWindow();if(root==null)return false;try{return "com.android.systemui".contentEquals(root.getPackageName());}finally{root.recycle();}},"System media panel");Thread.sleep(1000);
        android.graphics.Bitmap bitmap=getUiAutomation().takeScreenshot();if(bitmap==null)throw new AssertionError("Missing screenshot");try(OutputStream out=new FileOutputStream(new File(folder,"quick-settings.png"))){bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,out);}finally{bitmap.recycle();}
    }
    @Override public void onStart(){JSONObject report=new JSONObject();Bundle bundle=new Bundle();try{
        context=getTargetContext();check("ranchu".equals(Build.HARDWARE),"Disposable emulator only");
        File[] files=new File(context.getDataDir(),"shared_prefs").listFiles();if(files!=null)for(File file:files){String name=file.getName();if(name.endsWith(".xml")&&(name.startsWith("slasher_music_")||name.startsWith("slasher_listening_")))context.getSharedPreferences(name.substring(0,name.length()-4),0).edit().clear().commit();}
        JSONArray downloads=new JSONArray();int i=0;for(String uri:new String[]{A,B})downloads.put(new JSONObject().put("id","next-qa-"+i).put("sourcePage",uri).put("fileName","player-audio-0"+(++i)+".mp3").put("mime","audio/mpeg").put("status","completed"));
        context.getSharedPreferences("slasher_v1",0).edit().putString("downloads",downloads.toString()).putString("settings","{\"automaticLyrics\":false}").commit();
        JSONObject first=track(A,"Maré de teste");
        startActivitySync(new Intent(context,PlayerActivity.class).setData(Uri.parse(A)).putExtra("queue",new JSONArray().put(first).toString()).putExtra("mime","audio/*").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        runOnMainSync(()->context.bindService(new Intent(context,PlaybackService.class),connection,Context.BIND_AUTO_CREATE));
        waitFor(()->service!=null&&PlaybackService.nowPlaying().optBoolean("playing"),"Initial local-backed playback");
        check(nextSupported(),"Next remains advertised for a one-song session instead of disappearing");
        Notification notice=media();check(notice!=null&&notice.actions.length==5&&notice.actions[2].actionIntent!=null,"Legacy notification also has an actionable Next button");
        MainActivity main=(MainActivity)startActivitySync(new Intent(context,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        String request=first.put("queue",new JSONArray().put(track(A,"Maré de teste")).put(track(B,"Segunda faixa"))).toString();
        JSONObject answer=new JSONObject(main.new Bridge().playOnlineTrack(request));check(answer.optBoolean("ok"),"Playback bridge accepts a search-results queue");
        waitFor(()->controller().getQueue().size()==2&&A.equals(PlaybackService.nowPlaying().optString("uri")),"Both search results reach the media session");
        check(controller().getQueue().get(1).getDescription().getMediaId().equals(B),"Search-result order survives the bridge and service");
        controller().getTransportControls().skipToNext();waitFor(()->B.equals(PlaybackService.nowPlaying().optString("uri"))&&PlaybackService.nowPlaying().optBoolean("playing"),"Notification Next selects second song");
        check(service.playbackUri().endsWith("player-audio-02.mp3"),"Next plays the matching downloaded file");
        waitFor(()->new MusicRepository(context,"guest").onlineTrack(B)!=null,"Current local-backed online track is registered for playlists");
        check(nextSupported(),"Next remains visible at the end of a multi-song queue");
        controller().getTransportControls().pause();controller().getTransportControls().seekTo(12000);waitFor(()->Math.abs(PlaybackService.nowPlaying().optInt("position")-12000)<750,"Paused last-song position");
        controller().getTransportControls().skipToNext();Thread.sleep(300);
        check(B.equals(PlaybackService.nowPlaying().optString("uri"))&&!PlaybackService.nowPlaying().optBoolean("wantsPlayback")&&Math.abs(PlaybackService.nowPlaying().optInt("position")-12000)<750,"Next at queue end neither restarts nor unexpectedly starts a song");
        controller().getTransportControls().seekTo(0);Thread.sleep(200);controller().getTransportControls().skipToPrevious();waitFor(()->A.equals(PlaybackService.nowPlaying().optString("uri")),"Previous returns to first song");check(nextSupported(),"Next is still available after returning to the first song");
        // Capture with an actual next item available, after rebuilding queue metadata and artwork.
        waitFor(()->controller().getMetadata().getBitmap(android.media.MediaMetadata.METADATA_KEY_ALBUM_ART)!=null,"Artwork ready");
        File output=context.getExternalFilesDir("qa-next");output.mkdirs();capture(output);check(new File(output,"quick-settings.png").length()>0,"Captured real system notification with a next track available");
        report.put("result","PASS");
    }catch(Throwable failure){try{report.put("result","FAIL").put("error",failure.toString());}catch(Exception ignored){}android.util.Log.e("SlasherNextQA","Regression failure",failure);}
    try{report.put("checks",checks).put("nowPlaying",PlaybackService.nowPlaying()).put("androidApi",Build.VERSION.SDK_INT).put("scope","Real API34 bridge, service, MediaSession and MP3 decoder; original local fixtures with canonical online identities. No public-provider substitution or Samsung device claim.");}catch(Exception ignored){}
    bundle.putString("report",report.toString());finish("PASS".equals(report.optString("result"))?Activity.RESULT_OK:Activity.RESULT_CANCELED,bundle);}
}
