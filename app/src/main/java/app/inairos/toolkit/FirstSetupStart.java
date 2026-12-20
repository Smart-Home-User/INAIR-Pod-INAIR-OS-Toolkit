package app.inairos.toolkit;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * The first successful Shizuku or Root connection starts Toolkit's service by itself, once, so a new user lands on a
 * working main page. Noted while the main page shows its setup area on a Toolkit that never had its service requested;
 * a service the user stopped stays stopped. Device-only: not in backups.
 */
final class FirstSetupStart {
    private static final String STORE = "shizuku_setup", PENDING = "first_start_pending";

    /** NOTHING: not a first setup, or the user stopped the service. SHOW_READY: something else already started it. */
    enum Step { NOTHING, START, SHOW_READY }

    private FirstSetupStart() {}

    private static SharedPreferences store(Context context) {
        return context.getSharedPreferences(STORE, Context.MODE_PRIVATE);
    }

    static boolean pending(Context context) { return store(context).getBoolean(PENDING, false); }

    /** The setup area shows and nothing was set up before. */
    static void note(Context context) {
        if (!pending(context) && !AppPreferences.hasControllerRequest(context))
            store(context).edit().putBoolean(PENDING, true).apply();
    }

    /** Shizuku or Root is connected: what to do now. It happens once. */
    static Step take(Context context) {
        if (!pending(context)) return Step.NOTHING;
        store(context).edit().remove(PENDING).apply();
        return step(true, AppPreferences.hasControllerRequest(context), AppPreferences.isControllerRequested(context));
    }

    /** Pure. */
    static Step step(boolean pending, boolean everRequested, boolean requested) {
        if (!pending) return Step.NOTHING;
        return !everRequested ? Step.START : requested ? Step.SHOW_READY : Step.NOTHING;
    }
}
