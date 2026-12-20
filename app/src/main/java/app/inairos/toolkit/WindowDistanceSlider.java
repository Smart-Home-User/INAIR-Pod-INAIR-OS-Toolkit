package app.inairos.toolkit;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;

/** The Window Controls distance track, also used by the live readout. */
final class WindowDistanceSlider {
    private WindowDistanceSlider() {}

    static void draw(Canvas canvas,Paint paint,float left,float right,float y,float scale,
            float distance,boolean editable,int fill,int thumb) {
        float fraction=(distance-WindowSceneControl.MIN_DISTANCE)
                /(WindowSceneControl.MAX_DISTANCE-WindowSceneControl.MIN_DISTANCE);
        float x=left+(right-left)*Math.max(0f,Math.min(1f,fraction));
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(9f*scale);
        paint.setColor(editable?Color.rgb(69,74,82):Color.rgb(44,46,50));
        canvas.drawLine(left,y,right,y,paint);
        if(editable){
            paint.setColor(fill);
            canvas.drawLine(left,y,x,y,paint);
        }
        paint.setStrokeCap(Paint.Cap.BUTT);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(editable?thumb:Color.rgb(88,92,100));
        canvas.drawCircle(x,y,(editable?13f:11f)*scale,paint);
    }
}
