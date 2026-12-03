import android.app.UiAutomation;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.Xml;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.StringWriter;
import java.lang.reflect.Method;
import org.json.JSONObject;
import org.json.JSONArray;
import org.xmlpull.v1.XmlSerializer;

/** Persistent shell-only accessibility observer, avoiding emulator process churn. */
public final class RedesignSession {
    private static String str(CharSequence value){return value==null?"":value.toString();}
    private static void node(XmlSerializer xml,AccessibilityNodeInfo node)throws Exception{
        xml.startTag(null,"node");xml.attribute(null,"text",str(node.getText()));xml.attribute(null,"content-desc",str(node.getContentDescription()));xml.attribute(null,"resource-id",str(node.getViewIdResourceName()));xml.attribute(null,"class",str(node.getClassName()));
        xml.attribute(null,"enabled",String.valueOf(node.isEnabled()));xml.attribute(null,"clickable",String.valueOf(node.isClickable()));xml.attribute(null,"scrollable",String.valueOf(node.isScrollable()));xml.attribute(null,"selected",String.valueOf(node.isSelected()));
        Rect b=new Rect();node.getBoundsInScreen(b);xml.attribute(null,"bounds","["+b.left+","+b.top+"]["+b.right+","+b.bottom+"]");
        for(int i=0;i<node.getChildCount();i++){AccessibilityNodeInfo child=node.getChild(i);if(child!=null){try{node(xml,child);}finally{child.recycle();}}}xml.endTag(null,"node");
    }
    private static void event(UiAutomation a,long down,long at,int action,float x,float y){MotionEvent e=MotionEvent.obtain(down,at,action,x,y,0);e.setSource(InputDevice.SOURCE_TOUCHSCREEN);try{a.injectInputEvent(e,true);}finally{e.recycle();}}
    public static void main(String[] args)throws Exception{
        Class<?> type=Class.forName("com.android.uiautomator.core.UiAutomationShellWrapper");java.lang.reflect.Constructor<?> ctor=type.getDeclaredConstructor();ctor.setAccessible(true);Object shell=ctor.newInstance();
        Method connect=type.getDeclaredMethod("connect"),get=type.getDeclaredMethod("getUiAutomation"),disconnect=type.getDeclaredMethod("disconnect");connect.setAccessible(true);get.setAccessible(true);disconnect.setAccessible(true);connect.invoke(shell);
        try{UiAutomation a=(UiAutomation)get.invoke(shell);AccessibilityServiceInfo info=a.getServiceInfo();info.flags|=AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS;a.setServiceInfo(info);BufferedReader input=new BufferedReader(new InputStreamReader(System.in));
            for(String line;(line=input.readLine())!=null;){JSONObject out=new JSONObject();try{JSONObject request=new JSONObject(line);String action=request.getString("action");
                if("tap".equals(action)){long now=SystemClock.uptimeMillis();float x=(float)request.getDouble("x"),y=(float)request.getDouble("y");event(a,now,now,0,x,y);event(a,now,SystemClock.uptimeMillis(),1,x,y);}
                else if("sample".equals(action)){long start=SystemClock.uptimeMillis(),duration=request.getLong("duration");JSONArray frames=new JSONArray();while(SystemClock.uptimeMillis()-start<duration){AccessibilityNodeInfo root=a.getRootInActiveWindow();JSONObject frame=new JSONObject();frame.put("elapsedMs",SystemClock.uptimeMillis()-start);JSONArray rows=new JSONArray();if(root!=null){try{RedesignMotionProbe.visit(root,rows);}finally{root.recycle();}}frame.put("rows",rows);frames.put(frame);SystemClock.sleep(25);}out.put("frames",frames);}
                else if("snapshot".equals(action)||"progress".equals(action)){AccessibilityNodeInfo root=a.getRootInActiveWindow();if(root==null)throw new IllegalStateException("No active accessibility root");try{
                    if("snapshot".equals(action)){StringWriter s=new StringWriter();XmlSerializer xml=Xml.newSerializer();xml.setOutput(s);xml.startTag(null,"hierarchy");node(xml,root);xml.endTag(null,"hierarchy");xml.flush();out.put("xml",s.toString());}
                    else{java.util.List<AccessibilityNodeInfo> matches=root.findAccessibilityNodeInfosByViewId("com.slasher.app:id/player_seek");if(matches.isEmpty())throw new IllegalStateException("No seek");Bundle values=new Bundle();values.putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE,(float)request.getDouble("value"));if(!matches.get(0).performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.getId(),values))throw new IllegalStateException("Seek rejected");for(AccessibilityNodeInfo n:matches)n.recycle();}
                }finally{root.recycle();}}
                else throw new IllegalArgumentException(action);out.put("ok",true);
            }catch(Exception error){out.put("error",error.toString());}System.out.println("SLASHERQA:"+out.toString());System.out.flush();}
        }finally{disconnect.invoke(shell);}
    }
}
