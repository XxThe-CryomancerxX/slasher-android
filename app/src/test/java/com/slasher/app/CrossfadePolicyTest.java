package com.slasher.app;
import java.lang.reflect.*;
import org.junit.Test;
import static org.junit.Assert.*;
/** Catches double credit, early ownership, unsafe overlaps and secondary audio left running. */
public class CrossfadePolicyTest {
 @Test public void shortRampUsesAvailableTimeAndKeepsConfiguredDuration()throws Exception{
  Probe probe=new Probe();
  CrossfadeCoordinator fade=(CrossfadeCoordinator)create(probe);
  fade.setDurationSeconds(2);
  assertFalse(fade.tryStart(1000,true,true,false,false,100));
  assertTrue(fade.tryStart(1000,true,true,false,false,420));
  fade.tick(1210,true);
  assertTrue(probe.switched);
  assertEquals(1,probe.out*probe.out+probe.in*probe.in,.001);
  fade.tick(1420,true);
  assertFalse(fade.active());
  assertEquals(420,probe.outgoing+probe.incoming);
  assertEquals(2,fade.durationSeconds());
 }
 static final class Probe implements InvocationHandler {
  long outgoing,incoming;boolean first=true,second,switched,stopped;float out=1,in;
  public Object invoke(Object p,Method m,Object[] a){switch(m.getName()){case "startIncoming":second=true;break;case "volumes":out=(float)a[0];in=(float)a[1];break;case "handoff":switched=true;break;case "stopSecondary":second=false;stopped=true;break;case "pauseBoth":first=second=false;break;case "credit":if((boolean)a[0])incoming+=(long)a[2];else outgoing+=(long)a[2];break;}return null;}
 }
 static Object create(Probe probe)throws Exception{try{Class<?> c=Class.forName("com.slasher.app.CrossfadeCoordinator"),sink=Class.forName("com.slasher.app.CrossfadeCoordinator$Sink");return c.getConstructor(sink).newInstance(Proxy.newProxyInstance(sink.getClassLoader(),new Class[]{sink},probe));}catch(ClassNotFoundException missing){fail("Crossfade policy is not implemented");return null;}}
 static Object call(Object c,String name,Class<?>[] types,Object... args)throws Exception{return c.getClass().getMethod(name,types).invoke(c,args);}
 static void duration(Object c,int n)throws Exception{call(c,"setDurationSeconds",new Class[]{int.class},n);}
 static boolean start(Object c,boolean ready,boolean repeat)throws Exception{return (boolean)call(c,"tryStart",new Class[]{long.class,boolean.class,boolean.class,boolean.class,boolean.class},1000L,true,ready,repeat,false);}
 static void tick(Object c,long at)throws Exception{call(c,"tick",new Class[]{long.class,boolean.class},at,true);}
 @Test public void overlap5000msCounts5000Not10000()throws Exception{Probe p=new Probe();Object c=create(p);duration(c,5);assertTrue(start(c,true,false));tick(c,6000);tick(c,6000);assertEquals(5000,p.outgoing+p.incoming);assertEquals(2500,p.outgoing);assertEquals(2500,p.incoming);}
 @Test public void metadataAndLyricsSwitchAtMidpoint()throws Exception{Probe p=new Probe();Object c=create(p);duration(c,5);start(c,true,false);tick(c,3499);assertFalse(p.switched);tick(c,3500);assertTrue(p.switched);assertEquals(.70710678,p.out,.0001);assertEquals(.70710678,p.in,.0001);}
 @Test public void seekCancelsSecondaryPlayer()throws Exception{Probe p=new Probe();Object c=create(p);duration(c,5);start(c,true,false);call(c,"cancel",new Class[]{});tick(c,6000);assertFalse(p.second);assertTrue(p.stopped);assertEquals(1,p.out,0);assertEquals(0,p.in,0);assertFalse(p.switched);}
 @Test public void focusLossPausesBoth()throws Exception{Probe p=new Probe();Object c=create(p);duration(c,5);start(c,true,false);call(c,"pauseAll",new Class[]{});tick(c,6000);assertFalse(p.first||p.second);assertFalse(p.switched);}
 @Test public void nextUnreadyUsesNormalTransition()throws Exception{Probe p=new Probe();Object c=create(p);duration(c,5);assertFalse(start(c,false,false));tick(c,6000);assertFalse(p.second);assertEquals(0,p.outgoing+p.incoming);}
 @Test public void repeatOneDoesNotCrossfade()throws Exception{Probe p=new Probe();Object c=create(p);duration(c,5);assertFalse(start(c,true,true));assertFalse(p.second);}
 @Test public void crossfadeIsOffByDefault()throws Exception{Probe p=new Probe();Object c=create(p);assertFalse(start(c,true,false));assertFalse(p.second);}
 @Test public void changingDurationDuringOverlapCancelsWithoutNewOwnership()throws Exception{Probe p=new Probe();Object c=create(p);duration(c,5);start(c,true,false);tick(c,2000);duration(c,2);tick(c,3500);assertFalse(p.second);assertFalse(p.switched);assertEquals(1000,p.outgoing);assertEquals(0,p.incoming);}

}
