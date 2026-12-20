package app.inairos.toolkit;

import android.content.Context;
import android.content.Intent;
import android.provider.Settings;
import android.util.Log;

/** One automatic START per explicit Toolkit start/boot; never an automatic STOP. */
final class ShizukuStartFallback {
    static boolean eligible(boolean requested, boolean selected, boolean running,
            boolean attempted, boolean hasKey) {
        return requested && selected && !running && !attempted && hasKey;
    }
    private static android.content.SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("shizuku_start_fallback", Context.MODE_PRIVATE);
    }
    private static int boot(Context c) {
        return Settings.Global.getInt(c.getContentResolver(), Settings.Global.BOOT_COUNT, -1);
    }
    static void allowExplicitStart(Context c) { prefs(c).edit().remove("attempt_boot").remove("sent_at").remove("dispatch_failed").remove("confirmed_boot").remove("confirmed_at").commit(); }
    static void suppress(Context c) { prefs(c).edit().putInt("attempt_boot", boot(c)).remove("sent_at").remove("dispatch_failed").commit(); }
    /** Called only for an eligible boot restore; repeated broadcasts never renew this window. */
    static void markBootRestore(Context c) {
        int currentBoot = boot(c);
        android.content.SharedPreferences values = prefs(c);
        if (values.getInt("restore_boot", -2) == currentBoot) return;
        values.edit().putInt("restore_boot", currentBoot)
                .putLong("restore_started_at", android.os.SystemClock.elapsedRealtime()).commit();
    }

    private static long startupGraceStartedAt(Context c) {
        if (!AppPreferences.isControllerRequested(c)
                || AppPreferences.getPrivilegeMode(c) != AppPreferences.PrivilegeMode.SHIZUKU) return -1L;
        android.content.SharedPreferences values = prefs(c);
        return ShizukuStartupGrace.latestStart(boot(c),
                values.getInt("restore_boot", -2), values.getLong("restore_started_at", -1L),
                values.getInt("attempt_boot", -2), values.getLong("sent_at", -1L));
    }

    static long startupGraceRemainingMs(Context c) {
        return ShizukuStartupGrace.remainingMs(startupGraceStartedAt(c),
                android.os.SystemClock.elapsedRealtime());
    }

    /** Set while this process's own Start waits for Shizuku. */
    private static int keyMark = -1;

    /** A real Binder connection resolves an old startup message, not a Manager-window event. */
    static void confirmRunning(Context c) {
        if (keyMark >= 0) ShizukuKeyCheck.started(c, keyMark);
        keyMark = -1;
        android.content.SharedPreferences values = prefs(c);
        long startedAt = startupGraceStartedAt(c);
        if (startedAt < 0L || ShizukuControlStatus.wasConfirmed(startedAt,
                values.getInt("confirmed_boot", -2) == boot(c)
                        ? values.getLong("confirmed_at", -1L) : -1L)) return;
        values.edit().putInt("confirmed_boot", boot(c))
                .putLong("confirmed_at", android.os.SystemClock.elapsedRealtime()).commit();
    }

    static String status(Context c) {
        long startedAt = startupGraceStartedAt(c);
        android.content.SharedPreferences values = prefs(c);
        if (ShizukuControlStatus.wasConfirmed(startedAt,
                values.getInt("confirmed_boot", -2) == boot(c)
                        ? values.getLong("confirmed_at", -1L) : -1L)) return "";
        boolean sameBoot = values.getInt("attempt_boot", -2) == boot(c);
        if (sameBoot && values.getLong("sent_at", -1L) >= 0L && !values.getBoolean("dispatch_failed", false)
                && AppPreferences.isShizukuKeyRejected(c)) return ShizukuControlStatus.startRejected(c);
        return ShizukuControlStatus.background(startedAt,
                sameBoot ? values.getLong("sent_at", -1L) : -1L,
                sameBoot && values.getBoolean("dispatch_failed", false),
                android.os.SystemClock.elapsedRealtime());
    }
    static String shortStatus(Context c) {
        return ShizukuControlStatus.compactStartup(status(c));
    }
    static void tryStart(Context c, boolean running) {
        if (running) {
            confirmRunning(c);
            return;
        }
        if (!eligible(AppPreferences.isControllerRequested(c),
                AppPreferences.getPrivilegeMode(c) == AppPreferences.PrivilegeMode.SHIZUKU,
                running, prefs(c).getInt("attempt_boot", -2) == boot(c), true)) return;
        Intent command = ShizukuAutomationAuth.command(c, true);
        if (command == null) return;
        // Commit before sending so reconnects/process recreation cannot flood automation.
        if (!prefs(c).edit().putInt("attempt_boot", boot(c))
                .putLong("sent_at", android.os.SystemClock.elapsedRealtime())
                .remove("dispatch_failed").remove("confirmed_boot").remove("confirmed_at")
                .commit()) return;
        try {
            c.sendBroadcast(command);
            ShizukuKeyCheck.sent();
            keyMark = ShizukuKeyCheck.mark();
            if (ShizukuKeyCheck.canListen(c)) AppPreferences.setShizukuKeyRejected(c, false);  // This one is answered anew
            Log.i("INAIRPrivilege", "Requested one automated Shizuku startup; awaiting connection");
        } catch (RuntimeException e) {
            prefs(c).edit().putBoolean("dispatch_failed", true).commit();
            Log.w("INAIRPrivilege", "Shizuku startup request could not be sent");
        }
    }
}
