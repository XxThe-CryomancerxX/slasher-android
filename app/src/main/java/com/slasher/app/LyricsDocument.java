// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Immutable, bounded plain/LRC document. No network or Android dependency. */
public final class LyricsDocument {
    public static final int MAX_BYTES=128*1024,MAX_LINES=2000,MAX_OFFSET_MS=30_000;
    private static final long MAX_TIME_MS=86_400_000;
    private static final Pattern TIME=Pattern.compile("\\[(\\d{1,4}):([0-5]\\d)(?:[.:](\\d{1,3}))?\\]");
    private static final Pattern OFFSET=Pattern.compile("(?i)^\\[offset:([+-]?\\d{1,9})\\]$");
    private static final Pattern META=Pattern.compile("(?i)^\\[(ar|ti|al|by|re|ve|length):.*\\]$");
    private static final Pattern WORD_TIME=Pattern.compile("<\\d{1,4}:[0-5]\\d(?:[.:]\\d{1,3})?>");
    public static final class Line {
        public final long timeMs;
        public final String text;
        Line(long timeMs,String text){this.timeMs=timeMs;this.text=text;}
    }
    public final String status,text,plainLyrics,source,error;
    public final boolean manual,instrumental;
    /** Positive user adjustment delays lyric display; negative brings it forward. */
    public final int offsetMs;
    public final long revision;
    public final List<Line> lines;
    private LyricsDocument(String status,String text,String plain,List<Line> lines,String source,String error,boolean manual,boolean instrumental,int offset,long revision){
        this.status=status;this.text=text;plainLyrics=plain;this.lines=Collections.unmodifiableList(lines);this.source=source;this.error=error;this.manual=manual;this.instrumental=instrumental;offsetMs=offset;this.revision=revision;
    }
    public boolean isSynced(){return !lines.isEmpty();}
    /** Upper-bound search follows actual media position, including backward seek and speed changes. */
    public int activeIndex(long positionMs){
        if(lines.isEmpty())return -1;long target=Math.max(0,positionMs)-(long)offsetMs;
        int low=0,high=lines.size();while(low<high){int middle=(low+high)>>>1;if(lines.get(middle).timeMs<=target)low=middle+1;else high=middle;}return low-1;
    }
    LyricsDocument withState(String state,String provider,String message,boolean edited,boolean noVocals,int offset,long version){
        return new LyricsDocument(state,text,plainLyrics,new ArrayList<>(lines),provider,message,edited,noVocals,Math.max(-MAX_OFFSET_MS,Math.min(MAX_OFFSET_MS,offset)),version);
    }
    public static LyricsDocument parse(String raw){
        if(raw==null)raw="";
        if(raw.length()>MAX_BYTES||raw.getBytes(StandardCharsets.UTF_8).length>MAX_BYTES)throw new IllegalArgumentException("A letra deve ter até 128 KiB.");
        String text=raw.replace("\r\n","\n").replace('\r','\n');if(text.startsWith("\uFEFF"))text=text.substring(1);
        for(int i=0;i<text.length();i++){char c=text.charAt(i);if(c<32&&c!='\n'&&c!='\t')throw new IllegalArgumentException("A letra contém caracteres inválidos.");}
        String[] rows=text.split("\n",-1);if(rows.length>MAX_LINES)throw new IllegalArgumentException("A letra deve ter até 2.000 linhas.");
        long fileOffset=0;for(String row:rows){Matcher offset=OFFSET.matcher(row.trim());if(offset.matches()){try{fileOffset=Long.parseLong(offset.group(1));}catch(NumberFormatException invalid){throw new IllegalArgumentException("Ajuste LRC inválido.");}if(Math.abs(fileOffset)>MAX_TIME_MS)throw new IllegalArgumentException("Ajuste LRC inválido.");}}
        ArrayList<Line> parsed=new ArrayList<>();ArrayList<String> plain=new ArrayList<>();boolean brokenTime=false;
        for(String rawRow:rows){String row=rawRow.trim();if(OFFSET.matcher(row).matches()||META.matcher(row).matches())continue;
            Matcher matcher=TIME.matcher(row);ArrayList<Long> times=new ArrayList<>();int end=0;
            while(matcher.find()&&matcher.start()==end){
                long millis=Long.parseLong(matcher.group(1))*60_000L+Long.parseLong(matcher.group(2))*1000L;
                String fraction=matcher.group(3);if(fraction!=null)millis+=Integer.parseInt(fraction)*(fraction.length()==1?100:fraction.length()==2?10:1);
                if(millis>MAX_TIME_MS)throw new IllegalArgumentException("Uma marca de tempo LRC está fora do limite.");
                // LRC positive offset brings lyrics forward. The separate user adjustment delays them.
                long adjusted=Math.max(0,millis-fileOffset);if(adjusted>MAX_TIME_MS)throw new IllegalArgumentException("Uma marca de tempo LRC está fora do limite.");times.add(adjusted);end=matcher.end();
            }
            if(times.isEmpty()){
                if(row.matches("^\\[\\d+:.*"))brokenTime=true;
                plain.add(rawRow);
            }else{
                String words=WORD_TIME.matcher(row.substring(end).trim()).replaceAll("");plain.add(words);
                for(long at:times){if(parsed.size()>=MAX_LINES)throw new IllegalArgumentException("O LRC deve ter até 2.000 marcações.");parsed.add(new Line(at,words));}
            }
        }
        if(brokenTime)throw new IllegalArgumentException("Uma marca de tempo LRC é inválida. Use [minutos:segundos.centos].");
        parsed.sort(Comparator.comparingLong(line->line.timeMs));
        ArrayList<Line> merged=new ArrayList<>();for(Line line:parsed){
            if(!merged.isEmpty()&&merged.get(merged.size()-1).timeMs==line.timeMs){Line previous=merged.remove(merged.size()-1);String words=previous.text.equals(line.text)||line.text.isEmpty()?previous.text:previous.text.isEmpty()?line.text:previous.text+"\n"+line.text;merged.add(new Line(line.timeMs,words));}
            else merged.add(line);
        }
        String plainText=String.join("\n",plain).trim();return new LyricsDocument(merged.isEmpty()?(plainText.isEmpty()?"empty":"plain"):"synced",text,plainText,merged,"","",false,false,0,0);
    }
}
