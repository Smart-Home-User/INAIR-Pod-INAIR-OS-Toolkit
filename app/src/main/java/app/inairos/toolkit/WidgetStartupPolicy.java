package app.inairos.toolkit;

/** Widget hosting is separate from service startup and privileged capabilities. */
final class WidgetStartupPolicy {
    static final int LEGACY=-1, OFF=0, STANDARD=1, ROOT_SCRIPT=2;
    static final long TICKET_MS=60_000L;
    static boolean valid(int mode){return mode>=OFF&&mode<=ROOT_SCRIPT;}
    static boolean privilegedWidgets(int mode){return mode==LEGACY||mode==ROOT_SCRIPT;}
    static boolean fresh(long issued,long now){return issued>=0&&now>=issued&&now-issued<=TICKET_MS;}
    static boolean page(int page){return page==0||page==2;}
    static String gate(int sdk,int mode,boolean deck,boolean permission,boolean output,
            boolean awake,boolean unlocked,int boot){
        if(sdk<34)return "Requires Android 14 or newer.";
        if(mode!=STANDARD||!deck)return "Standard widget startup is off.";
        if(!permission)return "Display over other apps permission is needed.";
        if(output)return "External display detected or unavailable.";
        if(!awake||!unlocked)return "Pod is asleep or locked.";
        if(boot<0)return "Boot identifier unavailable.";
        return null;
    }
    static boolean blocksOutput(boolean valid,boolean defaults,boolean product,boolean presentation,String name){
        String n=name==null?"":name.toLowerCase(java.util.Locale.ROOT);
        boolean compositor=!product&&!presentation&&(n.startsWith("vitual_display_")||n.startsWith("virtual_display_"));
        return valid&&!defaults&&!compositor;
    }
    private WidgetStartupPolicy(){}
}
