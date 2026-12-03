#!/usr/bin/env python3
"""Test the production follow-motion policy with the production LRC clock parser."""
import hashlib
import json
from pathlib import Path
import subprocess
import tempfile

ROOT=Path(__file__).resolve().parents[1]
FILES=[ROOT/'app/src/main/java/com/slasher/app/LyricsFollowMotion.java',ROOT/'app/src/main/java/com/slasher/app/LyricsDocument.java']
JAVA=r'''package com.slasher.app;
public final class MotionSmoke {
 static int checks;
 static void check(boolean value,String name){if(!value)throw new AssertionError(name);checks++;}
 static boolean animate(LyricsFollowMotion.Reason r,boolean playing,boolean allowed,int before,int after,long old,long now,long elapsed,int distance,int viewport){return LyricsFollowMotion.shouldAnimate(r,playing,allowed,before,after,old,now,elapsed,distance,viewport);}
 public static void main(String[] args){
  LyricsFollowMotion.Reason normal=LyricsFollowMotion.Reason.PLAYBACK,follow=LyricsFollowMotion.Reason.FOLLOW,snap=LyricsFollowMotion.Reason.SNAP;
  check(animate(normal,true,true,2,3,1000,1250,250,72,500),"Adjacent normal playback scrolls");
  check(animate(normal,true,true,2,3,1000,1500,250,72,500),"2x actual media position scrolls");
  check(!animate(normal,false,true,2,3,1000,1250,250,72,500),"Paused seek snaps");
  check(!animate(normal,true,true,-1,0,-1,0,250,72,500),"Initial lyric snaps");
  check(!animate(normal,true,true,2,2,1000,1250,250,72,500),"Same line does not recenter on every tick");
  check(!animate(normal,true,true,2,4,1000,1250,250,72,500),"Skipped lines snap");
  check(!animate(normal,true,true,2,1,2000,1000,250,-72,500),"Backward seek snaps");
  check(!animate(normal,true,true,2,3,1000,5000,250,72,500),"Adjacent line reached through a long seek snaps");
  check(!animate(normal,true,true,2,3,1000,1250,1800,72,500),"Catching up after hidden or busy reader snaps");
  check(!animate(normal,true,true,2,3,1000,1250,0,72,500),"No valid wall-clock sample snaps");
  check(!animate(normal,true,false,2,3,1000,1250,250,72,500),"Reduced-motion policy disables smooth playback scroll");
  check(!animate(follow,false,false,2,2,1000,1000,250,-72,500),"Reduced-motion policy disables explicit follow scroll");
  check(!animate(snap,true,true,2,3,1000,1250,250,72,500),"Explicit seek/offset/track alignment always snaps");
  check(animate(follow,false,true,2,2,1000,1000,250,-72,500),"Paused explicit follow can gently return to visible verse");
  check(!animate(follow,true,true,2,-1,1000,1250,250,72,500),"No active verse cannot animate");
  check(!animate(follow,true,true,2,3,1000,1250,250,0,500),"Already aligned does not animate");
  check(!animate(follow,true,true,2,3,1000,1250,250,2,500),"Subpixel-size correction does not animate");
  check(!animate(follow,true,true,2,3,1000,1250,250,-2,500),"Small reverse correction does not animate");
  check(!animate(follow,true,true,2,3,1000,1250,250,501,500),"More than one viewport snaps");
  check(!animate(follow,true,true,2,3,1000,1250,250,Integer.MIN_VALUE,500),"Extreme negative distance stays bounded");
  check(!animate(follow,true,true,2,3,1000,1250,250,72,0),"Unlaid-out viewport does not animate");
  check(!animate(normal,true,true,2,3,-1,1250,250,72,500),"Unknown media sample does not animate");
  check(LyricsFollowMotion.anchor(500,12,20,48)==166,"Comfortable reading anchor");
  check(LyricsFollowMotion.anchor(500,12,20,350)==130,"Long verse remains within bottom bound");
  check(LyricsFollowMotion.anchor(72,12,20,48)==12,"Short landscape puts a full verse near the top");
  check(LyricsFollowMotion.anchor(100,12,20,300)==12,"Oversize verse starts at readable top");
  check(LyricsFollowMotion.anchor(0,12,20,48)==0,"Zero height anchor bounded");
  check(LyricsFollowMotion.anchor(50,Integer.MAX_VALUE,Integer.MAX_VALUE,Integer.MAX_VALUE)==50,"Extreme dimensions do not overflow");
  check(LyricsFollowMotion.anchor(90,-4,-4,48)==30,"Negative padding is clamped");
  LyricsDocument doc=LyricsDocument.parse("[00:00.00] Primeiro verso\n[00:01.00] Segundo verso\n[00:02.00] Terceiro verso\n[00:03.00] Quarto verso");
  for(int speed=1;speed<=2;speed++){
   long previous=0;int line=doc.activeIndex(0),moves=0;
   for(long wall=250;wall<=3000;wall+=250){long media=wall*speed;int next=doc.activeIndex(media);if(next!=line){check(animate(normal,true,true,line,next,previous,media,250,72,500),"Actual parsed LRC line transition at speed"+speed);moves++;}line=next;previous=media;}
   check(moves==3,"Exactly three real line transitions at speed"+speed);
  }
  check(!animate(normal,true,true,doc.activeIndex(3000),doc.activeIndex(1000),3000,1000,250,-144,500),"Real parsed backward seek snaps");
  System.out.println("{\"result\":\"PASS\",\"assertions\":"+checks+"}");
 }
}'''

def main():
 with tempfile.TemporaryDirectory(prefix='slasher-lyrics-motion-') as directory:
  folder=Path(directory);helper=folder/'MotionSmoke.java';helper.write_text(JAVA)
  for command in [['javac','--release','17','-d',str(folder),*map(str,FILES),str(helper)],['java','-cp',str(folder),'com.slasher.app.MotionSmoke']]:
   result=subprocess.run(['rtk','proxy',*command],check=True,text=True,capture_output=True)
  report=json.loads(result.stdout)
  report['sourceSha256']={str(p.relative_to(ROOT)):hashlib.sha256(p.read_bytes()).hexdigest() for p in FILES}
  report['scope']='Production motion gate and production LRC-clock transitions; no native frame-rate or physical-device claim'
  report['nominalDurationMs']=220
  report['curve']='cubic-bezier(0.23,1,0.32,1)'
  report['fixtureLyrics']='Original four-line test only'
  target=ROOT/'qa/lyrics-motion-0.9.0.json';target.parent.mkdir(exist_ok=True);target.write_text(json.dumps(report,indent=2)+'\n');print(json.dumps(report,indent=2))

if __name__=='__main__':main()
