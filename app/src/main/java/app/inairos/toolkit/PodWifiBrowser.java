package app.inairos.toolkit;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import java.util.List;

/** App-rendered artwork; passwords are masked by default and never written to disk. */
final class PodWifiBrowser {
    static final class Network {
        final String token,name; final int security,level; final boolean saved,connected,nearby;
        final long age;
        Network(String t,String n,int s,int l,boolean v,boolean c,boolean nearby,long age){
            token=t;name=n;security=s;level=l;saved=v;connected=c;this.nearby=nearby;this.age=age;
        }
        boolean canJoin(){return saved || security<=PodWifiSecurity.OWE;}
    }
    static final class State {
        boolean open,enabled,busy,scanning,showPassword;
        /** A connection was requested and the page is waiting for it (Cancel stops waiting). */
        boolean connecting;
        /** The switch was tapped once while a network is connected: the next tap turns Wi-Fi off. */
        boolean offArmed;
        /** The connected network's details, read while its page is open. */
        PodWifiDetails.Info details=PodWifiDetails.Info.NONE;
        long scanUntil;
        int screen=PodWifiPanel.LIST,offset,keyPage,revision=1;
        String message="",password="";
        List<Network> networks=List.of(); Network selected;
        State copy(){
            State s=new State();s.open=open;s.enabled=enabled;s.busy=busy;s.scanning=scanning;s.scanUntil=scanUntil;
            s.showPassword=showPassword;s.connecting=connecting;s.offArmed=offArmed;s.details=details;
            s.screen=screen;s.offset=offset;s.keyPage=keyPage;s.revision=revision;
            s.message=message;s.password=password;s.networks=List.copyOf(networks);s.selected=selected;return s;
        }
        int[] shape(){return new int[]{screen,enabled?1:0,busy?1:0,
                Math.max(0,Math.min(3,networks.size()-offset)),keyPage,revision,
                (selected==null?0:(selected.saved?PodWifiPanel.SAVED:0)
                        |(selected.connected?PodWifiPanel.CONNECTED:0)
                        |(selected.canJoin()?PodWifiPanel.CAN_JOIN:0)
                        |(connecting && screen==PodWifiPanel.DETAIL?PodWifiPanel.CONNECTING:0))
                        |pageArrows()};}
        /** A list's page arrows that take a tap (with or without a selected network). */
        private int pageArrows(){
            if(screen!=PodWifiPanel.LIST)return 0;
            return (offset>0?PodWifiPanel.HAS_PREVIOUS:0)|(offset+3<networks.size()?PodWifiPanel.HAS_NEXT:0)
                    |(scanning?PodWifiPanel.SCANNING:0);
        }
        void newLayout(){revision=(revision+1)&65535;}
        /** A reply that leaves a details page's buttons where they were keeps its revision, so a press in flight (Cancel)
         *  still counts. Lists always move on: their rows can name other networks. */
        void newLayoutUnlessSame(int[] before){
            // The revision and the list's row count don't move a details page's buttons.
            int[] now=shape();now[5]=before[5];now[3]=before[3];
            if(screen!=PodWifiPanel.DETAIL || !java.util.Arrays.equals(before,now))newLayout();
        }
        void clearSecret(){password="";showPassword=false;}
    }
    private PodWifiBrowser(){}
    static void draw(Canvas c,SafeBitmapText f,State s){
        Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        // The same drawn back chevron as the other Pod pages (not a typed "<").
        Paint stroke=new Paint(Paint.ANTI_ALIAS_FLAG);
        stroke.setStyle(Paint.Style.STROKE);stroke.setStrokeWidth(3f);
        stroke.setStrokeCap(Paint.Cap.ROUND);stroke.setStrokeJoin(Paint.Join.ROUND);stroke.setColor(PodUi.SECONDARY);
        WidgetNavigationGlyphs.drawBackChevron(c,stroke,96f,54f);
        text(c,p,s.screen==PodWifiPanel.PASSWORD?"Password":s.screen==PodWifiPanel.CONFIRM_FORGET?
                "Forget network":"Wi-Fi",208,98,25,PodUi.TEXT,Paint.Align.CENTER,true,230);
        if(s.screen==PodWifiPanel.LIST){
            String summary=!s.message.isEmpty()?s.message:s.busy?"Updating…":
                    s.enabled?"Saved & nearby networks":"Wi-Fi is off";
            drawSwitch(c,p,s.enabled,s.busy && !s.scanning);
            if(!s.enabled){
                text(c,p,summary,208,131,12,PodUi.SECONDARY,Paint.Align.CENTER,false,244);
                coloredButton(c,p,100,175,316,230,s.busy?"Turning on…":"Turn on Wi-Fi",s.busy?PodUi.DISABLED_TEXT:PodUi.CYAN);
                text(c,p,"Wireless debugging and the network",208,267,12,PodUi.SECONDARY,Paint.Align.CENTER,false,270);
                text(c,p,"remotes need Wi-Fi.",208,284,12,PodUi.SECONDARY,Paint.Align.CENTER,false,270);
            } else {
                // The status line: what's happening on the left (the cards' left edge), Rescan / Stop on the right.
                float left=PodWifiPanel.CARD_LEFT,room=PodWifiPanel.RESCAN_LEFT-left-6;
                if(s.offArmed)text(c,p,PodWifiPanel.SWITCH_CONFIRM,left,PodWifiPanel.RESCAN_BASELINE,12,PodUi.ERROR,Paint.Align.LEFT,false,
                        PodWifiPanel.CARD_RIGHT-left);
                else{
                    if(s.scanning)Countdown.drawLeft(c,p,f,Countdown.text("Scanning",s.scanUntil,android.os.SystemClock.elapsedRealtime()),
                            left,PodWifiPanel.RESCAN_BASELINE,12,PodUi.SECONDARY,false);
                    else text(c,p,summary,left,PodWifiPanel.RESCAN_BASELINE,12,PodUi.SECONDARY,Paint.Align.LEFT,false,room);
                    // Stop ends the wait and shows what was found; cyan like Rescan (red is for removing).
                    text(c,p,s.scanning?"Stop":"Rescan",PodWifiPanel.RESCAN_RIGHT,PodWifiPanel.RESCAN_BASELINE,13,
                            s.busy && !s.scanning?PodUi.SECONDARY:PodUi.CYAN,Paint.Align.RIGHT,true,80);
                }
                for(int i=0;i<3 && s.offset+i<s.networks.size();i++){
                    Network n=s.networks.get(s.offset+i);float top=PodWifiPanel.ROW_TOP+i*PodWifiPanel.ROW_STEP;
                    RectF card=new RectF(68,top,348,top+PodWifiPanel.ROW_HEIGHT);
                    p.setColor(n.connected?0xff13272c:PodUi.SURFACE_RAISED);c.drawRoundRect(card,13,13,p);
                    p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1.2f);p.setColor(n.connected?PodUi.SUCCESS:PodUi.BORDER);
                    c.drawRoundRect(card,13,13,p);p.setStyle(Paint.Style.FILL);
                    text(c,p,n.name,82,top+20,16,n.canJoin()?PodUi.TEXT:PodUi.SECONDARY,Paint.Align.LEFT,true,224);
                    String status=n.connected?"Connected":n.saved?(n.nearby?"Saved · "+PodWifiSecurity.label(n.security):"Saved · not in range"):PodWifiSecurity.label(n.security);
                    if(!n.saved && n.age>120_000)status+=" · last scan";
                    text(c,p,status,82,top+39,12,n.connected?PodUi.SUCCESS:PodUi.SECONDARY,Paint.Align.LEFT,false,223);
                    if(n.nearby){
                        int bars=n.level>=-55?4:n.level>=-67?3:n.level>=-80?2:1;
                        for(int b=0;b<4;b++){p.setColor(b<bars?PodUi.SECONDARY:PodUi.BORDER);
                            c.drawRoundRect(new RectF(318+b*5,top+14-b*3,321+b*5,top+21),1,1,p);}
                    }
                    if(n.security!=PodWifiSecurity.OPEN)drawLock(c,p,326,top+37);
                }
                if(s.networks.isEmpty())text(c,p,s.busy?"Reading networks…":"No networks found · tap Rescan",208,221,15,PodUi.SECONDARY,Paint.Align.CENTER,false,265);
                int pages=Math.max(1,(s.networks.size()+2)/3),page=s.offset/3+1;
                // Drawn page chevrons like the other Pod lists (Debugging's devices), centred on the page count.
                // Bright only when they take a tap: a page that way, and not while busy (the list takes no taps then).
                pageChevron(c,stroke,136,351,-1,!s.busy && s.offset>0);
                text(c,p,page+" / "+pages,208,356,13,PodUi.SECONDARY,Paint.Align.CENTER,false,80);
                pageChevron(c,stroke,280,351,1,!s.busy && s.offset+3<s.networks.size());
            }
            return;
        }
        Network n=s.selected;
        if(n==null)return;
        text(c,p,n.name,208,127,17,PodUi.TEXT,Paint.Align.CENTER,true,254);
        if(s.screen==PodWifiPanel.PASSWORD){
            p.setColor(PodUi.SURFACE_RAISED);c.drawRoundRect(new RectF(74,133,342,167),8,8,p);
            String value=s.password.isEmpty()?"Enter password":s.showPassword?s.password:mask(s.password.length());
            text(c,p,value,86,156,15,s.password.isEmpty()?PodUi.SECONDARY:PodUi.TEXT,Paint.Align.LEFT,false,203);
            drawEye(c,p,s.showPassword);
            text(c,p,s.message.isEmpty()?s.password.length()+" characters":s.message,208,179,10,PodUi.SECONDARY,Paint.Align.CENTER,false,260);
            String keys=PodWifiPanel.KEYS[s.keyPage];
            for(int i=0;i<30;i++){
                float x=76+(i%6)*44,y=184+(i/6)*28;
                p.setColor(PodUi.SURFACE_RAISED);c.drawRoundRect(new RectF(x,y,x+40,y+25),5,5,p);
                String key=i<keys.length()?String.valueOf(keys.charAt(i)):"";
                text(c,p," ".equals(key)?"␣":key,x+20,y+18,16,PodUi.TEXT,Paint.Align.CENTER,false,35);
            }
            button(c,p,88,333,160,369,new String[]{"ABC","123","#+=","abc"}[s.keyPage%4]);
            button(c,p,172,333,244,369,"⌫");
            coloredButton(c,p,256,333,328,369,"Next",PodUi.CYAN);  // Opens the next screen
        } else if(s.screen==PodWifiPanel.CONFIRM){
            text(c,p,"Connect to this network?",208,174,17,PodUi.TEXT,Paint.Align.CENTER,false,260);
            text(c,p,"Wireless debugging and casting",208,209,13,PodUi.WARNING,Paint.Align.CENTER,false,268);
            text(c,p,"may disconnect when Wi-Fi changes.",208,231,12,PodUi.WARNING,Paint.Align.CENTER,false,280);
            coloredButton(c,p,100,257,316,309,"Connect",PodUi.CYAN);
            text(c,p,"Back to cancel",208,339,13,PodUi.SECONDARY,Paint.Align.CENTER,false,240);
        } else if(s.screen==PodWifiPanel.CONFIRM_FORGET){
            text(c,p,s.busy?"Removing saved network…":"Forget this saved network?",208,174,17,PodUi.TEXT,Paint.Align.CENTER,false,275);
            text(c,p,"Saved password & Wi-Fi profile",208,204,13,PodUi.SECONDARY,Paint.Align.CENTER,false,270);
            text(c,p,"will be removed from this Pod.",208,225,13,PodUi.SECONDARY,Paint.Align.CENTER,false,270);
            text(c,p,"If connected, casting & debugging",208,251,12,PodUi.WARNING,Paint.Align.CENTER,false,280);
            text(c,p,"may disconnect.",208,270,12,PodUi.WARNING,Paint.Align.CENTER,false,270);
            coloredButton(c,p,100,285,316,333,s.busy?"Forgetting…":"Forget network",PodUi.ERROR);
            text(c,p,s.busy?"Back to Wi-Fi":"Back to cancel",208,362,13,PodUi.SECONDARY,Paint.Align.CENTER,false,230);
        } else if(n.connected){
            // The connected network: its details (read live while this page is open), then Forget network.
            text(c,p,"Connected",208,PodWifiPanel.CONNECTED_STATUS_BASELINE,14,PodUi.SUCCESS,Paint.Align.CENTER,false,260);
            String[][] rows=PodWifiDetails.rows(s.details,n.security);
            for(int i=0;i<rows.length;i++){
                float y=PodWifiPanel.DETAIL_FIRST_BASELINE+i*PodWifiPanel.DETAIL_STEP;
                text(c,p,rows[i][0],PodWifiPanel.DETAIL_LABEL_X,y,12,PodUi.SECONDARY,Paint.Align.LEFT,false,90);
                text(c,p,rows[i][1],PodWifiPanel.DETAIL_VALUE_RIGHT,y,13,PodUi.TEXT,Paint.Align.RIGHT,false,150);
                if(i<rows.length-1){p.setColor(0x8C444448);
                    c.drawRect(PodWifiPanel.DETAIL_LABEL_X,y+9,PodWifiPanel.DETAIL_VALUE_RIGHT,y+10,p);}
            }
            coloredButton(c,p,100,PodWifiPanel.FORGET_CONNECTED_TOP,316,PodWifiPanel.FORGET_CONNECTED_BOTTOM,"Forget network",
                    s.busy?PodUi.DISABLED_TEXT:PodUi.ERROR);
            text(c,p,s.message,208,360,12,PodUi.SECONDARY,Paint.Align.CENTER,false,255);
        } else {
            text(c,p,n.saved?"Saved Android Wi-Fi profile":PodWifiSecurity.label(n.security),208,171,15,PodUi.SECONDARY,Paint.Align.CENTER,false,260);
            text(c,p,n.connected?"Connected":s.connecting?"Tap Cancel to stop waiting":n.canJoin()?"Tap Connect to continue":"Use Android Wi-Fi settings",208,208,16,n.connected?PodUi.SUCCESS:PodUi.SECONDARY,Paint.Align.CENTER,false,270);
            if(!n.canJoin())text(c,p,"Certificates / advanced setup need a display",208,236,11,PodUi.SECONDARY,Paint.Align.CENTER,false,283);
            // Connect opens the password or confirm screen; while connecting it reads Cancel (stops waiting).
            if(n.canJoin() && !n.connected)coloredButton(c,p,100,n.saved?235:257,316,n.saved?279:309,
                    s.connecting?"Cancel":s.busy?"Connecting…":"Connect",s.busy && !s.connecting?PodUi.DISABLED_TEXT:PodUi.CYAN);
            if(n.saved)coloredButton(c,p,100,n.connected?257:294,316,n.connected?309:338,"Forget network",
                    s.busy?PodUi.DISABLED_TEXT:PodUi.ERROR);
            text(c,p,s.message,208,n.saved && !n.connected?362:340,12,PodUi.SECONDARY,Paint.Align.CENTER,false,255);
        }
    }
    /** The Wi-Fi switch at the top right (the app's switch look): blue with a white knob when on. Dimmed while asking. */
    private static void drawSwitch(Canvas c,Paint p,boolean on,boolean working){
        float l=PodWifiPanel.SWITCH_LEFT,t=PodWifiPanel.SWITCH_TOP,w=PodWifiPanel.SWITCH_WIDTH,h=PodWifiPanel.SWITCH_HEIGHT;
        p.setStyle(Paint.Style.FILL);p.setColor(on?PodUi.BLUE:PodUi.SWITCH_OFF_TRACK);if(working)p.setAlpha(140);
        c.drawRoundRect(new RectF(l,t,l+w,t+h),h/2,h/2,p);
        p.setColor(on?PodUi.TEXT:PodUi.SWITCH_OFF_THUMB);if(working)p.setAlpha(140);
        c.drawCircle(on?l+w-h/2:l+h/2,t+h/2,8,p);p.setAlpha(255);
    }
    /** A list's page arrow, drawn like the Debugging page's: grey when it can page, dim when it can't. */
    private static void pageChevron(Canvas c,Paint stroke,float x,float y,int direction,boolean enabled){
        stroke.setColor(enabled?PodUi.SECONDARY:PodUi.BORDER);stroke.setStrokeWidth(2.8f);
        c.drawLine(x-direction*4,y-6,x+direction*3,y,stroke);c.drawLine(x+direction*3,y,x-direction*4,y+6,stroke);
    }
    static void drawRefresh(Canvas c,Paint p,float x,float y,boolean busy,float rotation){
        drawRefresh(c,p,x,y,busy?PodUi.SECONDARY:PodUi.CYAN,rotation);
    }
    static void drawRefresh(Canvas c,Paint p,float x,float y,int color,float rotation){
        c.save();c.rotate(rotation,x,y);
        p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(2.6f);p.setStrokeCap(Paint.Cap.ROUND);
        p.setColor(color);
        // Leave room beyond the arrow tip so it cannot join the other end of the arc.
        c.drawArc(new RectF(x-12.5f,y-12.5f,x+12.5f,y+12.5f),5,310,false,p);
        double angle=Math.toRadians(315);float ex=x+12.5f*(float)Math.cos(angle),ey=y+12.5f*(float)Math.sin(angle);
        float tx=-(float)Math.sin(angle),ty=(float)Math.cos(angle),nx=-ty,ny=tx;
        Path arrow=new Path();arrow.moveTo(ex+5*tx,ey+5*ty);
        arrow.lineTo(ex-3.5f*tx+4.5f*nx,ey-3.5f*ty+4.5f*ny);
        arrow.lineTo(ex-3.5f*tx-4.5f*nx,ey-3.5f*ty-4.5f*ny);arrow.close();
        p.setStyle(Paint.Style.FILL);c.drawPath(arrow,p);
        c.restore();
    }
    private static void drawLock(Canvas c,Paint p,float x,float y){
        p.setColor(PodUi.SECONDARY);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1.6f);
        c.drawArc(new RectF(x-3,y-7,x+3,y-1),180,180,false,p);
        c.drawRoundRect(new RectF(x-5,y-3,x+5,y+4),2,2,p);
        p.setStyle(Paint.Style.FILL);c.drawCircle(x,y,1,p);
    }
    /** A keyboard key (layout, delete): white like the letter keys. */
    private static void button(Canvas c,Paint p,float l,float t,float r,float b,String label){
        coloredButton(c,p,l,t,r,b,label,PodUi.TEXT);
    }
    private static void coloredButton(Canvas c,Paint p,float l,float t,float r,float b,String label,int color){
        p.setColor(PodUi.SURFACE_RAISED);p.setStyle(Paint.Style.FILL);c.drawRoundRect(new RectF(l,t,r,b),10,10,p);
        p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1.3f);p.setColor(color==PodUi.TEXT?PodUi.BORDER:color);
        c.drawRoundRect(new RectF(l,t,r,b),10,10,p);p.setStyle(Paint.Style.FILL);
        text(c,p,label,(l+r)/2,(t+b)/2+6,16,color,Paint.Align.CENTER,true,r-l-16);
    }
    private static String mask(int length){
        StringBuilder masked=new StringBuilder();
        for(int i=0;i<Math.min(18,length);i++)masked.append('•');
        return masked.toString();
    }
    private static void text(Canvas c,Paint p,String value,float x,float y,float size,int color,Paint.Align align,boolean bold,float width){
        p.setStyle(Paint.Style.FILL);p.setTextSize(size);p.setColor(color);p.setTextAlign(align);
        p.setTypeface(Typeface.create("sans-serif",bold?Typeface.BOLD:Typeface.NORMAL));
        String safe=value==null?"":value.replaceAll("[\\p{Cntrl}]"," ");
        if(width>0){while(!safe.isEmpty() && p.measureText(safe)>width) safe=safe.substring(0,safe.length()-1);
            if(value!=null && safe.length()<value.length() && !safe.isEmpty())safe=safe.substring(0,safe.length()-1)+"…";}
        c.drawText(safe,x,y,p);
    }
    private static void drawEye(Canvas c,Paint p,boolean visible){
        p.setColor(PodUi.SECONDARY);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1.7f);
        c.drawOval(new RectF(306,144,324,155),p);c.drawCircle(315,149.5f,2.6f,p);
        if(!visible)c.drawLine(306,140,324,159,p);p.setStyle(Paint.Style.FILL);
    }
}
