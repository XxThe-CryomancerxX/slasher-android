// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;
/** Elapsed-time overlap policy. Audio outputs and ownership are controlled together on main. */
public final class CrossfadeCoordinator {
 public interface Sink {
  void startIncoming();void volumes(float outgoing,float incoming);void handoff();void stopSecondary();void pauseBoth();
  void credit(boolean incoming,long elapsedStart,long durationMs);
 }
 private final Sink sink;private int seconds;private long start,last,rampMs;private boolean active,switched;
 public CrossfadeCoordinator(Sink sink){this.sink=java.util.Objects.requireNonNull(sink);}
 public void setDurationSeconds(int value){int next=Math.max(0,Math.min(10,value));if(active&&next!=seconds)cancel();seconds=next;if(seconds==0)cancel();}
 public int durationSeconds(){return seconds;}
 public boolean active(){return active;}
 public boolean switched(){return switched;}
 public boolean tryStart(long elapsedNow,boolean outgoingAudible,boolean incomingReady,boolean repeatOne,boolean video){
  return tryStart(elapsedNow,outgoingAudible,incomingReady,repeatOne,video,seconds*1000L);
 }
 boolean tryStart(long elapsedNow,boolean outgoingAudible,boolean incomingReady,boolean repeatOne,boolean video,long availableMs){
  if(availableMs<200||active||seconds==0||!outgoingAudible||!incomingReady||repeatOne||video)return false;
  rampMs=Math.min(seconds*1000L,availableMs);
  start=last=elapsedNow;switched=false;active=true;sink.volumes(1,0);sink.startIncoming();return true;
 }
 public void tick(long elapsedNow,boolean audible){
  if(!active)return;long end=start+rampMs,mid=start+rampMs/2,now=Math.min(end,Math.max(last,elapsedNow));
  if(audible&&now-last<=5000){long outgoingEnd=Math.min(now,mid);if(outgoingEnd>last)sink.credit(false,last,outgoingEnd-last);}
  if(!switched&&now>=mid){switched=true;sink.handoff();}
  if(audible&&now-last<=5000){long incomingStart=Math.max(last,mid);if(now>incomingStart)sink.credit(true,incomingStart,now-incomingStart);}
  last=now;double progress=(double)(now-start)/(end-start);sink.volumes((float)Math.cos(progress*Math.PI/2),(float)Math.sin(progress*Math.PI/2));
  if(now>=end){active=false;sink.stopSecondary();sink.volumes(1,0);}
 }
 /** Seek, queue edit and source replacement cancel the unused decoder without a new listen. */
 public void cancel(){active=false;sink.stopSecondary();sink.volumes(1,0);}
 public void pauseAll(){sink.pauseBoth();cancel();}
}
