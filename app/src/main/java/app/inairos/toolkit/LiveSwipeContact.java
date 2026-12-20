package app.inairos.toolkit;

/** Defers touch-down until swipe intent, then streams one continuous finger. */
final class LiveSwipeContact {
    interface Output { void event(int action,float x,float y,long time); }
    private final Output output;
    private boolean contact,started;
    private float startX,startY,x,y;
    private long down,last;
    LiveSwipeContact(Output output) { this.output=output; }
    void begin(float x,float y,long time) {
        cancel(); contact=true; started=false; startX=this.x=x; startY=this.y=y; down=last=time;
    }
    void move(float x,float y,long time) {
        if(!contact)return;
        if(!Float.isFinite(x)||!Float.isFinite(y)||time<last) { cancel(); return; }
        this.x=x; this.y=y; last=time;
        if(!started && Math.hypot(x-startX,y-startY)>GestureCoordinates.SWIPE_SLOP) {
            started=true; emit(0,startX,startY,down);
        }
        if(started) emit(2,x,y,time);
    }
    void end(float x,float y,long time) {
        move(x,y,time);
        if(started) emit(1,this.x,this.y,Math.max(last,time));
        contact=started=false;
    }
    void cancel() {
        if(started) emit(3,x,y,last);
        contact=started=false;
    }
    private void emit(int action,float x,float y,long time) {
        output.event(action,Math.max(.08f,Math.min(.92f,x/416f)),
                Math.max(.08f,Math.min(.92f,y/416f)),time);
    }
}
