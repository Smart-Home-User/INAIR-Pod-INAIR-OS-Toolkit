package app.inairos.toolkit;

import android.content.Context;

/** "Volume on the Pod screen" (on by default); kept with the other Pod button choices and backed up. */
final class PodVolumeOverlaySettings {
    static final String STORE = "toolkit_shortcut", KEY = "pod_volume_overlay";
    static final String TITLE = "Volume on the Pod screen";
    static final String SUMMARY = "Press a volume button to see a volume ring and percentage over INAIR’s built-in "
            + "interface on the Pod. Hold the button to keep adjusting. Works with widgets closed and no external display connected.";

    static boolean enabled(Context context) {
        return context.getSharedPreferences(STORE, Context.MODE_PRIVATE).getBoolean(KEY, true);
    }

    static void save(Context context, boolean enabled) {
        context.getSharedPreferences(STORE, Context.MODE_PRIVATE).edit().putBoolean(KEY, enabled).apply();
    }

    private PodVolumeOverlaySettings() { }
}
