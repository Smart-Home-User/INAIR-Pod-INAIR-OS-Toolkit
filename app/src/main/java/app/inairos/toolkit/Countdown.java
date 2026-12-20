package app.inairos.toolkit;

import android.graphics.Canvas;
import android.graphics.Paint;
import java.util.Locale;

/** The time left in a search or a wait, at the end of a page's status line. */
final class Countdown {
    private static final String SEPARATOR=" · ";
    private Countdown(){}
    static String left(long until,long now){
        long seconds=Math.max(0,(until-now+999)/1000);
        return seconds<60?seconds+"s":String.format(Locale.ROOT,"%d:%02d",seconds/60,seconds%60);
    }
    static String text(String what,long until,long now){return what+SEPARATOR+left(until,now);}
    /** Milliseconds until the text changes, or 0 once the time is up. */
    static long next(long until,long now){return until<=now?0:(until-now-1)%1000+1;}

    /** Draws a status line centered on x, with its time in the main text color. */
    static void draw(Canvas c,Paint p,SafeBitmapText f,String status,float x,float y,float size,int color,boolean bold){
        int split=split(status);
        if(split<0){f.draw(c,p,status,x,y,size,color,Paint.Align.CENTER,bold);return;}
        String what=status.substring(0,split),time=status.substring(split);
        float width=f.width(what,size,bold),left=x-(width+f.width(time,size,true))/2;
        f.draw(c,p,what,left,y,size,color,Paint.Align.LEFT,bold);
        f.draw(c,p,time,left+width,y,size,PodUi.TEXT,Paint.Align.LEFT,true);
    }
    /** The same, starting at {@code left} (a line with an action at its other end). */
    static void drawLeft(Canvas c,Paint p,SafeBitmapText f,String status,float left,float y,float size,int color,boolean bold){
        int split=split(status);
        if(split<0){f.draw(c,p,status,left,y,size,color,Paint.Align.LEFT,bold);return;}
        String what=status.substring(0,split),time=status.substring(split);
        f.draw(c,p,what,left,y,size,color,Paint.Align.LEFT,bold);
        f.draw(c,p,time,left+f.width(what,size,bold),y,size,PodUi.TEXT,Paint.Align.LEFT,true);
    }
    /** Where the time starts, or -1 for a status without one. */
    static int split(String status){
        int at=status.lastIndexOf(SEPARATOR)+SEPARATOR.length();
        return at>=SEPARATOR.length() && status.substring(at).matches("[0-9]+s|[0-9]+:[0-9]{2}")?at:-1;
    }
}
