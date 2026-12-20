package app.inairos.toolkit;

import android.appwidget.AppWidgetHost;
import android.content.Context;
import android.content.SharedPreferences;

/**
 * Cleanup of the hidden Gemini widget that builds 657-664 used for Gemini Live with Shizuku.
 * Build 665 presses Gemini's own Live button instead, so the widget (host 418) is deleted once and
 * the background-start exemption it needed is reset if, and only if, Toolkit had set it.
 * Device state only; not part of settings backups.
 */
final class LegacyGeminiWidget {
    private static final int HOST_ID = 418; // Distinct from the Android Widget page host.
    private static final String PREFS = "gemini_live_shortcut";
    private static final String KEY_ID = "widget_id";
    private static final String KEY_EXEMPTION_SET = "exemption_set_by_toolkit";
    private static final String KEY_HOST_REMOVED = "host_removed_665";

    /** Deletes the hidden widget and its host once; later calls do nothing. */
    static void remove(Context context) {
        SharedPreferences prefs = prefs(context);
        if (prefs.getBoolean(KEY_HOST_REMOVED, false)) return;
        int id = prefs.getInt(KEY_ID, -1);
        try {
            AppWidgetHost host = new AppWidgetHost(context.getApplicationContext(), HOST_ID);
            if (id >= 0) host.deleteAppWidgetId(id);
            host.deleteHost(); // Also drops any id an interrupted older build left bound.
        } catch (RuntimeException ignored) {
            return; // Try again on the next service start.
        }
        prefs.edit().remove(KEY_ID).putBoolean(KEY_HOST_REMOVED, true).apply();
    }

    static boolean exemptionSetByToolkit(Context context) {
        return prefs(context).getBoolean(KEY_EXEMPTION_SET, false);
    }

    static void clearExemptionFlag(Context context) {
        prefs(context).edit().remove(KEY_EXEMPTION_SET).apply();
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private LegacyGeminiWidget() { }
}
