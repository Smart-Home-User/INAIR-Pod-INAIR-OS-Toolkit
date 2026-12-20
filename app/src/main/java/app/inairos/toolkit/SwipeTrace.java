package app.inairos.toolkit;

/** Bounded contact samples: x/y in Pod coordinates, then normalized x/y/time triples. */
final class SwipeTrace {
    static final int MAX_POINTS=1024;
    static final long MAX_DURATION=5000;
    private final float[] values=new float[MAX_POINTS*3];
    private int count;
    private long start;
    private boolean invalid;
    void begin(float x,float y,long now) { count=0; start=now; invalid=false; add(x,y,now); }
    void add(float x,float y,long now) {
        long elapsed=now-start;
        if(!Float.isFinite(x)||!Float.isFinite(y)||elapsed<0||elapsed>MAX_DURATION) { invalid=true; return; }
        if(count>0 && elapsed<values[(count-1)*3+2]) { invalid=true; return; }
        if(count>0 && elapsed==values[(count-1)*3+2]) count--;
        if(count==MAX_POINTS) { invalid=true; return; }
        int i=count++*3; values[i]=x; values[i+1]=y; values[i+2]=elapsed;
    }
    float[] normalized() {
        if(invalid||count<2||values[(count-1)*3+2]<=0) return null;
        float[] result=java.util.Arrays.copyOf(values,count*3);
        for(int i=0;i<result.length;i+=3) {
            float lo=i==0?.12f:.08f, hi=i==0?.88f:.92f;
            result[i]=Math.max(lo,Math.min(hi,result[i]/416f));
            result[i+1]=Math.max(lo,Math.min(hi,result[i+1]/416f));
        }
        return result;
    }
    static boolean valid(float[] points) {
        if(points==null||points.length<6||points.length>MAX_POINTS*3||points.length%3!=0) return false;
        float last=-1;
        for(int i=0;i<points.length;i+=3) {
            float x=points[i],y=points[i+1],t=points[i+2];
            if(!Float.isFinite(x)||!Float.isFinite(y)||!Float.isFinite(t)
                    ||x<0||x>1||y<0||y>1||t<=last||t>MAX_DURATION) return false;
            if(i==0 && t!=0) return false;
            last=t;
        }
        return true;
    }
}
