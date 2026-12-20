package app.inairos.toolkit;

import android.content.Context;
import android.content.ComponentName;
import android.hardware.display.DisplayManager;
import android.os.Binder;
import android.os.SystemClock;
import android.view.Display;
import java.lang.reflect.Method;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

/** Fixed own-app destination through the selected helper; read-only readiness before launch. */
final class WidgetSetupLauncher {
    private final Context context;
    private final BooleanSupplier healthy;
    private long lastAttempt,lastPodAttempt;
    WidgetSetupLauncher(Context context,BooleanSupplier healthy){this.context=context;this.healthy=healthy;}
    synchronized String action(int action,long request,long deadline){
        if(context==null||request<=0||action<WidgetSetupPolicy.CHECK||action>WidgetSetupPolicy.OPEN_POD_TV)return WidgetSetupPolicy.CANCELLED;
        try{
            if(Binder.getCallingUid()!=context.getPackageManager().getApplicationInfo("app.inairos.toolkit",0).uid)
                return WidgetSetupPolicy.CANCELLED;
        }catch(Exception unavailable){return WidgetSetupPolicy.CANCELLED;}
        long identity=Binder.clearCallingIdentity();
        java.lang.Process launch=null;
        try{
            long now=SystemClock.elapsedRealtime();
            if(!healthy.getAsBoolean()||deadline<=now||deadline-now>WidgetSetupPolicy.TIMEOUT_MS)
                return waiting(request,WidgetSetupPolicy.CANCELLED,!healthy.getAsBoolean()?"helper not healthy":"request expired");
            if(action==WidgetSetupPolicy.OPEN_POD_TV){
                if(deadline-now>WidgetSetupPolicy.POD_TV_TIMEOUT_MS || ExternalDisplayMonitor.isExternalOrMiracastActive(context)
                        || !new PodWidgetWakeState(context).awakeUnlocked())return WidgetSetupPolicy.CANCELLED;
                if(lastPodAttempt==request)return WidgetSetupPolicy.CANCELLED;
                lastPodAttempt=request;
                launch=new ProcessBuilder(WidgetSetupPolicy.podTvCommand(request)).redirectErrorStream(true).start();
                long remaining=deadline-SystemClock.elapsedRealtime();
                if(remaining<=0 || !launch.waitFor(remaining,TimeUnit.MILLISECONDS))return WidgetSetupPolicy.CANCELLED;
                return launch.exitValue()==0?WidgetSetupPolicy.REQUESTED:WidgetSetupPolicy.FAILED;
            }
            if(!ExternalDisplayMonitor.isExternalOrMiracastActive(context))return waiting(request,WidgetSetupPolicy.WAIT,"no external display");
            if(!new PodWidgetWakeState(context).unlocked())return waiting(request,WidgetSetupPolicy.WAIT,"Pod locked or asleep");
            DisplayManager manager=context.getSystemService(DisplayManager.class);
            int focus=LiveDisplayFocus.read();
            Display display=manager==null?null:manager.getDisplay(focus);
            if(display==null||!WidgetSetupPolicy.xrReady(focus,display.getName(),display.getState()==Display.STATE_ON,
                    display.getState()==Display.STATE_OFF))
                return waiting(request,WidgetSetupPolicy.WAIT,"focused display not an INAIR app or Home window (focus="+focus
                        +(display==null?" missing":" "+display.getName()+" state="+display.getState())+")");
            // Unknown task metadata isn't evidence for an already-open editor.
            if(editorVisible(manager,focus))return WidgetSetupPolicy.VISIBLE;
            if(action==WidgetSetupPolicy.CHECK)return WidgetSetupPolicy.READY;
            if(lastAttempt==request)return WidgetSetupPolicy.REQUESTED;
            // Revalidate just before dispatch. Duplicate calls cannot open twice.
            if(!healthy.getAsBoolean()||SystemClock.elapsedRealtime()>=deadline
                    ||!ExternalDisplayMonitor.isExternalOrMiracastActive(context)||LiveDisplayFocus.read()!=focus)
                return WidgetSetupPolicy.CANCELLED;
            lastAttempt=request;
            launch=new ProcessBuilder(WidgetSetupPolicy.command(request)).redirectErrorStream(true).start();
            if(!launch.waitFor(2L,TimeUnit.SECONDS))return WidgetSetupPolicy.FAILED;
            // Exit zero is dispatch only; the Activity confirms its actual XR destination.
            return launch.exitValue()==0?WidgetSetupPolicy.REQUESTED:WidgetSetupPolicy.FAILED;
        }catch(InterruptedException interrupted){Thread.currentThread().interrupt();return WidgetSetupPolicy.CANCELLED;}
        catch(Exception unavailable){return WidgetSetupPolicy.FAILED;}
        finally{if(launch!=null)launch.destroy();Binder.restoreCallingIdentity(identity);}
    }
    /** The reason a request is waiting, logged once per request and reason (no polling of its own). */
    private long loggedRequest;
    private String loggedReason;
    private String waiting(long request,String status,String reason){
        if(request!=loggedRequest||!reason.equals(loggedReason)){
            loggedRequest=request;loggedReason=reason;
            android.util.Log.i("INAIRWidgetSetup","Setup check "+status+": "+reason);
        }
        return status;
    }

    private boolean editorVisible(DisplayManager manager,int focus){
        try{
            Object service=Class.forName("android.app.ActivityTaskManager").getMethod("getService").invoke(null);
            Method query=service.getClass().getMethod("getAllRootTaskInfos");query.setAccessible(true);
            if(!(query.invoke(service) instanceof List<?> tasks))return false;
            for(Object task:tasks){
                Object visible=task.getClass().getField("visible").get(task);
                Object top=task.getClass().getField("topActivity").get(task);
                int id=task.getClass().getField("displayId").getInt(task);
                Display display=manager.getDisplay(id);
                if(id==focus&&Boolean.TRUE.equals(visible)&&top instanceof ComponentName component
                        &&"app.inairos.toolkit".equals(component.getPackageName())
                        &&("app.inairos.toolkit.AndroidWidgetSettingsActivity".equals(component.getClassName())
                            ||"app.inairos.toolkit.WallpaperSettingsActivity".equals(component.getClassName()))
                        &&display!=null&&display.getState()==Display.STATE_ON&&WidgetSetupPolicy.destination(id,display.getName()))return true;
            }
        }catch(Exception unavailable){/* Unknown is never reported as visible. */}
        return false;
    }
}
