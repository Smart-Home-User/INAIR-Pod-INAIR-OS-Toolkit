package app.inairos.toolkit;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import androidx.core.graphics.ColorUtils;

/** Shared paint-only chrome. Callers retain their existing scrolling and hit geometry. */
final class ScrollRailArtwork {
    record Palette(int track, int thumb, int active, int disabled) {}
    static final Palette PAGE=palette(PodUi.BG,PodUi.BORDER,PodUi.BLUE);
    /** Pod rails: same visible opaque thumb/arrows, but a faint translucent groove over the page backdrop. */
    static final Palette POD=quietTrack(palette(0xFF0A0F15,PodUi.SURFACE,PodUi.ACTIVE));

    private static Palette quietTrack(Palette base) {
        return new Palette(ColorUtils.setAlphaComponent(base.track(),0x99),base.thumb(),base.active(),base.disabled());
    }

    static Palette palette(int surface,int track,int accent) {
        int background=Color.alpha(surface)==0?PodUi.SURFACE:ColorUtils.setAlphaComponent(surface,255);
        int quiet=ColorUtils.blendARGB(accent,PodUi.SECONDARY,.35f);
        // Keep a visible thumb even when a caller supplies a low-contrast accent.
        for(int i=0;i<8&&ColorUtils.calculateContrast(quiet,background)<3.0;i++)
            quiet=ColorUtils.blendARGB(quiet,PodUi.TEXT,.2f);
        return new Palette(ColorUtils.blendARGB(track,PodUi.SECONDARY,.18f),quiet,
                ColorUtils.blendARGB(quiet,PodUi.TEXT,.30f),
                ColorUtils.blendARGB(track,PodUi.SECONDARY,.30f));
    }

    static void track(Canvas c,Paint p,float x,float top,float bottom,
            float thumbTop,float thumbHeight,float scale,Palette colors,boolean active) {
        if(bottom<=top||scale<=0)return;
        p.setStyle(Paint.Style.FILL);
        float line=scale,half=3f*scale;
        p.setColor(colors.track());
        c.drawRoundRect(x-line,top,x+line,bottom,line,line,p);
        float height=Math.max(0f,Math.min(bottom-top,thumbHeight));
        float y=Math.max(top,Math.min(bottom-height,thumbTop));
        p.setColor(active?colors.active():colors.thumb());
        c.drawRoundRect(x-half,y,x+half,y+height,half,half,p);
    }

    static void arrows(Canvas c,Paint p,float x,float upY,float downY,float scale,
            Palette colors,boolean canUp,boolean canDown,boolean active) {
        arrow(c,p,x,upY,scale,true,canUp,colors,active);
        arrow(c,p,x,downY,scale,false,canDown,colors,active);
        p.setStyle(Paint.Style.FILL);
    }
    private static void arrow(Canvas c,Paint p,float x,float y,float scale,boolean up,
            boolean enabled,Palette colors,boolean active) {
        p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1.8f*scale);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setColor(enabled?(active?colors.active():colors.thumb()):colors.disabled());
        float dx=5.5f*scale,dy=3.5f*scale,sign=up?1f:-1f;
        c.drawLine(x-dx,y+sign*dy,x,y-sign*dy,p);
        c.drawLine(x,y-sign*dy,x+dx,y+sign*dy,p);
    }
    private ScrollRailArtwork() {}
}
