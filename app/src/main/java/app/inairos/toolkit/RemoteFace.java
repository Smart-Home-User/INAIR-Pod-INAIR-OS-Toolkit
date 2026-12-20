package app.inairos.toolkit;
import android.graphics.*;

/** Canvas artwork for the TV controls and D-pad faces of the 416px circular Pod remote. */
final class RemoteFace {
    private static final int EDGE_OFF=0xff29333a;
    private static final int GLYPH=PodKeyArtwork.GLYPH, GLYPH_OFF=0xff505a61;
    private static final int LABEL=0xffccdae3, LABEL_DIM=0xffa8bccb, LABEL_OFF=0xff69747c;
    private static final int CYAN=0xff78deef;
    static final float MEDIA_X=208f, MEDIA_Y=144f;
    private static final Shader PICKER=new LinearGradient(0,-22,0,22,0xff182129,0xff151d24,Shader.TileMode.CLAMP);

    // Key slots for the D-pad face (keys()[0] is NAV, [1] is reserved).
    private static final int K_UP = 2, K_LEFT = 3, K_OK = 4, K_RIGHT = 5, K_DOWN = 6, K_BACK = 7, K_HOME = 8;

    // The two bitmap renderers share these scratch objects under the drawing lock.
    private static final Path PATH = new Path();
    private static final RectF RECT = new RectF();

    private RemoteFace() { }

    static synchronized void draw(Canvas c, Paint p, SafeBitmapText f, LgRemotePanel.Frame frame) {
        if (c == null || p == null || f == null || frame == null) return;
        Paint.Style style = p.getStyle();
        int color = p.getColor();
        float stroke = p.getStrokeWidth();
        Paint.Cap cap = p.getStrokeCap();
        Paint.Join join = p.getStrokeJoin();
        Shader previousShader=p.getShader();
        p.setShader(null);
        boolean aa = p.isAntiAlias();
        p.setAntiAlias(true);
        try {
            int[] keys = frame.keys();
            if(frame.ir()!=null)IrFace.header(c,p,f,frame.ir(),frame.device());
            else{
                picker(c,p,98,236,44);
                f.draw(c,p,f.ellipsize(frame.device(),184,16,false),200,104,16,GLYPH,Paint.Align.CENTER,false);
                if(on(keys,LgRemotePanel.DEVICE))direction(c,p,308,98,180,.58f,CYAN);
            }
            if (keys != null && keys.length > 0 && (keys[0] == LgRemotePanel.NAV || keys[0] == LgRemotePanel.STANDBY_NAV)) {
                direction(c,p,57,323,-90,.8f,PodUi.CYAN);
                int icon=c.save();c.translate(76,323);c.scale(.85f,.85f);
                RemoteHubSymbols.remote(c,p,0,0,PodUi.CYAN);c.restoreToCount(icon);
                boolean settings=on(keys,LgRemotePanel.SETTINGS), menu=on(keys,LgRemotePanel.MENU);
                if(settings || menu){
                    PodKeyArtwork.key(c,340,323,46,true);
                    if(settings)BluetoothMouseArtwork.gear(c,p,340,323,GLYPH,22);
                    else{
                        stroked(p,2.6f,GLYPH);
                        for(int y=316;y<=330;y+=7)c.drawLine(330,y,350,y,p);
                    }
                }
                else if(keys[0]==LgRemotePanel.NAV && !frame.hint().isEmpty()){
                    PodKeyArtwork.key(c,340,323,46,false);
                    BluetoothMouseArtwork.gear(c,p,340,323,GLYPH_OFF,22);
                }
                String hint=keys[0]==LgRemotePanel.STANDBY_NAV?"TV disconnected":frame.hint();
                f.draw(c,p,f.ellipsize(hint,200,13,false),208,148,13,LABEL_DIM,Paint.Align.CENTER,false);
                if(hint.isEmpty())media(c,p,f,keys);
                drawPad(c,p,keys);
            }
            else drawControls(c, p, f, frame, keys);
            if(frame.ir()!=null)IrFace.tvMarks(c,p,frame);
        } finally {
            p.setStyle(style);
            p.setColor(color);
            p.setStrokeWidth(stroke);
            p.setStrokeCap(cap);
            p.setStrokeJoin(join);
            p.setAntiAlias(aa);
            p.setShader(previousShader);
        }
    }

