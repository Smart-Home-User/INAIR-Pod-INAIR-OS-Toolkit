package app.inairos.toolkit;

/** Visible radial clearances are equal between arcs and between the dot and inner arc. */
final class WifiSignalGeometry {
    static final float STROKE=1.85f, DOT=1.55f, GAP=1.15f;
    static final float INNER=DOT+GAP+STROKE/2f;
    static final float BADGE_LEFT=2.5f, BADGE_PADDING=.85f;
    static final float SLASH_HALF_WIDTH=6f, SLASH_HALF_HEIGHT=4.2f, SLASH_STROKE=1.55f;
    static final float SLASH_GAP=.9f;
    static final float LABEL_SIZE=12f, LABEL_GAP=3f;
    static float radius(int arc){return INNER+(arc-1)*(STROKE+GAP);}
    /** Centre the base fan and dot together, independently of separate generation lettering. */
    static float dotForVisualCenter(float center){return center+(radius(3)+STROKE/2f-DOT)/2f;}
    static float visualCenter(float dotY,float scale){return dotY-(radius(3)+STROKE/2f-DOT)*scale/2f;}
    static float fanTop(float dotY,float scale){return dotY-(radius(3)+STROKE/2f)*scale;}
    static float fanHalfWidth(){return (float)(radius(3)*Math.cos(Math.toRadians(43)))+STROKE/2f;}
    static float labelLeft(float x){return x+fanHalfWidth()+LABEL_GAP;}
    static float statusWidth(float labelWidth){return labelWidth<=0?20f:11f+fanHalfWidth()+LABEL_GAP+labelWidth;}
}
