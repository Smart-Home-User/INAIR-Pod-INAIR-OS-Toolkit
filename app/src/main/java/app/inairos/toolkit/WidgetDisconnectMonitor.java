package app.inairos.toolkit;

import android.os.Handler;
import android.os.SystemClock;
import android.util.Log;
import java.util.concurrent.atomic.AtomicLong;

/** Receives owned app edges, never relies on a second headless display observer. */
final class WidgetDisconnectMonitor {
    interface Host {
        boolean allowed();
        boolean ready();
        boolean awakeUnlocked();
        boolean restore();
        default String reason(){return "input or Pod screen not ready";}
    }
    private final Handler main;
    private final Host host;
    private final AtomicLong cancellation=new AtomicLong();
    final WidgetMissedDisconnectReceipt missed=new WidgetMissedDisconnectReceipt();
    private boolean watching;
    private volatile boolean pending;
    private boolean recovered;
    private int tries;
    private long deadline;
    private final Runnable attempt=this::attempt;
    WidgetDisconnectMonitor(Handler main,Host host) {this.main=main;this.host=host;}
    void start(){watching=true;}
    long generation(){return cancellation.get();}
    void connected(){cancellation.incrementAndGet();clear("external output connected");missed.connected();}
    void ownerLost(){cancellation.incrementAndGet();clear("app owner ended");missed.ownerLost(SystemClock.elapsedRealtime());}
    void request(long until){request(until,false);}
    void requestRecovery(long until){request(until,true);}
    private void request(long until,boolean recovery){
        clear(null);long now=SystemClock.elapsedRealtime();
        if(!watching||!host.allowed()||until<=now||until-now>WidgetDisconnectPolicy.WINDOW_MS){
            Log.i("INAIRWidgetDisconnect","Disconnect restore not armed: owner/deadline unavailable");return;
        }
        pending=true;tries=0;deadline=until;recovered=recovery;
        // The normal relay has already passed the app’s disconnect filter. Recheck all
        // gates on the next main turn. A recovered edge still needs its own settle.
        if(recovery)main.postDelayed(attempt,WidgetDisconnectPolicy.SETTLE_MS);
        else main.post(attempt);
    }
    boolean recovered(){return recovered;}
    private void attempt(){
        if(!pending||!watching)return;
        if(SystemClock.elapsedRealtime()>=deadline||!host.allowed()) {clear("owner/deadline ended");return;}
        boolean recovery=recovered;
        if(host.ready()&&host.awakeUnlocked()&&host.restore()){
            clear(null);Log.i("INAIRWidgetDisconnect",recovery?"Preferred Widget surface confirmed after recovered disconnect"
                    :"Preferred Widget surface confirmed after disconnect");return;
        }
        if(!pending)return; // A failed attempted surface releases touch and cancels itself.
        if(++tries>=6){clear("readiness ended: "+host.reason());return;}
        main.postDelayed(attempt,500);
    }
    private void clear(String reason){
        if(pending&&reason!=null)Log.i("INAIRWidgetDisconnect","Disconnect restore cancelled: "+reason);
        pending=false;recovered=false;main.removeCallbacks(attempt);
    }
    /** Also invalidates an incoming Binder event queued before manual/Stop/sleep/loss. */
    void cancel(){cancellation.incrementAndGet();missed.clear();clear("manual or lifecycle boundary");}
    void stop(){cancel();watching=false;}
    boolean pending(){return pending;}
}
