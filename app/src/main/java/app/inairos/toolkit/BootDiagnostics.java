package app.inairos.toolkit;

import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Small device-protected recovery journal that survives process death and user unlock. */
final class BootDiagnostics {
    private static final String TAG = "INAIRRecovery";
    private static final String PREFS = "recovery_diagnostics";
    private static final String KEY_ENTRIES = "entries";
    private static final String KEY_LAST_EXIT_TIMESTAMP = "last_exit_timestamp";
    private static final String KEY_CONTROLS_READY_BOOT = "controls_ready_boot";
    private static final String KEY_RESTORE_REQUESTED_BOOT = "restore_requested_boot";
    private static final String KEY_RESTORE_REQUESTED_ELAPSED = "restore_requested_elapsed";
    private static final String SEPARATOR = "\u001e";
    private static final int MAX_ENTRIES = 40;

    private BootDiagnostics() {}

    static synchronized void record(Context context, String event, String detail) {
        if (context == null || event == null) return;
        String cleanDetail = cleanDetail(detail);
        SharedPreferences values = preferences(context);
        values.edit().putString(KEY_ENTRIES, appendEntry(values, event, cleanDetail)).commit();
        Log.i(TAG, event + (cleanDetail.isEmpty() ? "" : ": " + cleanDetail));
    }

    /** Call for an eligible boot/unlock restore, never an APK replacement or manual start. */
    static synchronized void markBootRestoreRequested(Context context) {
        if (context == null) return;
        int boot = bootCount(context);
        long now = SystemClock.elapsedRealtime();
        SharedPreferences values = preferences(context);
        if (!BootReadinessPolicy.shouldMarkRestore(boot,
                values.getInt(KEY_RESTORE_REQUESTED_BOOT, -1),
                values.getLong(KEY_RESTORE_REQUESTED_ELAPSED, -1L), now)) return;
        String detail = "boot_count=" + boot + " restore_elapsed_ms=" + now;
        boolean stored = values.edit().putInt(KEY_RESTORE_REQUESTED_BOOT, boot)
                .putLong(KEY_RESTORE_REQUESTED_ELAPSED, now)
                .putString(KEY_ENTRIES, appendEntry(values, "boot_restore_started", detail)).commit();
        if (stored) Log.i(TAG, "boot_restore_started: " + detail);
    }

    /**
     * Caller must first confirm the current helper's actual raw readiness, with
     * its own connection/request-generation guards. Never call for queued acceptance.
     * This is a journal-only operation: no toast, notification or controller mutation.
     */
    static synchronized boolean recordControlsReady(Context context, PrivilegeBridge.Backend backend) {
        if (context == null || backend == null || backend == PrivilegeBridge.Backend.NONE) return false;
        int boot = bootCount(context);
        SharedPreferences values = preferences(context);
        if (!BootReadinessPolicy.shouldRecordReady(boot,
                values.getInt(KEY_CONTROLS_READY_BOOT, -1))) return false;
        long now = SystemClock.elapsedRealtime();
        int restoreBoot = values.getInt(KEY_RESTORE_REQUESTED_BOOT, -1);
        long restoreAt = values.getLong(KEY_RESTORE_REQUESTED_ELAPSED, -1L);
        String detail = "boot_count=" + boot + " ready_elapsed_ms=" + now
                + " backend=" + backend.name() + " origin="
                + BootReadinessPolicy.origin(boot, restoreBoot, restoreAt, now);
        long elapsed = BootReadinessPolicy.elapsedAfterRestore(boot, restoreBoot, restoreAt, now);
        if (elapsed >= 0L) detail += " restore_to_ready_ms=" + elapsed;
        // Keep deduplication and its bounded journal entry in one disk transaction.
        // The neutral origin records temporal ordering, never proof of autostart:
        // a later manual start can also occur after a boot restore was requested.
        boolean stored = values.edit().putInt(KEY_CONTROLS_READY_BOOT, boot)
                .putString(KEY_ENTRIES, appendEntry(values, "controls_ready", detail)).commit();
        if (stored) Log.i(TAG, "controls_ready: " + detail);
        return stored;
    }

