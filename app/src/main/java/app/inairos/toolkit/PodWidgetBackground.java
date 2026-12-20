package app.inairos.toolkit;

import android.graphics.Color;
import android.graphics.RadialGradient;
import android.graphics.Shader;

/** The existing 416-unit Pod widget backdrop, shared by native controls and deck. */
final class PodWidgetBackground {
    static Shader shader(){
        return new RadialGradient(208f,185f,250f,
                new int[]{Color.rgb(25,35,46),Color.rgb(8,12,17),Color.BLACK},
                new float[]{0f,.72f,1f},Shader.TileMode.CLAMP);
    }
    private PodWidgetBackground(){}
}
