package com.slasher.app;
import java.util.concurrent.atomic.*;
import java.util.function.LongSupplier;
import org.junit.Test;
import static org.junit.Assert.*;
/** Catches paused-duration accounting, stale boot restoration and unintended automatic advancement. */
public class SleepTimerTest {
 private Object timer(AtomicLong clock,AtomicInteger stops)throws Exception{try{return Class.forName("com.slasher.app.SleepTimerController").getConstructor(LongSupplier.class,Runnable.class).newInstance((LongSupplier)clock::get,(Runnable)stops::incrementAndGet);}catch(ClassNotFoundException missing){fail("Service sleep timer is not implemented");return null;}}
 private Object call(Object t,String name,Class<?>[] types,Object... args)throws Exception{return t.getClass().getMethod(name,types).invoke(t,args);}
 private boolean flag(Object t,String name)throws Exception{return (boolean)call(t,name,new Class[]{});}
 private void start(Object t,long deadline,boolean end)throws Exception{call(t,"start",new Class[]{long.class,boolean.class},deadline,end);}
 private void tick(Object t)throws Exception{call(t,"tick",new Class[]{});}
 @Test public void elapsedTimerContinuesWhilePaused()throws Exception{AtomicLong clock=new AtomicLong();AtomicInteger stops=new AtomicInteger();Object t=timer(clock,stops);start(t,30000,false);clock.set(10000);tick(t);assertEquals(20000L,call(t,"remainingMs",new Class[]{}));clock.set(30000);tick(t);assertTrue(flag(t,"expired"));assertFalse(flag(t,"active"));assertEquals(1,stops.get());tick(t);assertEquals(1,stops.get());}
 @Test public void expirationNeverRestartsAfterReboot()throws Exception{AtomicLong clock=new AtomicLong(10000);AtomicInteger stops=new AtomicInteger();Object old=timer(clock,stops);start(old,40000,false);clock.set(40000);tick(old);assertTrue(flag(old,"expired"));clock.set(0);Object restarted=timer(clock,stops);tick(restarted);assertFalse(flag(restarted,"active"));assertEquals(0L,call(restarted,"remainingMs",new Class[]{}));assertEquals(1,stops.get());}
 @Test public void endOfSongConsumesCompletionAndSuppressesNext()throws Exception{AtomicLong clock=new AtomicLong();AtomicInteger stops=new AtomicInteger();Object t=timer(clock,stops);start(t,0,true);assertTrue(flag(t,"endOfSong"));clock.set(999999);tick(t);assertEquals(0,stops.get());assertEquals(true,call(t,"onTrackEnded",new Class[]{}));assertEquals(1,stops.get());assertFalse(flag(t,"active"));assertEquals(false,call(t,"onTrackEnded",new Class[]{}));}
 @Test public void accountSwitchCancelsTimer()throws Exception{AtomicLong clock=new AtomicLong();AtomicInteger stops=new AtomicInteger();Object t=timer(clock,stops);start(t,30000,false);call(t,"cancel",new Class[]{});clock.set(40000);tick(t);assertFalse(flag(t,"active"));assertEquals(0,stops.get());}
}
