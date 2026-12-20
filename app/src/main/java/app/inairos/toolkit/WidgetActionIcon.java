package app.inairos.toolkit;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;

/** Toolkit-owned vector actions; provider/app icons are never replaced. */
final class WidgetActionIcon extends Drawable {
    private final int kind;private final Paint p=new Paint(3);private final Path path=new Path();
    WidgetActionIcon(int kind,int color){this.kind=kind;p.setColor(color);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1.7f);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);}
    @Override public void draw(Canvas c){
        if(getBounds().width()<=0||getBounds().height()<=0)return;
        c.save();c.translate(getBounds().left,getBounds().top);c.scale(getBounds().width()/20f,getBounds().height()/20f);path.rewind();
        // 20-unit grid, 2.5-unit safe margin, one stroke weight shared by all four kinds.
        if(kind==0){c.drawRoundRect(2.5f,2.5f,17.5f,17.5f,4,4,p);c.drawLine(6.5f,10,13.5f,10,p);c.drawLine(10,6.5f,10,13.5f,p);}
        else if(kind==1){c.drawLine(3,6,17,6,p);path.moveTo(13,2.5f);path.lineTo(17,6);path.lineTo(13,9.5f);c.drawPath(path,p);path.rewind();c.drawLine(17,14,3,14,p);path.moveTo(7,10.5f);path.lineTo(3,14);path.lineTo(7,17.5f);c.drawPath(path,p);}
        else if(kind==2){for(int i=0;i<3;i++){float y=4+i*6,x=i%2==0?7:13;c.drawLine(2.5f,y,x-2.4f,y,p);c.drawLine(x+2.4f,y,17.5f,y,p);c.drawCircle(x,y,2.1f,p);}}
        else{c.drawLine(3,5,17,5,p);c.drawLine(7.5f,2.5f,12.5f,2.5f,p);path.moveTo(5,5);path.lineTo(6,17);path.lineTo(14,17);path.lineTo(15,5);c.drawPath(path,p);c.drawLine(8.5f,8.5f,8.5f,13.5f,p);c.drawLine(11.5f,8.5f,11.5f,13.5f,p);}
        c.restore();
    }
    @Override public void setAlpha(int alpha){p.setAlpha(alpha);invalidateSelf();}
    @Override public void setColorFilter(ColorFilter filter){p.setColorFilter(filter);invalidateSelf();}
    @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
}
