package app.inairos.toolkit;

import android.content.Context;
import android.content.pm.PackageManager;
import android.os.IBinder;
import android.os.Process;
import android.os.SystemClock;
import android.util.Log;
import android.view.Display;
import org.lsposed.hiddenapibypass.HiddenApiBypass;
import java.lang.reflect.Executable;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Arrays;

/** Main-thread-owned power activity reporting for genuine widget input, never an idle heartbeat. */
final class PodWidgetUserActivity implements AutoCloseable {
    interface Clock {long now();}
    interface Backend {boolean awake();void report(long now)throws Exception;default void close(){}}
    private final Clock clock;
    private final Backend backend;
    private final boolean helper;
    private final WidgetActivityPolicy policy=new WidgetActivityPolicy();
    private boolean closed,reported;
    private String lastFailure="";
    PodWidgetUserActivity(Context context){this(SystemClock::uptimeMillis,new NativePower(context),Process.myUid());}
    PodWidgetUserActivity(Clock clock,Backend backend,int uid){this.clock=clock;this.backend=backend;helper=WidgetActivityPolicy.helperUid(uid);}
    boolean report(boolean eligible){
        if(closed||!helper||!eligible)return false;
        long now=clock.now();if(!policy.allow(now))return false;policy.attempted(now);
        try{
            // A late held-touch/key callback must not wake a manually sleeping Pod.
            if(!backend.awake())return false;
            backend.report(now);
            if(!reported){reported=true;Log.i("INAIRWidgetActivity","Widget activity refresh sent through native power service");}
            lastFailure="";return true;
        }catch(Exception failure){
            Throwable cause=failure instanceof InvocationTargetException&&failure.getCause()!=null?failure.getCause():failure;
            String category=cause.getClass().getSimpleName();
            if(!category.equals(lastFailure)){lastFailure=category;Log.w("INAIRWidgetActivity","Widget activity refresh unavailable: "+category);}
            return false;
        }
    }
    @Override public void close(){if(closed)return;closed=true;backend.close();}

    private static final class NativePower implements Backend {
        private final PodWidgetWakeState state;
        private final boolean permitted;
        private IBinder binder;
        private Object service;
        private Method activity;
        private boolean withDisplay,unsupported;
        NativePower(Context context){
            state=new PodWidgetWakeState(context);
            boolean allowed=false;
            try{allowed=context!=null&&(context.checkPermission("android.permission.DEVICE_POWER",Process.myPid(),Process.myUid())==PackageManager.PERMISSION_GRANTED
                    ||context.checkPermission("android.permission.USER_ACTIVITY",Process.myPid(),Process.myUid())==PackageManager.PERMISSION_GRANTED);
            }catch(RuntimeException unavailable){}permitted=allowed;
        }
        public boolean awake(){return state.interactive()&&state.podState()==Display.STATE_ON;}
        public void report(long now)throws Exception{
            // The native void method can silently ignore unprivileged callers.
            if(!permitted)throw new SecurityException("Native power activity permission unavailable");
            if(unsupported)throw new NoSuchMethodException("Native power activity API unavailable");
            if(binder==null||!binder.isBinderAlive()||service==null||activity==null){
                close();
                binder=(IBinder)HiddenApiBypass.invoke(Class.forName("android.os.ServiceManager"),null,"getService","power");
                if(binder==null)throw new IllegalStateException("Power service unavailable");
                service=HiddenApiBypass.invoke(Class.forName("android.os.IPowerManager$Stub"),null,"asInterface",binder);
                if(service==null)throw new IllegalStateException("Power service unavailable");
                Method legacy=null;
                for(Executable member:HiddenApiBypass.getDeclaredMethods(Class.forName("android.os.IPowerManager"))){
                    if(!(member instanceof Method method)||!"userActivity".equals(method.getName()))continue;
                    if(Arrays.equals(method.getParameterTypes(),new Class<?>[]{int.class,long.class,int.class,int.class})){
                        activity=method;withDisplay=true;break;
                    }
                    if(Arrays.equals(method.getParameterTypes(),new Class<?>[]{long.class,int.class,int.class}))legacy=method;
                }
                if(activity==null){activity=legacy;withDisplay=false;}
                if(activity==null){unsupported=true;throw new NoSuchMethodException("userActivity");}
                activity.setAccessible(true);
            }
            // USER_ACTIVITY_EVENT_OTHER (0), flags 0. Uses the primary Pod display,
            // never wakeUp/goToSleep, a display-mode mutation, or a fabricated input event.
            try{if(withDisplay)activity.invoke(service,Display.DEFAULT_DISPLAY,now,0,0);
                else activity.invoke(service,now,0,0);
            }catch(ReflectiveOperationException failure){close();throw failure;}
        }
        public void close(){binder=null;service=null;activity=null;}
    }
}
