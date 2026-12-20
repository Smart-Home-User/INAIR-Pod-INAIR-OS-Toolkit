package app.inairos.toolkit;

import android.content.Context;
import android.content.res.ColorStateList;
import android.widget.TextView;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;

/**
 * See-through surfaces for app pages, using the All settings card palette.
 */
final class GlassSurface {
    private GlassSurface() {}

    static final ColorStateList ROW_ARROW = navigationArrow(PodUi.SECONDARY, PodUi.SELECTED_FOCUS);
    static final ColorStateList OPTION_ARROW = navigationArrow(PodUi.SECONDARY, PodUi.BLUE);
    static final ColorStateList STARTUP_ARROW = navigationArrow(PodUi.CYAN, PodUi.BLUE);

    private static ColorStateList navigationArrow(int resting, int focus) {
        return new ColorStateList(new int[][] {
                {-android.R.attr.state_enabled}, {android.R.attr.state_focused},
                {android.R.attr.state_hovered}, {android.R.attr.state_pressed}, {}
        }, new int[] {PodUi.DISABLED_TEXT, focus, PodUi.HOVER_EDGE, focus, resting});
    }

    static void followRow(TextView arrow, ColorStateList colors) {
        arrow.setDuplicateParentStateEnabled(true);
        arrow.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        arrow.setTextColor(colors);
    }

    /** The search cards' fill and edge (MainActivity.searchCard, AllSettingsActivity). */
    static final int FILL = Color.argb(18, 255, 255, 255), EDGE = Color.argb(34, 255, 255, 255);
    // The page-card tint over a 56% black backing, combined into one draw.
    static final int PAGE_FILL = Color.argb(151, 30, 30, 30);
    private static final int PAGE_BACKING = 0x8f000000;

    private static int backed(int tint) {
        return androidx.core.graphics.ColorUtils.compositeColors(tint, PAGE_BACKING);
    }

    /** A row with a rule of its own: a faint blue tint and the blue edge. */
    static final int ACTIVE_FILL = Color.argb(46, 47, 125, 244), ACTIVE_EDGE = Color.rgb(36, 78, 140);

    /** A row that isn't tapped itself (its controls are). */
    static GradientDrawable panel(Context context, float radiusDp) {
        return PodUi.roundRect(PAGE_FILL, EDGE, radiusDp, context, 1);
    }

    /** {@link #panel}, or the active tint when the row has a rule of its own. */
    static GradientDrawable panel(Context context, float radiusDp, boolean active) {
        return active ? PodUi.roundRect(backed(ACTIVE_FILL), ACTIVE_EDGE, radiusDp, context, 1) : panel(context, radiusDp);
    }

    /** A tappable row: see-through at rest; the search rows' hover, focus and press. */
    static StateListDrawable row(Context context, float radiusDp) {
        return interactive(context, radiusDp, PAGE_FILL, EDGE, 1);
    }

