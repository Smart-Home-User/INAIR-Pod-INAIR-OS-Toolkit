package app.inairos.toolkit;

/** Timestamped field estimate; filters magnitude without averaging rotating sensor axes. */
final class MagneticReadings {
    static final long MAX_AGE_NS=750_000_000L;
    private long sampleAt;
    private float x=Float.NaN,y=Float.NaN,z=Float.NaN,strength=Float.NaN;
    private int accuracy=-1;
    /** Magnetometer Settings' Response: Fast keeps the original 46 ms, Slow about a quarter second. */
    private volatile long smoothingNs=MagnetLayout.FAST_TIME_NS;

    void smoothing(long timeConstantNs){smoothingNs=Math.max(1_000_000L,Math.min(2_000_000_000L,timeConstantNs));}

    boolean sample(float rawX,float rawY,float rawZ,int report,long timestamp) {
        if(!Float.isFinite(rawX)||!Float.isFinite(rawY)||!Float.isFinite(rawZ)
                ||timestamp<=0||timestamp<=sampleAt) return false;
        double magnitude=Math.sqrt((double)rawX*rawX+(double)rawY*rawY+(double)rawZ*rawZ);
        if(!Double.isFinite(magnitude)||magnitude<=0||magnitude>Float.MAX_VALUE) return false;
        if(!fresh(sampleAt,timestamp)) strength=(float)magnitude;
        else {
            float blend=(float)(1-Math.exp(-(timestamp-sampleAt)/(double)smoothingNs));
            strength+=blend*((float)magnitude-strength);
        }
        // Keep the current direction. A common scalar filter preserves |XYZ|=strength
        // and cannot manufacture a field dip merely because the Pod rotates.
        double ratio=strength/magnitude;
        x=(float)(rawX*ratio); y=(float)(rawY*ratio); z=(float)(rawZ*ratio);
        accuracy=report; sampleAt=timestamp;
        return true;
    }
    void accuracy(int report) { accuracy=report; }
    void reset() { sampleAt=0; x=y=z=strength=Float.NaN; accuracy=-1; }
    Reading snapshot(long now,boolean available,boolean paused) {
        boolean valid=available && sampleAt>0 && now>=sampleAt && (paused||fresh(sampleAt,now));
        return valid ? new Reading(strength,x,y,z,accuracy,paused?"Paused":"Live field")
                : new Reading(Float.NaN,Float.NaN,Float.NaN,Float.NaN,-1,
                        !available?"Magnetic sensor unavailable":sampleAt==0
                                ?"Waiting for magnetic readings":"Magnetic readings expired");
    }
    private static boolean fresh(long at,long now) { return at>0&&now>=at&&now-at<=MAX_AGE_NS; }
    record Reading(float strength,float x,float y,float z,int accuracy,String status) { }
}
