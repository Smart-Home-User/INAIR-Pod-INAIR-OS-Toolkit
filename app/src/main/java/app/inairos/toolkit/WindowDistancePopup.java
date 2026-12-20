package app.inairos.toolkit;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.os.Handler;
import android.os.SystemClock;
import java.util.Locale;

/** External display feedback for a submitted Window distance gesture. */
final class WindowDistancePopup {
    static final int WIDTH=360,HEIGHT=116;
    private static final long IDLE_MS=1000L,HOLD_AFTER_LIFT_MS=520L,FADE_MS=180L;

    interface Output {
        boolean open();
        boolean current();
        boolean holdingLimit();
        SafeBitmapText text();
        void show(Bitmap bitmap);
        void close();
    }

    private final Handler main;
    private final Output output;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Runnable tick=this::tick;
    private Bitmap bitmap;
    private float value;
    private int direction;
    private boolean lifted;
    private long until;

    WindowDistancePopup(Handler main,Output output){this.main=main;this.output=output;}

    void show(float distance,float previous){
        if(!WindowSceneControl.valid(distance))return;
        try{
            if(bitmap!=null&&!output.current())clear();
            if(bitmap==null){
                if(!output.open())return;
                bitmap=Bitmap.createBitmap(WIDTH,HEIGHT,Bitmap.Config.ARGB_8888);
            }
            direction=WindowSceneControl.valid(previous)?Float.compare(distance,previous):0;
            lifted=false;
            value=distance;
            until=SystemClock.uptimeMillis()+IDLE_MS;
            if(!paintFrame(255))return;
            main.removeCallbacks(tick);
            main.postDelayed(tick,100L);
        }catch(RuntimeException unavailable){clear();}
    }

    void lift(){
        lifted=true;
        if(bitmap!=null)until=Math.min(until,SystemClock.uptimeMillis()+HOLD_AFTER_LIFT_MS+FADE_MS);
    }

    private void tick(){
        if(bitmap==null)return;
        try{
            if(!output.current()){clear();return;}
            long now=SystemClock.uptimeMillis();
            // Limits stop distance submissions. Keep the last frame only while the
            // original stroke still owns both contacts on this display.
            if(!lifted&&until-now<=FADE_MS&&atLimit(value)&&output.holdingLimit())until=now+IDLE_MS;
            long remaining=until-now;
            if(remaining<=0){clear();return;}
            if(remaining<FADE_MS&&!paintFrame((int)(255L*remaining/FADE_MS)))return;
            main.postDelayed(tick,remaining<FADE_MS?36L:Math.min(100L,remaining-FADE_MS+1L));
        }catch(RuntimeException unavailable){clear();}
    }

    private boolean paintFrame(int alpha){
        SafeBitmapText text=output.text();
        if(text==null||!text.available()){clear();return false;}
        render(bitmap,text,paint,value,alpha,direction);
        output.show(bitmap);
        return true;
    }

    void clear(){
        main.removeCallbacks(tick);
        output.close();
        if(bitmap!=null){bitmap.recycle();bitmap=null;}
    }

    private static boolean atLimit(float distance){
        return distance==WindowSceneControl.MIN_DISTANCE||distance==WindowSceneControl.MAX_DISTANCE;
    }

    static String feedback(float distance,int direction){
        if(distance==WindowSceneControl.MIN_DISTANCE)return "Closest";
        if(distance==WindowSceneControl.MAX_DISTANCE)return "Farthest";
        return direction<0?"Moving closer":direction>0?"Moving farther":"";
    }

    static void render(Bitmap bitmap,SafeBitmapText text,Paint paint,float distance,int opacity,int direction){
        bitmap.eraseColor(Color.TRANSPARENT);
        Canvas canvas=new Canvas(bitmap);
        int layer=canvas.saveLayerAlpha(0,0,WIDTH,HEIGHT,opacity);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xF21A2028);
        canvas.drawRoundRect(2,2,WIDTH-2,HEIGHT-2,19,19,paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.5f);
        paint.setColor(0x895DA5E8);
        canvas.drawRoundRect(2,2,WIDTH-2,HEIGHT-2,19,19,paint);
        text.draw(canvas,paint,"Window distance",23,35,22,PodUi.TEXT,Paint.Align.LEFT,true);
        text.draw(canvas,paint,String.format(Locale.US,"%.1f",distance),WIDTH-23,35,24,0xFF66A6FF,Paint.Align.RIGHT,true);
        WindowDistanceSlider.draw(canvas,paint,27,WIDTH-27,65,.75f,distance,true,0xFF2F7DF4,PodUi.TEXT);
        text.draw(canvas,paint,"1.3 · Closer",23,98,15,PodUi.SECONDARY,Paint.Align.LEFT,false);
        text.draw(canvas,paint,"9.0 · Farther",WIDTH-23,98,15,PodUi.SECONDARY,Paint.Align.RIGHT,false);
        String status=feedback(distance,direction);
        if(!status.isEmpty())text.draw(canvas,paint,status,WIDTH/2f,98,15,0xFF66A6FF,Paint.Align.CENTER,true);
        canvas.restoreToCount(layer);
    }
}