    // ---- TV controls ----

    private static void drawControls(Canvas c, Paint p, SafeBitmapText f, LgRemotePanel.Frame fr, int[] k) {
        boolean source = on(k, LgRemotePanel.INPUT);
        boolean nav = on(k, LgRemotePanel.NAVIGATE);
        boolean mute = on(k, LgRemotePanel.MUTE);
        boolean volUp = on(k, LgRemotePanel.VOL_UP), volDown = on(k, LgRemotePanel.VOL_DOWN);
        boolean dpad = on(k, LgRemotePanel.DPAD_UP);
        boolean chUp = dpad || on(k, LgRemotePanel.CHANNEL_UP), chDown = dpad || on(k, LgRemotePanel.CHANNEL_DOWN);

        // Source and Power
        PodKeyArtwork.key(c,108,158,48,source);
        glyphSource(c, p, 108, 158, source ? GLYPH : GLYPH_OFF);
        f.draw(c, p, "Source", 108, 200, 13, source ? LABEL : LABEL_OFF, Paint.Align.CENTER, false);

        boolean power=on(k,LgRemotePanel.POWER);
        PodKeyArtwork.key(c,308,158,48,power);
        boolean standby=k[0]==LgRemotePanel.STANDBY;
        glyphPower(c,p,308,158,!power?GLYPH_OFF:switch(fr.powerState()){
            case ON -> 0xffe5736e;
            case STANDBY -> CYAN;
            case UNKNOWN -> GLYPH;
        });

        media(c,p,f,k);
        status(c,p,f,fr,standby);

        // Volume, and channels or D-pad up and down
        rocker(c, p, 108, volUp, volDown, true);
        if(dpad)rocker(c, p, 308, chUp, chDown, false);
        else channels(c,p,f,chUp,chDown,on(k,LgRemotePanel.NUMBERS));
        stroked(p, 2.4f, volUp ? GLYPH : GLYPH_OFF);
        c.drawLine(108 - 8, 243, 108 + 8, 243, p);
        c.drawLine(108, 243 - 8, 108, 243 + 8, p);
        stroked(p, 2.4f, volDown ? GLYPH : GLYPH_OFF);
        c.drawLine(108 - 8, 329, 108 + 8, 329, p);
        if(dpad){
            PodKeyArtwork.chevron(c,308,243,0,1.1f,GLYPH,2.2f);
            PodKeyArtwork.chevron(c,308,329,180,1.1f,GLYPH,2.2f);
        }

        String volume = fr.volume().isEmpty() ? "VOL" : "VOL " + fr.volume();
        f.draw(c,p,volume,108,290,13,volUp||volDown ? LABEL : LABEL_OFF,Paint.Align.CENTER,false);

        // Navigate
        PodKeyArtwork.blue(c,208,243,62,62,nav,false);
        glyphFourWay(c, p, 208, 243, nav ? 0xffe9fbff : GLYPH_OFF);
        f.draw(c, p, "Navigate", 208, 289, 14, nav ? LABEL : LABEL_OFF, Paint.Align.CENTER, false);

        if(standby){
            String action=fr.rows().length==0?"Connect":fr.rows()[0];
            boolean available=on(k,LgRemotePanel.STANDBY_CONNECT);
            PodKeyArtwork.key(c,208,330,112,42,available,false);
            // Set up remote, Connect and Cancel all do something: cyan.
            int color=!available?LABEL_OFF:CYAN;
            f.draw(c,p,action,208,335,14,color,Paint.Align.CENTER,true);
            return;
        }
        // Mute
        boolean muted = fr.muted();
        PodKeyArtwork.key(c,208,329,48,mute);
        glyphSpeaker(c, p, 208, 329, muted, mute ? GLYPH : GLYPH_OFF);
        f.draw(c, p, muted ? "Unmute" : "Mute", 208, 371, 13, mute ? LABEL : LABEL_OFF, Paint.Align.CENTER, false);
    }

