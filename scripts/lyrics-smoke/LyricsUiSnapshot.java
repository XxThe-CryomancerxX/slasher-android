import android.app.UiAutomation;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.graphics.Rect;
import android.os.Bundle;
import android.util.Xml;
import android.view.accessibility.AccessibilityNodeInfo;
import java.io.FileOutputStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.xmlpull.v1.XmlSerializer;

/** Shell-only QA: observes real lyric selection or uses the editor's accessibility text action. */
public final class LyricsUiSnapshot {
    private static String string(CharSequence value){return value==null?"":value.toString();}
    private static void node(XmlSerializer xml,AccessibilityNodeInfo node)throws Exception{
        xml.startTag(null,"node");xml.attribute(null,"text",string(node.getText()));xml.attribute(null,"content-desc",string(node.getContentDescription()));
        xml.attribute(null,"resource-id",string(node.getViewIdResourceName()));xml.attribute(null,"class",string(node.getClassName()));
        xml.attribute(null,"enabled",String.valueOf(node.isEnabled()));xml.attribute(null,"clickable",String.valueOf(node.isClickable()));xml.attribute(null,"scrollable",String.valueOf(node.isScrollable()));
        xml.attribute(null,"selected",String.valueOf(node.isSelected()));xml.attribute(null,"focused",String.valueOf(node.isFocused()));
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
            try{
                if(args.length==3&&"--set-progress".equals(args[0])){
                    java.util.List<AccessibilityNodeInfo> matches=root.findAccessibilityNodeInfosByViewId(args[1]);
                    if(matches.isEmpty())throw new IllegalStateException("Seek control not visible: "+args[1]);
                    Bundle values=new Bundle();values.putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE,Float.parseFloat(args[2]));
                    if(!matches.get(0).performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.getId(),values))throw new IllegalStateException("Seek control rejected progress action");
                    for(AccessibilityNodeInfo match:matches)match.recycle();
                }else if(args.length==3&&"--set-text".equals(args[0])){
                    java.util.List<AccessibilityNodeInfo> matches=root.findAccessibilityNodeInfosByViewId(args[1]);
                    if(matches.isEmpty())throw new IllegalStateException("Editor not visible: "+args[1]);
                    Bundle values=new Bundle();values.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,new String(Base64.getDecoder().decode(args[2]),StandardCharsets.UTF_8));
                    if(!matches.get(0).performAction(AccessibilityNodeInfo.ACTION_SET_TEXT,values))throw new IllegalStateException("Editor rejected text action");
                    for(AccessibilityNodeInfo match:matches)match.recycle();
                }else try(FileOutputStream file=new FileOutputStream(args[0])){XmlSerializer xml=Xml.newSerializer();xml.setOutput(file,"UTF-8");xml.startDocument("UTF-8",true);xml.startTag(null,"hierarchy");node(xml,root);xml.endTag(null,"hierarchy");xml.endDocument();}
            }finally{root.recycle();}
        }finally{disconnect.invoke(shell);}
    }
}
