// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;

import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.*;

/** Four validated HTTP ranges, written once into disjoint regions of a private file. */
public final class RangeDownloader {
    public static final long MIN_BYTES=2L*1024*1024;
    public static final int CONNECTIONS=4;
    private static final int TIMEOUT=15_000;
    private static final Pattern CONTENT_RANGE=Pattern.compile("bytes (\\d+)-(\\d+)/(\\d+)",Pattern.CASE_INSENSITIVE);
    private RangeDownloader(){}
    public interface Progress { void onProgress(long completed,long total) throws IOException; }
    public static final class Plan {
        public final String url,userAgent,validator,validatorHeader;
        public final long length;
        Plan(String url,String ua,long length,String validator,String header){this.url=url;userAgent=ua;this.length=length;this.validator=validator;validatorHeader=header;}
    }
    public static final class FallbackException extends IOException { FallbackException(String message){super(message);} }

    /** A null plan means platform DownloadManager should handle this transfer. */
    public static Plan probe(String source,String userAgent)throws IOException {
        HttpURLConnection c=open(source,userAgent,"bytes=0-0",null);
        try{
            if(c.getResponseCode()!=206||!identity(c))return null;
            long[] range=parseRange(c.getHeaderField("Content-Range"));
            if(range==null||range[0]!=0||range[1]!=0||(range[2]<MIN_BYTES||range[2]>Long.MAX_VALUE/8))return null;
            String etag=c.getHeaderField("ETag"),modified=c.getHeaderField("Last-Modified"),validator,header;
            if(etag!=null&&!etag.trim().startsWith("W/")&&etag.startsWith("\"")&&etag.endsWith("\"")){validator=etag;header="ETag";}
            else if(modified!=null&&c.getHeaderFieldDate("Last-Modified",-1)>0&&c.getHeaderFieldDate("Date",-1)-c.getHeaderFieldDate("Last-Modified",-1)>=60_000){validator=modified;header="Last-Modified";}
            else return null;
            try(InputStream in=c.getInputStream()){if(in.read()<0||in.read()!=-1)return null;}
            return new Plan(c.getURL().toExternalForm(),userAgent,range[2],validator,header);
        }finally{c.disconnect();}
    }

    /** Fresh private destination only. Nothing is published until every range is validated and synced. */
    public static void download(Plan plan,File output,Progress progress)throws IOException,InterruptedException {
        checkCanceled();
        if(output.exists())throw new IOException("O destino temporário já existe.");
        File parent=output.getParentFile();if(parent!=null&&!parent.isDirectory()&&!parent.mkdirs())throw new IOException("Não foi possível criar a pasta temporária.");
        File assembly=new File(output.getPath()+".assemble");
        if(assembly.exists())throw new IOException("A montagem temporária já existe.");
        Set<HttpURLConnection> connections=Collections.newSetFromMap(new ConcurrentHashMap<>());
        ExecutorService executor=Executors.newFixedThreadPool(CONNECTIONS);
        CompletionService<Void> completed=new ExecutorCompletionService<>(executor);
        ArrayList<Future<?>> work=new ArrayList<>();AtomicLong bytes=new AtomicLong(),reported=new AtomicLong();Object progressLock=new Object();
        boolean ownsAssembly=false;
        try{
            // Claim the private path atomically. Every writer has its own file position;
            // the caller never observes this sparse file before all regions are complete.
            if(!assembly.createNewFile())throw new IOException("A montagem temporária já existe.");
            ownsAssembly=true;
            try(RandomAccessFile reserve=new RandomAccessFile(assembly,"rw")){reserve.setLength(plan.length);}
            if(progress!=null)progress.onProgress(0,plan.length);
            for(int index=0;index<CONNECTIONS;index++){
                final long start=plan.length*index/CONNECTIONS,end=plan.length*(index+1)/CONNECTIONS-1;
                work.add(completed.submit(()->{
                    HttpURLConnection c=null;
                    try{
                        c=open(plan.url,plan.userAgent,"bytes="+start+"-"+end,plan.validator);connections.add(c);
                        checkCanceled();
                        if(c.getResponseCode()!=206||!identity(c))throw new FallbackException("A origem deixou de aceitar partes HTTP.");
                        long[] actual=parseRange(c.getHeaderField("Content-Range"));
                        if(actual==null||actual[0]!=start||actual[1]!=end||actual[2]!=plan.length||!plan.validator.equals(c.getHeaderField(plan.validatorHeader)))throw new FallbackException("A origem mudou ou respondeu com uma parte diferente.");
                        long expected=end-start+1,received=0;
                        checkCanceled();
                        try(InputStream in=c.getInputStream();RandomAccessFile out=new RandomAccessFile(assembly,"rw")){
                            out.seek(start);
                            byte[] buffer=new byte[64*1024];int count;
                            while(true){
                                checkCanceled();count=in.read(buffer);if(count==-1)break;
                                checkCanceled();received+=count;if(received>expected)throw new FallbackException("A origem enviou bytes além da parte solicitada.");
                                out.write(buffer,0,count);bytes.addAndGet(count);long now=System.nanoTime(),previous=reported.get();
                                if(progress!=null&&now-previous>200_000_000L&&reported.compareAndSet(previous,now))synchronized(progressLock){progress.onProgress(bytes.get(),plan.length);}
                            }
                            if(received!=expected)throw new FallbackException("Uma parte ficou incompleta.");
                        }
                    }catch(IOException e){throw new CompletionException(e);}finally{if(c!=null){connections.remove(c);c.disconnect();}}
                    return null;
                }));
            }
            // Observe the first failed range immediately, even if an earlier submitted
            // range is still waiting on a slow socket.
            for(int index=0;index<work.size();index++)try{completed.take().get();}catch(ExecutionException failure){Throwable cause=failure.getCause();if(cause instanceof CompletionException&&cause.getCause()!=null)cause=cause.getCause();if(cause instanceof IOException)throw(IOException)cause;throw new IOException("Não foi possível baixar as partes.",cause);}
            checkCanceled();
            if(bytes.get()!=plan.length||assembly.length()!=plan.length)throw new IOException("A transferência não corresponde ao tamanho da origem.");
            try(RandomAccessFile out=new RandomAccessFile(assembly,"rw")){
                out.getFD().sync();
            }
            checkCanceled();if(progress!=null)progress.onProgress(plan.length,plan.length);
            checkCanceled();
            if(output.exists()||!assembly.renameTo(output))throw new IOException("Não foi possível finalizar a transferência.");
        }finally{
            for(Future<?> future:work)future.cancel(true);for(HttpURLConnection c:connections)c.disconnect();executor.shutdownNow();
            // Wait for closed writers before deleting their private files.
            boolean interrupted=Thread.interrupted();try{executor.awaitTermination(TIMEOUT+1000L,TimeUnit.MILLISECONDS);}catch(InterruptedException e){interrupted=true;}
            // Output was never opened by a writer. If another actor created it while
            // the transfer ran, leave that unowned file intact on a failed rename.
            if(ownsAssembly)assembly.delete();if(interrupted)Thread.currentThread().interrupt();
        }
    }

