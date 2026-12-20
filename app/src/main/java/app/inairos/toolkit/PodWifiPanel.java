package app.inairos.toolkit;

/** Shared hit geometry; encoded actions reject stale list/keyboard layouts. */
final class PodWifiPanel {
    static final int LIST=1, DETAIL=2, PASSWORD=3, CONFIRM=4, CONFIRM_FORGET=5;
    static final int BACK=1, REFRESH=2, PREVIOUS=3, NEXT=4, CONNECT=5,
            SHOW=6, DELETE=7, LAYOUT=8, ENABLE=9, FORGET=10, CANCEL=11,
            /** The Wi-Fi on/off switch at the top right of the list. */
            SWITCH=12, ROW=20, KEY=100;
    static final int SAVED=1, CONNECTED=2, CAN_JOIN=4, CONNECTING=8;
    /** On a list: an earlier or a later page exists (its arrow is drawn bright and takes taps). */
    static final int HAS_PREVIOUS=16, HAS_NEXT=32;
    /** On a list: a scan is running, so Rescan reads Stop and still takes a tap while the list is busy. */
    static final int SCANNING=64;
    static final float ROW_TOP=148f, ROW_STEP=58f, ROW_HEIGHT=49f;
    /** The network cards' edges; the switch and Rescan line up with them. */
    static final float CARD_LEFT=68f, CARD_RIGHT=348f;
    /** Rescan / Stop: right-aligned on the cards' right edge, on the status line under the title. */
    static final float RESCAN_RIGHT=CARD_RIGHT, RESCAN_BASELINE=131f, RESCAN_LEFT=286f, RESCAN_TOP=112f, RESCAN_BOTTOM=146f;
    /** The switch: where Rescan used to be, its right edge on the cards' right edge, level with the title. */
    static final float SWITCH_LEFT=308f, SWITCH_TOP=78f, SWITCH_WIDTH=40f, SWITCH_HEIGHT=22f;
    /** Two taps while a network is connected: the second must come within this long. */
    static final long SWITCH_CONFIRM_MS=4000L;
    static final String SWITCH_CONFIRM="Tap again to turn off Wi-Fi",
            OFF_NOTE="Wireless debugging and the network remotes need Wi-Fi.";
    private static boolean switchHit(float x,float y){return inside(x,y,SWITCH_LEFT-10,SWITCH_TOP-8,SWITCH_LEFT+SWITCH_WIDTH+6,SWITCH_TOP+SWITCH_HEIGHT+8);}
    static final float FOOTER_TOP=332f, FOOTER_BOTTOM=370f;
    /** The connected network's page: Connected, then detail rows, then Forget network. */
    static final float CONNECTED_STATUS_BASELINE=152f, DETAIL_FIRST_BASELINE=184f, DETAIL_STEP=24f,
            FORGET_CONNECTED_TOP=296f, FORGET_CONNECTED_BOTTOM=340f, DETAIL_LABEL_X=92f, DETAIL_VALUE_RIGHT=324f;
    static final String[] KEYS={
        "abcdefghijklmnopqrstuvwxyz .-_", "ABCDEFGHIJKLMNOPQRSTUVWXYZ .-_",
        "0123456789!@#$%^&*()-_=+[]{}.,:;", "\\/:;\"'`~<>?| !@#$%^&*()-_=+[]{}"
    };
    private PodWifiPanel() {}

    static boolean isAction(int action){return (action&0xf0000000)==0x40000000;}
    static int encode(int revision,int operation){return 0x40000000|((revision&65535)<<8)|(operation&255);}
    static int revision(int action){return (action>>>8)&65535;}
    static int operation(int action){return action&255;}
    static int tapAction(int[] shape, float downX, float downY, float x, float y) {
        if(shape==null || shape.length<6)return 0;
        int action = actionAt(shape, downX, downY);
        float dx = x-downX, dy = y-downY;
        return action != 0 && action == actionAt(shape, x, y)
                && dx*dx+dy*dy <= 22f*22f ? encode(shape[5],action) : 0;
    }
    private static boolean inside(float x,float y,float l,float t,float r,float b){return x>=l&&x<=r&&y>=t&&y<=b;}
    private static int actionAt(int[] s, float x, float y) {
        if (!Float.isFinite(x) || !Float.isFinite(y)) return 0;
        if ((x-96f)*(x-96f)+(y-54f)*(y-54f) < 34f*34f) return BACK;
        if(s[0]==LIST){
            int flags=s.length>6?s[6]:0;
            boolean rescan=inside(x,y,RESCAN_LEFT,RESCAN_TOP,RESCAN_RIGHT+8,RESCAN_BOTTOM);
            // While scanning the list is busy, but Rescan reads Stop and takes the tap.
            if(s[2]!=0)return (flags&SCANNING)!=0 && rescan?REFRESH:0;
            if(switchHit(x,y))return SWITCH;
            if(s[1]==0)return inside(x,y,100,175,316,230)?ENABLE:0;
            if(rescan)return REFRESH;
            for(int i=0;i<Math.min(3,s[3]);i++)if(inside(x,y,CARD_LEFT,ROW_TOP+i*ROW_STEP,
                    CARD_RIGHT,ROW_TOP+i*ROW_STEP+ROW_HEIGHT))return ROW+i;
            // A dim arrow (no page that way) takes no tap, so it gives no press feedback either.
            int pages=flags;
            if(inside(x,y,105,FOOTER_TOP,166,FOOTER_BOTTOM))return (pages&HAS_PREVIOUS)!=0?PREVIOUS:0;
            if(inside(x,y,250,FOOTER_TOP,311,FOOTER_BOTTOM))return (pages&HAS_NEXT)!=0?NEXT:0;
        } else if(s[0]==PASSWORD){
            if((x-315)*(x-315)+(y-150)*(y-150)<18*18)return SHOW;
            if(s[2]!=0)return 0;
            for(int i=0;i<30;i++)if(inside(x,y,76+(i%6)*44,184+(i/6)*28,
                    116+(i%6)*44,209+(i/6)*28))return KEY+i;
            if(inside(x,y,88,333,160,369))return LAYOUT;
            if(inside(x,y,172,333,244,369))return DELETE;
            if(inside(x,y,256,333,328,369))return CONNECT;
        } else if(s[0]==DETAIL){
            if(s.length<7)return 0;
            boolean saved=(s[6]&SAVED)!=0,connected=(s[6]&CONNECTED)!=0;
            // While connecting, the Connect button reads Cancel (stops waiting).
            if((s[6]&CONNECTING)!=0)return inside(x,y,100,saved?235:257,316,saved?279:309)?CANCEL:0;
            if(s[2]!=0)return 0;
            if(!connected && (s[6]&CAN_JOIN)!=0 && inside(x,y,100,saved?235:257,316,saved?279:309))return CONNECT;
            // The connected network's page lists its details first, so Forget sits lower there.
            if(saved && inside(x,y,100,connected?FORGET_CONNECTED_TOP:294,316,connected?FORGET_CONNECTED_BOTTOM:338))return FORGET;
        } else if(s[0]==CONFIRM_FORGET){
            if(s[2]==0 && inside(x,y,100,285,316,333))return FORGET;
        } else if(s[0]==CONFIRM){
            if(s[2]==0 && inside(x,y,100,257,316,309))return CONNECT;
        }
        return 0;
    }
}
