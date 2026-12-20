package app.inairos.toolkit;

/** Session-only rotation/quality feedback, never a figure-eight detector or calibration write. */
final class CompassCalibrationFeedback {
    static final long CONTINUITY_NS=750_000_000L, CONFIRM_NS=2_000_000_000L;
    private final float[] baseline=new float[9],motionAnchor=new float[9];
    private long rotationAt,rotationSince,rotationHighSince,fieldAt,highSince,lowSince,movingAt;
    private int accuracy=-1,rotationAccuracy=-1;
    private float strength=Float.NaN;
    private boolean belowHighSeen;
    private Pose pose;

    enum Status { WAITING, UNAVAILABLE, UNKNOWN, LOW, MEDIUM, UNRELIABLE, INTERFERENCE, CONFIRMING, READY, IMPROVED }
    record Pose(float xx,float xy,float xz,float yx,float yy,float yz) {
        static final Pose IDENTITY=new Pose(1,0,0,0,1,0);
        float x(float x,float y,float z){return xx*x+xy*y+xz*z;}
        float y(float x,float y,float z){return -(yx*x+yy*y+yz*z);}
    }
    record Reading(Pose pose,boolean moving,Status status,String title,String detail) {
        boolean ready(){return status==Status.READY||status==Status.IMPROVED;}
        static Reading empty(){return new Reading(null,false,Status.WAITING,"Waiting for sensor data","Keep this guide open");}
    }

    void reset() {
        rotationAt=rotationSince=rotationHighSince=fieldAt=highSince=lowSince=movingAt=0;
        accuracy=rotationAccuracy=-1;strength=Float.NaN;belowHighSeen=false;pose=null;
    }

    void rotation(float[] matrix,int report,long timestamp) {
        if(timestamp<=0||timestamp<=rotationAt||!validRotation(matrix))return;
        boolean continuous=rotationAt>0&&timestamp-rotationAt<=CONTINUITY_NS;
        if(!continuous){
            System.arraycopy(matrix,0,baseline,0,9);
            System.arraycopy(matrix,0,motionAnchor,0,9);
            rotationSince=timestamp;movingAt=0;
            rotationHighSince=0;
        } else {
            double trace=0;
            for(int i=0;i<9;i++)trace+=(double)motionAnchor[i]*matrix[i];
            // Three degrees since the anchor rejects stationary sensor jitter while
            // allowing slow movement to accumulate. This is rotation, not translation.
            if(Math.acos(Math.max(-1,Math.min(1,(trace-1)/2)))>=Math.toRadians(3)){
                movingAt=timestamp;System.arraycopy(matrix,0,motionAnchor,0,9);
            }
        }
        rotationAt=timestamp;
        rotationAccuracy=report;
        if(report>=0&&report<3)belowHighSeen=true;
        if(report==3){if(rotationHighSince==0)rotationHighSince=timestamp;}else rotationHighSince=0;
        pose=new Pose(relative(matrix,0,0),relative(matrix,0,1),relative(matrix,0,2),
                relative(matrix,1,0),relative(matrix,1,1),relative(matrix,1,2));
    }

    private float relative(float[] matrix,int row,int column){
        float value=0;for(int k=0;k<3;k++)value+=baseline[k*3+row]*matrix[k*3+column];return value;
    }

    void field(float x,float y,float z,int report,long timestamp) {
        if(timestamp<=0||timestamp<=fieldAt||!Float.isFinite(x)||!Float.isFinite(y)||!Float.isFinite(z))return;
        double magnitude=Math.sqrt((double)x*x+(double)y*y+(double)z*z);
        if(!Double.isFinite(magnitude)||magnitude<=0||magnitude>Float.MAX_VALUE)return;
        if(fieldAt==0||timestamp-fieldAt>CONTINUITY_NS)highSince=lowSince=0;
        fieldAt=timestamp;accuracy=report;strength=(float)magnitude;
        if(report>=0&&report<3)belowHighSeen=true;
        if(report==1&&!interference()){if(lowSince==0)lowSince=timestamp;}else lowSince=0;
        if(report==3&&!interference()) {if(highSince==0)highSince=timestamp;}
        else highSince=0;
    }

