import android.app.UiAutomation;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.graphics.Rect;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityNodeInfo;
import java.io.FileOutputStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import org.json.JSONArray;
import org.json.JSONObject;

/** Shell-only observer. Samples real accessibility bounds; no app test hooks. */
public final class RedesignMotionProbe {
    static void visit(AccessibilityNodeInfo node, JSONArray rows)throws Exception{
        if("com.slasher.app:id/lyrics_line".equals(node.getViewIdResourceName())){
            Rect b=new Rect();node.getBoundsInScreen(b);JSONObject row=new JSONObject();
            row.put("text",String.valueOf(node.getText()));row.put("description",String.valueOf(node.getContentDescription()));
            row.put("selected",node.isSelected());row.put("bounds",new JSONArray(new int[]{b.left,b.top,b.right,b.bottom}));rows.put(row);
        }
        for(int i=0;i<node.getChildCount();i++){AccessibilityNodeInfo child=node.getChild(i);if(child!=null){try{visit(child,rows);}finally{child.recycle();}}}
    }
    public static void main(String[] args)throws Exception{
        Class<?> type=Class.forName("com.android.uiautomator.core.UiAutomationShellWrapper");
        java.lang.reflect.Constructor<?> ctor=type.getDeclaredConstructor();ctor.setAccessible(true);Object shell=ctor.newInstance();
        Method connect=type.getDeclaredMethod("connect"),get=type.getDeclaredMethod("getUiAutomation"),disconnect=type.getDeclaredMethod("disconnect");
        connect.setAccessible(true);get.setAccessible(true);disconnect.setAccessible(true);connect.invoke(shell);
        try{
            UiAutomation automation=(UiAutomation)get.invoke(shell);AccessibilityServiceInfo info=automation.getServiceInfo();info.flags|=AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS;automation.setServiceInfo(info);
            long start=SystemClock.uptimeMillis(),duration=Long.parseLong(args[1]);JSONArray frames=new JSONArray();
            while(SystemClock.uptimeMillis()-start<duration){
                AccessibilityNodeInfo root=automation.getRootInActiveWindow();JSONObject frame=new JSONObject();frame.put("elapsedMs",SystemClock.uptimeMillis()-start);JSONArray rows=new JSONArray();
                if(root!=null){try{visit(root,rows);}finally{root.recycle();}}frame.put("rows",rows);frames.put(frame);SystemClock.sleep(25);
            }
            try(FileOutputStream out=new FileOutputStream(args[0])){out.write(frames.toString().getBytes(StandardCharsets.UTF_8));}
        }finally{disconnect.invoke(shell);}
    }
}
