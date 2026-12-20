package app.inairos.toolkit;

/** Converts one verified raw contact into a local View stream. Never sends mouse input. */
final class PodBluetoothUiTouch {
    interface Sink { void event(int action,long downTime,long eventTime,float x,float y); }
    static final int DOWN=0,UP=1,MOVE=2,CANCEL=3;
    private final PodBluetoothTouchFrame.Stream stream=new PodBluetoothTouchFrame.Stream();
    private final long openedAt;
    private final Sink sink;
    private boolean held,waitingForUp;
    private int contact=-1;
    private long downTime,lastTime;
    private float x,y;

    PodBluetoothUiTouch(long openedAt,Sink sink){this.openedAt=openedAt;this.sink=sink;}

    void accept(PodBluetoothTouchFrame frame,long now){
        if(frame==null){cancel(now);return;}
        int decision=stream.accept(frame,now);
        if(decision==PodBluetoothTouchFrame.Stream.DROP)return;
        if(decision==PodBluetoothTouchFrame.Stream.CANCEL||frame.eventTime<openedAt){cancel(now);return;}
        if(frame.ids.length==0){
            waitingForUp=false;
            if(held){held=false;lastTime=frame.eventTime;sink.event(UP,downTime,lastTime,x,y);}
            contact=-1;return;
        }
        if(waitingForUp)return;
        if(frame.ids.length!=1||(held&&frame.ids[0]!=contact)){cancel(now);return;}
        x=frame.xs[0];y=frame.ys[0];lastTime=frame.eventTime;
        if(!held){held=true;contact=frame.ids[0];downTime=lastTime;sink.event(DOWN,downTime,lastTime,x,y);}
        else sink.event(MOVE,downTime,lastTime,x,y);
    }

    void cancel(long now){
        waitingForUp=true;
        if(held){held=false;sink.event(CANCEL,downTime,Math.max(lastTime,now),x,y);}
        contact=-1;
    }
}
