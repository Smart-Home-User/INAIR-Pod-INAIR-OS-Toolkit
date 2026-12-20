package app.inairos.toolkit;

/** Visual feedback only: never dispatches an action or owns a touch stream. */
final class ClockShortcutPress {
    static final long FLASH_MS=160L;
    private int held,flash;
    private float downX,downY;
    private long flashUntil;

    void pointer(int action,float x,float y,boolean enabled,long now) {
        if(!enabled || action==3 || action==5 || action==6){cancel();return;}
        if(action==0) {
            cancel();downX=x;downY=y;held=ClockShortcuts.actionAt(x,y);
        } else if(action==2) {
            if(held!=0 && ClockShortcuts.tapAction(downX,downY,x,y)!=held)cancel();
        } else if(action==1) {
            if(held!=0 && ClockShortcuts.tapAction(downX,downY,x,y)==held) {
                flash=held;flashUntil=now+FLASH_MS;
            } else {flash=0;flashUntil=0;}
            held=0;
        }
    }

    int highlighted(long now) { return held!=0?held:now<flashUntil?flash:0; }
    boolean flashing(long now) { return held==0 && flash!=0 && now<flashUntil; }
    void cancel() { held=0;flash=0;flashUntil=0; }
}
