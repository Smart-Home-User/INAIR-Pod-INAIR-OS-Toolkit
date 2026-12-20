package app.inairos.toolkit;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;

/** One idle deadline. A close can only begin on an already visible X. */
final class WidgetCloseButton {
    static final String TITLE = "Close (X) icon";
    static final String KEY = "close_button";
    static final String[] LABELS = {"On touch", "Always"};
    static final int TOUCH = 0, ALWAYS = 1;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable redraw;
    private final Runnable expire;
    private int mode = TOUCH;
    private boolean active, touching, owned, armed;
    private float startX, startY;
    private long until;

    WidgetCloseButton(Runnable redraw) {
        this.redraw = redraw;
        expire = () -> { if (active && !touching) redraw.run(); };
    }
    static int get(Context c) {
        return c.getSharedPreferences("widget_display",Context.MODE_PRIVATE).getInt(KEY,TOUCH)==ALWAYS ? ALWAYS : TOUCH;
    }
    static void set(Context c,int mode) {
        if(valid(mode))c.getSharedPreferences("widget_display",Context.MODE_PRIVATE).edit().putInt(KEY,mode).apply();
    }
    static boolean valid(int mode){return mode==TOUCH || mode==ALWAYS;}
    private static boolean hit(float x,float y){return y<76 && Math.hypot(x-320,y-54)<34;}
    boolean shown(){return mode==ALWAYS || touching || SystemClock.uptimeMillis()<until;}
    void mode(int next){
        if(!valid(next)||next==mode)return;
        mode=next;
        if(active){armed=false;if(!touching)schedule();redraw.run();}
    }
    void open(){
        active=true;touching=false;armed=false;owned=false;
        schedule();
    }
    void stop(){
        active=false;touching=false;armed=false;owned=false;until=0;
        main.removeCallbacks(expire);
    }
    private void schedule(){
        main.removeCallbacks(expire);
        until=SystemClock.uptimeMillis()+PageIndicator.SHOW_MS;
        if(active && mode==TOUCH)main.postAtTime(expire,until);
    }
    boolean pointer(int action,float x,float y,boolean available,Runnable exit){
        if(action==MotionEvent.ACTION_DOWN){
            boolean visible=mode==ALWAYS || SystemClock.uptimeMillis()<until;
            active=true;touching=available;owned=available && hit(x,y);armed=owned && visible;
            startX=x;startY=y;main.removeCallbacks(expire);
            if(available && !visible)redraw.run();
            return owned;
        }
        if(!touching)return false;
        boolean consumed=owned;
        if(!available || !hit(x,y) || Math.hypot(x-startX,y-startY)>18
                || action==MotionEvent.ACTION_POINTER_DOWN || action==MotionEvent.ACTION_POINTER_UP)armed=false;
        if(action==MotionEvent.ACTION_UP || action==MotionEvent.ACTION_CANCEL){
            boolean close=armed && action==MotionEvent.ACTION_UP;
            armed=false;owned=false;touching=false;schedule();
            if(close)exit.run();
        }
        return consumed;
    }
}
