package app.inairos.toolkit;

import android.graphics.*;

/** A Pod page with nothing on it yet: a quiet outline, what's missing, and one cyan action. */
final class PodEmptyFace {
    static final int TV=0, STREAMING=1, WIDGET=2, PHOTO=3;
    static final String WIDGET_TITLE="No widget yet", WIDGET_LINK="Add widget",
            PHOTO_TITLE="No photo yet", PHOTO_LINK="Choose photo", NEW_PHOTO_LINK="Choose new photo",
            NOTE="Opens on your external display";
    static final float NOTE_BASELINE=322, NOTE_GAP=16;

    /** Draws "+ label", centered on (centerX, centerY) and reduced when needed to fit maxWidth. */
    static void link(Canvas c,Paint p,SafeBitmapText f,String label,float centerX,float centerY,float size,float maxWidth){
        while(size>12 && linkWidth(f,label,size)>maxWidth)size--;
        float arm=size*.375f,left=centerX-linkWidth(f,label,size)/2;
        p.setShader(null);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(size*.15f);p.setStrokeCap(Paint.Cap.ROUND);p.setColor(PodUi.CYAN);
        c.drawLine(left,centerY,left+2*arm,centerY,p);c.drawLine(left+arm,centerY-arm,left+arm,centerY+arm,p);
        p.setStrokeCap(Paint.Cap.BUTT);p.setStyle(Paint.Style.FILL);
        f.draw(c,p,label,left+size*1.15f,centerY-f.bounds("P",size,true).centerY(),size,PodUi.CYAN,Paint.Align.LEFT,true);
    }
    static float linkWidth(SafeBitmapText f,String label,float size){return size*1.15f+f.width(label,size,true);}

