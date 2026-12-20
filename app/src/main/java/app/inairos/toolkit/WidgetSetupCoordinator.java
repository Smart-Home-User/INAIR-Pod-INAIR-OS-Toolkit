package app.inairos.toolkit;

import android.content.Context;
import android.os.Handler;
import android.os.SystemClock;
import android.util.Log;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** Bounded checks ONLY for a fresh explicit + request. No idle polling or privilege grants. */
final class WidgetSetupCoordinator {
    interface Transport {boolean connected();void call(int action,long request,long deadline,Consumer<String> result);}
    /**
     * How soon a pending request looks again while Toolkit counts the display as connected but it is not there
     * this instant. INAIR switches the resolution right after the glasses connect, which removes the display for a
     * moment and brings it back under a new ID; that gap is often not reported as a disconnect and reconnect.
     */
    static final long GAP_RETRY_MS=1000L;
    private final Context context;
    private final Handler main;
    private final BooleanSupplier enabled,external,session;
    private final Transport transport;
    private final Runnable tick=this::check;
    private final Runnable responseTimeout=this::responseTimedOut;
    private long generation;
    private long waitingRequest;
    private long loggedWait,loggedGap;
    private boolean closed,busy;
    /**
     * @param external the display is connected and usable right now
     * @param session Toolkit counts a display as connected (its connect event arrived and no disconnect since)
     */
    WidgetSetupCoordinator(Context context,Handler main,BooleanSupplier enabled,BooleanSupplier external,
            BooleanSupplier session,Transport transport){
        this.context=context;this.main=main;this.enabled=enabled;this.external=external;this.session=session;
        this.transport=transport;
    }
    void kick(){if(!closed&&!busy){main.removeCallbacks(tick);main.post(tick);}}
    private void later(long delay){main.removeCallbacks(tick);main.postDelayed(tick,delay);}
    private void check(){
        main.removeCallbacks(tick);
        long request=WidgetSetupHandoff.token(context);
        if(closed||busy||request==0)return;
        if(!enabled.getAsBoolean()){WidgetSetupHandoff.clear(context);Log.i("INAIRWidgetSetup","Setup request dropped: Toolkit stopped");return;}
        if(!external.getAsBoolean()){
            if(session.getAsBoolean()){
                // Connected as far as Toolkit knows, gone this instant: look again until it is back (the
                // request's own three minutes bound this; nothing runs without a request).
                if(loggedGap!=request){loggedGap=request;Log.i("INAIRWidgetSetup","Setup waiting: display briefly gone, checking again");}
                later(GAP_RETRY_MS);
                return;
            }
            // Connect events resume checks; no disconnected polling. Say so once per request.
            if(loggedWait!=-request){loggedWait=-request;Log.i("INAIRWidgetSetup","Setup waiting for the external display to connect");}
            return;
        }
        if(WidgetSetupHandoff.attempted(context)){
            long wait=WidgetSetupHandoff.confirmWait(context);
            if(wait>0)later(wait);
            else{WidgetSetupHandoff.notifyConnected(context);Log.i("INAIRWidgetSetup","Automatic setup not confirmed; manual fallback available");}
            return;
        }
        if(!transport.connected()){later(1500L);return;}
        busy=true;waitingRequest=request;long ticket=++generation;
        main.postDelayed(responseTimeout,3000L);
        transport.call(WidgetSetupPolicy.CHECK,request,WidgetSetupHandoff.deadline(context),status->{
            if(!owned(ticket,request))return;busy=false;
            main.removeCallbacks(responseTimeout);
            WidgetSetupHandoff.ownsAttachment(context);
            if(WidgetSetupPolicy.VISIBLE.equals(status)){
                // The Wallpaper screen already open still opens its photo picker for a Pod photo request.
                if(WidgetSetupHandoff.television(context)){
                    WidgetSetupHandoff.claim(context,request);WidgetSetupHandoff.endConfirm(context);
                    WidgetSetupHandoff.notifyConnected(context);return;
                }
                boolean wallpaper=WidgetSetupHandoff.wallpaper(context);
                WidgetSetupHandoff.clear(context);
                if(wallpaper)WallpaperSettingsActivity.requestPick();
                Log.i("INAIRWidgetSetup","Setup already visible; request consumed target="+(wallpaper?"wallpaper":"widget"));return;
            }
            if(!WidgetSetupPolicy.READY.equals(status)){
                // Say once per request what it waits for (the helper logs the exact reason).
                if(loggedWait!=request){loggedWait=request;Log.i("INAIRWidgetSetup","Setup waiting status="+status);}
                later(1500L);return;
            }
            if(!WidgetSetupHandoff.claim(context,request))return;
            busy=true;waitingRequest=request;long launchTicket=++generation;
            main.postDelayed(responseTimeout,3000L);
            transport.call(WidgetSetupPolicy.OPEN,request,WidgetSetupHandoff.openDeadline(context),answer->{
                if(!owned(launchTicket,request))return;busy=false;
                main.removeCallbacks(responseTimeout);
                if(WidgetSetupPolicy.VISIBLE.equals(answer)){
                    if(WidgetSetupHandoff.television(context)){
                        WidgetSetupHandoff.endConfirm(context);WidgetSetupHandoff.notifyConnected(context);
                    }else WidgetSetupHandoff.clear(context);
                    return;
                }
                Log.i("INAIRWidgetSetup","Automatic setup dispatch="+(WidgetSetupPolicy.REQUESTED.equals(answer)?"requested":"not accepted"));
                if(!WidgetSetupPolicy.REQUESTED.equals(answer))WidgetSetupHandoff.endConfirm(context);
                later(Math.max(1L,WidgetSetupHandoff.confirmWait(context)));
            });
        });
    }
    private boolean owned(long ticket,long request){
        boolean current=!closed&&ticket==generation&&WidgetSetupHandoff.token(context)==request&&enabled.getAsBoolean()&&external.getAsBoolean();
        if(!current&&ticket==generation){
            busy=false;main.removeCallbacks(responseTimeout);
            // A reply that arrived while the display was briefly gone is not the end of the request: the next
            // check decides (it stops by itself when the request is gone, Toolkit stopped or the display left).
            if(!closed)later(GAP_RETRY_MS);
        }
        return current;
    }
    private void responseTimedOut(){
        if(closed||!busy)return;
        ++generation;busy=false;
        if(WidgetSetupHandoff.token(context)!=waitingRequest)return;
        WidgetSetupHandoff.claim(context,waitingRequest);WidgetSetupHandoff.endConfirm(context);
        WidgetSetupHandoff.notifyConnected(context);
        Log.i("INAIRWidgetSetup","Setup helper reply timed out; manual fallback available");
    }
    void cancel(){++generation;busy=false;main.removeCallbacks(tick);main.removeCallbacks(responseTimeout);WidgetSetupHandoff.clear(context);}
    void close(){closed=true;++generation;busy=false;main.removeCallbacks(tick);main.removeCallbacks(responseTimeout);}
}
