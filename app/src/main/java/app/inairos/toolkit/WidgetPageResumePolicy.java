package app.inairos.toolkit;

/** Non-content page selection. An APK replacement is not a sleep/wake or a boot. */
final class WidgetPageResumePolicy {
    static final long WINDOW_MS=120_000L;
    static final int MAX_ATTEMPTS=3;
    enum Action { NONE, CANCEL, WAIT, OPEN }
    private WidgetPageResumePolicy(){}
    static boolean prepare(long previous,long current,boolean visible,int savedBoot,int boot,
            int page,boolean requested,boolean awake){
        return previous>=0&&current>=0&&previous!=current&&visible&&boot>=0&&boot==savedBoot
                &&WidgetPages.deckPage(page)>=0&&requested&&awake;
    }
    static Action action(boolean pending,int savedBoot,int boot,long started,long now,
            boolean requested,boolean widgets,boolean external,boolean awake,boolean unlocked,boolean ready){
        if(!pending)return Action.NONE;
        if(boot<0||boot!=savedBoot||started<0||now<started||now-started>=WINDOW_MS
                ||!requested||!widgets||external||!awake)return Action.CANCEL;
        return unlocked&&ready?Action.OPEN:Action.WAIT;
    }
    static int page(boolean wake,int last,int preferred,int[] enabled){
        enabled=WidgetPages.deckOrder(enabled);
        if(enabled==null||enabled.length==0)return -1;
        last=WidgetPages.deckPage(last);preferred=WidgetPages.deckPage(preferred);
        int wanted=wake?preferred:last;
        for(int candidate:enabled)if(candidate==wanted)return wanted;
        for(int candidate:enabled)if(candidate==preferred)return preferred;
        return enabled[0];
    }
}