    /** A cyan "label ›" link that opens something (no + : nothing is added). */
    static void openLink(Canvas c,Paint p,SafeBitmapText f,String label,float centerX,float centerY,float size,float maxWidth){
        while(size>12 && openLinkWidth(f,label,size)>maxWidth)size--;
        float left=centerX-openLinkWidth(f,label,size)/2,textWidth=f.width(label,size,true);
        p.setShader(null);p.setStyle(Paint.Style.FILL);
        f.draw(c,p,label,left,centerY-f.bounds("P",size,true).centerY(),size,PodUi.CYAN,Paint.Align.LEFT,true);
        float arm=size*.28f,x=left+textWidth+size*.55f;
        p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(size*.13f);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);p.setColor(PodUi.CYAN);
        Path chevron=new Path();chevron.moveTo(x-arm*.5f,centerY-arm);chevron.lineTo(x+arm*.5f,centerY);chevron.lineTo(x-arm*.5f,centerY+arm);
        c.drawPath(chevron,p);
        p.setStrokeCap(Paint.Cap.BUTT);p.setStrokeJoin(Paint.Join.MITER);p.setStyle(Paint.Style.FILL);
    }
    static float openLinkWidth(SafeBitmapText f,String label,float size){return f.width(label,size,true)+size*.85f;}

    static void icon(Canvas c,Paint p,int kind,float centerY){
        c.save();c.translate(208,centerY);
        Path shape=new Path(),lines=new Path();
        switch(kind){
            case WIDGET -> {
                shape.addRoundRect(new RectF(-36,-32,-4,-4),7,7,Path.Direction.CW);
                shape.addRoundRect(new RectF(4,-32,36,-4),7,7,Path.Direction.CW);
                shape.addRoundRect(new RectF(-36,4,36,32),7,7,Path.Direction.CW);
            }
            case PHOTO -> {
                shape.addRoundRect(new RectF(-40,-29,40,29),9,9,Path.Direction.CW);
                lines.addCircle(-20,-11,5.5f,Path.Direction.CW);
                lines.moveTo(-36,23);lines.lineTo(-14,5);lines.lineTo(-1,16);lines.lineTo(14,2);lines.lineTo(36,23);
            }
            default -> {
                shape.addRoundRect(new RectF(-40,-30,40,20),8,8,Path.Direction.CW);
                lines.moveTo(0,20);lines.lineTo(0,30);lines.moveTo(-16,30);lines.lineTo(16,30);
                if(kind==STREAMING){lines.moveTo(-6,-15);lines.lineTo(9,-5);lines.lineTo(-6,5);lines.close();}
            }
        }
        p.setShader(null);p.setStyle(Paint.Style.FILL);p.setColor(0xff15202a);c.drawPath(shape,p);
        p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(2.4f);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);
        p.setColor(0xff8294a4);c.drawPath(shape,p);c.drawPath(lines,p);
        p.setStrokeCap(Paint.Cap.BUTT);p.setStrokeJoin(Paint.Join.MITER);p.setStyle(Paint.Style.FILL);
        c.restore();
    }

    /**
     * The Android Widget and Wallpaper pages. While setup waits for a display the page moves up: two lines replace
     * the note and Cancel sits under them, in the Change photo page's Keep button place (above the footer band).
     */
    static void page(Canvas c,Paint p,SafeBitmapText f,int kind,String waiting,String next){
        if(waiting.isEmpty()){
            icon(c,p,kind,182);
            f.draw(c,p,kind==WIDGET?WIDGET_TITLE:PHOTO_TITLE,208,249,18,PodUi.TEXT,Paint.Align.CENTER,true);
            link(c,p,f,kind==WIDGET?WIDGET_LINK:PHOTO_LINK,208,284,16,260);
            f.draw(c,p,NOTE,208,NOTE_BASELINE,12,PodUi.SECONDARY,Paint.Align.CENTER,false);
            return;
        }
        icon(c,p,kind,WAIT_ICON);
        f.draw(c,p,kind==WIDGET?WIDGET_TITLE:PHOTO_TITLE,208,WAIT_TITLE,18,PodUi.TEXT,Paint.Align.CENTER,true);
        link(c,p,f,kind==WIDGET?WIDGET_LINK:PHOTO_LINK,208,WAIT_LINK,16,260);
        waiting(c,p,f,waiting,next,PodWallpaperLayout.CHANGE_HINT_BASELINE);
        pill(c,p,f,CANCEL);
    }
    static final String CANCEL="Cancel";
    /** The waiting page's icon centre, title baseline and link centre (moved up to make room for Cancel). */
    static final float WAIT_ICON=160, WAIT_TITLE=222, WAIT_LINK=252;
    /** Cancel / Keep current photo: the same pill (PodWallpaperLayout.KEEP_*). */
    static void pill(Canvas c,Paint p,SafeBitmapText f,String label){
        RectF r=new RectF(PodWallpaperLayout.KEEP_LEFT,PodWallpaperLayout.KEEP_TOP,PodWallpaperLayout.KEEP_RIGHT,PodWallpaperLayout.KEEP_BOTTOM);
        float radius=r.height()/2f;
        p.setShader(null);p.setStyle(Paint.Style.FILL);p.setColor(PodUi.SURFACE_RAISED);c.drawRoundRect(r,radius,radius,p);
        p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1.5f);p.setColor(PodUi.BORDER);c.drawRoundRect(r,radius,radius,p);
        p.setStyle(Paint.Style.FILL);
        f.draw(c,p,label,208,r.centerY()+4.5f,PodWallpaperLayout.KEEP_TEXT_SIZE,PodUi.CYAN,Paint.Align.CENTER,false);
    }
    /** The Cancel pill's tap area (with the Keep button's slop); pure. */
    static boolean cancelHit(float x,float y){return PodWallpaperLayout.keepHit(x,y);}
    static void waiting(Canvas c,Paint p,SafeBitmapText f,String waiting,String next,float baseline){
        Countdown.draw(c,p,f,waiting,208,baseline,13,PodUi.WARNING,false);
        f.draw(c,p,next,208,baseline+NOTE_GAP,12,PodUi.WARNING,Paint.Align.CENTER,false);
    }
    private PodEmptyFace(){}
}