    /** Durable job path. Legacy fresh-only callers keep their original atomic-output contract. */
    public static ResumeTransfer.Result resume(ResumeTransfer.Spec spec,File output,ResumeCheckpoint checkpoint,Progress progress)throws IOException,InterruptedException{return ResumeTransfer.download(spec,output,checkpoint,progress==null?null:progress::onProgress);}

    private static HttpURLConnection open(String raw,String ua,String range,String validator)throws IOException {
        URL url=checked(raw);
        for(int redirect=0;redirect<=6;redirect++){
            checkCanceled();HttpURLConnection c=(HttpURLConnection)url.openConnection();c.setInstanceFollowRedirects(false);c.setConnectTimeout(TIMEOUT);c.setReadTimeout(TIMEOUT);
            c.setRequestProperty("User-Agent",ua);c.setRequestProperty("Accept-Encoding","identity");c.setRequestProperty("Range",range);if(validator!=null)c.setRequestProperty("If-Range",validator);
            int code;try{code=c.getResponseCode();}catch(IOException e){c.disconnect();throw e;}
            if(code==301||code==302||code==303||code==307||code==308){String location=c.getHeaderField("Location");c.disconnect();if(location==null)throw new IOException("Redirecionamento inválido.");url=checked(new URL(url,location).toExternalForm());continue;}
            return c;
        }
        throw new IOException("A origem redirecionou muitas vezes.");
    }
    private static URL checked(String raw)throws IOException {
        if(raw==null)throw new IOException("URL de transferência inválida.");
        try{URI u=new URI(raw);if(raw.length()>16384||raw.chars().anyMatch(c->c<=32||c==127)||!("http".equalsIgnoreCase(u.getScheme())||"https".equalsIgnoreCase(u.getScheme()))||u.getHost()==null||u.getRawUserInfo()!=null||u.getPort() < -1||u.getPort()>65535)throw new IOException("URL de transferência inválida.");return u.toURL();}catch(URISyntaxException|IllegalArgumentException e){throw new IOException("URL de transferência inválida.",e);}
    }
    private static boolean identity(HttpURLConnection c){String encoding=c.getContentEncoding();return encoding==null||encoding.isEmpty()||encoding.equalsIgnoreCase("identity");}
    private static long[] parseRange(String value){if(value==null)return null;Matcher m=CONTENT_RANGE.matcher(value.trim());if(!m.matches())return null;try{long a=Long.parseLong(m.group(1)),b=Long.parseLong(m.group(2)),n=Long.parseLong(m.group(3));return a>=0&&b>=a&&n>b?new long[]{a,b,n}:null;}catch(NumberFormatException e){return null;}}
    private static void checkCanceled()throws InterruptedIOException{if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Transferência cancelada.");}
}
