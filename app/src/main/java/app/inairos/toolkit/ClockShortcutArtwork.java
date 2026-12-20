package app.inairos.toolkit;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;

/** Matching, unboxed 32-pixel shortcut icons; safe in app_process (no font APIs). */
final class ClockShortcutArtwork {
    private ClockShortcutArtwork() {}

    static void drawDivider(Canvas canvas, Paint paint) {
        prepare(paint,Color.rgb(48,62,73),1f);
        canvas.drawLine(208f,ClockShortcuts.DIVIDER_TOP,208f,ClockShortcuts.DIVIDER_BOTTOM,paint);
        paint.setStyle(Paint.Style.FILL);
    }

    static void drawIcon(Canvas canvas, Paint paint, int action, boolean highlighted) {
        drawIcon(canvas,paint,action,highlighted,new PodWifiStatus.Snapshot(PodWifiStatus.UNKNOWN,-1));
    }
    static void drawIcon(Canvas canvas,Paint paint,int action,boolean highlighted,PodWifiStatus.Snapshot wifi) {
        if(action!=ClockShortcuts.WIFI && action!=ClockShortcuts.CAST)return;
        float x=action==ClockShortcuts.WIFI?ClockShortcuts.WIFI_X:ClockShortcuts.CAST_X;
        float y=ClockShortcuts.Y;
        prepare(paint,highlighted?PodUi.TEXT:PodUi.SECONDARY,2.4f);
        if(action==ClockShortcuts.WIFI) {
            int color=highlighted?PodUi.TEXT:PodUi.SECONDARY;
            PodWifiStatus.drawSignal(canvas,paint,x,y+10f,2f,wifi,color,color,0f);
        } else {
            // Stroked cast bounds are 33.2px tall, centred at y-.6; match the Wi-Fi fan and dot.
            float scale=(WifiSignalGeometry.radius(3)+WifiSignalGeometry.STROKE/2f+WifiSignalGeometry.DOT)*2f/33.2f;
            int saved=canvas.save();
            canvas.translate(0f,WifiSignalGeometry.visualCenter(y+10f,2f)-(y-.6f));
            canvas.scale(scale,scale,x,y-.6f);
            Path frame=new Path();
            frame.moveTo(x-16f,y-5f);frame.lineTo(x-16f,y-16f);
            frame.lineTo(x+16f,y-16f);frame.lineTo(x+16f,y+14f);
            frame.lineTo(x+7f,y+14f);
            canvas.drawPath(frame,paint);
            canvas.drawArc(new RectF(x-36f,y-6f,x+4f,y+34f),270f,90f,false,paint);
            canvas.drawArc(new RectF(x-29f,y+1f,x-3f,y+27f),270f,90f,false,paint);
            canvas.drawArc(new RectF(x-22f,y+8f,x-10f,y+20f),270f,90f,false,paint);
            paint.setStyle(Paint.Style.FILL);
            canvas.drawCircle(x-16f,y+14f,2f,paint);
            canvas.restoreToCount(saved);
        }
        paint.setStyle(Paint.Style.FILL);
    }

    private static void prepare(Paint paint,int color,float width) {
        paint.setShader(null);paint.setColorFilter(null);paint.setXfermode(null);
        paint.setColor(color);paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(width);paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
    }
}
