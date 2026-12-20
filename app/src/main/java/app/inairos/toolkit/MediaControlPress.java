package app.inairos.toolkit;

/** Visual-only media feedback. Does not dispatch keys or take ownership of input. */
final class MediaControlPress {
    static final long FLASH_MS=160L;
    private int held,flash;
    private float downX,downY;
    private long flashUntil;
    void pointer(int action,float x,float y,boolean visible,long flags,long now) {
        if(!visible||action==3||action==5||action==6){cancel();return;}
        if(action==0) {
            cancel();downX=x;downY=y;
            int hit=MediaWidgetLayout.actionAt(x,y,flags);
            if(MediaWidgetLayout.enabled(hit,flags))held=hit;
        } else if(action==2) {
            if(!valid(x,y,flags))cancel();
        } else if(action==1) {
            if(valid(x,y,flags)){flash=held;flashUntil=now+FLASH_MS;}
            else{flash=0;flashUntil=0;}
            held=0;
        }
    }
    private boolean valid(float x,float y,long flags) {
        return held!=0&&MediaWidgetLayout.enabled(held,flags)
                &&MediaWidgetLayout.actionAt(x,y,flags)==held&&Math.hypot(x-downX,y-downY)<=22f;
    }
    int highlighted(long now){return held!=0?held:now<flashUntil?flash:0;}
    boolean flashing(long now){return held==0&&flash!=0&&now<flashUntil;}
    void cancel(){held=0;flash=0;flashUntil=0;}
}
