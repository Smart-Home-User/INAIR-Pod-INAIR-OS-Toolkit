package app.inairos.toolkit;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;

/** Code-native dial and speaker; no raster assets or native font initialization. */
final class PodVolumeArcArtwork {
    private static final RectF TRACK=new RectF(PodVolumeArc.X-PodVolumeArc.RADIUS,
            PodVolumeArc.Y-PodVolumeArc.RADIUS,PodVolumeArc.X+PodVolumeArc.RADIUS,PodVolumeArc.Y+PodVolumeArc.RADIUS);
    // Fixed speaker geometry for the volume dial. The path is read-only after construction.
    private static final Path DIAL_SPEAKER = speakerPath(PodVolumeArc.X, PodVolumeArc.MUTE_Y);
    private PodVolumeArcArtwork(){}
    static void draw(Canvas canvas,Paint paint,int percent,boolean muted,boolean available,boolean active){
        paint.setShader(null);paint.setStyle(Paint.Style.STROKE);paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(7f);paint.setColor(PodUi.BORDER);
        canvas.drawArc(TRACK,PodVolumeArc.START,PodVolumeArc.SWEEP,false,paint);
        if(available&&percent>0){
            paint.setColor(muted?PodUi.SECONDARY:PodUi.ACTIVE);
            canvas.drawArc(TRACK,PodVolumeArc.START,PodVolumeArc.SWEEP*percent/100f,false,paint);
        }
        float x=PodVolumeArc.thumbX(percent),y=PodVolumeArc.thumbY(percent);
        paint.setStyle(Paint.Style.FILL);paint.setColor(PodUi.BG);
        canvas.drawCircle(x,y,active?12f:10f,paint);
        paint.setColor(available?(muted?PodUi.SECONDARY:PodUi.ACTIVE):PodUi.BORDER);
        canvas.drawCircle(x,y,active?8f:7f,paint);
        paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(2f);paint.setColor(PodUi.SECONDARY);
        canvas.drawCircle(x,y,active?12f:10f,paint);
        speaker(canvas,paint,PodVolumeArc.X,PodVolumeArc.MUTE_Y,muted,available);
        paint.setStyle(Paint.Style.FILL);
    }
    /** Replace only the dial and percentage in a cached 416-unit widget frame. */
    static void drawPreview(android.content.Context context,Canvas canvas,Paint paint,
            android.graphics.Shader backdrop,int percent,boolean muted,boolean held){
        paint.setShader(backdrop);
        paint.setColor(android.graphics.Color.WHITE);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(30f);
        canvas.drawArc(TRACK,PodVolumeArc.START,PodVolumeArc.SWEEP,false,paint);
        paint.setStyle(Paint.Style.FILL);
        canvas.drawRect(125f,152f,291f,224f,paint);
        paint.setShader(null);
        draw(canvas,paint,percent,muted,true,held);
        SafeBitmapText.get(context).draw(canvas,paint,percent+"%",208f,212f,52f,
                PodUi.TEXT,Paint.Align.CENTER,true);
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(android.graphics.Color.WHITE);
    }
    static void speaker(Canvas canvas,Paint paint,float x,float y,boolean muted,boolean available){
        paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(2.8f);paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setColor(available?PodUi.SECONDARY:PodUi.BORDER);
        Path shape = x == PodVolumeArc.X && y == PodVolumeArc.MUTE_Y ? DIAL_SPEAKER : speakerPath(x, y);
        canvas.drawPath(shape,paint);
        if(muted){canvas.drawLine(x+7,y-7,x+20,y+7,paint);canvas.drawLine(x+20,y-7,x+7,y+7,paint);}
        else{
            canvas.drawArc(x-6,y-9,x+12,y+9,-55,110,false,paint);
            canvas.drawArc(x-13,y-16,x+19,y+16,-55,110,false,paint);
        }
    }
    private static Path speakerPath(float x, float y) {
        Path shape=new Path();shape.moveTo(x-17,y-6);shape.lineTo(x-10,y-6);
        shape.lineTo(x,y-14);shape.lineTo(x,y+14);shape.lineTo(x-10,y+6);
        shape.lineTo(x-17,y+6);shape.close();
        return shape;
    }
}
