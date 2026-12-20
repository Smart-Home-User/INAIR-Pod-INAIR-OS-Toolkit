package app.inairos.toolkit;

/** Immutable, bounded contact sample. Times are the source's uptime, never Binder receipt time. */
final class PodBluetoothTouchFrame {
    static final int MAX_CONTACTS = 5;
    static final long MAX_AGE_MS = 200L, FUTURE_TOLERANCE_MS = 16L;
    final int generation;
    final long sequence, eventTime;
    final boolean valid, cancelled;
    final int[] ids;
    final float[] xs, ys;

    private PodBluetoothTouchFrame(int generation,long sequence,long eventTime,boolean valid,
            boolean cancelled,int[] ids,float[] xs,float[] ys) {
        this.generation=generation;this.sequence=sequence;this.eventTime=eventTime;
        this.valid=valid;this.cancelled=cancelled;this.ids=ids;this.xs=xs;this.ys=ys;
    }

    static PodBluetoothTouchFrame copy(int generation,long sequence,long eventTime,boolean valid,
            boolean cancelled,int[] ids,float[] xs,float[] ys) {
        if(generation<0||sequence<0||ids==null||xs==null||ys==null
                ||ids.length>MAX_CONTACTS||ids.length!=xs.length||ids.length!=ys.length)return null;
        for(int i=0;i<ids.length;i++) {
            if(ids[i]<0||!Float.isFinite(xs[i])||!Float.isFinite(ys[i])
                    ||xs[i]<0f||xs[i]>416f||ys[i]<0f||ys[i]>416f)return null;
            for(int j=0;j<i;j++)if(ids[i]==ids[j])return null;
        }
        if(cancelled&&ids.length!=0)return null;
        return new PodBluetoothTouchFrame(generation,sequence,eventTime,valid,cancelled,
                ids.clone(),xs.clone(),ys.clone());
    }

    static PodBluetoothTouchFrame cancel(int generation,long sequence,long now) {
        return new PodBluetoothTouchFrame(Math.max(0,generation),Math.max(0,sequence),now,false,true,
                new int[0],new float[0],new float[0]);
    }

    boolean fresh(long now) {
        return valid&&eventTime>=0&&now>=0&&eventTime<=now+FUTURE_TOLERANCE_MS
                &&eventTime>=now-MAX_AGE_MS;
    }

    /** Owner-worker only. Invalid input cancels once and requires a real all-up. */
    static final class Stream {
        static final int DROP=0, ACCEPT=1, CANCEL=2;
        private int generation=-1;
        private long sequence=-1,eventTime=-1;
        private boolean waitingForUp;
        void reset(){generation=-1;sequence=eventTime=-1;waitingForUp=false;}
        int accept(PodBluetoothTouchFrame frame,long now) {
            if(frame.cancelled){waitingForUp=true;return CANCEL;}
            if(waitingForUp) {
                if(frame.ids.length==0&&frame.fresh(now)){
                    waitingForUp=false;generation=frame.generation;sequence=frame.sequence;eventTime=frame.eventTime;
                    return ACCEPT;
                }
                return DROP;
            }
            if(!frame.fresh(now)||(generation>=0&&frame.generation!=generation)
                    ||(generation==frame.generation&&(frame.sequence<=sequence||frame.eventTime<eventTime))) {
                waitingForUp=frame.ids.length!=0;
                generation=frame.generation;sequence=frame.sequence;eventTime=frame.eventTime;
                return CANCEL;
            }
            generation=frame.generation;sequence=frame.sequence;eventTime=frame.eventTime;
            return ACCEPT;
        }
    }
}
