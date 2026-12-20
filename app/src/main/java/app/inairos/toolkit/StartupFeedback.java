package app.inairos.toolkit;

import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Display;
import android.view.WindowManager;
import android.widget.Toast;
import rikka.shizuku.Shizuku;

/** Only call in direct response to a user's unavailable gesture/window request. */
final class StartupFeedback {
    private static final Handler MAIN=new Handler(Looper.getMainLooper());
    private static final StartupFeedbackPolicy.Throttle THROTTLE=new StartupFeedbackPolicy.Throttle();
    private static Toast toast;
    private static int toastDisplay=Display.INVALID_DISPLAY;

    /** Does not start services, request permissions, open activities or use popup preferences. */
    static void show(Context context,boolean helperConnected) {
        Context application=context.getApplicationContext();
        Context safeContext=application!=null?application:context;
        int displayId=Display.DEFAULT_DISPLAY;
        try {
            Display display;
            if(Build.VERSION.SDK_INT>=30)display=context.getDisplay();
            else {
                WindowManager windows=context.getSystemService(WindowManager.class);
                display=windows==null?null:windows.getDefaultDisplay();
            }
            if(display!=null&&display.isValid()) {
                displayId=display.getDisplayId();
                safeContext=safeContext.createDisplayContext(display);
            }
        } catch(RuntimeException ignored) {
            // Service contexts need not have a display; a normal application toast is safe.
        }
        Context toastContext=safeContext;
        int requestedDisplay=displayId;
        Runnable action=() -> showOnMain(toastContext,requestedDisplay,helperConnected);
        if(Looper.myLooper()==Looper.getMainLooper())action.run(); else MAIN.post(action);
    }

    private static void showOnMain(Context context,int displayId,boolean helperConnected) {
        StartupFeedbackPolicy.Backend backend=switch(AppPreferences.getPrivilegeMode(context)) {
            case ROOT -> StartupFeedbackPolicy.Backend.ROOT;
            case SHIZUKU -> StartupFeedbackPolicy.Backend.SHIZUKU;
            default -> StartupFeedbackPolicy.Backend.NONE;
        };
        boolean grace=backend==StartupFeedbackPolicy.Backend.SHIZUKU
                &&ShizukuStartFallback.startupGraceRemainingMs(context)>0;
        boolean running=false,authorized=false;
        if(!helperConnected&&!grace&&backend==StartupFeedbackPolicy.Backend.SHIZUKU) {
            try {
                running=Shizuku.pingBinder();
                authorized=running&&Shizuku.checkSelfPermission()==PackageManager.PERMISSION_GRANTED;
            } catch(RuntimeException ignored) { /* Missing binder remains unavailable, never ready. */ }
        }
        String message=StartupFeedbackPolicy.message(backend,helperConnected,grace,running,authorized);
        if(!THROTTLE.allow(displayId+":"+message,SystemClock.uptimeMillis()))return;
        // One standard text Toast/token; changed states replace, rather than queue behind, old text.
        if(toast!=null)toast.cancel();
        if(toast==null||toastDisplay!=displayId) {
            toast=Toast.makeText(context,message,Toast.LENGTH_LONG);
            toastDisplay=displayId;
        } else { toast.setText(message); toast.setDuration(Toast.LENGTH_LONG); }
        toast.show();
    }
}
