#!/usr/bin/env python3
"""Exercise the real engine and listening clock with deterministic Android API doubles.

This is lifecycle/policy coverage, not a decoder, network, device or frame-rate test.
The production classes are also type-checked separately against the real SDK.
"""
import hashlib
import json
from pathlib import Path
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
STUBS = {
 'android/os/Looper.java': '''package android.os; public class Looper {static final Looper MAIN=new Looper();public static Looper myLooper(){return MAIN;}public static Looper getMainLooper(){return MAIN;}}''',
 'android/os/Handler.java': '''package android.os; public class Handler {final Looper l;public Handler(Looper l){this.l=l;}public Looper getLooper(){return l;}public boolean post(Runnable r){r.run();return true;}}''',
 'android/os/Build.java': '''package android.os;public class Build {public static class VERSION {public static int SDK_INT=34;}}''',
 'android/os/PowerManager.java': '''package android.os;public class PowerManager {public static final int PARTIAL_WAKE_LOCK=1;}''',
 'android/view/Surface.java': '''package android.view;public class Surface {public boolean isValid(){return true;}}''',
 'android/content/Intent.java': '''package android.content;public class Intent {String action;public Intent(String a){action=a;}public String getAction(){return action;}}''',
 'android/content/IntentFilter.java': '''package android.content;public class IntentFilter {public IntentFilter(String a){}}''',
 'android/content/BroadcastReceiver.java': '''package android.content;public abstract class BroadcastReceiver {public abstract void onReceive(Context c,Intent i);}''',
 'android/content/Context.java': '''package android.content;public class Context {public static final int RECEIVER_NOT_EXPORTED=4;public BroadcastReceiver receiver;public final android.media.AudioManager audio=new android.media.AudioManager();public Context getApplicationContext(){return this;}public <T>T getSystemService(Class<T> t){return t.cast(audio);}public void registerReceiver(BroadcastReceiver r,IntentFilter f){receiver=r;}public void registerReceiver(BroadcastReceiver r,IntentFilter f,int flags){receiver=r;}public void unregisterReceiver(BroadcastReceiver r){if(receiver==r)receiver=null;}public void noisy(){if(receiver!=null)receiver.onReceive(this,new Intent(android.media.AudioManager.ACTION_AUDIO_BECOMING_NOISY));}}''',
 'android/net/Uri.java': '''package android.net;public class Uri {String raw;private Uri(String s){raw=s;}public static Uri parse(String s){return new Uri(s);}public String getScheme(){int i=raw.indexOf(':');return i<0?null:raw.substring(0,i);}public String toString(){return raw;}}''',
 'android/media/AudioAttributes.java': '''package android.media;public class AudioAttributes {public static final int USAGE_MEDIA=1,CONTENT_TYPE_MUSIC=2;public static class Builder{public Builder setUsage(int x){return this;}public Builder setContentType(int x){return this;}public AudioAttributes build(){return new AudioAttributes();}}}''',
 'android/media/AudioFocusRequest.java': '''package android.media;public class AudioFocusRequest {public AudioManager.OnAudioFocusChangeListener listener;public static class Builder {final AudioFocusRequest r=new AudioFocusRequest();public Builder(int x){}public Builder setAudioAttributes(AudioAttributes a){return this;}public Builder setAcceptsDelayedFocusGain(boolean b){return this;}public Builder setWillPauseWhenDucked(boolean b){return this;}public Builder setOnAudioFocusChangeListener(AudioManager.OnAudioFocusChangeListener l,android.os.Handler h){r.listener=l;return this;}public AudioFocusRequest build(){return r;}}}''',
 'android/media/AudioManager.java': '''package android.media;public class AudioManager {public static final int AUDIOFOCUS_GAIN=1,AUDIOFOCUS_REQUEST_GRANTED=1,AUDIOFOCUS_LOSS=-1,AUDIOFOCUS_LOSS_TRANSIENT=-2,AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK=-3;public static final String ACTION_AUDIO_BECOMING_NOISY="noisy";public interface OnAudioFocusChangeListener{void onAudioFocusChange(int c);}public AudioFocusRequest current;public int requestAudioFocus(AudioFocusRequest r){current=r;return AUDIOFOCUS_REQUEST_GRANTED;}public void abandonAudioFocusRequest(AudioFocusRequest r){if(current==r)current=null;}}''',
 'android/media/AudioDeviceInfo.java': '''package android.media;public class AudioDeviceInfo {public static final int TYPE_BUILTIN_SPEAKER=2,TYPE_BUILTIN_EARPIECE=1,TYPE_WIRED_HEADSET=3,TYPE_WIRED_HEADPHONES=4;public int getType(){return TYPE_BUILTIN_SPEAKER;}public CharSequence getProductName(){return "speaker";}}''',
 'android/media/PlaybackParams.java': '''package android.media;public class PlaybackParams {public float speed=1;public PlaybackParams allowDefaults(){return this;}public PlaybackParams setPitch(float f){return this;}public PlaybackParams setSpeed(float f){speed=f;return this;}}''',
 'android/media/MediaPlayer.java': '''package android.media;
 import android.content.Context;import android.net.Uri;import java.util.Map;import java.util.HashMap;
 public class MediaPlayer {
 public static final int SEEK_CLOSEST=3,MEDIA_ERROR_SERVER_DIED=100,MEDIA_ERROR_IO=-1004,MEDIA_ERROR_MALFORMED=-1007,MEDIA_ERROR_UNSUPPORTED=-1010,MEDIA_ERROR_TIMED_OUT=-110,MEDIA_INFO_BUFFERING_START=701,MEDIA_INFO_BUFFERING_END=702;
 public interface OnPreparedListener{void onPrepared(MediaPlayer m);}public interface OnSeekCompleteListener{void onSeekComplete(MediaPlayer m);}public interface OnVideoSizeChangedListener{void onVideoSizeChanged(MediaPlayer m,int w,int h);}public interface OnBufferingUpdateListener{void onBufferingUpdate(MediaPlayer m,int p);}public interface OnCompletionListener{void onCompletion(MediaPlayer m);}public interface OnErrorListener{boolean onError(MediaPlayer m,int w,int e);}public interface OnInfoListener{boolean onInfo(MediaPlayer m,int w,int e);}
 public static MediaPlayer last;public static int created;public OnPreparedListener prepared;public OnSeekCompleteListener seek;public OnCompletionListener completion;public OnErrorListener error;public OnInfoListener info;
 public boolean playing,released,streaming;public int position,starts,seeks,params;public String source;public Map<String,String> headers;
 public MediaPlayer(){last=this;created++;}public void setAudioAttributes(AudioAttributes a){}public void setWakeMode(Context c,int m){}public void setScreenOnWhilePlaying(boolean b){}public void setLooping(boolean b){}public void setSurface(android.view.Surface s){}
 public void setOnPreparedListener(OnPreparedListener l){prepared=l;}public void setOnSeekCompleteListener(OnSeekCompleteListener l){seek=l;}public void setOnVideoSizeChangedListener(OnVideoSizeChangedListener l){}public void setOnBufferingUpdateListener(OnBufferingUpdateListener l){}public void setOnCompletionListener(OnCompletionListener l){completion=l;}public void setOnErrorListener(OnErrorListener l){error=l;}public void setOnInfoListener(OnInfoListener l){info=l;}
 public void setDataSource(Context c,Uri u){source=u.toString();streaming=false;}public void setDataSource(Context c,Uri u,Map<String,String> h){source=u.toString();headers=new HashMap<>(h);streaming=true;}
 public void prepareAsync(){}public int getDuration(){return 60000;}public int getVideoWidth(){return 0;}public int getVideoHeight(){return 0;}public int getCurrentPosition(){return position;}public boolean isPlaying(){return playing;}public void start(){playing=true;starts++;}public void pause(){playing=false;}public void seekTo(long p,int mode){position=(int)p;seeks++;}public void setPlaybackParams(PlaybackParams p){params++;}public void setVolume(float a,float b){}public AudioDeviceInfo getRoutedDevice(){return new AudioDeviceInfo();}public void release(){released=true;playing=false;}
 public void ready(){if(prepared!=null)prepared.onPrepared(this);}public void seekDone(){if(seek!=null)seek.onSeekComplete(this);}public void info(int what){if(info!=null)info.onInfo(this,what,0);}public void fail(int code){if(error!=null)error.onError(this,1,code);}
 }''',
}
PROBE = r'''package com.slasher.app;
import android.content.Context;import android.media.MediaPlayer;import android.net.Uri;import java.util.*;
public final class StreamPlaybackProbe {
 static int assertions;static void check(boolean b,String label){assertions++;if(!b)throw new AssertionError(label);}
 static final class Events implements PlaybackEngine.Listener{String error="";int canceled;public void onPrepared(int d,int w,int h){}public void onStateChanged(PlaybackEngine.State s){}public void onError(String s){error=s;}public void onCompletion(){}public void onPlaybackIntentCanceled(){canceled++;}}
 public static void main(String[] args){
 Context context=new Context();Events events=new Events();PlaybackEngine engine=new PlaybackEngine(context,events);
 engine.setSource(Uri.parse("content://local/a"),0,true);MediaPlayer local=MediaPlayer.last;check(engine.getState()==PlaybackEngine.State.LOADING,"Local preparation preserved");local.ready();check(engine.isPlaying()&&local.playing,"Local audio starts");check(engine.getBufferedPercent()==100,"Local source fully buffered");
 engine.beginResolving(12000,true);check(local.released,"Switching releases previous decoder");check(engine.getState()==PlaybackEngine.State.LOADING&&engine.wantsPlayback(),"Resolution is loading with real intent");int before=MediaPlayer.created;engine.pause();check(!engine.wantsPlayback(),"Pause retained during extraction");check(MediaPlayer.created==before,"No decoder/download during resolver phase");
 engine.setResolvedAudioSource("https://r.googlevideo.com/audio?expire=123",Map.of("User-Agent","fixture","Bad","bad\r\nInjected: yes"));MediaPlayer first=MediaPlayer.last;check(first.streaming&&first.headers.size()==1,"Validated stream headers passed to native API");first.ready();check(!first.playing&&first.seeks==1,"Pause survives resolved source and saved seek");first.seekDone();check(!first.playing,"Seek completion does not resume paused stream");engine.play();check(first.playing&&engine.isAudiblePlayback(),"Explicit resume plays stream");
 first.info(MediaPlayer.MEDIA_INFO_BUFFERING_START);check(engine.getState()==PlaybackEngine.State.LOADING&&!engine.isAudiblePlayback()&&engine.wantsPlayback(),"Buffering excluded from audible state");engine.pause();first.info(MediaPlayer.MEDIA_INFO_BUFFERING_END);check(engine.getState()==PlaybackEngine.State.PAUSED&&!first.playing,"Buffering completion preserves user pause");
 engine.beginResolving(0,false);engine.play();engine.seekTo(8000);engine.setResolvedAudioSource("https://r.googlevideo.com/fresh",Map.of());MediaPlayer second=MediaPlayer.last;second.ready();check(second.seeks==1&&!second.playing,"Pending seek is prepared before playback");second.seekDone();check(second.playing&&engine.getPosition()==8000,"Play/seek intent survives extraction");
 MediaPlayer.OnPreparedListener stale=second.prepared;engine.beginResolving(0,true);stale.onPrepared(second);check(engine.getState()==PlaybackEngine.State.LOADING,"Late decoder callback cannot replace new resolution");context.noisy();check(!engine.wantsPlayback()&&events.canceled==1,"Unplug during resolution cancels intent");engine.setResolvedAudioSource("https://r.googlevideo.com/third",Map.of());MediaPlayer third=MediaPlayer.last;third.ready();check(!third.playing,"No late auto-resume after unplug");
 engine.beginResolving(0,true);engine.resolutionFailed("Sem conexão");check(engine.getState()==PlaybackEngine.State.ERROR&&events.error.equals("Sem conexão"),"Resolver error reaches native error state");engine.beginResolving(0,true);engine.setResolvedAudioSource("javascript:alert(1)",Map.of());check(engine.getState()==PlaybackEngine.State.ERROR,"Non-network stream rejected");engine.beginResolving(0,true);engine.setResolvedAudioSource("https://user:pass@r.googlevideo.com/a",Map.of());check(engine.getState()==PlaybackEngine.State.ERROR,"Credential-bearing stream rejected");engine.beginResolving(0,true);engine.setResolvedAudioSource("http://example.com/a",Map.of());check(engine.getState()==PlaybackEngine.State.ERROR,"Cleartext public stream rejected");
 engine.beginResolving(0,true);engine.setResolvedAudioSource("http://10.0.2.2:8765/original.mp3",Map.of());MediaPlayer fixture=MediaPlayer.last;fixture.ready();check(fixture.playing,"Loopback stream fixture supported without full download");fixture.fail(MediaPlayer.MEDIA_ERROR_IO);check(engine.getState()==PlaybackEngine.State.ERROR&&events.error.contains("conexão"),"Stream IO error gives online recovery message");
 engine.setSource(Uri.parse("https://example.com/unapproved"),0,true);check(engine.getState()==PlaybackEngine.State.ERROR,"Local entry cannot bypass stream approval");engine.setSource(Uri.parse("content://local/b"),0,false);MediaPlayer paused=MediaPlayer.last;paused.ready();engine.setSpeed(1.5f);check(!paused.playing&&paused.params==0,"Changing speed never starts paused local audio");engine.resolutionFailed("stale");check(engine.getState()==PlaybackEngine.State.PAUSED,"Late resolution failure ignored after local source");
 engine.beginResolving(0,true);engine.release();before=MediaPlayer.created;engine.setResolvedAudioSource("https://r.googlevideo.com/late",Map.of());check(MediaPlayer.created==before&&!engine.wantsPlayback(),"Release rejects late resolved source");
 // The production accounting clock measures actual elapsed time, independent of playback rate.
 List<AudibleListeningClock.Delta> deltas=new ArrayList<>();AudibleListeningClock clock=new AudibleListeningClock(deltas::add);long base=1793836800000L;
 clock.sample(0,base,true,0);clock.sample(1000,base+1000,true,2000);clock.sample(2000,base+2000,true,4000);clock.sample(2500,base+2500,false,5000);check(deltas.size()==1&&deltas.get(0).durationMs==2500,"2x audio counts walltime, not media distance");check(!deltas.get(0).countPlay,"Accidental short listen not a qualified play");
 clock.sample(10000,base+10000,false,5000);clock.sample(11000,base+11000,true,5000);clock.sample(14000,base+14000,false,8000);check(deltas.size()==2&&deltas.get(1).durationMs==3000&&deltas.get(1).countPlay,"Resume qualifies only once after five audible seconds");
 clock.sample(15000,base+15000,true,8000);clock.sample(16000,base+16000,true,9000);clock.resetAnchor(16000,base+16000,false,55000);clock.sample(17000,base+17000,true,55000);clock.sample(18000,base+18000,false,56000);check(deltas.get(2).durationMs==1000&&deltas.get(3).durationMs==1000,"Seek jump never creates listening time");check(deltas.stream().filter(x->x.countPlay).count()==1,"Seek/resume do not create extra plays");
 int size=deltas.size();clock.sample(19000,base+19000,true,56000);clock.sample(20000,base+20000,true,56000);clock.sample(30000,base+30000,false,59000);check(deltas.size()==size,"Stalls and long sampler gaps do not count");
 clock.sample(31000,base+31000,true,59000);clock.sample(32000,base+32000,true,200);clock.sample(33000,base+33000,false,1200);check(deltas.get(deltas.size()-1).durationMs==2000,"Native repeat wrap still counts real time");
 List<AudibleListeningClock.Delta> changed=new ArrayList<>();clock=new AudibleListeningClock(changed::add);clock.sample(0,base,true,0);clock.sample(1000,base+1000,true,1000);clock.sample(2000,base+3602000,false,2000);check(changed.size()==2&&changed.get(0).wallStartMs==base&&changed.get(1).wallStartMs==base+3601000,"Wallclock adjustment splits pending calendar segments");check(changed.stream().mapToLong(x->x.durationMs).sum()==2000,"Wallclock change cannot inflate elapsed duration");
 System.out.println("{\"result\":\"PASS\",\"assertions\":"+assertions+"}");
 }
}'''

