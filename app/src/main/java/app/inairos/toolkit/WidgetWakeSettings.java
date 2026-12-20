package app.inairos.toolkit;

import android.content.Context;

final class WidgetWakeSettings {
    static boolean enabled(Context context) {
        return context.getSharedPreferences("toolkit_shortcut", Context.MODE_PRIVATE)
                .getBoolean("widget_wake", true);
    }
    static void save(Context context, boolean enabled) {
        context.getSharedPreferences("toolkit_shortcut", Context.MODE_PRIVATE).edit()
                .putBoolean("widget_wake", enabled).apply();
    }
    private WidgetWakeSettings() {}
}
