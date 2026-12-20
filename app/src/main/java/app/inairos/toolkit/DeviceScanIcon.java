package app.inairos.toolkit;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.*;
import android.view.View;
import android.view.animation.LinearInterpolator;

/** Borderless refresh action; animation exists only while an attached page scans. */
final class DeviceScanIcon extends View {
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private ValueAnimator animator;
    private float angle;
    DeviceScanIcon(Context c){super(c);setClickable(true);setFocusable(true);
        setContentDescription("Scan for devices");setTooltipText("Scan for devices");}
    void scanning(boolean busy){
        if(animator!=null){animator.cancel();animator=null;}
        angle=0;setEnabled(!busy);
        setContentDescription(busy?"Scanning for devices":"Scan for devices");
        if(busy&&isAttachedToWindow()){
            animator=ValueAnimator.ofFloat(0,360);animator.setDuration(1200);
            animator.setRepeatCount(ValueAnimator.INFINITE);animator.setInterpolator(new LinearInterpolator());
            animator.addUpdateListener(a->{angle=(float)a.getAnimatedValue();invalidate();});animator.start();
        }invalidate();
    }
    @Override protected void drawableStateChanged(){super.drawableStateChanged();invalidate();}
    @Override protected void onDraw(Canvas canvas){
        super.onDraw(canvas);
        drawGlyph(canvas,paint,getWidth()/2f,getHeight()/2f,PodUi.dp(getContext(),1),angle,
                isHovered()||isFocused()||isPressed()?PodUi.TEXT:PodUi.SECONDARY);
    }
    static void drawGlyph(Canvas canvas,Paint paint,float x,float y,float s,float angle,int color){
        float r=9*s;canvas.save();canvas.translate(x,y);canvas.rotate(angle);
        paint.setColor(color);
        paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(2*s);paint.setStrokeCap(Paint.Cap.ROUND);
        canvas.drawArc(new RectF(-r,-r,r,r),40,290,false,paint);
        Path arrow=new Path();arrow.moveTo(3*s,-5*s);arrow.lineTo(8*s,-5*s);arrow.lineTo(8*s,-10*s);
        canvas.drawPath(arrow,paint);canvas.restore();
    }
    @Override protected void onDetachedFromWindow(){scanning(false);super.onDetachedFromWindow();}
}
