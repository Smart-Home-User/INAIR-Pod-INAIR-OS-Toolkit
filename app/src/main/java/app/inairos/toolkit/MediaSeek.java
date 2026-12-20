package app.inairos.toolkit;

import android.graphics.*;
import android.content.Context;
import android.view.MotionEvent;
import android.media.session.PlaybackState;

/** Shared 416px slider geometry, validation, and release-only gesture contract. */
final class MediaSeek {
    static final float Y=319+MediaWidgetLayout.TOP_OFFSET;
    /** The remote icon, when there is one, takes the start of the row. */
    static float left(String[] state){return MediaWidgetLayout.remote(state)?142:108;}
    static float right(String[] state){return MediaWidgetLayout.remote(state)?322:308;}
    interface Commit {void seek(String commandToken,String identity,int permille);}
    static boolean available(String[] s){
        if(s==null||s.length<7)return false;
        try{
            long duration=Long.parseLong(s[6]),position=Long.parseLong(s[5]);
            return duration>0&&position>=0&&position<=duration;
        }catch(RuntimeException e){return false;}
    }
    static boolean supported(String[] s){
        try{return available(s)&&s.length>=8&&s[0]!=null&&s[1]!=null&&s[2]!=null&&!s[7].isEmpty()
            &&(Long.parseLong(s[4])&PlaybackState.ACTION_SEEK_TO)!=0;
        }catch(RuntimeException e){return false;}
    }
    static String identity(String[] s){
        if(!supported(s))return "";StringBuilder b=new StringBuilder();
        for(int i:new int[]{0,1,2,6,7})b.append(s[i].length()).append(':').append(s[i]);return b.toString();
    }
    static long target(long duration,int fraction){return duration<=0||fraction<0||fraction>1000?-1:
        (long)(duration*(fraction/1000d));}
    static boolean hit(String[] state,float x,float y){
        return x>=left(state)-(MediaWidgetLayout.remote(state)?4:10)&&x<=right(state)+10&&y>=Y-20&&y<=Y+26;
    }
    /** A sideways swipe starting here doesn't turn the page (the seek bar, a little above it, its times). */
    static boolean guards(String[] state,float x,float y){
        return Float.isFinite(x)&&Float.isFinite(y)&&x>=left(state)-20&&x<=right(state)+20&&y>=Y-32&&y<=Y+26;
    }
    static int fraction(String[] state,float x){
        float left=left(state);
        return Math.round(Math.max(0,Math.min(1,(x-left)/(right(state)-left)))*1000);
    }
    // Reuse drawing objects for a continuous drag. A drag never owns another view’s paint.
    private static final class Track {
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Shader background = PodWidgetBackground.shader();
    }
    static final class Drag {
        private Track track;
        boolean active;String token="",commandToken="";int fraction;
        // Freeze the five immutable identity fields at touch-down. Compare them
        // directly during moves and redraws, even if the caller reuses the array.
        private String source,title,subtitle,duration,session;
        void cancel(){
            active=false;token="";commandToken="";
            source=title=subtitle=duration=session=null;
        }
        void invalidate(){commandToken="";}
        boolean matches(String[] state){return active&&!commandToken.isEmpty()
            &&commandToken.equals(MediaCommandIdentity.token(state))&&supported(state)
            &&state[0].equals(source)&&state[1].equals(title)&&state[2].equals(subtitle)
            &&state[6].equals(duration)&&state[7].equals(session);}
        boolean event(int action,float x,float y,String[] state,Commit commit){
            if(action==MotionEvent.ACTION_DOWN){
                cancel();if(!hit(state,x,y)||!supported(state)||MediaCommandIdentity.token(state).isEmpty())return false;
                source=state[0];title=state[1];subtitle=state[2];duration=state[6];session=state[7];
                active=true;token=identity(state);commandToken=MediaCommandIdentity.token(state);
                fraction=MediaSeek.fraction(state,x);return true;
            }
            if(!active)return false;
            if(!matches(state))invalidate();
            if(action==MotionEvent.ACTION_CANCEL||action==MotionEvent.ACTION_POINTER_DOWN
                    ||action==MotionEvent.ACTION_POINTER_UP){cancel();return true;}
            if(action==MotionEvent.ACTION_MOVE||action==MotionEvent.ACTION_UP){
                fraction=MediaSeek.fraction(state,x);
                if(action==MotionEvent.ACTION_UP){String expected=token,expectedCommand=commandToken;
                    boolean valid=matches(state)&&y>=Y-34&&y<=Y+31;
                    int value=fraction;cancel();if(valid)commit.seek(expectedCommand,expected,value);
                }
            }return true;
        }
    }
    static void draw(Context context,Canvas c,String[] state,Drag drag){
        if(!available(state))return;
        boolean seekable=supported(state);
        long duration=Long.parseLong(state[6]),position=Long.parseLong(state[5]);
        if(drag.matches(state)&&seekable)position=target(duration,drag.fraction);
        float left=left(state),right=right(state);
        if (drag.track == null) drag.track = new Track();
        Paint p = drag.track.paint;
        p.reset();
        p.setAntiAlias(true);
        p.setShader(drag.track.background);
        c.drawRect(left-11,Y-22,right+11,Y+30,p);
        p.setShader(null);
        p.setStrokeWidth(4);p.setStrokeCap(Paint.Cap.ROUND);p.setColor(Color.rgb(42,56,67));c.drawLine(left,Y,right,Y,p);
        float thumb=left+(right-left)*Math.max(0,Math.min(1,position/(float)duration));
        p.setColor(seekable?MediaWidgetLayout.PROGRESS_COLOR:PodUi.SECONDARY);c.drawLine(left,Y,thumb,Y,p);
        if(seekable){p.setColor(PodUi.TEXT);c.drawCircle(thumb,Y,drag.active?7:5,p);}
        // app_process must never load/measure native fonts, including slider timestamps.
        if(SafeBitmapText.required(context)) {
            SafeBitmapText text=SafeBitmapText.get(context);
            text.draw(c,p,time(position),left,Y+23,12,PodUi.SECONDARY,Paint.Align.LEFT,false);
            text.draw(c,p,time(duration),right,Y+23,12,PodUi.SECONDARY,Paint.Align.RIGHT,false);
        } else {
            // The previous duration was right-aligned. Reset the position origin explicitly on reuse.
            p.setTextAlign(Paint.Align.LEFT);
            p.setTypeface(PodFonts.regular());p.setTextSize(12);p.setColor(PodUi.SECONDARY);
            c.drawText(time(position),left,Y+23,p);p.setTextAlign(Paint.Align.RIGHT);c.drawText(time(duration),right,Y+23,p);
        }
    }
    private static String time(long ms) {
        long seconds = Math.max(0, ms / 1000);
        long minutes = seconds / 60;
        StringBuilder text = new StringBuilder(8);
        if (minutes >= 60) {
            text.append(minutes / 60).append(':');
            minutes %= 60;
            if (minutes < 10) text.append('0');
        }
        text.append(minutes).append(':');
        if (seconds % 60 < 10) text.append('0');
        return text.append(seconds % 60).toString();
    }
}
