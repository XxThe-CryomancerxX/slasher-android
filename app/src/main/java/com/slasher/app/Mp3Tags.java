// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.charset.StandardCharsets;

/** ID3v2.3 metadata around existing MPEG frames. No audio decoding or re-encoding. */
public final class Mp3Tags {
    private Mp3Tags() { }
    public static void write(File source,String title,String artist,byte[] jpeg)throws IOException{
        write(source,title,artist,jpeg,()->{});
    }
    public static void write(File source,String title,String artist,byte[] jpeg,Runnable guard)throws IOException{
        check(guard);
        if(!source.isFile()||source.length()==0)throw new IOException("MP3 indisponível.");
        if(jpeg!=null&&jpeg.length>2*1024*1024)throw new IOException("Capa muito grande.");
        ByteArrayOutputStream body=new ByteArrayOutputStream();
        frame(body,"TIT2",text(title));frame(body,"TPE1",text(artist));
        if(jpeg!=null&&jpeg.length>0){
            ByteArrayOutputStream cover=new ByteArrayOutputStream();cover.write(0);cover.write("image/jpeg".getBytes(StandardCharsets.ISO_8859_1));cover.write(0);cover.write(3);cover.write(0);cover.write(jpeg);frame(body,"APIC",cover.toByteArray());
        }
        if(body.size()==0)return;
        File tagged=new File(source.getPath()+".id3");boolean done=false;
        try(FileInputStream input=new FileInputStream(source);FileOutputStream output=new FileOutputStream(tagged)){
            byte[] header=new byte[10];int count=input.read(header);long skip=0;
            if(count==10&&header[0]=='I'&&header[1]=='D'&&header[2]=='3'){
                for(int i=6;i<10;i++)if((header[i]&128)!=0)throw new IOException("Tag MP3 inválida.");
                skip=((header[6]&127)<<21)|((header[7]&127)<<14)|((header[8]&127)<<7)|(header[9]&127);
                if((header[5]&16)!=0&&header[3]==4)skip+=10;
                if(skip>16*1024*1024L||skip+10>=source.length())throw new IOException("Tag MP3 inválida.");
            }
            output.write(new byte[]{'I','D','3',3,0,0});int length=body.size();
            output.write(new byte[]{(byte)((length>>21)&127),(byte)((length>>14)&127),(byte)((length>>7)&127),(byte)(length&127)});body.writeTo(output);
            if(skip==0&&!(count==10&&header[0]=='I'&&header[1]=='D'&&header[2]=='3'))output.write(header,0,Math.max(0,count));
            while(skip>0){check(guard);long skipped=input.skip(skip);if(skipped<=0){if(input.read()==-1)throw new IOException("Tag MP3 incompleta.");skipped=1;}skip-=skipped;}
            byte[] buffer=new byte[64*1024];int n;while((n=input.read(buffer))!=-1){check(guard);output.write(buffer,0,n);}output.getFD().sync();done=true;
        }finally{if(!done)tagged.delete();}
        try{check(guard);if(!tagged.renameTo(source))throw new IOException("Não foi possível salvar os metadados MP3.");}finally{tagged.delete();}
    }
    private static byte[] text(String value){
        if(value==null)return new byte[0];String s=value.replaceAll("[\\p{Cntrl}]"," ").trim();if(s.isEmpty())return new byte[0];if(s.codePointCount(0,s.length())>300)s=s.substring(0,s.offsetByCodePoints(0,300));
        byte[] encoded=s.getBytes(StandardCharsets.UTF_16),result=new byte[encoded.length+1];result[0]=1;System.arraycopy(encoded,0,result,1,encoded.length);return result;
    }
    private static void frame(ByteArrayOutputStream output,String id,byte[] value)throws IOException{
        if(value.length==0)return;DataOutputStream stream=new DataOutputStream(output);stream.write(id.getBytes(StandardCharsets.ISO_8859_1));stream.writeInt(value.length);stream.writeShort(0);stream.write(value);
    }
    private static void check()throws InterruptedIOException{if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Metadados cancelados.");}
    private static void check(Runnable guard)throws InterruptedIOException{check();guard.run();}
}
