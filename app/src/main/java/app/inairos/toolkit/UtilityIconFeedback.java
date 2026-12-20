package app.inairos.toolkit;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;

/** Glyph-only brightness, bounded inside the fixed ring; never changes tool availability. */
final class UtilityIconFeedback {
    static final float RADIUS=28.5f;
    private UtilityIconFeedback(){}
    static Paint layerPaint(){
        Paint paint=new Paint();
        paint.setColorFilter(new ColorMatrixColorFilter(new float[]{
                .82f,0,0,0,45.9f,0,.82f,0,0,45.9f,0,0,.82f,0,45.9f,0,0,0,1,0}));
        return paint;
    }
    static void apply(Bitmap frame,int tool){
        float cx=UtilityToolArc.x(tool),cy=UtilityToolArc.y(tool);
        for(int y=Math.max(0,(int)cy-29);y<Math.min(frame.getHeight(),cy+30);y++){
            for(int x=Math.max(0,(int)cx-29);x<Math.min(frame.getWidth(),cx+30);x++){
                if(Math.hypot(x+.5f-cx,y+.5f-cy)>RADIUS)continue;
                int value=frame.getPixel(x,y),r=Color.red(value),g=Color.green(value),b=Color.blue(value);
                // Existing dark circle/gradient fills are untouched. This affects only
                // the glyph's visible ink; dim tools stay neutral, not falsely enabled.
                if(Math.max(r,Math.max(g,b))<=70)continue;
                frame.setPixel(x,y,Color.argb(Color.alpha(value),Math.round(r*.82f+45.9f),
                        Math.round(g*.82f+45.9f),Math.round(b*.82f+45.9f)));
            }
        }
    }
}
