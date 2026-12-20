package app.inairos.toolkit;

/** Gravity inclinations and relative zero; never claims factory calibration accuracy. */
final class LevelReadings {
    static final long MAX_AGE_NS = 750_000_000L;
    static final String VOLUME_SIDE_WARNING="Volume-button side down";
    private static final long STABLE_WINDOW_NS = 750_000_000L;
    // A stable window must be continuously observed, not a burst followed by a gap.
    private static final long MAX_STABLE_SAMPLE_GAP_NS = 150_000_000L;
    private static final long ZERO_SETTLE_NS = 200_000_000L;
    private static final long ZERO_TIMEOUT_NS = 5_000_000_000L;
    private static final int CAPACITY = 256;
    private final long[] times = new long[CAPACITY];
    private final float[] pitches = new float[CAPACITY], rolls = new float[CAPACITY];
    private final float[] xs=new float[CAPACITY],ys=new float[CAPACITY],zs=new float[CAPACITY];
    private final float[] errors = new float[CAPACITY];
    private int head, count;
    private long sampleAt, zeroRequestedAt;
    private float pitch = Float.NaN, roll = Float.NaN;
    // Each signed gravity orientation owns its reference; no reference for Tilted.
    private final float[] zeroPitch=new float[6],zeroRoll=new float[6];
    private final float[] zeroX=new float[6],zeroY=new float[6],zeroZ=new float[6];
    private final boolean[] relative=new boolean[6];
    private int geometry=LevelReadoutOrientation.TILTED;
    private float filteredX,filteredY,filteredZ;
    private boolean zeroing, zeroTimedOut;

    /** Returns true only when a pending relative zero has just been saved. */
    boolean sample(float gx, float gy, float gz, long timestamp) {
        if (!Float.isFinite(gx) || !Float.isFinite(gy) || !Float.isFinite(gz)
                || timestamp <= 0 || timestamp <= sampleAt) return false;
        double magnitude = Math.sqrt((double) gx*gx + (double) gy*gy + (double) gz*gz);
        if (!Double.isFinite(magnitude) || magnitude < 1.0 || magnitude > 20.0) return false;
        float rawRoll = (float)Math.toDegrees(Math.atan2(gx, Math.hypot(gy,gz)));
        float rawPitch = (float)Math.toDegrees(Math.atan2(gy, Math.hypot(gx,gz)));
        float ux=(float)(gx/magnitude),uy=(float)(gy/magnitude),uz=(float)(gz/magnitude);
        boolean continued = fresh(sampleAt,timestamp);
        // Always the nearest orientation, never "Place flat, on side or upright".
        int next=LevelReadoutOrientation.nearest(ux,uy,uz,
                continued?geometry:LevelReadoutOrientation.TILTED);
        boolean changed=next!=geometry;
        if (changed) {
            boolean pending = zeroing;
            cancelZero();
            zeroTimedOut = pending;
            geometry=next;
        }
        if (!continued || changed) {
            count=0; head=0; pitch=rawPitch; roll=rawRoll;
            filteredX=ux;filteredY=uy;filteredZ=uz;
        }
        else {
            float blend = (float)(1.0-Math.exp(-(timestamp-sampleAt)/22_000_000.0));
            pitch += blend*(rawPitch-pitch); roll += blend*(rawRoll-roll);
            filteredX+=blend*(ux-filteredX);filteredY+=blend*(uy-filteredY);filteredZ+=blend*(uz-filteredZ);
        }
        sampleAt=timestamp;
        times[head]=timestamp; pitches[head]=rawPitch; rolls[head]=rawRoll;
        xs[head]=ux;ys[head]=uy;zs[head]=uz;
        errors[head]=(float)Math.abs(magnitude-9.80665);
        head=(head+1)%CAPACITY; count=Math.min(CAPACITY,count+1);
        expireZero(timestamp);
        if (zeroing) {
            Window stable=window(timestamp,zeroRequestedAt+ZERO_SETTLE_NS);
            if (stable.stable) {
                zeroPitch[geometry]=stable.pitch;zeroRoll[geometry]=stable.roll;
                double norm=Math.sqrt(stable.x*stable.x+stable.y*stable.y+stable.z*stable.z);
                zeroX[geometry]=(float)(stable.x/norm);zeroY[geometry]=(float)(stable.y/norm);
                zeroZ[geometry]=(float)(stable.z/norm);
                relative[geometry]=true; zeroing=false; zeroTimedOut=false;
                return true;
            }
        }
        return false;
    }

