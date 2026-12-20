package app.inairos.toolkit;

import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

/** App-side lifecycle owner; the drawing helper never receives authentication material. */
final class PodShizukuAction {
    private final Context context;private final PrivilegeBridge bridge;private final Runnable changed;
    private final Handler main=new Handler(Looper.getMainLooper());private final Object owner=new Object();
    private PodShizukuPolicy policy;private boolean sent,startSent,closed;private int operation,keyMark;
    String message="";
    PodShizukuAction(Context c,PrivilegeBridge b,Runnable changed){context=c.getApplicationContext();bridge=b;this.changed=changed;}
    static boolean running(){try{return rikka.shizuku.Shizuku.pingBinder();}catch(RuntimeException ignored){return false;}}
    static boolean authorized(){try{return running()&&rikka.shizuku.Shizuku.checkSelfPermission()==android.content.pm.PackageManager.PERMISSION_GRANTED;}catch(RuntimeException ignored){return false;}}
    boolean busy(){return policy!=null||bridge.shizukuLifecycleBusyForOther(owner);}
    boolean stopping(){return policy!=null&&operation!=PodShizukuPolicy.START;}
    void begin(int op){
        if(closed||busy()||bridge.isRootBootMutationBusy())return;
        // Pod has no Stop button: reject hidden/stale STOP requests as well.
        if(op!=PodShizukuPolicy.START&&op!=PodShizukuPolicy.RESTART)return;
        // Says whether a key is missing or the installed build can't be started from Toolkit at all.
        if(!ShizukuAutomationAuth.ready(context)){message=PodAccessState.startBlocked(ShizukuStartSupport.of(context).cannotStart());changed.run();return;}
        policy=new PodShizukuPolicy(op,SystemClock.elapsedRealtime(),running());operation=op;sent=startSent=false;keyMark=ShizukuKeyCheck.mark();
        if(!bridge.beginShizukuLifecycle(owner)){policy=null;changed.run();return;}
        ShizukuKeyCheck.cancel();
        ShizukuStartFallback.suppress(context);message=op==PodShizukuPolicy.START?"Starting Shizuku…":"Stopping Shizuku…";
        changed.run();main.post(poll);
    }
    private final Runnable poll=new Runnable(){public void run(){
        if(closed||policy==null)return;
        if(running()?!startSent&&ShizukuKeyCheck.stopRejectedSince(keyMark):startSent&&ShizukuKeyCheck.rejectedSince(keyMark)){
            sent=false;  // Shizuku did nothing, so nothing is pending
            finish(false,"");return;  // PodAccessState.keyNote says it, until the key is replaced
        }
        PodShizukuPolicy.Step step=policy.next(SystemClock.elapsedRealtime(),running(),ShizukuAutomationAuth.ready(context));
        if(step==PodShizukuPolicy.Step.SEND_START||step==PodShizukuPolicy.Step.SEND_STOP){
            Intent command=ShizukuAutomationAuth.command(context,step==PodShizukuPolicy.Step.SEND_START);
            if(step==PodShizukuPolicy.Step.SEND_START){startSent=true;keyMark=ShizukuKeyCheck.mark();}  // A Stop before it worked
            if(command==null){finish(false,PodAccessState.startBlocked(ShizukuStartSupport.of(context).cannotStart()));return;}
            try{
                context.sendBroadcast(command);
                ShizukuKeyCheck.sent();sent=true;bridge.shizukuLifecycleDispatched(owner);
                Log.i("INAIRShizukuControl","Pod "+(step==PodShizukuPolicy.Step.SEND_START?"START":"STOP for Restart")+" dispatched; awaiting live state");
                message=step==PodShizukuPolicy.Step.SEND_START?"Start requested · waiting…":"Stop requested · waiting…";
            }catch(RuntimeException unavailable){finish(false,"Could not send request · open "+ShizukuApp.name());return;}
            changed.run();
        }else if(step==PodShizukuPolicy.Step.CONFIRMED){finish(true,operation==PodShizukuPolicy.STOP?"Shizuku stopped":"Shizuku running");return;}
        else if(step==PodShizukuPolicy.Step.UNKNOWN){finish(false,"Not confirmed · open "+ShizukuApp.name()+" to check");return;}
        else if(step==PodShizukuPolicy.Step.MISSING_KEY){finish(false,PodAccessState.startBlocked(ShizukuStartSupport.of(context).cannotStart()));return;}
        main.postDelayed(this,500);
    }};
    private void finish(boolean confirmed,String status){
        policy=null;main.removeCallbacks(poll);message=status;
        Log.i("INAIRShizukuControl","Pod action "+(confirmed?"confirmed":"not confirmed")+"; no request replay");
        if(confirmed&&sent)ShizukuKeyCheck.started(context,keyMark);
        if(confirmed){sent=false;bridge.endShizukuLifecycle(owner);}
        else if(sent){bridge.abandonShizukuLifecycle(owner);sent=false;}
        else bridge.endShizukuLifecycle(owner);
        if(confirmed&&operation!=PodShizukuPolicy.STOP&&running()){
            ShizukuStartFallback.confirmRunning(context);
            if(AppPreferences.getPrivilegeMode(context)==AppPreferences.PrivilegeMode.SHIZUKU){message="Shizuku running · reconnecting Toolkit";bridge.connectSelected(true);}
        }
        changed.run();
    }
    void close(){closed=true;main.removeCallbacks(poll);policy=null;if(sent)bridge.abandonShizukuLifecycle(owner);else bridge.endShizukuLifecycle(owner);sent=false;}
}
