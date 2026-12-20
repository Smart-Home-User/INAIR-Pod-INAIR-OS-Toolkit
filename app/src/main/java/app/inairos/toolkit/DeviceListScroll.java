package app.inairos.toolkit;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.MotionEvent;
import java.util.function.IntConsumer;

/** Continuously scrolling TV setup and device lists in the 416-unit Pod coordinate space. */
final class DeviceListScroll {
    static final int BASE=12, POS=13, END=14, SLOTS=6;
    /** Starts a row that names the group below it. Such a row has no button. */
    static final char HEADER='\u001e';
    /** Starts a row with a checkbox at its right, ticked or not (a tap toggles it). */
    static final char CHECK_ON='\u0011',CHECK_OFF='\u0012';
    static String check(boolean on){return String.valueOf(on?CHECK_ON:CHECK_OFF);}
    /** Separates a paired device's name from its kind, shown on the right. */
    private static final int ROW=48, RAIL=339, LEFT=67, RIGHT=349, SCROLL_RIGHT=319;
    /**
     * A setup list with a link above its title (Choose a template's IR hub) sits higher and reaches further down: RAISE
     * holds a token with no action, and its geometry is RAISED.
     */
    static final int RAISE=23,RAISED=-1;
    static boolean raised(int[] keys){
        return keys!=null && keys.length>RAISE && keys[0]==LgRemotePanel.PLATFORMS && LgRemotePanel.token(keys[RAISE]);
    }
    /** The geometry a frame's list uses: its mode, or RAISED. */
    static int geometry(int[] keys){return raised(keys)?RAISED:keys[0];}
    /** Paired devices sit under the All / TVs / Streaming devices tabs. Setup lists start under their title. */
    private static int top(int mode){return mode==LgRemotePanel.PAIRED?205:mode==RAISED?130:148;}
    private static int bottom(int mode){return mode==LgRemotePanel.PAIRED?349:mode==RAISED?356:323;}
    private static int view(int mode){return bottom(mode)-top(mode);}
    private static int trackTop(int mode){return top(mode)+22;}
    private static int trackBottom(int mode){return bottom(mode)-23;}
    private boolean contact,moved,rail,thumb;
    private long downTime;
    private int start,base,rows,last,mode;
    private float downX,downY,grab;
    static int limit(int mode,int count){return Math.max(0,count*ROW-view(mode));}
    static boolean enabled(int[] keys){
        if(keys==null || keys.length!=LgRemotePanel.LENGTH ||
                keys[0]!=LgRemotePanel.PLATFORMS && keys[0]!=LgRemotePanel.PAIRED ||
                !LgRemotePanel.token(keys[BASE]) || !LgRemotePanel.token(keys[END]) ||
                keys[POS]<keys[BASE] || keys[POS]>keys[END])return false;
        // A raised list short enough to fit doesn't scroll: its range is empty.
        if(raised(keys) && keys[END]==keys[BASE])return true;
        return keys[END]>keys[BASE] && (keys[END]-keys[BASE]+view(geometry(keys)))%ROW==0;
    }
    static int rowTop(int index){return index*ROW;}
    static int first(int position){return position/ROW;}
    static int slot(int index){return LgRemotePanel.FIRST+index%SLOTS;}
    static boolean visible(int mode,int index,int position){return rowTop(index)<position+view(mode) && rowTop(index+1)>position;}
    /** The row under a touch on a list that fits without scrolling, or -1. */
    static int rowAt(int mode,float x,float y){
        if(x<LEFT-5||x>RIGHT+5||y<top(mode)||y>=bottom(mode))return -1;
        int at=(int)(y-top(mode));
        return at%ROW>=2 && at%ROW<44?at/ROW:-1;
    }
    private static float thumbHeight(int mode,int count){
        return Math.max(24f,(trackBottom(mode)-trackTop(mode))*view(mode)/(float)(count*ROW));
    }
    private static float thumbY(int mode,int count,int position){
        return trackTop(mode)+(trackBottom(mode)-trackTop(mode)-thumbHeight(mode,count))*position/Math.max(1,limit(mode,count));
    }
    static void draw(Canvas c,Paint p,SafeBitmapText font,LgRemotePanel.Frame frame){
        int[] keys=frame.keys();
        int mode=geometry(keys),count=frame.rows().length,offset=keys[POS]-keys[BASE],top=top(mode),bottom=bottom(mode);
        boolean paired=keys[0]==LgRemotePanel.PAIRED,scrolls=limit(mode,count)>0;
        int left=LEFT+(scrolls?1:0),right=scrolls?SCROLL_RIGHT:RIGHT;
        int save=c.save();c.clipRect(left-5,top,right+3,bottom);
        for(int i=first(offset); i<count && visible(mode,i,offset);i++){
            int y=top+i*ROW-offset;
            String row=frame.rows()[i];
            if(!row.isEmpty() && row.charAt(0)==HEADER){header(c,p,font,row.substring(1),left,right,y);continue;}
            String name=row,detail=frame.detail(i);
            boolean connected=paired && frame.live() && i==frame.selectedRow();
            p.setStyle(Paint.Style.FILL);p.setColor(PodWidgetControlPalette.FILL);
            c.drawRoundRect(left,y+2,right,y+44,14,14,p);
            p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1.3f);
            p.setColor(!paired && i==frame.selectedRow()?PodUi.ACTIVE:PodWidgetControlPalette.BORDER);
            c.drawRoundRect(left,y+2,right,y+44,14,14,p);p.setStyle(Paint.Style.FILL);
            int color=keys[slot(i)]!=0?PodUi.TEXT:PodUi.SECONDARY;
            if(!paired && !name.isEmpty() && (name.charAt(0)==CHECK_ON || name.charAt(0)==CHECK_OFF)){
                font.draw(c,p,font.ellipsize(name.substring(1),right-left-70,15,false),left+18,y+28,15,color,Paint.Align.LEFT,false);
                checkbox(c,p,right-34,y+13,name.charAt(0)==CHECK_ON);
                continue;
            }
            if(!paired && detail.isEmpty()){
                boolean opens=LgRemotePanel.UNTESTED.equals(name);
                font.draw(c,p,font.ellipsize(name,235,15,false),194,y+28,15,color,Paint.Align.CENTER,false);
                if(opens)PodKeyArtwork.chevron(c,right-19,y+23,90,.62f,color,3.2f);
                continue;
            }
            int end=right-16;
            if(connected){
                font.draw(c,p,"Connected",end,y+27,12,PodUi.SUCCESS,Paint.Align.RIGHT,false);
                end-=Math.round(font.width("Connected",12,false))+10;
                p.setColor(PodUi.SUCCESS);c.drawCircle(end+2,y+23,3,p);
                end-=10;
            }
            if(detail.isEmpty()){font.draw(c,p,font.ellipsize(name,end-left-16,15,false),left+16,y+28,15,color,Paint.Align.LEFT,false);continue;}
            // Two lines in the same row: the name, and the address in smaller grey text under it.
            font.draw(c,p,font.ellipsize(name,end-left-16,14,false),left+16,y+21,14,color,Paint.Align.LEFT,false);
            font.draw(c,p,font.ellipsize(detail,right-left-32,11.5f,false),left+16,y+36,11.5f,PodUi.SECONDARY,Paint.Align.LEFT,false);
        }
        c.restoreToCount(save);
        if(scrolls){
            ScrollRailArtwork.track(c,p,RAIL,trackTop(mode),trackBottom(mode),thumbY(mode,count,offset),thumbHeight(mode,count),1,ScrollRailArtwork.POD,false);
            ScrollRailArtwork.arrows(c,p,RAIL,top+3,bottom-3,1,ScrollRailArtwork.POD,offset>0,offset<limit(mode,count),false);
        }
    }
    /** A 20-unit checkbox: filled blue with a tick when on, an outline when off. */
    private static void checkbox(Canvas c,Paint p,float l,float t,boolean on){
        android.graphics.RectF box=new android.graphics.RectF(l,t,l+20,t+20);
        if(on){
            p.setStyle(Paint.Style.FILL);p.setColor(0xff5fa8f0);c.drawRoundRect(box,5,5,p);
            p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(2.4f);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);
            p.setColor(0xff0b1420);
            android.graphics.Path tick=new android.graphics.Path();
            tick.moveTo(l+5,t+10);tick.lineTo(l+9,t+14);tick.lineTo(l+15,t+6);c.drawPath(tick,p);
        }else{
            p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(2f);p.setColor(0xff7d858c);c.drawRoundRect(box,5,5,p);
        }
        p.setStyle(Paint.Style.FILL);
    }
    /** A centered group name between two thin lines, sitting just above the group's first row. */
    private static void header(Canvas c,Paint p,SafeBitmapText font,String name,int left,int right,int y){
        float center=(left+right)/2f,half=font.width(name,13,true)/2f+9,line=y+26;
        font.draw(c,p,name,center,y+30,13,PodUi.SECONDARY,Paint.Align.CENTER,true);
        p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1.1f);p.setColor(0xff33414b);
        c.drawLine(left+16,line,center-half,line,p);c.drawLine(center+half,line,right-16,line,p);
        p.setStyle(Paint.Style.FILL);
    }
    void cancel(){contact=false;}
    private void scroll(float value,IntConsumer send){
        int next=Math.max(0,Math.min(limit(mode,rows),Math.round(value)));
        if(next!=last){last=next;send.accept(base+next);}
    }
    private void dragThumb(float y,IntConsumer send){
        scroll((y-grab-trackTop(mode))*limit(mode,rows)/(trackBottom(mode)-trackTop(mode)-thumbHeight(mode,rows)),send);
    }
    boolean event(int action,float x,float y,int[] keys,IntConsumer send){
        if(action==MotionEvent.ACTION_DOWN){
            cancel();
            mode=geometry(keys);
            if(y<top(mode)-9||y>bottom(mode)+(mode==LgRemotePanel.PAIRED?0:9)||x<62||x>360)return false;
            rows=(keys[END]-keys[BASE]+view(mode))/ROW;
            if(rows==0)return false;
            base=keys[BASE];start=keys[POS]-base;last=start;
            downTime=android.os.SystemClock.uptimeMillis();
            rail=x>=322;downX=x;downY=y;moved=false;contact=true;thumb=false;
            if(rail && y>=trackTop(mode) && y<=trackBottom(mode)){
                float top=thumbY(mode,rows,start),height=thumbHeight(mode,rows);thumb=true;
                grab=y>=top && y<=top+height?y-top:height/2f;
                dragThumb(y,send);
            }
            return true;
        }
        if(!contact)return false;
        if(action==MotionEvent.ACTION_CANCEL || action==MotionEvent.ACTION_POINTER_DOWN || keys[BASE]!=base || geometry(keys)!=mode){cancel();return true;}
        if(action==MotionEvent.ACTION_MOVE){
            if(Math.abs(y-downY)>5 || Math.abs(x-downX)>12)moved=true;
            if(thumb)dragThumb(y,send);
            else if(!rail&&moved)scroll(start+downY-y,send);
        }else if(action==MotionEvent.ACTION_UP){
            cancel();
            if(!moved && Math.hypot(x-downX,y-downY)<10){
                if(rail&&!thumb)scroll(start+(y<trackTop(mode)?-ROW:ROW),send);
                else if(!rail && y>=top(mode) && y<bottom(mode)){
                    int at=(int)(y-top(mode)+start),i=at/ROW;
                    if(keys[POS]-base==start && i<rows && at%ROW>=2 && at%ROW<44){
                        boolean hold=(mode==LgRemotePanel.PAIRED || mode==RAISED) && android.os.SystemClock.uptimeMillis()-downTime>=android.view.ViewConfiguration.getLongPressTimeout();
                        int token=keys[hold?LgRemotePanel.HOLD_FIRST+i%SLOTS:slot(i)];
                        if(LgRemotePanel.token(token))send.accept(token);
                    }
                }
            }
        }
        return true;
    }
}