    /** The input and the remote's message, between the Media pill and Navigate. */
    private static void status(Canvas c,Paint p,SafeBitmapText f,LgRemotePanel.Frame fr,boolean standby){
        IrFace.View ir=fr.ir();
        // An IR remote that sends through the hub: the hub's line with its dot (green connected, amber connecting), as wide
        // as the input line so the dot stays clear of Source and Power.
        if(!standby && ir!=null && !ir.learning() && ir.note().isEmpty() && ir.hub()!=IrFace.HUB_NONE){
            IrFace.hubStatus(c,p,f,ir.hub(),208,184,13,LABEL_DIM,132);
            return;
        }
        String input=f.ellipsize(fr.input()==null?"":fr.input(),132,13,false),hint=fr.hint();
        if(standby){
            f.draw(c,p,input,208,162,14,LABEL_DIM,Paint.Align.CENTER,false);
            if(fr.rows().length>1){f.draw(c,p,fr.rows()[1],308,200,12,LABEL_DIM,Paint.Align.CENTER,false);return;}
        }
        String[] lines=hint.isEmpty()?new String[0]:MediaWidgetLayout.titleLines(hint,154,value->f.width(value,12,false));
        // Something to fix for an IR remote (no blaster, Bluetooth off, the hub not answering): amber, as on its other pages.
        int hintColor=ir!=null && !ir.learning() && !ir.note().isEmpty()?PodUi.WARNING:LABEL_DIM;
        boolean both=!standby && !input.isEmpty() && lines.length==1;
        if(!standby && lines.length==0 || both)f.draw(c,p,input,208,both?178:184,13,LABEL_DIM,Paint.Align.CENTER,false);
        for(int i=0;i<lines.length;i++)
            f.draw(c,p,lines[i],208,(both?195:lines.length==1?184:179)+i*15,12,hintColor,Paint.Align.CENTER,false);
    }

    /** Opens Media Controls for the same device. */
    private static void media(Canvas c,Paint p,SafeBitmapText f,int[] keys){
        if(!on(keys,LgRemotePanel.MEDIA))return;
        PodKeyArtwork.key(c,MEDIA_X,MEDIA_Y,84,28,true,false);
        float left=MEDIA_X-(f.width("Media",13,false)+15)/2;
        PodKeyArtwork.triangle(c,CYAN,left+1,MEDIA_Y-4.4f,left+1,MEDIA_Y+4.4f,left+7.8f,MEDIA_Y);
        f.draw(c,p,"Media",left+15,MEDIA_Y+4.6f,13,0xffdcebf2,Paint.Align.LEFT,false);
    }

    /**
     * Channel up and down, with the channel keypad between them: a graphite key like Media's, a cyan keypad icon
     * and "123" (both grey when there are no channel numbers).
     */
    private static void channels(Canvas c,Paint p,SafeBitmapText f,boolean up,boolean down,boolean numbers){
        PodKeyArtwork.part(c,308,239,66,54,true,up);
        PodKeyArtwork.key(c,308,286,66,28,numbers,false);
        PodKeyArtwork.part(c,308,333,66,54,false,down);
        PodKeyArtwork.chevron(c,308,240.5f,0,1.1f,up?GLYPH:GLYPH_OFF,2.2f);
        PodKeyArtwork.chevron(c,308,331.5f,180,1.1f,down?GLYPH:GLYPH_OFF,2.2f);
        float text=f.width("123",13,false),icon=KEYPAD_ICON,left=308-(icon+KEYPAD_GAP+text)/2;
        glyphKeypad(c,p,left+icon/2,286,numbers?CYAN:GLYPH_OFF);
        f.draw(c,p,"123",left+icon+KEYPAD_GAP,286+4.6f,13,numbers?0xffdcebf2:LABEL_OFF,Paint.Align.LEFT,false);
    }
    static final float KEYPAD_ICON=9.4f,KEYPAD_GAP=5f;

