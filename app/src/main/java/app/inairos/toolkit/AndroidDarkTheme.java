package app.inairos.toolkit;

import android.app.UiModeManager;
import android.content.Context;
import android.content.Intent;

/**
 * Android's dark theme (night mode). INAIR's own pages (its Settings, its app installer) are always dark, but Android
 * pages INAIR doesn't style itself (the hidden settings pages other apps open) follow this setting, and so do apps set
 * to follow the system theme: with it off those pages draw white text on a light background. Toolkit's own pages are
 * always dark. Toolkit reads it directly and turns
 * it on or off through Shizuku or Root; without them it opens Android's own Dark theme page, which INAIR hides from its
 * Settings. It's Android's own setting: not backed up, restored or reset.
 */
final class AndroidDarkTheme {
    private AndroidDarkTheme() {}

    /** The Settings card, the switch on it, and the name searches and All settings use. */
    static final String CARD = "Android dark theme", TITLE = "Use dark theme", SEARCH_TITLE = "Android dark theme";
    static final String NOTE = "Dark colors for Android pages INAIR doesn’t style itself, like the hidden settings "
            + "pages other apps open, and for apps that follow the system theme. INAIR’s own pages (Settings, the app "
            + "installer) and Toolkit are always dark. Changing it restarts INAIR’s Home and closes apps open on the "
            + "external display.";
    /**
     * What INAIR does when the theme changes (seen in the Pod's log, Dec 10): Android relaunches every page for the
     * new colors, INAIR's Home quits instead of redrawing, and INAIR starts it again (its logo shows). The displays
     * Home hosted go with it, so every app window on the external display closes (the apps' processes keep running).
     */
    static final String RESTART = "INAIR’s Home restarts while the colors change: the INAIR logo shows for a few "
            + "seconds, and apps open on the external display close, Toolkit included. Open them again afterwards.";

    static String confirmTitle(boolean dark) {
        return dark ? "Turn on Android’s dark theme?" : "Turn off Android’s dark theme?";
    }
    static final String OPEN = "Open Android’s Dark theme page";
    /** Android's own page (hidden from INAIR's Settings, still there). */
    static final String PACKAGE = "com.android.settings", PAGE = "com.android.settings.Settings$DarkThemeSettingsActivity";

    /** 1 on, 0 off (or automatic), -1 unknown. */
    static int state(Context context) {
        try {
            UiModeManager modes = context.getSystemService(UiModeManager.class);
            if (modes == null) return -1;
            int mode = modes.getNightMode();
            return mode == UiModeManager.MODE_NIGHT_YES ? 1 : mode == UiModeManager.MODE_NIGHT_NO
                    || mode == UiModeManager.MODE_NIGHT_AUTO ? 0 : -1;
        } catch (RuntimeException unreadable) {
            return -1;
        }
    }

    /** Opens Android's Dark theme page; false if it isn't there. */
    static boolean open(Context context) {
        try {
            context.startActivity(new Intent(Intent.ACTION_MAIN).setClassName(PACKAGE, PAGE)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return true;
        } catch (android.content.ActivityNotFoundException | SecurityException unavailable) {
            return false;
        }
    }

    /** Turns it on or off through the helper, off the main thread; {@code done} gets null or why not (main thread). */
    static void set(android.app.Activity activity, boolean dark, java.util.function.Consumer<String> done) {
        Context app = activity.getApplicationContext();
        Thread worker = new Thread(() -> {
            int result = PrivilegeBridge.get(app).setAndroidDarkTheme(dark);
            activity.runOnUiThread(() -> done.accept(result == 0 ? null : result == -2
                    ? "Connect Shizuku or Root to change it" : "Couldn’t change it · Try again"));
        }, "ToolkitDarkTheme");
        worker.setDaemon(true);
        worker.start();
    }
}
