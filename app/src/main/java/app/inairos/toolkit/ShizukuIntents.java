package app.inairos.toolkit;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.Looper;

import java.util.List;
import java.util.function.IntConsumer;

/**
 * The broadcasts Shizuku-Next accepts and sends, for Toolkit's Shizuku intents page. Read from the
 * installed Shizuku-Next 14.0.36: START and STOP use the "auth" extra when the manager requires a token.
 * WATCHDOG_ON / _OFF / _TOGGLE take no extras and check no token;
 * WATCHDOG_STATUS answers an ordered broadcast with result data "1" (on) or "0" (off); Shizuku sends SHIZUKU_CHANGED
 * with an int "status" (1 running, 0 stopped) and no permission. Toolkit never reads, shows or copies the Auth token.
 */
final class ShizukuIntents {
    private ShizukuIntents() {}

    static final String PACKAGE = ShizukuBuildCatalog.PACKAGE;
    static final String START = PACKAGE + ".START";
    static final String STOP = PACKAGE + ".STOP";
    static final String WATCHDOG_ON = PACKAGE + ".WATCHDOG_ON";
    static final String WATCHDOG_OFF = PACKAGE + ".WATCHDOG_OFF";
    static final String WATCHDOG_TOGGLE = PACKAGE + ".WATCHDOG_TOGGLE";
    static final String WATCHDOG_STATUS = PACKAGE + ".WATCHDOG_STATUS";
    static final String SHIZUKU_CHANGED = PACKAGE + ".SHIZUKU_CHANGED";

    static final int UNKNOWN = -1, OFF = 0, ON = 1;

    /** One action for automation apps: what it does and what it needs. */
    record Action(String action, String detail) {
        /** The part after the package ("WATCHDOG_ON"), shown as the row's name. */
        String shortName() { return action.substring(PACKAGE.length() + 1); }
    }

    /** In the order the page lists them. Pure. */
    static final List<Action> ACTIONS = List.of(
            // Name the extra, as the SHIZUKU_CHANGED row does.
            new Action(START, "Starts Shizuku. Extra: auth, the Auth token, when your build requires one."),
            new Action(STOP, "Stops Shizuku. Extra: auth, the Auth token, when your build requires one."),
            new Action(WATCHDOG_ON, "Turns the watchdog on. No extras."),
            new Action(WATCHDOG_OFF, "Turns the watchdog off. No extras."),
            new Action(WATCHDOG_TOGGLE, "Turns the watchdog on or off. No extras."),
            new Action(WATCHDOG_STATUS, "Send it as an ordered broadcast: the result data is 1 (on) or 0 (off)."),
            new Action(SHIZUKU_CHANGED, "Shizuku sends this when it starts or stops. Extra: status, 1 running, 0 stopped."));

    /** WATCHDOG_STATUS's result data as ON, OFF or UNKNOWN (no answer: not installed, or another build). Pure. */
    static int watchdogState(String resultData) {
        if ("1".equals(resultData)) return ON;
        if ("0".equals(resultData)) return OFF;
        return UNKNOWN;
    }

    /** The installed Shizuku has a receiver for {@code action} (whatever the build: a later version may add some). */
    static boolean declares(PackageManager packages, String action) {
        try {
            return !packages.queryBroadcastReceivers(new Intent(action).setPackage(PACKAGE), 0).isEmpty();
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    /** The installed Shizuku declares the watchdog actions (Shizuku-Next does; the original doesn't). */
    static boolean watchdogAvailable(PackageManager packages) {
        return declares(packages, WATCHDOG_ON);
    }

    /**
     * The actions the page lists for the installed Shizuku: those it has a receiver for, plus
     * SHIZUKU_CHANGED, which Shizuku sends (no receiver to look for) and Shizuku-Next is known to send. Empty when the
     * installed build has none (the original), so "More intents ›" isn't shown.
     */
    static List<Action> available(PackageManager packages) {
        boolean next = ShizukuSigners.buildOf(ShizukuSigners.installed(packages)) == ShizukuBuildCatalog.NEXT;
        java.util.ArrayList<Action> found = new java.util.ArrayList<>();
        for (Action action : ACTIONS) {
            if (action.action().equals(SHIZUKU_CHANGED) ? next : declares(packages, action.action())) found.add(action);
        }
        return found;
    }

    /** Turns Shizuku's watchdog on or off (no token needed). */
    static boolean setWatchdog(Context context, boolean on) {
        try {
            context.sendBroadcast(new Intent(on ? WATCHDOG_ON : WATCHDOG_OFF).setPackage(PACKAGE)
                    .addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES));
            return true;
        } catch (RuntimeException failed) {
            return false;
        }
    }

    /**
     * Asks Shizuku whether its watchdog is on; {@code result} runs once on the main thread with ON, OFF or UNKNOWN.
     * Android always calls the final receiver of an ordered broadcast, so a missing receiver gives UNKNOWN. Sent with
     * FLAG_INCLUDE_STOPPED_PACKAGES: a Shizuku never opened since it was installed is "stopped" and gets no broadcast
     * otherwise (emulator: no answer without it, "0" with it).
     */
    static void requestWatchdogState(Context from, IntConsumer result) {
        Handler main = new Handler(Looper.getMainLooper());
        BroadcastReceiver answer = new BroadcastReceiver() {
            @Override public void onReceive(Context context, Intent intent) {
                int state = watchdogState(getResultData());
                main.post(() -> result.accept(state));
            }
        };
        try {
            from.sendOrderedBroadcast(new Intent(WATCHDOG_STATUS).setPackage(PACKAGE)
                    .addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES), null, answer, main,
                    Activity.RESULT_OK, null, null);
        } catch (RuntimeException failed) {
            main.post(() -> result.accept(UNKNOWN));
        }
    }
}
