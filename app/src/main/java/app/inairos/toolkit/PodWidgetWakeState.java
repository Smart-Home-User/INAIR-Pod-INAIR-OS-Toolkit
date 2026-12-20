package app.inairos.toolkit;

import android.app.KeyguardManager;
import android.content.Context;
import android.os.IBinder;
import android.os.PowerManager;
import android.util.Log;
import android.view.Display;

import org.lsposed.hiddenapibypass.HiddenApiBypass;

import java.lang.reflect.Method;
import java.lang.reflect.Field;
import java.lang.reflect.Executable;

/** Read-only primary-display query; does not depend on display callback cache invalidation. */
final class PodWidgetWakeState implements PodWidgetWakeMonitor.State {
    static final int DISPLAY_MISSING = -1;
    private final Context context;
    private IBinder binder;
    private Object service;
    private Method getDisplayInfo;
    private Field displayState;
    private boolean unsupported, reportedReader;

    PodWidgetWakeState(Context context) { this.context = context; }

    boolean awake(){
        int pod=podState();
        return interactive()&&(pod==Display.STATE_ON||pod==Display.STATE_VR||pod==Display.STATE_UNKNOWN);
    }
    boolean awakeUnlocked(){return awake()&&unlocked();}

    /** Fresh, read-only output inventory for a bounded recovery; null is not an unplug. */
    Boolean externalConnected(){
        if(podState()==DISPLAY_MISSING||unsupported||service==null||getDisplayInfo==null)return null;
        try{
            int[] ids=(int[])HiddenApiBypass.invoke(Class.forName("android.hardware.display.IDisplayManager"),service,"getDisplayIds",true);
            if(ids==null)return null;
            Field type=null,flags=null,name=null;
            for(Field field:HiddenApiBypass.getInstanceFields(Class.forName("android.view.DisplayInfo"))){
                switch(field.getName()){
                    case "type":type=field;break;
                    case "flags":flags=field;break;
                    case "name":name=field;break;
                }
            }
            if(type==null||flags==null||name==null)return null;
            type.setAccessible(true);flags.setAccessible(true);name.setAccessible(true);
            boolean primary=false;
            for(int id:ids){
                Object info=getDisplayInfo.invoke(service,id);if(info==null)return null;
                if(id==Display.DEFAULT_DISPLAY){primary=true;continue;}
                String label=String.valueOf(name.get(info)).toLowerCase(java.util.Locale.ROOT);
                int kind=type.getInt(info);
                // Display types HDMI=2, Wi-Fi=3, Virtual=5 are identities, not display IDs.
                // A connected but OFF output still forbids a Pod handoff.
                if(kind!=5&&!label.contains("vitual_display")&&!label.contains("virtual_display")
                        &&(kind==2||kind==3||(flags.getInt(info)&Display.FLAG_PRESENTATION)!=0))return true;
            }
            return primary?false:null;
        }catch(ReflectiveOperationException|RuntimeException unavailable){return null;}
    }

    @Override public int podState() {
        if (unsupported) return Display.STATE_UNKNOWN;
        try {
            if (binder == null || !binder.isBinderAlive()) {
                // Query display 0 directly, not DisplayManagerGlobal's cached DisplayInfo.
                // No global cache, density, power or display setting is changed.
                binder = (IBinder) HiddenApiBypass.invoke(Class.forName("android.os.ServiceManager"),
                        null, "getService", "display");
                if (binder == null) return DISPLAY_MISSING;
                service = HiddenApiBypass.invoke(Class.forName("android.hardware.display.IDisplayManager$Stub"),
                        null, "asInterface", binder);
                if (service == null) { binder = null; return DISPLAY_MISSING; }
                Class<?> type = Class.forName("android.hardware.display.IDisplayManager");
                for (Executable member : HiddenApiBypass.getDeclaredMethods(type)) {
                    if (member instanceof Method method && "getDisplayInfo".equals(method.getName())
                            && java.util.Arrays.equals(method.getParameterTypes(), new Class<?>[]{int.class})) {
                        getDisplayInfo = method; getDisplayInfo.setAccessible(true); break;
                    }
                }
                if (getDisplayInfo == null) throw new NoSuchMethodException("getDisplayInfo");
                for (Field field : HiddenApiBypass.getInstanceFields(Class.forName("android.view.DisplayInfo"))) {
                    if ("state".equals(field.getName()) && field.getType() == int.class) {
                        displayState = field; displayState.setAccessible(true); break;
                    }
                }
                if (displayState == null) throw new NoSuchFieldException("state");
            }
            Object info = getDisplayInfo.invoke(service, Display.DEFAULT_DISPLAY);
            if (info == null) return DISPLAY_MISSING;
            int value = displayState.getInt(info);
            if (!reportedReader) {
                reportedReader = true;
                Log.i("INAIRWidgetWake", "Fresh primary Pod display-state reader available");
            }
            return value;
        } catch (ClassNotFoundException | NoSuchMethodException | NoSuchFieldException
                | IllegalAccessException | SecurityException unavailable) {
            unsupported = true;
            Log.w("INAIRWidgetWake", "Fresh Pod display API unavailable; reconciling system power edges");
            return Display.STATE_UNKNOWN;
        } catch (ReflectiveOperationException | RuntimeException unavailable) {
            binder = null; service = null; getDisplayInfo = null; displayState = null;
            return DISPLAY_MISSING; // Failed query is not evidence that the Pod woke.
        }
    }

    @Override public boolean interactive() {
        try {
            PowerManager power = context.getSystemService(PowerManager.class);
            return power != null && power.isInteractive();
        } catch (RuntimeException unavailable) { return false; }
    }

    @Override public boolean unlocked() {
        try {
            KeyguardManager keyguard = context.getSystemService(KeyguardManager.class);
            return keyguard != null && !keyguard.isKeyguardLocked() && !keyguard.isDeviceLocked();
        } catch (RuntimeException unavailable) { return false; }
    }
}