    Reading snapshot(long now,boolean rotationAvailable,boolean fieldAvailable,
            CompassReadings.Reading compass) {
        boolean freshRotation=recent(rotationAt,now),freshField=recent(fieldAt,now);
        Pose current=rotationAvailable&&freshRotation?pose:null;
        boolean moving=current!=null&&recent(movingAt,now);
        if(!rotationAvailable||!fieldAvailable)
            return new Reading(current,moving,Status.UNAVAILABLE,"Compass sensor unavailable","Calibration cannot be checked");
        if(!freshRotation||!freshField||compass==null||!Float.isFinite(compass.heading())
                ||!Float.isFinite(compass.fieldStrength()))
            return new Reading(current,moving,Status.WAITING,"Waiting for sensor data","Keep this guide open");
        if(compass.fieldShift())highSince=0;
        if(interference()||compass.fieldShift())return new Reading(current,moving,Status.INTERFERENCE,"Try away from metal","Possible magnetic interference");
        if(accuracy==3){
            if(rotationAccuracy!=3)return new Reading(current,moving,
                    rotationAccuracy==2?Status.MEDIUM:rotationAccuracy==1?Status.LOW:rotationAccuracy==0?Status.UNRELIABLE:Status.UNKNOWN,
                    "Checking orientation quality","Orientation accuracy: "+CompassReadings.accuracyName(rotationAccuracy));
            // Only actual consecutive samples can confirm quality. Wall-clock time
            // or completing the illustrative animation cannot produce Ready.
            long start=Math.max(rotationHighSince,Math.max(rotationSince,highSince)),until=Math.min(rotationAt,fieldAt);
            boolean confirmed=highSince>0&&rotationHighSince>0&&until>=start&&until-start>=CONFIRM_NS;
            // High from the start means Android had already calibrated the sensor before
            // this guide opened; say so rather than implying the user just finished.
            if(!confirmed)return new Reading(current,moving,Status.CONFIRMING,
                    belowHighSeen?"Checking sensor quality":"Checking calibration","High accuracy · confirming");
            return belowHighSeen
                    ?new Reading(current,moving,Status.IMPROVED,"Reported quality improved","High accuracy reported steadily")
                    :new Reading(current,moving,Status.READY,"Already calibrated","No need to move the Pod");
        }
        return switch(accuracy){
            case 2->new Reading(current,moving,Status.MEDIUM,"Keep moving slowly","Sensor accuracy: Medium");
            case 1->new Reading(current,moving,Status.LOW,
                    lowSince>0&&fieldAt-lowSince>=20_000_000_000L?"Accuracy still Low":"Keep turning and tilting",
                    lowSince>0&&fieldAt-lowSince>=20_000_000_000L?"Try away from magnets and metal":"Sensor accuracy: Low");
            case 0->new Reading(current,moving,Status.UNRELIABLE,"Calibration needed","Sensor accuracy: Unreliable");
            default->new Reading(current,moving,Status.UNKNOWN,"Quality not reported","Check the compass after moving");
        };
    }

    private boolean interference(){return strength<20f||strength>80f;}
    private static boolean recent(long timestamp,long now){return timestamp>0&&now>=timestamp&&now-timestamp<=CONTINUITY_NS;}
    private static boolean validRotation(float[] matrix){
        if(matrix==null||matrix.length<9)return false;
        for(int i=0;i<9;i++)if(!Float.isFinite(matrix[i]))return false;
        for(int a=0;a<3;a++)for(int b=a;b<3;b++){
            double dot=0;for(int k=0;k<3;k++)dot+=(double)matrix[k*3+a]*matrix[k*3+b];
            if(Math.abs(dot-(a==b?1:0))>.03)return false;
        }
        double determinant=(double)matrix[0]*(matrix[4]*matrix[8]-matrix[5]*matrix[7])
                -(double)matrix[1]*(matrix[3]*matrix[8]-matrix[5]*matrix[6])
                +(double)matrix[2]*(matrix[3]*matrix[7]-matrix[4]*matrix[6]);
        return Math.abs(determinant-1)<.04;
    }
}