    /** Rotation matrix row 3 is world gravity expressed in the Pod's own axes. */
    boolean rotationGravity(float[] matrix, long timestamp) {
        return matrix!=null && matrix.length>=9
                && sample(matrix[6]*9.80665f,matrix[7]*9.80665f,matrix[8]*9.80665f,timestamp);
    }

    boolean requestZero(long now) {
        if (!fresh(sampleAt,now)||!LevelReadoutOrientation.measurable(geometry)) return false;
        zeroRequestedAt=now; zeroing=true; zeroTimedOut=false;
        return true;
    }
    void cancelZero() { zeroing=false; zeroTimedOut=false; zeroRequestedAt=0; }
    void clearZero() {
        cancelZero();
        if(!LevelReadoutOrientation.measurable(geometry))return;
        relative[geometry]=false;zeroPitch[geometry]=zeroRoll[geometry]=0;
    }
    void resetSamples() {
        cancelZero(); sampleAt=0; pitch=roll=Float.NaN; head=count=0;
    }

    Reading snapshot(long now, boolean available) {
        expireZero(now);
        boolean valid=available && fresh(sampleAt,now);
        boolean reference=geometry!=LevelReadoutOrientation.TILTED&&relative[geometry];
        if (!valid) return new Reading(Float.NaN,Float.NaN,Float.NaN,reference,
                zeroing,false,!available ? "Level sensor unavailable"
                : sampleAt==0 ? "Waiting for level readings" : "Level readings expired",
                geometry==LevelReadoutOrientation.SIDE_POSITIVE?LevelReadoutOrientation.TILTED:geometry);
        // Report orientation, not a numeric measurement or physical contact claim.
        // A cached orientation must not keep this warning after readings expire.
        if(geometry==LevelReadoutOrientation.SIDE_POSITIVE)return new Reading(Float.NaN,Float.NaN,Float.NaN,
                false,false,false,VOLUME_SIDE_WARNING,geometry);
        if(geometry==LevelReadoutOrientation.TILTED)return new Reading(Float.NaN,Float.NaN,roll,
                false,false,false,"Place flat, on side or upright",geometry);
        boolean stable=window(sampleAt,0).stable;
        String status=zeroing ? "Hold still to set zero" : zeroTimedOut ? "Zero not set · try again"
                : stable ? "Stable" : "Moving / settling";
        float outPitch=pitch-zeroPitch[geometry];
        float outRoll=LevelReadoutOrientation.side(geometry)?roll:roll-zeroRoll[geometry];
        if(LevelReadoutOrientation.upright(geometry)) {
            // Project onto a tangent frame at the reference gravity vector. This
            // preserves true angular deviation even for a nonvertical custom zero.
            double rx=reference?zeroX[geometry]:0,ry=reference?zeroY[geometry]
                    :geometry==LevelReadoutOrientation.UPRIGHT_POSITIVE?1:-1;
            double rz=reference?zeroZ[geometry]:0;
            double ex=Math.sqrt(1-rx*rx),ey=-rx*ry/ex,ez=-rx*rz/ex;
            double sign=geometry==LevelReadoutOrientation.UPRIGHT_POSITIVE?-1:1;
            double tx=sign*(ry*ez-rz*ey),ty=sign*(rz*ex-rx*ez),tz=sign*(rx*ey-ry*ex);
            double along=filteredX*rx+filteredY*ry+filteredZ*rz;
            outRoll=(float)Math.toDegrees(Math.atan2(filteredX*ex+filteredY*ey+filteredZ*ez,along));
            outPitch=(float)Math.toDegrees(Math.atan2(filteredX*tx+filteredY*ty+filteredZ*tz,along));
        }
        return new Reading(outPitch,outRoll,roll,reference,zeroing,stable,status,geometry);
    }
    private void expireZero(long now) {
        if (zeroing && (now<zeroRequestedAt || now-zeroRequestedAt>=ZERO_TIMEOUT_NS)) {
            zeroing=false; zeroTimedOut=true;
        }
    }
    private Window window(long now,long notBefore) {
        int n=0; long oldest=now, newer=now;
        boolean continuous=true;
        double sumPitch=0,sumRoll=0,sumX=0,sumY=0,sumZ=0;
        float minX=1,maxX=-1,minY=1,maxY=-1,minZ=1,maxZ=-1,maxError=0;
        // Include one sample just beyond the window boundary, avoiding sample-rate
        // rounding making an otherwise settled window permanently too short.
        for(int i=0;i<count;i++) {
            int at=(head-1-i+CAPACITY)%CAPACITY;
            long time=times[at];
            if(time<notBefore || now<time) break;
            if(newer-time>MAX_STABLE_SAMPLE_GAP_NS) continuous=false;
            newer=time;
            n++; oldest=time; sumPitch+=pitches[at]; sumRoll+=rolls[at];
            sumX+=xs[at];sumY+=ys[at];sumZ+=zs[at];
            minX=Math.min(minX,xs[at]);maxX=Math.max(maxX,xs[at]);
            minY=Math.min(minY,ys[at]);maxY=Math.max(maxY,ys[at]);
            minZ=Math.min(minZ,zs[at]);maxZ=Math.max(maxZ,zs[at]);
            maxError=Math.max(maxError,errors[at]);
            if(now-time>=STABLE_WINDOW_NS) break;
        }
        boolean stable=continuous && n>=15 && now-oldest>=STABLE_WINDOW_NS
                && Math.sqrt((maxX-minX)*(maxX-minX)+(maxY-minY)*(maxY-minY)
                +(maxZ-minZ)*(maxZ-minZ))<=2*Math.sin(Math.toRadians(.35)/2) && maxError<=.35f;
        return new Window(stable,n==0?0:(float)(sumPitch/n),n==0?0:(float)(sumRoll/n),
                n==0?0:(float)(sumX/n),n==0?0:(float)(sumY/n),n==0?0:(float)(sumZ/n));
    }
    static boolean fresh(long at,long now) { return at>0 && now>=at && now-at<=MAX_AGE_NS; }
    static boolean isLevel(float pitch,float roll,boolean stable,boolean calibrating,boolean edge) {
        return stable && !calibrating && Float.isFinite(pitch) && Float.isFinite(roll)
                && Math.abs(pitch)<=.5f && (edge || Math.abs(roll)<=.5f);
    }
    static float plumbAngle(float pitch,float roll) {
        float acute=(float)Math.toDegrees(Math.atan2(Math.hypot(Math.tan(Math.toRadians(pitch)),
                Math.tan(Math.toRadians(roll))),1));
        // Both projections share the reference-axis denominator. Preserve its
        // negative hemisphere instead of folding a large custom-zero deviation.
        return Math.abs(pitch)>90f||Math.abs(roll)>90f?180f-acute:acute;
    }
    static boolean isLevel(float pitch,float roll,boolean stable,boolean calibrating,int geometry) {
        if(!LevelReadoutOrientation.measurable(geometry))return false;
        if(LevelReadoutOrientation.upright(geometry))return stable&&!calibrating
                && Float.isFinite(pitch)&&Float.isFinite(roll)&&plumbAngle(pitch,roll)<=.500001f;
        return isLevel(pitch,roll,stable,calibrating,LevelReadoutOrientation.side(geometry));
    }
    private record Window(boolean stable,float pitch,float roll,float x,float y,float z) { }
    record Reading(float pitch,float roll,float absoluteRoll,boolean relative,
            boolean calibrating,boolean stable,String status,int geometry) {
        boolean edge(){return LevelReadoutOrientation.side(geometry);}
    }
}
