package com.slasher.app;
import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.Bundle;
import android.view.KeyEvent;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.File;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import org.json.*;
import org.junit.*;
import static org.junit.Assert.*;
/** Native hub bridge, real Android document picker and retained grants. */
public class OutputFolderBridgeTest {
 PlaybackTestRig rig;MainActivity activity;Object bridge;String root;Uri published;
 @Before public void setup()throws Exception{rig=new PlaybackTestRig();rig.profile("folder-bridge");rig.activity.onActivity(a->{activity=a;bridge=a.new Bridge();});new OutputStorage(rig.context).useDefault();}
 @After public void close()throws Exception{if(published!=null)rig.context.getContentResolver().delete(published,null,null);new OutputStorage(rig.context).useDefault();if(root!=null){Bundle args=new Bundle();args.putString("root",root);fixture("fixtureReset",args);}rig.close();}
 private Bundle fixture(String action,Bundle args){return rig.context.getContentResolver().call(Uri.parse("content://com.slasher.app.test.storage.control"),action,null,args);}
 private void invoke(String name,Class<?>[] types,Object...args)throws Exception{try{bridge.getClass().getMethod(name,types).invoke(bridge,args);}catch(NoSuchMethodException missing){throw new AssertionError("Native output action is missing: "+name,missing);}}
 @Test public void realFolderPickerCancelKeepsPreviousDestination()throws Exception{invoke("chooseOutputFolder",new Class[]{});PlaybackTestRig.until(()->{android.view.accessibility.AccessibilityNodeInfo active=InstrumentationRegistry.getInstrumentation().getUiAutomation().getRootInActiveWindow();if(active!=null&&active.getPackageName()!=null&&active.getPackageName().toString().contains("documentsui"))return true;for(android.view.accessibility.AccessibilityWindowInfo window:InstrumentationRegistry.getInstrumentation().getUiAutomation().getWindows()){android.view.accessibility.AccessibilityNodeInfo node=window.getRoot();if(node!=null&&node.getPackageName()!=null&&node.getPackageName().toString().contains("documentsui"))return true;}return false;},"real Android folder picker");InstrumentationRegistry.getInstrumentation().getUiAutomation().performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK);assertEquals("mediaStore",new OutputStorage(rig.context).state().getString("kind"));}
 @Test public void nativeResultKeepsAuthorizedFolderGrant()throws Exception{Bundle answer=fixture("fixtureCreate",new Bundle());root=answer.getString("root");Uri uri=Uri.parse(answer.getString("uri"));Intent result=new Intent().setData(uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);PlaybackTestRig.main(()->activity.onActivityResult(14,Activity.RESULT_OK,result));PlaybackTestRig.until(()->"documentTree".equals(new OutputStorage(rig.context).state().optString("kind")),"persisted selected folder");assertTrue(new OutputStorage(rig.context).state().optBoolean("available"));assertEquals(uri,new OutputStorage(rig.context).destination("owned.mp3","audio/mpeg").grantUri);}
 @Test public void libraryExportBridgeCreatesCopy()throws Exception{File original=rig.fixture();Uri uri=rig.uri(original);new DownloadRepository(rig.context).addImport(uri);String key=new MediaFileStore(rig.context).index(uri).getString("trackKey");invoke("exportCopy",new Class[]{String.class},uri.toString());PlaybackTestRig.until(()->{JSONObject variant=new MediaFileStore(rig.context).preferred(key);return variant!=null&&"media".equals(Uri.parse(variant.optString("uri")).getAuthority());},"exported library copy");published=Uri.parse(new MediaFileStore(rig.context).preferred(key).getString("uri"));assertTrue(original.isFile());}
}
