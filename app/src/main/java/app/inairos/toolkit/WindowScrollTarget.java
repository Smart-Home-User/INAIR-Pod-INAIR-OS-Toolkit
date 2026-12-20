package app.inairos.toolkit;

/** One vertical-scroll contact, bound to a verified focused window and its start zone. */
final class WindowScrollTarget {
    record Packet(int display, float x, float y, float horizontal,float vertical) {}
    private int zone=-1,display=-1,width,height,axis;
    private boolean blocked;

    static int zoneFor(float x,float size) {
        if(!Float.isFinite(x)||!Float.isFinite(size)||size<=0||x<0||x>size)return -1;
        return Math.min(2,(int)(x*3f/size));
    }
    void reset() { zone=display=-1;width=height=axis=0;blocked=false; }
    void block() { blocked=true; }
    boolean blocked() { return blocked; }
    Packet step(int startZone,int[] target,float vertical) {
        return step(startZone,target,0,vertical);
    }
    Packet step(int startZone,int[] target,float horizontal,float vertical) {
        if(blocked)return null;
        if(startZone<0||startZone>2||target==null||target.length!=3||target[0]<=2
                ||target[1]<1||target[2]<1||target[1]>16384||target[2]>16384
                ||!Float.isFinite(horizontal)||!Float.isFinite(vertical)
                ||horizontal!=0&&(vertical!=0||startZone!=1)) {block();return null;}
        if(display>=0&&(zone!=startZone||display!=target[0]||width!=target[1]||height!=target[2])) {
            block();return null;
        }
        zone=startZone;display=target[0];width=target[1];height=target[2];
        if(horizontal==0&&vertical==0)return null;
        int nextAxis=horizontal!=0?1:2;
        if(axis!=0&&axis!=nextAxis){block();return null;}
        axis=nextAxis;
        // Inset targets avoid borders/title bars; not an assertion that a pane exists here.
        return new Packet(display,width*(.1f+zone*.4f),height*.5f,
                Math.max(-6f,Math.min(6f,horizontal)),Math.max(-6f,Math.min(6f,vertical)));
    }
}
