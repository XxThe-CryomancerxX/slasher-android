// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;
import java.util.Objects;
import java.util.function.LongSupplier;
/** Service lifetime only: elapsed time includes pauses; a new process/boot never restores play intent. */
public final class SleepTimerController {
 private final LongSupplier elapsed;private final Runnable stop;private long deadline;private boolean active,endOfSong,expired;
 public SleepTimerController(LongSupplier elapsed,Runnable stop){this.elapsed=Objects.requireNonNull(elapsed);this.stop=Objects.requireNonNull(stop);}
 public void start(long elapsedDeadlineMs,boolean endOfSong){this.deadline=elapsedDeadlineMs;this.endOfSong=endOfSong;expired=false;active=true;tick();}
 public void cancel(){active=endOfSong=expired=false;deadline=0;}
 public void tick(){if(active&&!endOfSong&&elapsed.getAsLong()>=deadline)expire();}
 public boolean onTrackEnded(){if(!endOfSong())return false;expire();return true;}
 private void expire(){active=false;expired=true;stop.run();}
 public long remainingMs(){return active&&!endOfSong?Math.max(0,deadline-elapsed.getAsLong()):0;}
 public boolean active(){return active;}public boolean expired(){return expired;}public boolean endOfSong(){return active&&endOfSong;}
}
