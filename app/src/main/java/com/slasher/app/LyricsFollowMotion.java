// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;

/** Pure policy for the native lyric reader's short, interruptible viewport motion. */
final class LyricsFollowMotion {
    static final int DURATION_MS=220;
    enum Reason { PLAYBACK, FOLLOW, SNAP }
    private LyricsFollowMotion() { }

    static int anchor(int viewport,int paddingTop,int paddingBottom,int rowHeight){
        if(viewport<=0)return 0;
        int top=Math.min(viewport,Math.max(0,paddingTop));
        int preferred=Math.max(top,viewport/3);
        long bottomAligned=(long)viewport-Math.max(0,rowHeight)-Math.max(0,paddingBottom);
        return (int)Math.max(top,Math.min(preferred,Math.max(top,bottomAligned)));
    }

    static boolean shouldAnimate(Reason reason,boolean playing,boolean motionAllowed,
                                 int previousLine,int nextLine,long previousPosition,
                                 long position,long elapsedMs,int distance,int viewport){
        if(!motionAllowed||reason==Reason.SNAP||nextLine<0||viewport<=0)return false;
        long travel=Math.abs((long)distance);
        // Large jumps are navigation, not motion through every intervening verse.
        if(travel<=2||travel>viewport)return false;
        if(reason==Reason.FOLLOW)return true;
        if(!playing||previousLine<0||nextLine!=previousLine+1||previousPosition<0||position<previousPosition||elapsedMs<=0||elapsedMs>1500)return false;
        // Playback supports up to 2x. Allow scheduling jitter, but snap a seek/catch-up.
        long advance=position-previousPosition;
        return advance<=Math.max(600,elapsedMs*3+100);
    }
}
