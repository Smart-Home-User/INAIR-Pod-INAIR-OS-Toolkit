package app.inairos.toolkit;

import android.content.Context;
import android.graphics.*;
import android.view.View;

/** Small glyph with a separate generous, borderless hit area. */
final class WidgetHelpIcon extends View {
    private static final float RING_RADIUS_DP=10f,RING_STROKE_DP=1.6f;
    static final float OUTER_RADIUS_DP=RING_RADIUS_DP+RING_STROKE_DP/2f;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    /** On a tinted title strip: the strip's hover look (light-grey fill, cyan ring and mark). */
    private boolean onStrip;
    void setOnStrip(boolean onStrip){this.onStrip=onStrip;invalidate();}
    WidgetHelpIcon(Context c){super(c);setClickable(true);setFocusable(true);setDefaultFocusHighlightEnabled(false);
        setContentDescription("Widget help & troubleshooting");setTooltipText("Widget help & troubleshooting");}
    @Override protected void drawableStateChanged(){super.drawableStateChanged();invalidate();}
    float glyphRadius() { return OUTER_RADIUS_DP * glyphScale(); }
    private float glyphScale() {
        // Match the normal glyph in roomy rows and fit it inside shorter headings.
        float halfSize = Math.min(getWidth(), getHeight()) / 2f;
        return Math.min(PodUi.scale(getContext()), halfSize / (OUTER_RADIUS_DP + 1f));
    }
    @Override protected void onDraw(Canvas c){
        float x=getWidth()/2f,y=getHeight()/2f;
        float u=glyphScale();
        // The ring fills with the soft blue and turns blue on hover or press.
        // Drawn inside the ring, so the icon keeps its size and its two-space gap from a title.
        if(isHovered()||isPressed()){
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(onStrip?(isPressed()?PodUi.STRIP_ICON_PRESS:PodUi.STRIP_ICON_HOVER)
                    :(isPressed()?PodUi.SOFT_PRESS_FILL:PodUi.HOVER_FILL));
            c.drawCircle(x,y,RING_RADIUS_DP*u,paint);
        }
        paint.setColor(isPressed()?PodUi.TEXT:isHovered()?(onStrip?PodUi.CYAN:PodUi.HOVER_EDGE):isFocused()?0xFFCDD2DA:PodUi.SECONDARY);
        paint.setStrokeWidth(RING_STROKE_DP*u);paint.setStyle(Paint.Style.STROKE);c.drawCircle(x,y,RING_RADIUS_DP*u,paint);
        paint.setStyle(Paint.Style.FILL);paint.setTextSize(15*u);paint.setTypeface(Typeface.DEFAULT);paint.setTextAlign(Paint.Align.CENTER);
        c.drawText("?",x,y-(paint.ascent()+paint.descent())/2,paint);
    }
}
