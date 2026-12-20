package app.inairos.toolkit;

import android.content.Context;

/** The live glasses popup is independent of gesture visibility and the preferred window distance. */
final class WindowDistanceFeedbackSettings {
    static final String STORE = "toolkit_shortcut";
    static final String KEY = "window_distance_popup";

    private WindowDistanceFeedbackSettings() {}

    static boolean enabled(Context context) {
        return context.getSharedPreferences(STORE, Context.MODE_PRIVATE).getBoolean(KEY, true);
    }

    static void setEnabled(Context context, boolean enabled) {
        context.getSharedPreferences(STORE, Context.MODE_PRIVATE).edit().putBoolean(KEY, enabled).apply();
    }

    static void push(Context context, PrivilegeBridge bridge) {
        bridge.configureWindowDistanceFeedback(enabled(context));
    }
}
