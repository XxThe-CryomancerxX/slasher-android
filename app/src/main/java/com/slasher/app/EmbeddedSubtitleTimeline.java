// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;
import androidx.annotation.OptIn;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.common.*;
import androidx.media3.common.text.Cue;
import androidx.media3.decoder.DecoderInputBuffer;
import androidx.media3.exoplayer.*;
import androidx.media3.exoplayer.source.*;
import androidx.media3.extractor.text.*;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.*;
/** Bounded period-time cues shared by the extraction/playback thread and the caption UI.
 * Keep a short look-ahead so negative subtitle delay does not seek the video. */
@OptIn(markerClass = UnstableApi.class)
final class EmbeddedSubtitleTimeline {
 static final long LOOK_AHEAD_US=30_000_000L;
 private final NavigableMap<Long,CuesWithTiming> cues=new TreeMap<>();private boolean merge;
 synchronized void clear(){cues.clear();}
 synchronized void add(CuesWithTiming cue){if(cue.cues.size()>100||cue.startTimeUs<0)return;cues.put(cue.startTimeUs,cue);while(cues.size()>4096)cues.pollFirstEntry();}
 synchronized List<Cue> at(long ms){long at=ms*1000;List<Cue> out=new ArrayList<>();if(!merge){Map.Entry<Long,CuesWithTiming> row=cues.floorEntry(at);if(row!=null)append(out,row.getValue(),at);}else for(CuesWithTiming cue:cues.headMap(at,true).values())append(out,cue,at);return out;}
 private static void append(List<Cue> out,CuesWithTiming cue,long at){if(cue.durationUs==C.TIME_UNSET||at<cue.endTimeUs)out.addAll(cue.cues);}
 Renderer wrap(Renderer renderer){return new ForwardingRenderer(renderer){
  private final CueDecoder decoder=new CueDecoder();private boolean parsed;private SampleStream original;
  private SampleStream tap(SampleStream source,Format[] formats){original=source;parsed=formats.length>0&&MimeTypes.APPLICATION_MEDIA3_CUES.equals(formats[0].sampleMimeType);synchronized(EmbeddedSubtitleTimeline.this){merge=formats.length>0&&formats[0].cueReplacementBehavior==Format.CUE_REPLACEMENT_BEHAVIOR_MERGE;clear();}return new SampleStream(){
   @Override public boolean isReady(){return source.isReady();}
   @Override public void maybeThrowError()throws IOException{source.maybeThrowError();}
   @Override public int skipData(long positionUs){return source.skipData(positionUs);}
   @Override public int readData(FormatHolder holder,DecoderInputBuffer buffer,int flags){int result=source.readData(holder,buffer,flags);if(parsed&&result==C.RESULT_BUFFER_READ&&(flags&(FLAG_PEEK|FLAG_OMIT_SAMPLE_DATA))==0&&!buffer.isEndOfStream()&&buffer.data!=null&&buffer.data.position()<=1024*1024){ByteBuffer copy=buffer.data.duplicate();copy.flip();byte[] data=new byte[copy.remaining()];copy.get(data);try{add(decoder.decode(buffer.timeUs,data,0,data.length));}catch(RuntimeException invalid){/* Media3 reports invalid stream data through its normal decoder. */}}return result;}
  };}
  @Override public void enable(RendererConfiguration config,Format[] formats,SampleStream stream,long positionUs,boolean joining,boolean mayRender,long startUs,long offsetUs,MediaSource.MediaPeriodId period)throws ExoPlaybackException{super.enable(config,formats,tap(stream,formats),positionUs,joining,mayRender,startUs,offsetUs,period);}
  @Override public void replaceStream(Format[] formats,SampleStream stream,long startUs,long offsetUs,MediaSource.MediaPeriodId period)throws ExoPlaybackException{super.replaceStream(formats,tap(stream,formats),startUs,offsetUs,period);}
  @Override public SampleStream getStream(){return super.getStream()==null?null:original;}
  @Override public void resetPosition(long positionUs,boolean keyFrame)throws ExoPlaybackException{clear();super.resetPosition(positionUs,keyFrame);}
  @Override public void render(long positionUs,long elapsedUs)throws ExoPlaybackException{super.render(parsed?positionUs+LOOK_AHEAD_US:positionUs,elapsedUs);}
  @Override public void disable(){clear();super.disable();}
 };}
}