def main():
    engine=ROOT/'app/src/main/java/com/slasher/app/PlaybackEngine.java'
    clock=ROOT/'app/src/main/java/com/slasher/app/AudibleListeningClock.java'
    with tempfile.TemporaryDirectory(prefix='slasher-stream-playback-') as tmp:
        directory=Path(tmp);sources=[]
        for name,content in STUBS.items():
            path=directory/name;path.parent.mkdir(parents=True,exist_ok=True);path.write_text(content);sources.append(str(path))
        probe=directory/'com/slasher/app/StreamPlaybackProbe.java';probe.parent.mkdir(parents=True,exist_ok=True);probe.write_text(PROBE)
        subprocess.run(['rtk','proxy','javac','--release','17','-d',str(directory/'classes'),*sources,str(engine),str(clock),str(probe)],check=True,capture_output=True,text=True)
        result=subprocess.run(['rtk','proxy','java','-cp',str(directory/'classes'),'com.slasher.app.StreamPlaybackProbe'],check=True,capture_output=True,text=True)
        report=json.loads(result.stdout)
    report.update(scope='Actual production engine/listening clock; Android API doubles simulate native callbacks. No decoder/network/device/frame-rate claim.',sourceSha256={str(p.relative_to(ROOT)):hashlib.sha256(p.read_bytes()).hexdigest() for p in [engine,clock]})
    output=ROOT/'qa/stream-playback-0.10.0.json';output.write_text(json.dumps(report,indent=2)+'\n');print(json.dumps(report,indent=2))

if __name__=='__main__':main()
