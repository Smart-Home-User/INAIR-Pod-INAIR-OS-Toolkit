package app.inairos.toolkit;

import android.os.Handler;
import android.os.SystemClock;
import android.view.MotionEvent;
import java.util.function.BooleanSupplier;

/** One asynchronous, cancellable generated finger stream. All calls on the handler thread. */
final class SwipeTraceReplay {
    interface Sink { boolean send(int action,float x,float y,long down,long time); }
    private final Handler handler;
    private Runnable cancel;
    SwipeTraceReplay(Handler handler) { this.handler=handler; }
    void cancel() { if(cancel!=null) cancel.run(); }
    void start(float[] points,BooleanSupplier allowed,Sink sink) {
        cancel();
        if(!SwipeTrace.valid(points)||!allowed.getAsBoolean()) return;
        long down=SystemClock.uptimeMillis();
        final class Replay implements Runnable {
            int index=3;
            float x=points[0],y=points[1];
            boolean finished;
            void abort() {
                if(finished) return;
                finished=true; handler.removeCallbacks(this); cancel=null;
                sink.send(MotionEvent.ACTION_CANCEL,x,y,down,SystemClock.uptimeMillis());
            }
            @Override public void run() {
                if(finished) return;
                if(!allowed.getAsBoolean()) { abort(); return; }
                long elapsed=SystemClock.uptimeMillis()-down;
                while(index<points.length-3 && points[index+2]<=elapsed) index+=3;
                boolean last=elapsed>=points[points.length-1];
                float ratio=last?1f:Math.max(0f,Math.min(1f,
                        (elapsed-points[index-1])/(points[index+2]-points[index-1])));
                x=points[index-3]+(points[index]-points[index-3])*ratio;
                y=points[index-2]+(points[index+1]-points[index-2])*ratio;
                if(!sink.send(last?MotionEvent.ACTION_UP:MotionEvent.ACTION_MOVE,x,y,down,SystemClock.uptimeMillis())) {
                    abort(); return;
                }
                if(last) { finished=true; cancel=null; return; }
                handler.postAtTime(this,Math.min(SystemClock.uptimeMillis()+16,down+(long)points[index+2]));
            }
        }
        Replay replay=new Replay();
        if(!sink.send(MotionEvent.ACTION_DOWN,replay.x,replay.y,down,down)) return;
        cancel=replay::abort;
        handler.postAtTime(replay,down+Math.min(16L,(long)points[5]));
    }
}
