package app.inairos.toolkit;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.HorizontalScrollView;
import android.widget.ScrollView;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;

/** App-page navigation only. It never routes Pod hosts, changes displays or reads editor text. */
final class ToolkitNavigation {
    private ToolkitNavigation() {}
    static Class<? extends Activity> parentFor(Class<?> type) {
        if(type==SettingsHubActivity.class||type==ButtonRemappingActivity.class
                ||type==GestureModesActivity.class||type==BatteryBackgroundActivity.class  // The main Custom gestures page
                ||type==WidgetDeckSettingsActivity.class||type==UpdateActivity.class)return MainActivity.class;
        if(type==SketchpadSettingsActivity.class||type==UtilitiesSettingsActivity.class||type==QrCardSettingsActivity.class||type==AndroidWidgetSettingsActivity.class
                ||type==MediaControlsSettingsActivity.class)return WidgetDeckSettingsActivity.class;
        if(type==TvRemoteSetupActivity.class||type==AdbDevicesActivity.class)return MediaControlsSettingsActivity.class;
        if(type==Ai3dAppsActivity.class||type==WindowLayoutAppsActivity.class||type==WindowPositionAppsActivity.class
                ||type==BackupRestoreActivity.class||type==PerAppAutomationsActivity.class)return SettingsHubActivity.class;
        // Guides and Gesture settings (CustomGesturesActivity) open from the Custom gestures page (GestureModesActivity).
        if(type==GuideActivity.class||type==CustomGesturesActivity.class)return GestureModesActivity.class;
        if(type==VoiceCommandsActivity.class)return ButtonRemappingActivity.class;
        return null;
    }
    static Intent parentIntent(Activity host) {
        Class<? extends Activity> parent=parentFor(host.getClass());
        if(parent==null)return null;
        return new Intent(host,parent);
    }
    private static Map<String,View> scrolls(View root) {
        Map<String,View> found=new LinkedHashMap<>();collect(root,found);return found;
    }
    private static void collect(View view,Map<String,View> found) {
        if(view==null||view.getVisibility()!=View.VISIBLE||found.size()>=8)return;
        if(view instanceof ScrollView||view instanceof HorizontalScrollView){
            Object tag=view.getTag();String key=tag instanceof String s&&s.length()<100?"tag:"+s:"scroll:"+found.size();
            found.putIfAbsent(key,view);return; // Never inspect row labels, form fields or passwords.
        }
        if(view instanceof ViewGroup group)for(int i=0;i<group.getChildCount();i++)collect(group.getChildAt(i),found);
    }
    static Bundle captureScroll(View root) {
        Bundle state=new Bundle();ArrayList<String> keys=new ArrayList<>();ArrayList<Integer> xs=new ArrayList<>(),ys=new ArrayList<>();
        for(var entry:scrolls(root).entrySet()){
            keys.add(entry.getKey());xs.add(entry.getValue().getScrollX());ys.add(entry.getValue().getScrollY());
        }
        state.putStringArrayList("keys",keys);state.putIntegerArrayList("x",xs);state.putIntegerArrayList("y",ys);return state;
    }
    static boolean restoreScroll(View root,Bundle state) {
        if(state==null)return true;
        ArrayList<String> keys=state.getStringArrayList("keys");ArrayList<Integer> xs=state.getIntegerArrayList("x"),ys=state.getIntegerArrayList("y");
        if(keys==null||xs==null||ys==null||keys.size()!=xs.size()||keys.size()!=ys.size()||keys.size()>8)return true;
        Map<String,View> found=scrolls(root);boolean complete=true;
        for(int i=0;i<keys.size();i++){
            if(xs.get(i)==null||ys.get(i)==null)continue;
            View view=found.get(keys.get(i));if(view==null){complete=false;continue;}
            int x=Math.max(0,xs.get(i)),y=Math.max(0,ys.get(i));view.scrollTo(x,y);
            if(view.getScrollX()!=x||view.getScrollY()!=y)complete=false;
        }
        return complete;
    }
    static boolean closeSelectors(View view){
        if(view==null||view.getVisibility()!=View.VISIBLE)return false;
        boolean closed=false;
        if(view instanceof PodUi.Selector selector&&selector.isOpen()){selector.close();closed=true;}
        if(view instanceof ViewGroup group)for(int i=0;i<group.getChildCount();i++)closed=closeSelectors(group.getChildAt(i))||closed;
        return closed;
    }
}
