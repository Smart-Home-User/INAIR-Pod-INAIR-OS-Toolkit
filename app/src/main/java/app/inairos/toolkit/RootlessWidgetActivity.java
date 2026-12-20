package app.inairos.toolkit;

import android.app.Activity;
import android.hardware.display.DisplayManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Display;
import android.view.KeyEvent;
import java.lang.ref.WeakReference;

/** Ordinary startup status host. No PrivilegeBridge or raw input ownership. */
@androidx.annotation.RequiresApi(34) // Both the boot entry and this host reject older Android versions.
public final class RootlessWidgetActivity extends Activity implements DisplayManager.DisplayListener,WidgetStartupHandoff.Host {
    private static WeakReference<RootlessWidgetActivity> visible=new WeakReference<>(null);
    private android.view.View startupContent;
    private WidgetStartupWaitingView waiting;
    private DisplayManager displays;
    private boolean active,touching,closing;
    private WidgetStartupProgress lastProgress;
    private long progressBeganElapsed;
    private int heldVolumeKeys;
    private boolean handoffAttempted,handoffPending;
    /** An opening cancelled only because this screen lost focus (a notification pop-up, say) gets one more try
     *  if the screen gets focus back within {@link #FOCUS_RETRY_MS}. */
    static final long FOCUS_RETRY_MS=10_000L;
    private boolean cancellingForFocus,focusRetryUsed,focusRetryWaiting;
    private final Runnable focusRetryEnded=()->{
        if(!focusRetryWaiting)return;
        focusRetryWaiting=false;handoffAttempted=true;
        Log.i("INAIRWidgetStartup","Standard widget retry window ended without focus");
        refreshProgress();
    };
    private int startupBoot;
    private long startupRevision;
    private int lastTimingState=-1;
    private boolean firstDrawReported;
    private final android.view.ViewTreeObserver.OnDrawListener firstDraw=()->{
        if(!firstDrawReported){firstDrawReported=true;
            if(BuildConfig.DIAGNOSTICS)Log.i("INAIRWidgetStartup","Standard timing first_draw_elapsed_ms="+android.os.SystemClock.elapsedRealtime());}
    };
    private final Handler main=new Handler(Looper.getMainLooper());
    private final Runnable waitFeedback=()->{if(active&&!closing)refreshProgress();};
    static void closeIfVisible(){RootlessWidgetActivity a=visible.get();if(a!=null)a.runOnUiThread(a::finish);}
    static void helperReady(){RootlessWidgetActivity a=visible.get();if(a!=null)a.runOnUiThread(()->{
        if(visible.get()==a&&a.active&&!a.closing)a.tryHandoff();
    });}
    static void progressChanged(){RootlessWidgetActivity a=visible.get();if(a!=null)a.runOnUiThread(()->{
        // Evaluate current state at delivery, never replay an old backend's success.
        if(visible.get()==a&&a.active&&!a.closing)a.refreshProgress();
    });}
    private void refreshProgress(){
        if(waiting==null||closing)return;
        WidgetStartupProgress progress=ControlOverlayService.widgetStartupProgress(this);
        if(!progress.attention){
            if(handoffPending||focusRetryWaiting)progress=WidgetStartupProgress.OPENING;
            else if(handoffAttempted)progress=WidgetStartupProgress.OPEN_FAILED;
        }
        long now=android.os.SystemClock.elapsedRealtime();
        if(progress!=lastProgress){lastProgress=progress;progressBeganElapsed=now;main.removeCallbacks(waitFeedback);}
        if(active&&progress.afterWait()!=progress){
            long remaining=60_000L-(now-progressBeganElapsed);
            main.removeCallbacks(waitFeedback);
            if(remaining>0)main.postDelayed(waitFeedback,remaining);
            else progress=progress.afterWait();
        }
        waiting.setProgress(progress,AppPreferences.getPrivilegeMode(this)==AppPreferences.PrivilegeMode.ROOT);
    }
    private void tryHandoff(){
        refreshProgress();
        boolean eligible=eligible();
        if(BuildConfig.DIAGNOSTICS&&!handoffAttempted){
            int state=(active?1:0)|(hasWindowFocus()?2:0)|(touching?4:0)|(heldVolumeKeys!=0?8:0)|(eligible?16:0);
            if(state!=lastTimingState){lastTimingState=state;Log.i("INAIRWidgetStartup","Standard timing eligibility_elapsed_ms="
                    +android.os.SystemClock.elapsedRealtime()+" active="+active+" focus="+hasWindowFocus()
                    +" touch_held="+touching+" volume_held="+(heldVolumeKeys!=0)+" eligible="+eligible);}
        }
        if(eligible&&!handoffAttempted)ControlOverlayService.handoffStandardWidgets(this);
    }
    @Override public boolean eligible(){return active&&!closing&&!isFinishing()&&!isDestroyed()&&hasWindowFocus()&&!touching&&heldVolumeKeys==0
            &&allowed()&&startupBoot==WidgetStartup.boot(this)&&startupRevision==WidgetStartup.revision(this);}
    @Override public int page(){return WidgetPageResumePolicy.page(false,-1,
            AppPreferences.getPreferredHomeWidget(this).id,AppPreferences.getEnabledWidgetPageIds(this));}
    @Override public boolean begin(){if(handoffAttempted||!eligible())return false;
        if(focusRetryWaiting){focusRetryWaiting=false;focusRetryUsed=true;main.removeCallbacks(focusRetryEnded);
            Log.i("INAIRWidgetStartup","Standard widget retry after focus came back");}
        handoffAttempted=true;handoffPending=true;refreshProgress();return true;}
    @Override public void complete(boolean opened){handoffPending=false;
        if(opened){finish();return;}
        if(cancellingForFocus&&!focusRetryUsed&&active&&!closing){
            // Only a focus loss ended it (no touch or volume key): wait for focus to come back once.
            handoffAttempted=false;focusRetryWaiting=true;
            main.removeCallbacks(focusRetryEnded);main.postDelayed(focusRetryEnded,FOCUS_RETRY_MS);
            Log.i("INAIRWidgetStartup","Standard widget opening lost focus; one retry when focus comes back");
        }
        refreshProgress();}
    @Override public void finish(){closing=true;ControlOverlayService.cancelStandardWidgets(this);super.finish();}
    @android.annotation.SuppressLint("ObsoleteSdkInt") // Keep a runtime guard even if invoked outside the boot entry.
    private boolean allowed(){
        if(android.os.Build.VERSION.SDK_INT<34)return false;
        try{
        if(WidgetStartup.gate(this)!=null)return false;
        Display d=getDisplay();
        // Never fabricate/rebind a context: fail closed on INAIR's known virtual-display alias.
        return d!=null&&d.isValid()&&d.getDisplayId()==0&&d.getMode().getPhysicalWidth()==416&&d.getMode().getPhysicalHeight()==416;
        }catch(RuntimeException unavailable){return false;}
    }
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        if(BuildConfig.DIAGNOSTICS)Log.i("INAIRWidgetStartup","Standard timing create_elapsed_ms="+android.os.SystemClock.elapsedRealtime());
        if(state!=null||!WidgetStartup.consume(this,getIntent().getStringExtra("ticket"),getIntent().getLongExtra("issued",-1))||!allowed()){
            Log.i("INAIRWidgetStartup","Standard widget host rejected stale request or non-Pod context");finish();return;
        }
        RootlessWidgetActivity prior=visible.get();if(prior!=null&&prior!=this)prior.finish();visible=new WeakReference<>(this);
        startupBoot=WidgetStartup.boot(this);startupRevision=WidgetStartup.revision(this);
        createStartupContent();
        setContentView(startupContent);PodUi.immersive(getWindow().getDecorView());
        if(BuildConfig.DIAGNOSTICS)startupContent.getViewTreeObserver().addOnDrawListener(firstDraw);
        displays=getSystemService(DisplayManager.class);
        if(displays==null){finish();return;}displays.registerDisplayListener(this,main);
    }
    private void createStartupContent(){
        waiting=new WidgetStartupWaitingView(this,this::finish);
        startupContent=waiting;
        refreshProgress();
    }
    @Override protected void onResume(){super.onResume();if(startupContent==null||!allowed()){finish();return;}
        active=true;PodUi.immersive(getWindow().getDecorView());
        Log.i("INAIRWidgetStartup","Standard widgets resumed on Pod display0");tryHandoff();}
    @Override public void onWindowFocusChanged(boolean focused){super.onWindowFocusChanged(focused);
        if(focused){tryHandoff();return;}
        // Retry only an opening that nothing but this focus loss ended (no finger down, no volume key held).
        boolean focusOnly=handoffPending&&!touching&&heldVolumeKeys==0;
        heldVolumeKeys=0;touching=false;
        cancellingForFocus=focusOnly;
        try{ControlOverlayService.cancelStandardWidgets(this);}finally{cancellingForFocus=false;}}
    @Override protected void onPause(){active=false;main.removeCallbacks(waitFeedback);heldVolumeKeys=0;touching=false;
        endFocusRetry();ControlOverlayService.cancelStandardWidgets(this);super.onPause();}
    /** A touch or volume press while the retry waits: someone is using this screen, so no retry (as during the opening). */
    private void inputDuringRetryWait(){
        if(!focusRetryWaiting)return;
        endFocusRetry();
        Log.i("INAIRWidgetStartup","Standard widget retry dropped after a touch or volume key");
        refreshProgress();
    }
    /** Drops a pending focus retry when the screen is left. */
    private void endFocusRetry(){
        if(!focusRetryWaiting)return;
        focusRetryWaiting=false;handoffAttempted=true;main.removeCallbacks(focusRetryEnded);
    }
    @Override protected void onStop(){super.onStop();finish();}
    @Override public boolean dispatchTouchEvent(android.view.MotionEvent event){
        if(!allowed()){finish();return true;}
        if(event.getActionMasked()==android.view.MotionEvent.ACTION_DOWN)inputDuringRetryWait();
        // Cancel first, then deliver the same touch to Close; do not swallow its first tap.
        if(handoffPending)ControlOverlayService.cancelStandardWidgets(this);
        touching=event.getActionMasked()!=android.view.MotionEvent.ACTION_UP&&event.getActionMasked()!=android.view.MotionEvent.ACTION_CANCEL;
        boolean handled=super.dispatchTouchEvent(event);if(!touching)tryHandoff();return handled;
    }
    @Override public boolean dispatchKeyEvent(KeyEvent event){
        int key=event.getKeyCode();if(key!=KeyEvent.KEYCODE_VOLUME_UP&&key!=KeyEvent.KEYCODE_VOLUME_DOWN)return super.dispatchKeyEvent(event);
        if(!allowed()){finish();return true;}
        if(event.getAction()==KeyEvent.ACTION_DOWN)inputDuringRetryWait();
        if(handoffPending){ControlOverlayService.cancelStandardWidgets(this);return true;}
        int bit=key==KeyEvent.KEYCODE_VOLUME_UP?1:2;
        if(event.getAction()==KeyEvent.ACTION_UP)heldVolumeKeys&=~bit;else heldVolumeKeys|=bit;
        if(heldVolumeKeys==0)tryHandoff();
        return true;
    }
    @Override public void onDisplayAdded(int id){checkDisplay();}
    @Override public void onDisplayChanged(int id){checkDisplay();}
    @Override public void onDisplayRemoved(int id){checkDisplay();}
    private void checkDisplay(){if(!allowed())finish();}
    @Override protected void onDestroy(){
        if(startupContent!=null&&startupContent.getViewTreeObserver().isAlive())startupContent.getViewTreeObserver().removeOnDrawListener(firstDraw);
        if(displays!=null)displays.unregisterDisplayListener(this);
        main.removeCallbacksAndMessages(null);
        if(visible.get()==this)visible.clear();super.onDestroy();
    }
}
