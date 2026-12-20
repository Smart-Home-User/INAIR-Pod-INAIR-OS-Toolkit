package app.inairos.toolkit;

/** Per-contact wheel fractions. INAIR, not Toolkit, resolves the native cursor hit. */
final class NativeScrollWheel {
    record Packet(int horizontal, int vertical) {}
    private int display=-1,width,height;
    private float remainderX,remainderY;
    private boolean blocked;

    void reset() { display=-1;width=height=0;remainderX=remainderY=0;blocked=false; }

    Packet step(int target,int w,int h,float horizontal,float vertical,boolean ready) {
        if(blocked)return null;
        if(target<=2||w<=0||h<=0||w>16384||h>16384
                ||!Float.isFinite(horizontal)||!Float.isFinite(vertical)) {
            blocked=true;remainderX=remainderY=0;return null;
        }
        if(display>=0&&(target!=display||w!=width||h!=height)) {
            blocked=true;remainderX=remainderY=0;return null;
        }
        display=target;width=w;height=h;
        if(!ready) { remainderX=remainderY=0;return null; }
        horizontal=Math.max(-6f,Math.min(6f,horizontal));
        vertical=Math.max(-6f,Math.min(6f,vertical));
        if(horizontal!=0&&Math.signum(horizontal)!=Math.signum(remainderX))remainderX=0;
        if(vertical!=0&&Math.signum(vertical)!=Math.signum(remainderY))remainderY=0;
        remainderX+=horizontal;remainderY+=vertical;
        int x=(int)remainderX,y=(int)remainderY;
        remainderX-=x;remainderY-=y;
        return x==0&&y==0?null:new Packet(x,y);
    }
}
