package app.inairos.toolkit;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;

/** Concentric Android-style signal arcs sharing the dot's centre; no fonts or raster assets. */
final class WifiSignalArtwork {
    static void draw(Canvas canvas,Paint paint,float x,float dotY,float scale,int level,int foreground,int inactive) {
        draw(canvas,paint,x,dotY,scale,level,foreground,inactive,null);
    }
    static void draw(Canvas canvas,Paint paint,float x,float dotY,float scale,int level,int foreground,int inactive,RectF notch) {
        int saved=canvas.save();
        if(notch!=null)canvas.clipOutRect(notch);
        paint.setShader(null);paint.setColorFilter(null);paint.setXfermode(null);
        paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(WifiSignalGeometry.STROKE*scale);paint.setStrokeCap(Paint.Cap.ROUND);
        for(int arc=3;arc>=1;arc--) {
            float radius=WifiSignalGeometry.radius(arc)*scale;
            paint.setColor(level>=arc?foreground:inactive);
            canvas.drawArc(new RectF(x-radius,dotY-radius,x+radius,dotY+radius),223,94,false,paint);
        }
        paint.setStyle(Paint.Style.FILL);paint.setColor(foreground);
        canvas.drawCircle(x,dotY,WifiSignalGeometry.DOT*scale,paint);
        canvas.restoreToCount(saved);
    }
}
