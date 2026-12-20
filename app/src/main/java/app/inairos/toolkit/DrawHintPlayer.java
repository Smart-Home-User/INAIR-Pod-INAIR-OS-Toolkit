package app.inairos.toolkit;

import android.os.Handler;
import android.os.SystemClock;

/** Helper-local provisional feedback. This component exposes only draw/hide operations. */
final class DrawHintPlayer {
    private static final long SAMPLE_MS = 64;
    private static final long SETTLE_MS = 128;
    /** A stroke that turns ambiguous keeps the last hint this long before it clears. */
    static final long CLEAR_GRACE_MS = 500;

    interface Output {
        boolean open();
        boolean current();
        void show(DrawHintCatalog.Shape shape);
        default int windowMode() { return ExternalShortcutPolicy.UNKNOWN; }
        default void showHeld(DrawHintCatalog.Held result) { hide(); }
        void hide();
        void close();
    }
    private final Handler handler;
    private final Output output;
    private final Runnable watchdog=this::checkSession;
    private final Runnable trailingSample=this::samplePendingMotion;
    private DrawStrokeCapture pendingMotion;
    private DrawHintCatalog catalog;
    private DrawHintCatalog.Shape candidate,shown;
    private int stroke=-1,previousPoints=-1;
    private long started,lastSample,firstSeen;
    private boolean active;
    private Object heldToken;
    private DrawStrokeCapture heldPath;
    private int heldMode, heldFingers, heldSlots;
    private final java.util.concurrent.Executor worker;

    DrawHintPlayer(Handler handler,Output output) {
        this(handler,output,java.util.concurrent.ForkJoinPool.commonPool());
    }

    DrawHintPlayer(Handler handler,Output output,java.util.concurrent.Executor worker) {
        this.handler=handler;this.output=output;this.worker=worker;
    }

    void configure(DrawHintCatalog value) { finish();catalog=value; }

    void progress(DrawStrokeCapture path,boolean allowed) {
        if (path==null || !allowed || catalog==null || catalog.empty()) {
            if (path!=null) stroke=path.strokeId();
            if (active) finish();
            return;
        }
        long now=SystemClock.uptimeMillis();
        try {
            boolean held=path.previewHeld() && catalog.canPreviewHold();
            // A hold-only user needs no extra display session or matching on a quick drawing.
            if (!catalog.early && !held) {
                if (active) {
                    if (!output.current()) { finish();return; }
                    finish();stroke=-1;
                }
                return;
            }
            if (stroke!=path.strokeId()) {
                finish();
                stroke=path.strokeId();
                if (!output.open()) return;
                active=true;started=path.startedAt();previousPoints=-1;lastSample=now-SAMPLE_MS;
                handler.postDelayed(watchdog,100);
            }
            if (!active) return;
            if (held) {
                // A new contact may change the final matcher without moving the midpoint.
                if (heldToken!=null && (heldFingers!=path.fingers() || heldSlots!=path.fingerSlots())) {
                    heldToken=null;heldPath=null;
                    output.hide();
                }
                if (heldToken==null) requestHold(path);
                return;
            }
            if (heldToken!=null) {
                heldToken=null;heldPath=null;output.hide();
                previousPoints=-1;lastSample=now-SAMPLE_MS;
            }
            int points=path.pointCount();
            for (int i=0;i<path.fingerSlots();i++) points+=path.fingerPointCount(i);
            if (previousPoints==points) return;
            if (now-lastSample<SAMPLE_MS) {
                if (pendingMotion==null) handler.postAtTime(trailingSample,lastSample+SAMPLE_MS);
                pendingMotion=path;
                return;
            }
            handler.removeCallbacks(trailingSample);
            pendingMotion=null;
            if (!output.current()) {finish();return;}
            previousPoints=points;lastSample=now;
            float[][] digits=null;
            if (path.fingers()>1 && path.fingerSlots()==path.fingers()) {
                digits=new float[path.fingerSlots()][];
                for (int i=0;i<digits.length;i++) digits[i]=path.fingerPointsFrom(i,0);
            }
            DrawHintCatalog.Shape possible=catalog.possible(path.pointsFrom(0),digits,path.fingers());
            if (possible!=candidate) {
                candidate=possible;firstSeen=now;
            }
            showSettledCandidate(now);
        } catch (RuntimeException unavailable) { finish(); }
    }

    /**
     * Hold the current card during brief ambiguity. The watchdog also settles a paused stroke. A
     * stronger match replaces the card after SETTLE_MS, but clearing it waits CLEAR_GRACE_MS of continued
     * ambiguity, so the hint no longer flashes away before the finger lifts.
     */
    private void showSettledCandidate(long now) {
        if (heldToken!=null) return;
        if (pendingMotion!=null || candidate==shown) return;
        long settle=candidate==null && shown!=null ? CLEAR_GRACE_MS : SETTLE_MS;
        if (now-firstSeen<settle) return;
        if (candidate==null) output.hide();
        else output.show(candidate);
        shown=candidate;
    }

    private void requestHold(DrawStrokeCapture path) {
        handler.removeCallbacks(trailingSample);
        pendingMotion=null;candidate=null;
        if (shown!=null) output.hide();
        shown=null;
        if (!output.current() || SystemClock.uptimeMillis()-started>DrawStrokeCapture.MAX_STROKE_MS) {
            finish();return;
        }
        Object token=new Object();
        heldToken=token;heldPath=path;
        int mode=heldMode=output.windowMode();
        DrawHintCatalog snapshot=catalog;
        heldSlots=path.fingerSlots();
        int count=heldFingers=path.fingers();
        float[] mid=path.previewPath();
        float[][] tracks=count>1?path.fingerPaths():null;
        // Never stall the input thread or send a partial drawing through the action callback.
        worker.execute(()->{
            DrawHintCatalog.Held result;
            try { result=snapshot.held(mid,tracks,count,mode); }
            catch (RuntimeException invalid) { return; }
            handler.post(()->{
                if (heldToken!=token || !active) return;
                try {
                    if (!currentHold() || !output.current()
                            || SystemClock.uptimeMillis()-started>DrawStrokeCapture.MAX_STROKE_MS) {
                        finish();return;
                    }
                    output.showHeld(result);
                } catch (RuntimeException unavailable) { finish(); }
            });
        });
    }

    private boolean currentHold() {
        return heldPath!=null && heldPath.strokeId()==stroke && heldPath.previewHeld()
                && heldFingers==heldPath.fingers() && heldSlots==heldPath.fingerSlots()
                && heldMode==output.windowMode();
    }

    private void samplePendingMotion() {
        DrawStrokeCapture path=pendingMotion;
        pendingMotion=null;
        if (active && path!=null && path.active() && path.strokeId()==stroke) progress(path,true);
    }

    private void checkSession() {
        if (!active) return;
        try {
            long now=SystemClock.uptimeMillis();
            if (!output.current() || heldToken!=null && !currentHold() || now-started>DrawStrokeCapture.MAX_STROKE_MS) {
                finish();return;
            }
            showSettledCandidate(now);
            handler.postDelayed(watchdog,100);
        } catch (RuntimeException unavailable) { finish(); }
    }

    void finish() {
        handler.removeCallbacks(watchdog);
        handler.removeCallbacks(trailingSample);
        pendingMotion=null;
        heldToken=null;heldPath=null;
        if (active) output.close();
        active=false;candidate=null;shown=null;
    }
}
