package app.inairos.toolkit;

/** Media-only geometry and measured text fitting in logical Pod pixels. */
final class MediaWidgetLayout {
    static final float TOP_OFFSET=8f;
    static final float CENTER_X=208f,CENTER_Y=238f+TOP_OFFSET;
    static final float SIDE_LEFT=110f,SIDE_RIGHT=306f,SEEK_Y=205f+TOP_OFFSET,TRACK_Y=267f+TOP_OFFSET;
    static final float TRACK_LEFT=54f,TRACK_RIGHT=362f;
    static final float PRIMARY_RADIUS=44f,SIDE_RADIUS=25f,TRACK_RADIUS=23f;
    static final float TITLE_SIZE=20f,TITLE_WIDTH=280f;
    static final float SOURCE_Y=96f,SOURCE_WIDTH=204f,SOURCE_HEIGHT=40f;
    private static final float SOURCE_LEFT=106f,SOURCE_RIGHT=310f,SOURCE_TOP=76f,SOURCE_BOTTOM=116f;
    static final float REFRESH_Y=87f+TOP_OFFSET;
    static final float REFRESH_SCALE=.56f;
    static final float PICKER_REFRESH_SCALE=.35f;
    static final int REFRESH_COLOR=PodUi.CYAN,REFRESH_BUSY_COLOR=0xFF91ACBB;
    static final int PROGRESS_COLOR=PodUi.ACTIVE;
    interface Width { float measure(String text); }
    private MediaWidgetLayout() {}

    /** Without previous and next, rewind and fast forward sit halfway between Play/Pause and the edge of the screen. */
    private static float seekX(long flags){return separatePlayPause(flags)?74f:84f;}
    static float x(int action,long flags) {
        if((action==4||action==5)&&!tracks(flags))return action==4?seekX(flags):2*CENTER_X-seekX(flags);
        return switch(action){case 1->CENTER_X;case 2->TRACK_LEFT;case 3->TRACK_RIGHT;case 4->SIDE_LEFT;default->SIDE_RIGHT;};
    }
    static float y(int action,long flags) {
        return action==1||!tracks(flags)?CENTER_Y:action==4||action==5?SEEK_Y:TRACK_Y;
    }
    static float radius(int action) {return action==1?PRIMARY_RADIUS:action<4?TRACK_RADIUS:SIDE_RADIUS;}
    /** Play and Pause on receivers that don't report which of the two they need. */
    static final int PLAY=7, PAUSE=8;
    static final float SPLIT_WIDTH=126f, SPLIT_HEIGHT=76f;
    static int actionAt(float x,float y,long flags){
        if(!separatePlayPause(flags))return round(x,y,flags);
        // Capsule halves share a visual control but each has its own full-size tap target.
        float dx=x-CENTER_X,dy=y-CENTER_Y;
        float cap=Math.max(0f,Math.abs(dx)-(SPLIT_WIDTH-SPLIT_HEIGHT)/2f);
        if(Math.hypot(cap,dy)<=SPLIT_HEIGHT/2f)return dx<0f?PLAY:PAUSE;
        int side=round(x,y,flags);
        return side==4||side==5?side:-1;
    }
    private static int round(float x,float y,long flags) {
        if(!Float.isFinite(x)||!Float.isFinite(y))return -1;
        for(int action=1;action<=5;action++)
            if((tracks(flags)||action!=2&&action!=3)
                    &&Math.hypot(x-x(action,flags),y-y(action,flags))<=(action==1?51f:30f))return action;
        return -1;
    }
    static boolean sourceHit(float x,float y) {
        return x>=SOURCE_LEFT&&x<=SOURCE_RIGHT&&y>=SOURCE_TOP&&y<=SOURCE_BOTTOM
                &&Math.hypot(x-320f,y-54f)>=34f&&Math.hypot(x-96f,y-54f)>=34f;
    }
    static float refreshX(boolean pickerOpen){return pickerOpen?266.5f:326f;}
    static boolean refreshHit(boolean pickerOpen,float x,float y){
        return Float.isFinite(x)&&Float.isFinite(y)
                &&Math.hypot(x-refreshX(pickerOpen),y-REFRESH_Y)<=22f
                &&(pickerOpen||!sourceHit(x,y))
                &&Math.hypot(x-320f,y-54f)>=34f&&Math.hypot(x-96f,y-54f)>=34f;
    }
    /**
     * Toolkit's own bits beside Android's playback actions: separate Play and Pause, one command however long a button is
     * held, a saved TV remote for the same device, and no previous or next.
     */
    static final long SPLIT=1L<<45, ONCE=1L<<46, REMOTE=1L<<47, NO_TRACKS=1L<<48;
    static boolean separatePlayPause(long flags){return (flags&SPLIT)!=0;}
    static boolean repeats(int action,long flags){return action!=1&&(flags&ONCE)==0;}
    /** Holding Play/Pause sends Stop where there is one. */
    static int held(int action,long flags){return action==1&&(flags&ONCE)==0?6:action;}
    static boolean tracks(long flags){return (flags&(ONCE|NO_TRACKS))==0;}
    static long actions(String[] state) {
        try{return state!=null&&state.length>=5?Long.parseLong(state[4]):0L;}
        catch(RuntimeException ignored){return 0L;}
    }
    static boolean enabled(int action,long flags) {
        // Android PlaybackState action bits; verified against the platform in tests.
        long mask=switch(action){case 1->separatePlayPause(flags)?0:1|2|4|512;case 2->16;case 3->32;
            case 4->8|256;case 5->64|256;case PLAY->4;case PAUSE->2;default->0;};
        return (flags&mask)!=0;
    }
    /** The remote icon and its chevron are centered on their own, and move left of a timeline or a message. */
    static float remoteX(String[] state){return remoteButtonsOnly(state)?CENTER_X:90f;}
    static float remoteY(String[] state){return remoteButtonsOnly(state)?328f:325f;}
    static boolean remote(String[] state){return (actions(state)&REMOTE)!=0;}
    static boolean remoteHit(String[] state,float x,float y){
        if(!remote(state))return false;
        float dx=x-remoteX(state);
        if(actionAt(x,y,actions(state))==2)return false; // Previous sits right above the chevron.
        return Math.abs(y-remoteY(state))<=29f&&(remoteButtonsOnly(state)?Math.abs(dx)<=38f:dx>=-20f&&dx<=28f);
    }
    // Progress and play state can advance without changing the source of a pressed button.
    static boolean sameSource(String[] a, String[] b) {
        if (a == b) return true;
        if (a == null || b == null || a.length < 3 || b.length < 3 || a.length != b.length)
            return sourceIdentity(a).equals(sourceIdentity(b));
        return sameField(a[0], b[0]) && sameField(a[1], b[1])
                && (remoteButtonsOnly(a) || sameField(a[2], b[2]))
                && (a.length <= 7 || sameField(a[7], b[7]))
                && (a.length <= 8 || sameField(a[8], b[8]));
    }