    private static int bootCount(Context context) {
        try {
            return Settings.Global.getInt(context.getContentResolver(), Settings.Global.BOOT_COUNT, -1);
        } catch (RuntimeException unavailable) {
            return -1;
        }
    }

    private static String cleanDetail(String detail) {
        return detail == null ? "" : detail.replace('\n', ' ').replace('\r', ' ').replace(SEPARATOR, " ");
    }

    private static String appendEntry(SharedPreferences values, String event, String detail) {
        String entry = System.currentTimeMillis() + "|" + event + "|" + cleanDetail(detail);
        String stored = values.getString(KEY_ENTRIES, "");
        List<String> entries = new ArrayList<>();
        if (stored != null && !stored.isEmpty()) {
            for (String value : stored.split(SEPARATOR, -1)) {
                if (!value.isEmpty()) entries.add(value);
            }
        }
        entries.add(entry);
        int remove = Math.max(0, entries.size() - MAX_ENTRIES);
        if (remove > 0) entries.subList(0, remove).clear();
        return String.join(SEPARATOR, entries);
    }

    static void captureLatestProcessExit(Context context) {
        if (context == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return;
        try {
            ActivityManager manager = context.getSystemService(ActivityManager.class);
            if (manager == null) return;
            List<ApplicationExitInfo> exits = manager.getHistoricalProcessExitReasons(
                    context.getPackageName(), 0, 8);
            if (exits == null || exits.isEmpty()) return;
            ApplicationExitInfo latest = exits.stream()
                    .max(Comparator.comparingLong(ApplicationExitInfo::getTimestamp))
                    .orElse(null);
            if (latest == null) return;
            SharedPreferences values = preferences(context);
            long timestamp = latest.getTimestamp();
            if (timestamp <= values.getLong(KEY_LAST_EXIT_TIMESTAMP, 0L)) return;
            values.edit().putLong(KEY_LAST_EXIT_TIMESTAMP, timestamp).commit();
            record(context, "previous_process_exit",
                    "reason=" + exitReason(latest.getReason())
                            + " importance=" + latest.getImportance()
                            + " pssKb=" + latest.getPss()
                            + " rssKb=" + latest.getRss()
                            + " description=" + latest.getDescription());
        } catch (RuntimeException exception) {
            Log.w(TAG, "Could not read the previous process exit", exception);
        }
    }

    private static SharedPreferences preferences(Context context) {
        Context storage = Build.VERSION.SDK_INT >= Build.VERSION_CODES.N
                ? context.createDeviceProtectedStorageContext() : context;
        return storage.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static String exitReason(int reason) {
        return switch (reason) {
            case ApplicationExitInfo.REASON_EXIT_SELF -> "exit_self";
            case ApplicationExitInfo.REASON_SIGNALED -> "signaled";
            case ApplicationExitInfo.REASON_LOW_MEMORY -> "low_memory";
            case ApplicationExitInfo.REASON_CRASH -> "crash";
            case ApplicationExitInfo.REASON_CRASH_NATIVE -> "native_crash";
            case ApplicationExitInfo.REASON_ANR -> "anr";
            case ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "initialization_failure";
            case ApplicationExitInfo.REASON_PERMISSION_CHANGE -> "permission_change";
            case ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "excessive_resources";
            case ApplicationExitInfo.REASON_USER_REQUESTED -> "user_requested";
            case ApplicationExitInfo.REASON_USER_STOPPED -> "user_stopped";
            case ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "dependency_died";
            case ApplicationExitInfo.REASON_FREEZER -> "freezer";
            case ApplicationExitInfo.REASON_PACKAGE_STATE_CHANGE -> "package_state_change";
            case ApplicationExitInfo.REASON_PACKAGE_UPDATED -> "package_updated";
            case ApplicationExitInfo.REASON_OTHER -> "other";
            default -> "unknown_" + reason;
        };
    }
}
