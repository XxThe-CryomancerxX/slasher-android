package com.slasher.app;
import java.lang.reflect.*;
import java.nio.charset.StandardCharsets;
import org.junit.Test;
import static org.junit.Assert.*;
/** Literal cue boundaries; changing delay must only change caption time. */
public class SubtitleParserTest {
 private Object parse(String format,byte[] data)throws Exception{try{return Class.forName("com.slasher.app.SubtitleDocument").getMethod("parse",String.class,byte[].class).invoke(null,format,data);}catch(ClassNotFoundException missing){fail("Bounded subtitle parsing is not implemented");return null;}}
 private Object parse(String format,String data)throws Exception{return parse(format,data.getBytes(StandardCharsets.UTF_8));}
 private String at(Object document,long position,int delay)throws Exception{return (String)document.getClass().getMethod("textAt",long.class,int.class).invoke(document,position,delay);}
 @Test public void validSrtAndVttBoundaries()throws Exception{for(String format:new String[]{"srt","vtt"}){Object doc=parse(format,"srt".equals(format)?"1\n00:00:01,000 --> 00:00:02,500\nHello\n":"WEBVTT\n\nintro\n00:01.000 --> 00:02.500 align:start\nHello\n");assertEquals("",at(doc,999,0));assertEquals("Hello",at(doc,1000,0));assertEquals("Hello",at(doc,2499,0));assertEquals("",at(doc,2500,0));}}
 @Test public void delayChangesCueWithoutSeekingVideo()throws Exception{Object doc=parse("srt","1\n00:00:01,000 --> 00:00:02,500\nHello\n");long pausedVideoPosition=1000;assertEquals("",at(doc,pausedVideoPosition,500));assertEquals("Hello",at(doc,1500,500));assertEquals("Hello",at(doc,500,-500));}
 private void reject(String format,byte[] bytes)throws Exception{try{parse(format,bytes);fail("Invalid caption input must be rejected");}catch(InvocationTargetException expected){assertTrue(expected.getCause() instanceof IllegalArgumentException);}}
 @Test public void malformedOversizedInputRejected()throws Exception{reject("srt","1\n00:00:02,500 --> 00:00:01,000\nBackwards\n".getBytes(StandardCharsets.UTF_8));reject("vtt","WEBVTT\n\nnot a timing line\nHello".getBytes(StandardCharsets.UTF_8));reject("srt",new byte[1024*1024+1]);reject("srt",new byte[]{(byte)0xc3,0x28});}
}