    /** A 3 by 3 keypad of rounded keys, KEYPAD_ICON wide, centered on (cx, cy). */
    static void glyphKeypad(Canvas c,Paint p,float cx,float cy,int color){
        p.setShader(null);p.setStyle(Paint.Style.FILL);p.setColor(color);
        float step=3.6f,half=1.1f;
        for(int row=-1;row<=1;row++)for(int col=-1;col<=1;col++){
            float x=cx+col*step,y=cy+row*step;
            c.drawRoundRect(x-half,y-half,x+half,y+half,.6f,.6f,p);
        }
    }

    private static void rocker(Canvas c, Paint p, float cx, boolean upOn, boolean downOn, boolean label) {
        PodKeyArtwork.key(c,cx,286,66,148,upOn||downOn,false);
        if(upOn!=downOn){
            int saved=c.save();
            c.clipRect(cx-33,upOn?300:212,cx+33,upOn?361:272);
            PodKeyArtwork.key(c,cx,286,66,148,false,false);
            c.restoreToCount(saved);
        }
        stroked(p,.9f,upOn||downOn?0xff3a4954:EDGE_OFF);
        if(!label){c.drawLine(cx-19,286,cx+19,286,p);return;}
        c.drawLine(cx-19,272,cx+19,272,p);
        c.drawLine(cx-19,300,cx+19,300,p);
    }

    private static void drawPad(Canvas c, Paint p, int[] k) {
        boolean back = on(k, K_BACK), home = on(k, K_HOME);
        PodKeyArtwork.key(c,76,163,46,back);
        PodKeyArtwork.key(c,340,163,46,home);
        glyphBack(c, p, 76, 163, back ? GLYPH : GLYPH_OFF);
        glyphHome(c, p, 340, 163, home ? GLYPH : GLYPH_OFF);
        PodKeyArtwork.pad(c,on(k,K_UP),on(k,K_OK));
        for(int slot : ARROWS)PodKeyArtwork.padArrow(c,degrees(slot),on(k,slot)?GLYPH:GLYPH_OFF,2f);
    }

    private static final int[] ARROWS={K_UP,K_RIGHT,K_DOWN,K_LEFT};
    static synchronized void drawHeldArrow(Canvas c,int slot){
        if(LgRemotePanel.arrow(slot))PodKeyArtwork.padArrow(c,degrees(slot),PodUi.CYAN,2.6f);
    }
    private static int degrees(int slot){
        return switch (slot) {
            case K_RIGHT -> 90;
            case K_DOWN -> 180;
            case K_LEFT -> 270;
            default -> 0;
        };
    }

    /** The device dropdown's field, centered across the page. */
    static void picker(Canvas c,Paint p,float y,float w,float h){
        int saved=c.save();c.translate(208,y);
        float l=-w/2,t=-h/2,r=w/2,b=h/2,radius=h/2;
        p.setStyle(Paint.Style.FILL);p.setColor(0xff05090c);
        c.drawRoundRect(l,t+2,r,b+2,radius,radius,p);
        p.setColor(Color.WHITE);p.setShader(PICKER);
        c.drawRoundRect(l,t,r,b,radius,radius,p);
        p.setShader(null);
        stroked(p,1.05f,0xff35434f);
        c.drawRoundRect(l+.5f,t+.5f,r-.5f,b-.5f,radius-.5f,radius-.5f,p);
        p.setStyle(Paint.Style.FILL);c.restoreToCount(saved);
    }

    private static boolean on(int[] k, int i) {
        return k != null && i >= 0 && i < k.length && k[i] > 0;
    }

    private static void stroked(Paint p, float w, int col) {
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(w);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setColor(col);
    }