    /**
     * A tappable card with a rule of its own: the active look at rest (blue tint, blue 2 dp edge, as
     * PodUi.pageCard's active card), a stronger tint with the light-blue hover edge on hover.
     */
    static StateListDrawable activeRow(Context context, float radiusDp) {
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{-android.R.attr.state_enabled}, PodUi.roundRect(backed(ACTIVE_FILL), ACTIVE_EDGE, radiusDp, context, 1));
        states.addState(new int[]{android.R.attr.state_pressed},
                PodUi.roundRect(backed(Color.argb(110, 47, 125, 244)), PodUi.HOVER_EDGE, radiusDp, context, 2));
        states.addState(new int[]{android.R.attr.state_focused},
                PodUi.roundRect(backed(Color.argb(90, 47, 125, 244)), PodUi.SELECTED_FOCUS, radiusDp, context, 2));
        states.addState(new int[]{android.R.attr.state_hovered},
                PodUi.roundRect(backed(Color.argb(90, 47, 125, 244)), PodUi.HOVER_EDGE, radiusDp, context, 2));
        states.addState(new int[]{}, PodUi.roundRect(backed(ACTIVE_FILL), PodUi.BLUE, radiusDp, context, 2));
        return states;
    }

    static StateListDrawable control(Context context, float radiusDp) {
        return interactive(context, radiusDp, PodUi.GLASS_CONTROL_FILL, PodUi.GLASS_CONTROL_EDGE, 2);
    }

    /** The disabled face of every see-through control. */
    static final int DISABLED_FILL = Color.argb(10, 255, 255, 255), DISABLED_EDGE = Color.argb(26, 255, 255, 255);

    /**
     * A see-through button with an edge of its own: amber when a
     * setting is customized, red for a danger button (red hover too). The plain grey edge becomes the glass edge.
     */
    static StateListDrawable control(Context context, float radiusDp, int edge) {
        if (edge == PodUi.CONTROL_BORDER || edge == PodUi.BORDER) return control(context, radiusDp);
        boolean danger = edge == PodUi.ERROR;
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{-android.R.attr.state_enabled},
                PodUi.roundRect(DISABLED_FILL, DISABLED_EDGE, radiusDp, context, 1));
        states.addState(new int[]{android.R.attr.state_pressed}, danger
                ? PodUi.roundRect(Color.argb(70, 255, 114, 122), PodUi.ERROR, radiusDp, context, 2)
                : PodUi.roundRect(Color.argb(80, 47, 125, 244), PodUi.HOVER_EDGE, radiusDp, context, 2));
        states.addState(new int[]{android.R.attr.state_focused},
                PodUi.roundRect(Color.argb(56, 47, 125, 244), PodUi.SELECTED_FOCUS, radiusDp, context, 2));
        states.addState(new int[]{android.R.attr.state_hovered}, danger
                ? PodUi.roundRect(Color.argb(46, 255, 114, 122), PodUi.ERROR, radiusDp, context, 2)
                : PodUi.roundRect(PodUi.HOVER_FILL, PodUi.HOVER_EDGE, radiusDp, context, 2));
        states.addState(new int[]{}, PodUi.roundRect(PodUi.GLASS_CONTROL_FILL, edge, radiusDp, context, 1));
        return states;
    }

    /** A see-through text field: the blue ring while typing, the shared hover. */
    static StateListDrawable field(Context context, float radiusDp) {
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{-android.R.attr.state_enabled},
                PodUi.roundRect(DISABLED_FILL, DISABLED_EDGE, radiusDp, context, 1));
        states.addState(new int[]{android.R.attr.state_focused},
                PodUi.roundRect(PodUi.GLASS_CONTROL_FILL, PodUi.SELECTED_FOCUS, radiusDp, context, 2));
        states.addState(new int[]{android.R.attr.state_hovered},
                PodUi.roundRect(PodUi.HOVER_FILL, PodUi.HOVER_EDGE, radiusDp, context, 1));
        states.addState(new int[]{}, PodUi.roundRect(PodUi.GLASS_CONTROL_FILL, PodUi.GLASS_CONTROL_EDGE, radiusDp,
                context, 1));
        return states;
    }

    /**
     * A setting row that is the control (radio rows, switch rows): invisible at rest, the chosen row in the
     * active blue tint; the shared see-through hover, focus and press (they were solid greys and navies).
     */
    static StateListDrawable optionRow(Context context, float radiusDp, boolean selected) {
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_pressed},
                PodUi.roundRect(Color.argb(80, 47, 125, 244), PodUi.BLUE, radiusDp, context, 2));
        states.addState(new int[]{android.R.attr.state_focused},
                PodUi.roundRect(Color.argb(56, 47, 125, 244), PodUi.BLUE, radiusDp, context, 2));
        states.addState(new int[]{android.R.attr.state_hovered},
                PodUi.roundRect(PodUi.HOVER_FILL, selected ? PodUi.BLUE : PodUi.HOVER_EDGE, radiusDp, context, 1));
        states.addState(new int[]{}, selected ? PodUi.roundRect(ACTIVE_FILL, PodUi.BLUE, radiusDp, context, 1)
                : PodUi.roundRect(Color.TRANSPARENT, Color.TRANSPARENT, radiusDp, context, 1));
        return states;
    }

    /**
     * Hover is the blue tint and light-blue
     * edge of the other buttons (it was 12% white over the 10% white rest). Buttons get a 2 dp edge, rows and cards 1 dp.
     */
    private static StateListDrawable interactive(Context context, float radiusDp, int fill, int edge, int hoverEdgeDp) {
        boolean page = fill == PAGE_FILL;
        int press = Color.argb(80, 47, 125, 244);
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{-android.R.attr.state_enabled},
                PodUi.roundRect(page ? backed(DISABLED_FILL) : DISABLED_FILL, DISABLED_EDGE, radiusDp, context, 1));
        states.addState(new int[]{android.R.attr.state_pressed},
                PodUi.roundRect(page ? backed(press) : press, EDGE, radiusDp, context, 1));
        states.addState(new int[]{android.R.attr.state_focused},
                PodUi.roundRect(page ? backed(PodUi.HOVER_FILL) : PodUi.HOVER_FILL, PodUi.SELECTED_FOCUS, radiusDp, context, 2));
        states.addState(new int[]{android.R.attr.state_hovered},
                PodUi.roundRect(page ? backed(PodUi.HOVER_FILL) : PodUi.HOVER_FILL, PodUi.HOVER_EDGE, radiusDp, context, hoverEdgeDp));
        states.addState(new int[]{}, PodUi.roundRect(fill, edge, radiusDp, context, 1));
        return states;
    }
}
