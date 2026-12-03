import android.app.UiAutomation;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.graphics.Rect;
import android.util.Xml;
import android.view.accessibility.AccessibilityNodeInfo;
import java.io.FileOutputStream;
import java.lang.reflect.Method;
import org.xmlpull.v1.XmlSerializer;

/** Shell-only QA snapshot: unlike CLI dump, does not wait for a moving UI to idle. */
public final class PlayerUiSnapshot {
    private static String string(CharSequence value){return value==null?"":value.toString();}
    private static void node(XmlSerializer xml,AccessibilityNodeInfo node)throws Exception{
        xml.startTag(null,"node");xml.attribute(null,"text",string(node.getText()));xml.attribute(null,"content-desc",string(node.getContentDescription()));
        xml.attribute(null,"resource-id",string(node.getViewIdResourceName()));xml.attribute(null,"class",string(node.getClassName()));
        xml.attribute(null,"enabled",String.valueOf(node.isEnabled()));xml.attribute(null,"clickable",String.valueOf(node.isClickable()));xml.attribute(null,"scrollable",String.valueOf(node.isScrollable()));
        Rect bounds=new Rect();node.getBoundsInScreen(bounds);xml.attribute(null,"bounds","["+bounds.left+","+bounds.top+"]["+bounds.right+","+bounds.bottom+"]");
        for(int i=0;i<node.getChildCount();i++){AccessibilityNodeInfo child=node.getChild(i);if(child!=null){try{node(xml,child);}finally{child.recycle();}}}xml.endTag(null,"node");
    }
    public static void main(String[] args)throws Exception{
        Class<?> wrapper=Class.forName("com.android.uiautomator.core.UiAutomationShellWrapper");
        java.lang.reflect.Constructor<?> constructor=wrapper.getDeclaredConstructor();constructor.setAccessible(true);Object shell=constructor.newInstance();
        Method connect=wrapper.getDeclaredMethod("connect"),disconnect=wrapper.getDeclaredMethod("disconnect"),get=wrapper.getDeclaredMethod("getUiAutomation");
        connect.setAccessible(true);disconnect.setAccessible(true);get.setAccessible(true);connect.invoke(shell);
        try{UiAutomation automation=(UiAutomation)get.invoke(shell);AccessibilityServiceInfo info=automation.getServiceInfo();info.flags|=AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS;automation.setServiceInfo(info);
            AccessibilityNodeInfo root=null;for(int i=0;i<20&&root==null;i++){root=automation.getRootInActiveWindow();if(root==null)Thread.sleep(100);}
            if(root==null)throw new IllegalStateException("No active accessibility root");
            try(FileOutputStream file=new FileOutputStream(args[0])){XmlSerializer xml=Xml.newSerializer();xml.setOutput(file,"UTF-8");xml.startDocument("UTF-8",true);xml.startTag(null,"hierarchy");node(xml,root);xml.endTag(null,"hierarchy");xml.endDocument();}finally{root.recycle();}
        }finally{disconnect.invoke(shell);}
    }
}
