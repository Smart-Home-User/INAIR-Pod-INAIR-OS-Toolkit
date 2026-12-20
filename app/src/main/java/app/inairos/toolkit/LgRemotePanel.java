package app.inairos.toolkit;

import android.graphics.*;
import java.util.Arrays;

/** Coordinates and hit tests shared by the two Pod widget hosts. Tokens bind a press to its rendered action. */
final class LgRemotePanel {
    static final int LIST=1, CONTROLS=2, NAV=3, DEVICE=1, FIRST=2, SECOND=3, THIRD=4,
            VOL_DOWN=7, VOL_UP=8, MUTE=9, CHANNEL_DOWN=10, CHANNEL_UP=11,
            INPUT=12, PICK_INPUT=13, REFRESH=14, NAVIGATE=15, POWER=FIRST, SETTINGS=12, MENU=13, HOLD_FIRST=16, LENGTH=32;
    static final String UNTESTED="Untested devices";
    static final int PLATFORMS=9, NAME_ENTRY=10, STANDBY=11, STANDBY_NAV=12, GUIDE=13;
    static final int STANDBY_CONNECT=18, STANDBY_BACK=19, MEDIA=20;
    /** The standby button's label when it opens the remote's setup (cyan: it opens something). */
    static final String SET_UP_REMOTE="Set up remote";
    static final int HUB=4, PAIRED=5, MANUAL=6, CODE_DIGITS=7, CODE_LETTERS=8, SUBMIT=13, PICK_FIRST=2, ADD=9;
    /**
     * A pairing keypad's Cancel, left of its blue button (REFRESH's slot, unused on keypads). Bound only on pairing
     * code keypads; it does what the top-left chevron does.
     */
    static final int KEYPAD_CANCEL=REFRESH;
    /**
     * The typing keypad's Prev and Next, left and right of its blue button (Save narrows between them): they go to the
     * letter page before and after, round from the last to the first.
     */
    static final int KEYPAD_PREV=16, KEYPAD_NEXT=18;
    static final float PREV_RIGHT=142f, NEXT_LEFT=274f, NARROW_SUBMIT_LEFT=148f, NARROW_SUBMIT_RIGHT=268f;
    /** Paired devices' group menu, in place of the title (a slot past the list's own). */
    static final int GROUP=22;
    /** With Cancel the bottom row splits: Cancel {left,right} and the blue button {left,right}, both y325..364. */
    static final float CANCEL_LEFT=102f, CANCEL_RIGHT=202f, SPLIT_SUBMIT_LEFT=214f, SPLIT_SUBMIT_RIGHT=314f;
    /** Paired devices tabs. The selected tab has no token. */
    static final int ALL=8, TVS=10, STREAMING=11;
    /** Paired devices' IR tab (the DEVICE slot, unused there). */
    static final int IR_TAB=1;
    /** The explicit opt-in on a network-only tab, separate from pairing and device rows. */
    static final int NETWORK_ENABLE=30;
    static final int IR_TRY=24, TRY_PREVIOUS=2, TRY_NEXT=3, TRY_SIGNAL=4, TRY_SAVE=5, TRY_CHECK=6;
    /**
     * IR remotes. Faces for the AC, Light, Fan and Custom templates and the IR Media page (TV-style IR remotes use CONTROLS,
     * NAV and the 123 keypad). On IR pages a button sends its token when touched; IR_RELEASE's token follows when the finger
     * lifts and IR_CANCEL's when the touch is lost, so the app can hold, repeat and tell a tap from a hold. IR_LINK is Learn,
     * Done, Cancel, Skip, Start or Stop, above the device dropdown.
     */
    static final int IR_AC=14, IR_LIGHT=15, IR_FAN=16, IR_CUSTOM=17, IR_MEDIA=18, IR_AC_MORE=19;
    /** A light with Mode and Speed buttons, and a color light's Colors, Effects and My colors pages. */
    static final int IR_LIGHT_WHEEL=20, IR_LIGHT_COLORS=21, IR_LIGHT_EFFECTS=22, IR_LIGHT_MINE=23;
    static final int IR_CANCEL=17, IR_LINK=19, IR_RELEASE=21;
    static boolean irFace(int mode){return mode>=IR_AC && mode<=IR_MEDIA || mode>=IR_AC_MORE && mode<=IR_LIGHT_MINE;}
    /** A slot an IR face can put a button in: all but DEVICE, NAVIGATE and the touch-end tokens. */
    static boolean irSlot(int slot){
        return slot>=2 && slot<LENGTH && slot!=NAVIGATE && slot!=IR_CANCEL && slot!=IR_LINK && slot!=IR_RELEASE;
    }
    /** A button that sends IR on touch on this face (only when the frame has IR_RELEASE). */
    static boolean irButton(int[] keys,int slot){
        if(keys==null || !token(keys[IR_RELEASE]) || slot<=0)return false;
        int mode=keys[0];
        if(mode==CONTROLS)return slot==POWER || slot==INPUT || slot==VOL_UP || slot==VOL_DOWN || slot==MUTE || slot==CHANNEL_UP || slot==CHANNEL_DOWN;
        if(mode==NAV)return slot>=2 && slot<=8 || slot==MENU;
        if(mode==IR_MEDIA)return slot>=2 && slot<=7;
        return irFace(mode) && irSlot(slot);
    }
    /**
     * The right-hand buttons on a streaming device's TV controls. They send D-pad up and down, which change the channel in
     * live TV apps, because there is no tuner to send channel keys to.
     */
    static final int DPAD_UP=3, DPAD_DOWN=4;
    /** Opens the channel keypad. */
    static final int NUMBERS=5;
    enum PowerState { ON, STANDBY, UNKNOWN }
    /** {@code details}: a smaller second line under a row, such as a paired device's address, or none. */
    record Frame(int[] keys,String title,String device,String hint,String[] rows,
                 String volume,String input,boolean live,boolean muted,int page,int pages,int selectedRow,PowerState powerState,String[] details,
                 IrFace.View ir,IrCatalogProgress.Reading progress) {
        Frame(int[] keys,String title,String device,String hint,String[] rows,String volume,String input,
              boolean live,boolean muted,int page,int pages,int selectedRow,PowerState powerState,String[] details,IrFace.View ir){
            this(keys,title,device,hint,rows,volume,input,live,muted,page,pages,selectedRow,powerState,details,ir,null);
        }
        Frame withProgress(IrCatalogProgress.Reading reading){
            return new Frame(keys,title,device,hint,rows,volume,input,live,muted,page,pages,selectedRow,powerState,details,ir,reading);
        }
        Frame(int[] keys,String title,String device,String hint,String[] rows,String volume,String input,
              boolean live,boolean muted,int page,int pages,int selectedRow,PowerState powerState,String[] details){
            this(keys,title,device,hint,rows,volume,input,live,muted,page,pages,selectedRow,powerState,details,null);
        }
        Frame(int[] keys,String title,String device,String hint,String[] rows,String volume,String input,
              boolean live,boolean muted,int page,int pages,int selectedRow,PowerState powerState){
            this(keys,title,device,hint,rows,volume,input,live,muted,page,pages,selectedRow,powerState,new String[0]);
        }
        Frame(int[] keys,String title,String device,String hint,String[] rows,String volume,String input,
              boolean live,boolean muted,int page,int pages,int selectedRow){
            this(keys,title,device,hint,rows,volume,input,live,muted,page,pages,selectedRow,PowerState.UNKNOWN);
        }
        Frame withHint(String text){
            return new Frame(keys,title,device,text,rows,volume,input,live,muted,page,pages,selectedRow,powerState,details,ir);
        }
        Frame withPower(PowerState power){
            return new Frame(keys,title,device,hint,rows,volume,input,live,muted,page,pages,selectedRow,power,details,ir);
        }
        Frame withIr(IrFace.View view){
            return new Frame(keys,title,device,hint,rows,volume,input,live,muted,page,pages,selectedRow,powerState,details,view);
        }
        String detail(int row){return row>=0 && row<details.length && details[row]!=null?details[row]:"";}
        Frame(int[] keys,String title,String device,String hint,String[] rows,String volume,String input,
              boolean live,boolean muted,int page,int pages){
            this(keys,title,device,hint,rows,volume,input,live,muted,page,pages,-1);
        }
    }
    static final int MIN_TOKEN=174000000, MAX_TOKEN=205000000;
    static boolean token(int value){return value>=MIN_TOKEN && value<MAX_TOKEN;}
    static boolean valid(int[] keys){
        if(keys==null || keys.length!=LENGTH || keys[0]!=LIST && keys[0]!=PLATFORMS && keys[0]!=CONTROLS && keys[0]!=NAV && keys[0]!=HUB && keys[0]!=PAIRED && keys[0]!=STANDBY && keys[0]!=STANDBY_NAV && keys[0]!=GUIDE && keys[0]!=IR_TRY && !keypad(keys[0]) && !irFace(keys[0]))return false;
        for(int i=1;i<keys.length;i++)if(keys[i]!=0&&!token(keys[i]))return false;
        if((keys[0]==PLATFORMS || keys[0]==PAIRED && keys[DeviceListScroll.BASE]!=0) && !DeviceListScroll.enabled(keys))return false;
        return true;
    }
    static boolean keypad(int mode) {
        return mode == NAME_ENTRY || mode == MANUAL || mode == CODE_DIGITS || mode == CODE_LETTERS;
    }
    static Frame empty(){
        int[] shape=new int[LENGTH];shape[0]=LIST;
        return new Frame(shape,"Remotes","Choose device","",new String[]{"Open Remotes to choose a device"},"","",false,false,1,1);
    }
    static int slot(int[] keys,float x,float y){
        if(keys==null||!Float.isFinite(x)||!Float.isFinite(y))return 0;
        // IR: Learn/Done above the dropdown, then the IR faces.
        if(keys[IR_RELEASE]!=0 && keys[IR_LINK]!=0 && (irFace(keys[0]) || keys[0]==CONTROLS || keys[0]==NAV)
                && IrFace.linkAt(x,y))return IR_LINK;
        if(irFace(keys[0]))return IrFace.slotAt(keys,x,y);
        if(keys[0]==STANDBY && PodSettingsLayout.backAt(x,y))return STANDBY_BACK;
        if(keys[0]==GUIDE && x>=132 && x<=284 && y>=311 && y<=358)return DEVICE;
        if(keys[NAVIGATE]!=0 && keys[0]!=CONTROLS && PodSettingsLayout.backAt(x,y))return NAVIGATE;
        if(keys[0]==GUIDE)return 0;
        if(keys[0]==IR_TRY){
            if(y>=132 && y<176)return x>=76 && x<204?TRY_PREVIOUS:x>=212 && x<340?TRY_NEXT:0;
            if(x>=76 && x<340){
                if(y>=184 && y<228)return TRY_SIGNAL;
                if(y>=236 && y<280)return TRY_SAVE;
                if(y>=288 && y<332 && x>=92 && x<324)return TRY_CHECK;
            }
            return 0;
        }
        if(keypad(keys[0])){
            if(keys[KEYPAD_PREV]!=0 && y>=325 && y<364){
                if(x<PREV_RIGHT)return KEYPAD_PREV;
                if(x>=NEXT_LEFT)return keys[KEYPAD_NEXT]!=0?KEYPAD_NEXT:0;
                return x>=NARROW_SUBMIT_LEFT && x<NARROW_SUBMIT_RIGHT?SUBMIT:0;
            }
            if(keys[KEYPAD_CANCEL]!=0 && y>=325 && y<364){
                if(x>=CANCEL_LEFT && x<CANCEL_RIGHT)return KEYPAD_CANCEL;
                return x>=SPLIT_SUBMIT_LEFT && x<SPLIT_SUBMIT_RIGHT?SUBMIT:0;
            }
            if(x>=140 && x<276 && y>=325 && y<364)return SUBMIT;
            return TvDevicePickerFace.digitAt(x,y);
        }
        if(keys[0]==HUB){
            if(x>=82 && x<334 && y>=90 && y<130)return DEVICE;
            if(keys[FIRST]!=0 && x>=116 && x<276 && y>=204 && y<264)return FIRST;
            float guide=TvDevicePickerFace.guideCenter(keys);
            if(keys[REFRESH]!=0 && x>=guide-30 && x<guide+30 && y>=204 && y<264)return REFRESH;
            return 0;
        }
        if(keys[0]==PAIRED){
            if(keys[GROUP]!=0 && y>=145 && y<180 && x>=104 && x<312)return GROUP;
            if(y>=90 && y<140 && x>=64 && x<352)return x<TvDevicePickerFace.ALL_END?ALL:x<TvDevicePickerFace.TVS_END?TVS
                    :x<TvDevicePickerFace.STREAMING_END?STREAMING:IR_TAB;
            if(keys[NETWORK_ENABLE]!=0)return x>=128 && x<288 && y>=254 && y<302?NETWORK_ENABLE:0;
            if(!DeviceListScroll.enabled(keys)){
                if(keys[PICK_FIRST]==0)return x>=80 && x<336 && y>=155 && y<326?ADD:0;
                int row=DeviceListScroll.rowAt(PAIRED,x,y);
                if(row>=0)return PICK_FIRST+row;
            }
            return x>=122 && x<290 && y>=46 && y<90?ADD:0;
        }
        if(keys[0]==PLATFORMS && DeviceListScroll.raised(keys))return keys[DEVICE]!=0 && y>=50 && y<90 && x>=128 && x<=288?DEVICE:0;
        if(keys[0]==PLATFORMS)return y>=77 && y<116 && x>=92 && x<=324?DEVICE:0;
        if(keys[0]==LIST && y>=77 && y<116 && x>=92 && x<=324)return DEVICE;
        if(keys[0]!=LIST && (keys[IR_RELEASE]!=0?y>=86 && y<=124 && x>=98 && x<=318:
                y>=76 && y<121 && x>=90 && x<=326))return DEVICE;
        if(keys[MEDIA]!=0 && (keys[0]==CONTROLS || keys[0]==NAV) && x>=156 && x<=260 && y>=123 && y<164)return MEDIA;
        if(keys[0]==NAV || keys[0]==STANDBY_NAV){
            if(PodSettingsLayout.backAt(x,y))return NAVIGATE;
            if(x>=44 && x<=108 && y>=292 && y<=354)return NAVIGATE;
            if(y>=138 && y<=208){
                if(x>=50 && x<=102)return 7;
                if(x>=314 && x<=366)return 8;
            }
            if(x>=310 && x<=369 && y>=294 && y<=352)return keys[SETTINGS]!=0?SETTINGS:MENU;
            float dx=x-PodKeyArtwork.PAD_X,dy=y-PodKeyArtwork.PAD_Y;
            double reach=Math.hypot(dx,dy);
            if(reach<=PodKeyArtwork.PAD_SELECT)return 4;
            // The whole ring responds, with gaps around Select and where two directions meet.
            if(reach<PodKeyArtwork.PAD_SELECT+5 || reach>PodKeyArtwork.PAD_RADIUS+(dy<-Math.abs(dx)?6:16))return 0;
            if(Math.abs(dx)<=.8f*Math.abs(dy))return dy<0?2:6;
            return Math.abs(dy)<=.8f*Math.abs(dx)?dx<0?3:5:0;
        }
        if(keys[0]==LIST){
            if(x>=64&&x<=352&&y>=143&&y<(keys[DEVICE]==0?335:287))return FIRST+(int)((y-143)/48);
        }else{
            if(y>=133 && y<202){
                if(x>=82 && x<=134)return INPUT;
                if(x>=282 && x<=334)return POWER;
            }
            if(keys[NUMBERS]!=0 && x>=275 && x<=341 && y>=266 && y<306)return NUMBERS;
            if(y>=212 && y<=360 && (y<272 || y>=300)){
                if(x>=75 && x<=141)return y<272?VOL_UP:VOL_DOWN;
                if(x>=275 && x<=341){
                    if(keys[DPAD_UP]!=0)return y<272?DPAD_UP:DPAD_DOWN;
                    return y<272?CHANNEL_UP:CHANNEL_DOWN;
                }
            }
            if(Math.hypot(x-208,y-243)<=35 || (x>=170 && x<=246 && y>=273 && y<298))return NAVIGATE;
            if(keys[0]==STANDBY && x>=152 && x<=264 && y>=306 && y<=355)return STANDBY_CONNECT;
            if(x>=183 && x<=233 && y>=304 && y<=375)return MUTE;
        }
        return 0;
    }
    // Unused NAV frame slots carry an acknowledgement and two contact-scoped actions.
    static final int HOLD_ORIGIN=9, HOLD_STEP=10, HOLD_END=11, SELECT_START=16, SELECT_END=17;
    // Network arrows start after the long-press timeout. Keep the ordinary arrow token as the repeat origin.
    static final int ARROW_HOLD_BASE=20;
    static final int REPEAT_MS=220;
    static boolean arrow(int slot){return slot==2 || slot==3 || slot==5 || slot==6;}
    static final class Press{
        private final android.os.Handler timer=new android.os.Handler(android.os.Looper.getMainLooper());
        private final DeviceListScroll platformScroll=new DeviceListScroll();
        private int[] down,current;
        private int pressed;
        private float sx,sy;
        private long time;
        private boolean held;
        int heldArrow(){return down!=null && down[0]==NAV && arrow(pressed)?pressed:0;}
        private java.util.function.IntConsumer dispatch;
        private final Runnable tick=this::repeat;
        /** An IR button sent its token on touch; its release or cancel token goes when the touch ends. */
        private boolean ir;
        private void irEnd(boolean lifted){
            int[] was=down;java.util.function.IntConsumer sink=dispatch;
            ir=false;timer.removeCallbacks(tick);pressed=0;held=false;dispatch=null;down=null;current=null;
            if(was!=null && sink!=null){int end=was[lifted?IR_RELEASE:IR_CANCEL];if(token(end))sink.accept(end);}
        }
        private void repeat(){
            if(pressed==0 || down==null || down[0]!=NAV)return;
            if(pressed==4 && token(down[SELECT_START])){
                if(!held){held=true;dispatch.accept(down[SELECT_START]);}
                return;
            }
            if(!arrow(pressed))return;
            if(!held){
                held=true;
                int start=down[ARROW_HOLD_BASE+pressed];
                dispatch.accept(token(start)?start:down[pressed]);
            }else if(acknowledged()){
                dispatch.accept(current[HOLD_STEP]);
            }else return;
            if(pressed!=0 && dispatch!=null && acknowledged() && !timer.hasCallbacks(tick))
                timer.postDelayed(tick,REPEAT_MS);
        }
        private boolean acknowledged(){
            return held && pressed!=0 && current!=null && current[0]==NAV
                    && current[HOLD_ORIGIN]==down[pressed] && token(current[HOLD_STEP]);
        }
        void frame(int[] shown){
            if(down==null||pressed==0||ir)return;  // An IR hold keeps going while the page redraws
            current=shown;
            if(acknowledged()){
                if(!timer.hasCallbacks(tick))timer.postDelayed(tick,REPEAT_MS);
            }else if(down[0]==shown[0] && (down[0]==CONTROLS || keypad(down[0]))?down[pressed]!=shown[pressed]:!Arrays.equals(down,shown))disarm();
        }
        private void disarm(){
            int end=held && pressed==4 && down!=null && down[0]==NAV?down[SELECT_END]:acknowledged()?current[HOLD_END]:0;
            java.util.function.IntConsumer sink=dispatch;
            timer.removeCallbacks(tick);pressed=0;held=false;dispatch=null;
            if(token(end)&&sink!=null)sink.accept(end);
        }
        void cancel(){platformScroll.cancel();if(ir)irEnd(false);disarm();down=null;current=null;}
        boolean event(int action,float x,float y,int[] shown,java.util.function.IntConsumer send){
            if(DeviceListScroll.enabled(shown) && platformScroll.event(action,x,y,shown,send))return true;
            if(ir && down!=null){
                if(action==1)irEnd(true);
                else if(action==3||action==5||action==6||Math.hypot(sx-x,sy-y)>24)irEnd(false);
                return true;
            }
            if(action==0){
                cancel();
                int hit=slot(shown,x,y);
                if(hit==0 || !token(shown[hit]))return false;
                if(irButton(shown,hit)){
                    down=shown.clone();current=down;pressed=hit;dispatch=send;sx=x;sy=y;ir=true;
                    send.accept(shown[hit]);
                    return true;
                }
                down=shown.clone();current=down;pressed=hit;dispatch=send;sx=x;sy=y;
                time=android.os.SystemClock.uptimeMillis();
                if(down[0]==NAV && (arrow(hit)||hit==4 && token(down[SELECT_START])))timer.postDelayed(tick,android.view.ViewConfiguration.getLongPressTimeout());
                return true;
            }
            if(down==null)return false;
            frame(shown);
            if(action==3||action==5||action==6||slot(shown,x,y)!=pressed||Math.hypot(sx-x,sy-y)>18)disarm();
            if(action==1||action==3){
                int value=0;
                if(action==1 && pressed!=0 && !held){
                    boolean picker=down[0]==CONTROLS && pressed==INPUT &&
                            android.os.SystemClock.uptimeMillis()-time>=android.view.ViewConfiguration.getLongPressTimeout();
                    boolean manage=down[0]==PAIRED && pressed>=PICK_FIRST && pressed<PICK_FIRST+BluetoothMouseLayout.MAX_ROWS
                            && android.os.SystemClock.uptimeMillis()-time>=android.view.ViewConfiguration.getLongPressTimeout();
                    value=picker?shown[PICK_INPUT]:down[manage?HOLD_FIRST+pressed-PICK_FIRST:pressed];
                }
                cancel();
                if(token(value))send.accept(value);
            }
            return true;
        }
    }
    private static void label(Canvas c,Paint p,SafeBitmapText f,String value,float x,float y,int size,int color,boolean bold,int width){
        f.draw(c,p,f.ellipsize(value,width,size,bold),x,y,size,color,Paint.Align.CENTER,bold);
    }
    private static void pad(Canvas c,Paint p,float l,float t,float r,float b){
        p.setStyle(Paint.Style.FILL);p.setColor(PodWidgetControlPalette.FILL);
        c.drawRoundRect(l,t,r,b,15,15,p);
        p.setColor(PodWidgetControlPalette.BORDER);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1.3f);
        c.drawRoundRect(l,t,r,b,15,15,p);p.setStyle(Paint.Style.FILL);
    }
    private static void listHeader(Canvas c,Paint p,SafeBitmapText f,Frame frame){
        if(DeviceListScroll.raised(frame.keys)){
            // The link sits where Pair a device does on the device list: cyan, + to add, a chevron to open.
            if(!frame.input.isEmpty()){
                if("open".equals(frame.volume))PodEmptyFace.openLink(c,p,f,frame.input,208,68,15,230);
                else PodEmptyFace.link(c,p,f,frame.input,208,68,15,200);
            }
            if(frame.hint.isEmpty())label(c,p,f,frame.title,208,106,19,PodUi.TEXT,true,280);
            else{
                label(c,p,f,frame.title,208,99,18,PodUi.TEXT,true,280);
                label(c,p,f,frame.hint,208,119,12,PodUi.SECONDARY,false,272);
            }
            return;
        }
        if(frame.device.isEmpty()){
            boolean display=frame.hint.startsWith(WidgetSetupPolicy.HINT_TOP);
            int status=display?121:132;
            label(c,p,f,frame.title,208,frame.hint.isEmpty()?118:status-23,19,PodUi.TEXT,true,280);
            Countdown.draw(c,p,f,f.ellipsize(frame.hint,290,13,false),208,status,13,display?PodUi.WARNING:PodUi.SECONDARY,false);
            if(display)label(c,p,f,WidgetSetupPolicy.HINT_BOTTOM,208,138,12,PodUi.WARNING,false,284);
            return;
        }
        boolean choice=frame.keys[DEVICE]!=0;
        RemoteFace.picker(c,p,96,224,36);
        label(c,p,f,frame.device,choice?200:208,101,14,PodKeyArtwork.GLYPH,false,choice?170:196);
        if(choice)PodKeyArtwork.chevron(c,300,96,180,.52f,PodUi.CYAN,2.6f);
        label(c,p,f,frame.title,208,137,17,PodUi.TEXT,true,255);
    }
    private static void drawCommand(Canvas c,Paint p,SafeBitmapText f,Frame frame){
        int[] keys=frame.keys;
        label(c,p,f,frame.title,208,81,18,PodUi.CYAN,true,256);
        label(c,p,f,frame.device,208,102,14,PodUi.TEXT,false,292);
        label(c,p,f,frame.page+" of "+frame.pages,208,121,12,PodUi.SECONDARY,false,180);
        pad(c,p,76,132,204,176);
        pad(c,p,212,132,340,176);
        label(c,p,f,"Previous",140,159,15,keys[TRY_PREVIOUS]==0?PodUi.SECONDARY:PodUi.TEXT,false,108);
        label(c,p,f,"Next",276,159,15,keys[TRY_NEXT]==0?PodUi.SECONDARY:PodUi.TEXT,false,108);
        pad(c,p,76,184,340,228);
        label(c,p,f,frame.volume,208,211,16,PodUi.CYAN,true,238);
        pad(c,p,76,236,340,280);
        label(c,p,f,frame.input,208,263,15,keys[TRY_SAVE]==0?PodUi.SECONDARY:PodUi.TEXT,false,238);
        if(keys[TRY_CHECK]!=0){
            pad(c,p,92,288,324,332);
            label(c,p,f,"Check hub output",208,315,15,PodUi.TEXT,false,210);
        }
        label(c,p,f,frame.hint,208,keys[TRY_CHECK]!=0?353:310,12,PodUi.SECONDARY,false,224);
    }
    static void draw(android.content.Context context,Canvas c,Paint p,SafeBitmapText f,Frame frame){
        if(frame==null)frame=empty();
        if(irFace(frame.keys[0])){IrFace.draw(c,p,f,frame);}
        else if(frame.keys[0]==IR_TRY){drawCommand(c,p,f,frame);}
        else if(frame.keys[0]==GUIDE){TvDevicePickerFace.guide(c,p,f,frame);}
        else if(frame.keys[0]==PLATFORMS){
            listHeader(c,p,f,frame);
            DeviceListScroll.draw(c,p,f,frame);
            if(!frame.device.isEmpty())label(c,p,f,frame.hint,208,349,12,PodUi.SECONDARY,false,230);
        }else if(frame.keys[0]==HUB || frame.keys[0]==PAIRED || keypad(frame.keys[0])){
            TvDevicePickerFace.draw(context,c,p,f,frame);
        }else if(frame.keys[0]!=LIST){
            RemoteFace.draw(c,p,f,frame);
        }else{
            listHeader(c,p,f,frame);
            for(int i=0;i<frame.rows.length && i<(frame.device.isEmpty()?4:3);i++){
                int top=146+i*48;
                pad(c,p,67,top,349,top+42);
                boolean opens=UNTESTED.equals(frame.rows[i]);
                label(c,p,f,frame.rows[i],208,top+27,15,frame.keys[FIRST+i]!=0 && !opens?PodUi.TEXT:PodUi.SECONDARY,false,263);
                if(opens)PodKeyArtwork.chevron(c,330,top+21,90,.62f,PodUi.SECONDARY,3.2f);
            }
            if(!frame.device.isEmpty())label(c,p,f,frame.hint,208,314,12,PodUi.SECONDARY,false,256);
        }
    }
}
