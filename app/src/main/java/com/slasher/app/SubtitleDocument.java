// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.util.*;
import java.util.regex.*;
/** Strict, bounded UTF-8 input. Caption timestamps never change the media clock. */
public final class SubtitleDocument {
 public static final int MAX_BYTES=1024*1024,MAX_CUES=10000;
 private static final long MAX_TIME=7*24*60*60*1000L;
 private static final Pattern TIME=Pattern.compile("(?:(\\d{1,3}):)?(\\d{2}):(\\d{2})[,.](\\d{3})");
 private static final class Line {final long start,end;final String text;Line(long s,long e,String t){start=s;end=e;text=t;}}
 private final List<Line> cues;private final long[] latestEnd;
 private SubtitleDocument(List<Line> cues){this.cues=cues;latestEnd=new long[cues.size()];long end=0;for(int i=0;i<cues.size();i++){end=Math.max(end,cues.get(i).end);latestEnd[i]=end;}}
 public static SubtitleDocument parse(String format,byte[] bytes){
  if(bytes==null||bytes.length==0||bytes.length>MAX_BYTES||!("srt".equals(format)||"vtt".equals(format)))throw invalid();
  final String decoded;try{decoded=StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();}catch(CharacterCodingException e){throw invalid();}
  String text=decoded.replace("\uFEFF","").replace("\r\n","\n").replace('\r','\n').trim();boolean vtt="vtt".equals(format);
  if(vtt){if(!text.matches("(?s)^WEBVTT(?:[ \\t][^\\n]*)?\\n.*"))throw invalid();int boundary=text.indexOf("\n\n");if(boundary<0)throw invalid();text=text.substring(boundary+2);}
  List<Line> result=new ArrayList<>();for(String block:text.split("\\n[ \\t]*\\n")){
   if(block.trim().isEmpty())continue;if(vtt&&(block.startsWith("NOTE")||block.startsWith("STYLE\n")||block.startsWith("REGION\n")))continue;
   String[] rows=block.split("\n",-1);int at=rows[0].contains("-->")?0:1;if(rows.length<=at+1)throw invalid();String[] times=rows[at].trim().split("\\s+-->\\s+",-1);if(times.length!=2)throw invalid();
   long start=time(times[0]),end=time(times[1].split("\\s+",2)[0]);if(end<=start)throw invalid();StringBuilder caption=new StringBuilder();for(int i=at+1;i<rows.length;i++){if(caption.length()>0)caption.append('\n');caption.append(rows[i]);}if(caption.length()>4096)throw invalid();
   String safe=plain(caption.toString());if(!safe.isEmpty())result.add(new Line(start,end,safe));if(result.size()>MAX_CUES)throw invalid();
  }if(result.isEmpty())throw invalid();result.sort(Comparator.comparingLong(c->c.start));return new SubtitleDocument(Collections.unmodifiableList(result));
 }
 private static long time(String text){Matcher m=TIME.matcher(text);if(!m.matches())throw invalid();long hour=m.group(1)==null?0:Long.parseLong(m.group(1)),minute=Long.parseLong(m.group(2)),second=Long.parseLong(m.group(3));if(minute>=60||second>=60)throw invalid();long value=((hour*60+minute)*60+second)*1000+Integer.parseInt(m.group(4));if(value>MAX_TIME)throw invalid();return value;}
 private static String plain(String text){return text.replaceAll("<[^>]*>","").replace("&lt;","<").replace("&gt;",">").replace("&amp;","&").replace("&nbsp;"," ").replaceAll("[\\p{Cntrl}&&[^\\n\\t]]","").trim();}
 private static IllegalArgumentException invalid(){return new IllegalArgumentException("Use uma legenda UTF-8 SRT ou WebVTT válida, de até 1 MB.");}
 public String textAt(long positionMs,int delayMs){long at=positionMs-delayMs;int low=0,high=cues.size();while(low<high){int mid=(low+high)>>>1;if(cues.get(mid).start<=at)low=mid+1;else high=mid;}List<String> active=new ArrayList<>();for(int i=low-1;i>=0&&latestEnd[i]>at;i--){Line cue=cues.get(i);if(cue.end>at)active.add(cue.text);}Collections.reverse(active);return String.join("\n",active);}
}
