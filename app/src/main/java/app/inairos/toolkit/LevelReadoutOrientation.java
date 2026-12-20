package app.inairos.toolkit;

/** Gravity orientation only: does not identify which physical surface is touching. */
final class LevelReadoutOrientation {
    static final int FACE_UP=0, FACE_DOWN=1, SIDE_NEGATIVE=2, SIDE_POSITIVE=3,
            UPRIGHT_POSITIVE=4, UPRIGHT_NEGATIVE=5, TILTED=6;
    private static final float ENTER=(float)Math.sin(Math.toRadians(58));
    private static final float RETAIN=(float)Math.sin(Math.toRadians(42));

    /** Unit gravity; retain the signed axis first to avoid flicker near diagonals. */
    static int geometry(float x,float y,float z,int previous) {
        if(!Float.isFinite(x)||!Float.isFinite(y)||!Float.isFinite(z))return TILTED;
        float retained=switch(previous){
            case FACE_UP -> z; case FACE_DOWN -> -z;
            case SIDE_NEGATIVE -> -x; case SIDE_POSITIVE -> x;
            case UPRIGHT_POSITIVE -> y; case UPRIGHT_NEGATIVE -> -y;
            default -> -1f;
        };
        if(retained>=RETAIN)return previous;
        float ax=Math.abs(x),ay=Math.abs(y),az=Math.abs(z);
        if(az>=ENTER && az>=ax && az>=ay)return z>=0?FACE_UP:FACE_DOWN;
        if(ax>=ENTER && ax>=ay)return x>=0?SIDE_POSITIVE:SIDE_NEGATIVE;
        if(ay>=ENTER)return y>=0?UPRIGHT_POSITIVE:UPRIGHT_NEGATIVE;
        return TILTED;
    }
    /**
     * 978, the bubble level: like {@link #geometry}, but where no orientation is clear it takes
     * the nearest one (the largest gravity component), so the level always shows a bubble (pinned
     * at the edge with its angle when far off) instead of a "place it" message. The previous one
     * stays while it is within a few degrees of the nearest, so it doesn't flicker near a corner.
     * The Volume-button side down is still chosen when that side is lowest. TILTED only for
     * invalid input. The compass keeps {@link #geometry} (it holds its last view instead).
     */
    static int nearest(float x,float y,float z,int previous) {
        int clear=geometry(x,y,z,previous);
        if(clear!=TILTED||!Float.isFinite(x)||!Float.isFinite(y)||!Float.isFinite(z))return clear;
        int best=FACE_UP;float most=-2f;
        for(int candidate=FACE_UP;candidate<TILTED;candidate++){
            float value=component(candidate,x,y,z);
            if(value>most){most=value;best=candidate;}
        }
        if(previous>=FACE_UP&&previous<TILTED&&component(previous,x,y,z)>=most-NEAREST_MARGIN)return previous;
        return best;
    }
    /** About 5 degrees near a corner. */
    static final float NEAREST_MARGIN=.08f;
    private static float component(int geometry,float x,float y,float z){
        return switch(geometry){
            case FACE_UP -> z; case FACE_DOWN -> -z;
            case SIDE_NEGATIVE -> -x; case SIDE_POSITIVE -> x;
            case UPRIGHT_POSITIVE -> y; case UPRIGHT_NEGATIVE -> -y;
            default -> -2f;
        };
    }
    static boolean side(int geometry){return geometry==SIDE_NEGATIVE||geometry==SIDE_POSITIVE;}
    static boolean upright(int geometry){return geometry==UPRIGHT_POSITIVE||geometry==UPRIGHT_NEGATIVE;}
    // +X is the verified Volume-button side down. Buttons are not a level edge.
    static boolean measurable(int geometry){return geometry>=FACE_UP&&geometry<TILTED&&geometry!=SIDE_POSITIVE;}

    // Legacy readout-only helper retained for older isolated smoke tests.
    static boolean horizontal(float roll, boolean wasHorizontal) {
        // Verified on the Pod: smooth edge down reports negative gravity X/roll.
        return Float.isFinite(roll) && (wasHorizontal ? roll <= -42f : roll < -58f);
    }
    private LevelReadoutOrientation() { }
}
