package app.inairos.toolkit;

/** Helper-local live-distance evidence and relative mapping for a two-finger stroke. */
final class WindowDistanceMotion {
    private static final float DISTANCE_PER_POD_UNIT = .02f;
    private long scene = Long.MIN_VALUE;
    private float saved = Float.NaN;
    private float submitted = Float.NaN;

    /** The vendor exposes the persisted value, but no rendered-distance acknowledgement. */
    synchronized float observe(long revision,float persisted) {
        if (scene!=revision || !WindowSceneControl.valid(persisted)
                || WindowSceneControl.valid(saved) && persisted!=saved) submitted=Float.NaN;
        scene=revision;
        saved=persisted;
        return WindowSceneControl.valid(submitted)?submitted:persisted;
    }

    synchronized void submitted(long revision,float distance) {
        if(scene==revision&&WindowSceneControl.valid(saved))submitted=distance;
    }

    static boolean validTravel(float travel) {
        return Float.isFinite(travel) && Math.abs(travel)<=GestureCoordinates.SIZE*1.415f;
    }

    static float advance(float distance,float travel) {
        if(!WindowSceneControl.valid(distance)||!validTravel(travel))return Float.NaN;
        return clamp(distance-travel*DISTANCE_PER_POD_UNIT);
    }

    private static float clamp(float distance) {
        return Math.max(WindowSceneControl.MIN_DISTANCE,Math.min(WindowSceneControl.MAX_DISTANCE,distance));
    }

    /** Use recent motion for hold direction. Carry fractional motion and discard overshoot at limits. */
    static final class Hold {
        private static final float MOTION_SLOP=4f,REPEAT_STEP=.1f;
        private static final long DWELL_MS=250L;
        private int direction;
        private long repeatAt=Long.MAX_VALUE;
        private float travel;
        private float distance=Float.NaN;

        boolean update(float sample,long time) {
            float change=sample-travel;
            if(Math.abs(change)<MOTION_SLOP)return false;
            travel=sample;
            direction=change>0f?-1:1;
            repeatAt=time+DWELL_MS;
            if(WindowSceneControl.valid(distance))distance=advance(distance,change);
            return true;
        }

        float travel() {return travel;}
        void seed(float opening) {distance=advance(opening,travel);}
        float target() {return WindowSceneControl.valid(distance)?WindowSceneControl.step(distance):Float.NaN;}

        long repeatAt(float visible) {
            return direction!=0 && WindowSceneControl.valid(visible)
                    && repeatTarget(visible)!=visible ? repeatAt : Long.MAX_VALUE;
        }

        float repeatTarget(float visible) {return WindowSceneControl.step(visible+direction*REPEAT_STEP);}

        void appliedRepeat(float change) {distance=clamp(distance+change);}
    }
}
