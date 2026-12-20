package app.inairos.toolkit;

import android.view.View;
import android.view.ViewGroup;

/**
 * A view that draws one of the app's scroll bars says whether a screen point is on it, so the built-in
 * keyboards treat a tap on a scroll bar (its arrows or its track) as part of their own area: the tap scrolls the
 * page and the keyboard stays open, as a drag or the mouse wheel already did. The four kinds of scroll bar implement
 * it: the shared scroll view (most pages, the App Drawer and its folders, the pickers), the Automations list, the
 * main page's rail and the Settings rail.
 */
interface ScrollRailTarget {
    /** Whether ({@code rawX}, {@code rawY}), in screen pixels, is on this view's scroll bar while that bar shows. */
    boolean railAt(float rawX, float rawY);

    /** Whether the point is on any showing scroll bar in the tree under {@code root} (a window's root view). */
    static boolean anyAt(View root, float rawX, float rawY) {
        return find(root, rawX, rawY, new int[]{0});
    }

    private static boolean find(View view, float x, float y, int[] visited) {
        // Bounded: a window's tree is small, and this runs only on the keyboard's tap edges.
        if (view == null || view.getVisibility() != View.VISIBLE || ++visited[0] > 4000) return false;
        if (view instanceof ScrollRailTarget target && target.railAt(x, y)) return true;
        if (!(view instanceof ViewGroup group)) return false;
        for (int i = group.getChildCount() - 1; i >= 0; i--) {
            if (find(group.getChildAt(i), x, y, visited)) return true;
        }
        return false;
    }

    /** Whether ({@code rawX}, {@code rawY}) is inside {@code view}'s on-screen bounds, offset by {@code local} (the
     *  point in the view's own coordinates is written there). */
    static boolean inside(View view, float rawX, float rawY, float[] local) {
        if (!view.isShown() || view.getWidth() <= 0 || view.getHeight() <= 0) return false;
        int[] at = new int[2];
        view.getLocationOnScreen(at);
        local[0] = rawX - at[0];
        local[1] = rawY - at[1];
        return local[0] >= 0 && local[0] < view.getWidth() && local[1] >= 0 && local[1] < view.getHeight();
    }
}