    private static void direction(Canvas c,Paint p,float x,float y,int degrees,float scale,int color){
        int saved=c.save();c.translate(x,y);c.rotate(degrees);c.scale(scale,scale);
        stroked(p,2.6f,color);PATH.reset();PATH.moveTo(-6,3);PATH.lineTo(0,-3);PATH.lineTo(6,3);c.drawPath(PATH,p);
        c.restoreToCount(saved);
    }

    private static void glyphSource(Canvas c,Paint p,float x,float y,int color){
        int saved=c.save();c.translate(x,y);stroked(p,2.1f,color);
        PATH.reset();PATH.moveTo(-8,-5);PATH.lineTo(-8,-11);PATH.lineTo(10,-11);PATH.lineTo(10,10);
        PATH.lineTo(-8,10);PATH.lineTo(-8,5);PATH.moveTo(-15,0);PATH.lineTo(3,0);
        PATH.moveTo(-2,-5);PATH.lineTo(3,0);PATH.lineTo(-2,5);c.drawPath(PATH,p);
        c.restoreToCount(saved);
    }

    private static void glyphPower(Canvas c,Paint p,float x,float y,int color){
        stroked(p,2.4f,color);
        c.drawArc(x-10,y-10,x+10,y+10,-52,284,false,p);
        c.drawLine(x,y-13,x,y-1,p);
    }

    private static void glyphFourWay(Canvas c,Paint p,float x,float y,int color){
        int saved=c.save();c.translate(x,y);
        stroked(p,2.1f,color);PATH.reset();PATH.moveTo(-3.9f,-11.7f);PATH.lineTo(0,-15.6f);PATH.lineTo(3.9f,-11.7f);
        for(int i=0;i<4;i++){c.drawPath(PATH,p);c.rotate(90);}
        p.setStyle(Paint.Style.FILL);c.drawCircle(0,0,2.6f,p);c.restoreToCount(saved);
    }

    static void glyphSpeaker(Canvas c,Paint p,float x,float y,boolean muted,int color){
        int saved=c.save();c.translate(x,y);stroked(p,2.1f,color);
        PATH.reset();PATH.moveTo(-12,-3);PATH.lineTo(-8,-3);PATH.lineTo(-2,-8);PATH.lineTo(-2,8);
        PATH.lineTo(-8,3);PATH.lineTo(-12,3);PATH.close();c.drawPath(PATH,p);
        if(muted){
            RECT.set(-3,-6,8,6);c.drawArc(RECT,-50,100,false,p);
            RECT.set(-6,-10,12,10);c.drawArc(RECT,-48,96,false,p);
        }else{
            c.drawLine(3,-4,11,4,p);c.drawLine(11,-4,3,4,p);
        }
        c.restoreToCount(saved);
    }

    private static void glyphBack(Canvas c,Paint p,float x,float y,int color){
        int saved=c.save();c.translate(x,y);stroked(p,2.1f,color);PATH.reset();
        PATH.moveTo(-4,-10);PATH.lineTo(-11,-3);PATH.lineTo(-4,4);
        PATH.moveTo(-10,-3);PATH.lineTo(3,-3);PATH.cubicTo(12,-3,13,9,2,9);c.drawPath(PATH,p);
        c.restoreToCount(saved);
    }

    private static void glyphHome(Canvas c,Paint p,float x,float y,int color){
        int saved=c.save();c.translate(x,y);stroked(p,2.1f,color);PATH.reset();
        PATH.moveTo(-12,0);PATH.lineTo(0,-10);PATH.lineTo(12,0);PATH.moveTo(-9,-1);PATH.lineTo(-9,10);
        PATH.lineTo(-2,10);PATH.lineTo(-2,4);PATH.lineTo(3,4);PATH.lineTo(3,10);PATH.lineTo(9,10);PATH.lineTo(9,-1);
        c.drawPath(PATH,p);c.restoreToCount(saved);
    }
}
