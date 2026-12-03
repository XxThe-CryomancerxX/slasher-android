package com.slasher.app;
import java.io.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;
/** SQLite/storage failures must not turn an uncommitted interval into progress. */
public class ResumeCheckpointTest {
 @Rule public TemporaryFolder folder=new TemporaryFolder();
 @Test public void uncheckedPersistenceFailureDoesNotAcknowledgeBytes()throws Exception{class Storage implements ResumeCheckpoint.Store {byte[] saved;boolean fail;public byte[] read(){return saved;}public void write(byte[] value){if(fail)throw new IllegalStateException("Storage transaction failed");saved=value;}public void delete(){saved=null;}}
  Storage storage=new Storage();File file=new File(folder.getRoot(),"owned.part");ResumeCheckpoint checkpoint=new ResumeCheckpoint(storage,"owned-job");checkpoint.prepare(file,"source","format","ETag","\"v1\"",2048);try(RandomAccessFile out=new RandomAccessFile(file,"rw")){out.write(new byte[1024]);out.getFD().sync();}storage.fail=true;try{checkpoint.acknowledge(file,0,1023,ResumeCheckpoint.hash(file,0,1024));fail("Failed storage cannot acknowledge bytes");}catch(IOException|IllegalStateException expected){}assertEquals(0,checkpoint.completedBytes());assertEquals(0,new ResumeCheckpoint(storage,"owned-job").completedBytes());
 }
}