    private static boolean sameField(String a, String b) {
        return (a == null ? "" : a).equals(b == null ? "" : b);
    }

    static String sourceIdentity(String[] state) {
        if(state==null||state.length<3)return "";
        StringBuilder result=new StringBuilder();
        for(int i:new int[]{0,1,2,7,8})if(i<state.length&&(i!=2||!remoteButtonsOnly(state))) {
            String value=state[i]==null?"":state[i];result.append(value.length()).append(':').append(value);
        }
        return result.toString();
    }
    static boolean remoteButtonsOnly(String[] state) {
        return state!=null&&state.length>0
                &&("cast:LG webOS".equals(state[0])||"cast:TV remote".equals(state[0])||"cast:ADB remote".equals(state[0]));
    }
    static String sourceLabel(String[] state,String fallback) {
        String label=manualSourceLabel(state,fallback);
        if(state!=null&&state.length>9&&"auto".equals(state[9]))
            return MediaCommandIdentity.token(state).isEmpty()?"Auto (playing)":"Auto · "+label;
        return label;
    }
    private static String manualSourceLabel(String[] state,String fallback) {
        if(state!=null&&state.length>1) {
            if(remoteButtonsOnly(state))return state[1];
            String source=state[0];
            if("cast:disconnected".equals(source))return "Choose source";
            if(source!=null&&source.startsWith("cast:")&&!source.equals("cast:disconnected"))
                return source.substring(5);
        }
        return fallback==null||fallback.isBlank()?"Choose source":fallback;
    }

    static String[] titleLines(String value,float maxWidth,Width width) {
        String text=value==null?"":value.replaceAll("\\s+"," ").trim();
        if(text.codePointCount(0,text.length())>512)text=text.substring(0,text.offsetByCodePoints(0,512))+"…";
        if(width.measure(text)<=maxWidth)return new String[]{text};
        int end=fittingEnd(text,maxWidth,width);
        int space=text.lastIndexOf(' ',end);
        if(space>0)end=space;
        if(end<=0)return new String[]{ellipsize(text,maxWidth,width)};
        String first=text.substring(0,end).trim(),rest=text.substring(end).trim();
        // Two lines of about the same width when the rest fits whole (BalancedLines); cut short only when it doesn't.
        if(width.measure(rest)<=maxWidth)return BalancedLines.balance(new String[]{first,rest},maxWidth,width);
        return new String[]{first,ellipsize(rest,maxWidth,width)};
    }
    static String ellipsize(String text,float maxWidth,Width width) {
        if(text==null)return "";
        if(width.measure(text)<=maxWidth)return text;
        String suffix="…";
        if(width.measure(suffix)>maxWidth)return "";
        int end=fittingEnd(text,Math.max(0,maxWidth-width.measure(suffix)),width);
        // Font kerning/bitmap spacing can make a concatenated suffix slightly wider.
        while(end>0&&width.measure(text.substring(0,end)+suffix)>maxWidth)
            end=text.offsetByCodePoints(end,-1);
        return text.substring(0,end).trim()+suffix;
    }
    private static int fittingEnd(String text,float maxWidth,Width width) {
        int low=0,high=text.codePointCount(0,text.length());
        while(low<high) {
            int middle=(low+high+1)/2;
            if(width.measure(text.substring(0,text.offsetByCodePoints(0,middle)))<=maxWidth)low=middle;
            else high=middle-1;
        }
        return text.offsetByCodePoints(0,low);
    }
}
