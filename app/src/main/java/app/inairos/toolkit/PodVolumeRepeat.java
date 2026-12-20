package app.inairos.toolkit;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.util.function.Supplier;

/** Contact-only timer. At most one repeat awaits observed audio-state acknowledgement. */
final class PodVolumeRepeat {
    private final Handler main=new Handler(Looper.getMainLooper());
    private final PodVolumeArc.Drag drag;
    private final Supplier<PodVolumeController.State> state;
    private final PodVolumeArc.Commit commit;
    private final Runnable tick,visual;
    PodVolumeRepeat(PodVolumeArc.Drag drag,Supplier<PodVolumeController.State> state,PodVolumeArc.Commit commit,Runnable visual){
        this.drag=drag;this.state=state;this.commit=commit;this.visual=visual;
        tick=()->{
            PodVolumeController.State current=snapshot();
            try{this.drag.repeat(SystemClock.uptimeMillis(),current.maximum(),current.level(),this.commit);}
            catch(RuntimeException rejected){this.drag.invalidateHold();}
            sync();
        };
    }
    private PodVolumeController.State snapshot(){
        try{PodVolumeController.State value=state.get();if(value!=null)return value;}
        catch(RuntimeException unavailable){ /* Stop this contact, never guess audio readiness. */ }
        return new PodVolumeController.State(0,0,false);
    }
    boolean event(int action,float x,float y){
        PodVolumeController.State current=snapshot();
        boolean owned=drag.event(action,x,y,SystemClock.uptimeMillis(),current.percent(),current.maximum(),current.level(),commit);
        sync();return owned;
    }
    void sync(){
        main.removeCallbacks(tick);
        PodVolumeController.State current=snapshot();
        long now=SystemClock.uptimeMillis();
        int before=drag.previewPercent();
        long expiry=drag.reconcilePreview(now,current.maximum(),current.level());
        if(before!=drag.previewPercent())visual.run();
        long delay=expiry>=0L?expiry:drag.repeatDelay(now,current.maximum(),current.level());
        if(delay>=0L)main.postDelayed(tick,delay);
    }
    void cancel(){main.removeCallbacks(tick);drag.cancel();}
    boolean scheduled(){return main.hasCallbacks(tick);}
}
