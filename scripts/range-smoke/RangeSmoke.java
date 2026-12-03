package com.slasher.app;
import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.concurrent.atomic.*;
public final class RangeSmoke {
 static int assertions;
 static synchronized void check(boolean ok,String message){if(!ok)throw new AssertionError(message);assertions++;}
 static String sha(File file)throws Exception {MessageDigest digest=MessageDigest.getInstance("SHA-256");try(InputStream in=new FileInputStream(file)){byte[] b=new byte[65536];int n;while((n=in.read(b))!=-1)digest.update(b,0,n);}return HexFormat.of().formatHex(digest.digest());}
 static void clean(File dir,String name)throws Exception {check(Arrays.stream(dir.list()).noneMatch(n->n.startsWith(name)),"Temporary parts cleaned: "+name);}
 static void fails(String base,File dir,String endpoint)throws Exception {RangeDownloader.Plan plan=RangeDownloader.probe(base+"/"+endpoint,"Slasher-QA");check(plan!=null,"Probe qualifies: "+endpoint);File out=new File(dir,endpoint);try{RangeDownloader.download(plan,out,null);throw new AssertionError("Invalid bytes published: "+endpoint);}catch(IOException expected){assertions++;}check(!out.exists(),"Failed output unpublished: "+endpoint);clean(dir,endpoint);}
 public static void main(String[] args)throws Exception {
  String base=args[0],expected=args[1];File dir=new File(args[2]);dir.mkdirs();
  for(String endpoint:new String[]{"no-ranges","weak","small","wrong-probe","compressed","unknown-total"})check(RangeDownloader.probe(base+"/"+endpoint,"Slasher-QA")==null,"Unsupported probe falls back: "+endpoint);
  RangeDownloader.Plan plan=RangeDownloader.probe(base+"/good","Slasher-QA");check(plan!=null&&plan.length==8*1024*1024,"8MiB range plan");
  File parallel=new File(dir,"parallel.mp4");AtomicLong last=new AtomicLong();long start=System.nanoTime();RangeDownloader.download(plan,parallel,(done,total)->{check(done>=0&&done<=total,"Progress bounded");last.set(Math.max(last.get(),done));});long parallelMs=(System.nanoTime()-start)/1000000;
  check(sha(parallel).equals(expected),"Parallel SHA-256 exactly matches source");check(last.get()==plan.length,"Progress reaches full length");check(Arrays.stream(dir.list()).noneMatch(n->n.contains(".range-")||n.endsWith(".assemble")),"Success leaves no parts");
  File sequential=new File(dir,"sequential.mp4");start=System.nanoTime();try(InputStream in=new URL(base+"/sequential").openStream();OutputStream out=new FileOutputStream(sequential)){in.transferTo(out);}long sequentialMs=(System.nanoTime()-start)/1000000;
  check(sha(sequential).equals(expected),"Sequential SHA-256 exactly matches source");check(sequentialMs>parallelMs*1.7,"Four connections improve per-connection throttled fixture throughput");
  RangeDownloader.Plan modified=RangeDownloader.probe(base+"/modified","Slasher-QA");check(modified!=null&&modified.validatorHeader.equals("Last-Modified"),"Last-Modified validator supported");File modifiedFile=new File(dir,"modified");RangeDownloader.download(modified,modifiedFile,null);check(sha(modifiedFile).equals(expected),"Last-Modified bytes correct");
  RangeDownloader.Plan redirected=RangeDownloader.probe(base+"/redirect","Slasher-QA");check(redirected!=null&&redirected.url.endsWith("/good"),"Redirect uses final URL");
  for(String endpoint:new String[]{"bad-range","changed","short","empty","extra","ignored-after-probe","compressed-after-probe"})fails(base,dir,endpoint);
  RangeDownloader.Plan cancellation=RangeDownloader.probe(base+"/cancel","Slasher-QA");AtomicBoolean begun=new AtomicBoolean();AtomicReference<Throwable> failure=new AtomicReference<>();File canceled=new File(dir,"canceled");Thread worker=new Thread(()->{try{RangeDownloader.download(cancellation,canceled,(done,total)->{if(done>0)begun.set(true);});}catch(Throwable e){failure.set(e);}});worker.start();long deadline=System.nanoTime()+5000000000L;while(!begun.get()&&System.nanoTime()<deadline)Thread.sleep(10);check(begun.get(),"Cancellation occurs during actual transfer");worker.interrupt();worker.join(20000);check(!worker.isAlive(),"Interrupted transfer stops");check(failure.get()!=null,"Cancellation is not reported as success");check(!canceled.exists(),"Canceled output unpublished");clean(dir,"canceled");
  File callbackFailure=new File(dir,"callback-failure");try{RangeDownloader.download(plan,callbackFailure,(done,total)->{if(done>0)throw new IOException("Callback stopped transfer");});throw new AssertionError("Callback failure published bytes");}catch(IOException expectedFailure){assertions++;}check(!callbackFailure.exists(),"Callback failure unpublished");clean(dir,"callback-failure");
  File lateCancel=new File(dir,"late-cancel");try{RangeDownloader.download(plan,lateCancel,(done,total)->{if(done==total)Thread.currentThread().interrupt();});throw new AssertionError("Late cancellation published bytes");}catch(IOException|InterruptedException expectedFailure){assertions++;}finally{Thread.interrupted();}check(!lateCancel.exists(),"Cancellation at final progress remains unpublished");clean(dir,"late-cancel");
  File foreign=new File(dir,"foreign-output");AtomicBoolean inserted=new AtomicBoolean();byte[] sentinel="unowned destination".getBytes(java.nio.charset.StandardCharsets.UTF_8);
  try{RangeDownloader.download(plan,foreign,(done,total)->{if(done==total&&inserted.compareAndSet(false,true))Files.write(foreign.toPath(),sentinel);});throw new AssertionError("Foreign destination overwritten");}catch(IOException expectedFailure){assertions++;}check(Arrays.equals(Files.readAllBytes(foreign.toPath()),sentinel),"Unowned output survives failed publication");foreign.delete();clean(dir,"foreign-output");
  File occupied=new File(dir,"occupied");Files.write(occupied.toPath(),sentinel);try{RangeDownloader.download(plan,occupied,null);throw new AssertionError("Existing output accepted");}catch(IOException expectedFailure){assertions++;}check(Arrays.equals(Files.readAllBytes(occupied.toPath()),sentinel),"Existing output remains intact");occupied.delete();
  File claimed=new File(dir,"claimed"),claimedAssembly=new File(claimed.getPath()+".assemble");Files.write(claimedAssembly.toPath(),sentinel);try{RangeDownloader.download(plan,claimed,null);throw new AssertionError("Existing assembly accepted");}catch(IOException expectedFailure){assertions++;}check(Arrays.equals(Files.readAllBytes(claimedAssembly.toPath()),sentinel),"Unowned assembly remains intact");claimedAssembly.delete();clean(dir,"claimed");
  String report="{\"assertions\":"+assertions+",\"parallelMs\":"+parallelMs+",\"sequentialMs\":"+sequentialMs+",\"speedup\":"+(double)sequentialMs/parallelMs+",\"sha256\":\""+expected+"\"}";System.out.println(report);
 }
}
