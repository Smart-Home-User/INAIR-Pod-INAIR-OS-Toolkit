package app.inairos.toolkit;

import android.content.Context;

/**
 * Per paired Android TV: which key the remote's Settings button sends. Most TVs open Settings with Android's Settings
 * key; on some setups (a SHIELD whose remote Menu button is remapped to Settings, say) the Menu key does it instead.
 * Kept on this Pod with the pairing and left out of backups like the pairing itself; Forget removes it.
 */
final class TvSettingsButton {
    static final String STORE = "tv_settings_button";

    private TvSettingsButton() {}

    /** Whether the Settings button sends the Menu key for this paired device. */
    static boolean sendsMenu(Context context, String key) {
        return key != null && !key.isEmpty() && context.getSharedPreferences(STORE, 0).getBoolean(key, false);
    }

    /** Saves the choice; false when it couldn't be saved. */
    static boolean setSendsMenu(Context context, String key, boolean menu) {
        if (key == null || key.isEmpty()) return false;
        android.content.SharedPreferences.Editor edit = context.getSharedPreferences(STORE, 0).edit();
        if (menu) edit.putBoolean(key, true); else edit.remove(key);
        return edit.commit();
    }

    static void forget(Context context, String key) {
        if (key != null && !key.isEmpty()) context.getSharedPreferences(STORE, 0).edit().remove(key).apply();
    }

    /** "Settings key" or "Menu key". */
    static String keyName(boolean menu) {
        return menu ? "Menu key" : "Settings key";
    }
}
