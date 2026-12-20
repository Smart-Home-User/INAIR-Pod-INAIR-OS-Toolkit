package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.View;

/** Opaque finishes for the four controls on the main screen. */
final class MainHeaderStyle {
    private static final int HOVER=0xff74c6ea, FOCUS=0xffa6e6ff;
    static android.content.res.ColorStateList setupChevron(){
        return new android.content.res.ColorStateList(new int[][]{{android.R.attr.state_pressed},{android.R.attr.state_focused},
                {android.R.attr.state_hovered},{}},new int[]{FOCUS,FOCUS,HOVER,PodUi.SECONDARY});
    }
    static final int DIVIDER=0x40565B65;
    enum Finish {
        SELECTED(0xff2178e7,0xff112d4a,0xff102945,0xff0e243c,0xff0a1e33,0xff0a1e31),
        UNSELECTED(0xff737d81,0xff282f35,0xff252d32,0xff232a2f,0xff20262a,0xff202529),
        STOP(0xffe56575,0xff3d2228,0xff3a1d25,0xff371b22,0xff351a21,0xff33181f),
        START(PodUi.SUCCESS,0xff203b30,0xff172b23,0xff12251d),
        STARTING(PodUi.WARNING,0xff3b3222,0xff2f2718,0xff261f15);
        final int edge;
        final int[] shades;
        Finish(int edge,int... shades){this.edge=edge;this.shades=shades;}
    }
    private MainHeaderStyle(){}
    static Drawable card(Context c){return PodUi.roundRect(0xff13171e,0xff565d64,18,c);}
    static Drawable button(Context c,boolean selected){
        return new Surface(c,selected?Finish.SELECTED:Finish.UNSELECTED);
    }
    static void apply(View view,Finish finish){
        if(view.getBackground() instanceof Surface old && old.finish==finish)return;
        view.setBackground(new Surface(view.getContext(),finish));
    }
    private static final class Surface extends StateListDrawable {
        final Finish finish;
        Surface(Context c,Finish finish){
            this.finish=finish;
            addState(new int[]{-android.R.attr.state_enabled},PodUi.roundRect(0xff23282d,0xff40464c,18,c));
            addState(new int[]{android.R.attr.state_pressed},face(c,finish,Color.BLACK,.14f,0xff8ccde8,2));
            addState(new int[]{android.R.attr.state_focused},face(c,finish,Color.WHITE,.055f,FOCUS,2));
            addState(new int[]{android.R.attr.state_hovered},face(c,finish,Color.WHITE,.035f,HOVER,2));
            addState(new int[]{},face(c,finish,Color.WHITE,0f,finish.edge,1));
        }
    }
    private static Drawable face(Context c,Finish finish,int tint,float mix,int edge,int stroke){
        int[] colors=finish.shades.clone();
        if(mix>0f)for(int i=0;i<colors.length;i++)
            colors[i] = androidx.core.graphics.ColorUtils.setAlphaComponent(
                    androidx.core.graphics.ColorUtils.blendARGB(colors[i], tint, mix), 255);
        GradientDrawable drawable=new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,colors);
        drawable.setCornerRadius(PodUi.dp(c,18));drawable.setStroke(PodUi.dp(c,stroke),edge);
        return drawable;
    }
}
