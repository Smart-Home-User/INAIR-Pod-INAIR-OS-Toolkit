package app.inairos.toolkit;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.ContentObserver;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;
import android.view.accessibility.AccessibilityManager;

import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * "Keep running" for other apps' accessibility services the user chose on the Accessibility &amp; restricted apps
 * page. Event-driven, no polling: Android's services-changed callback, a watch on the enabled-services setting (a
 * service turned off while it wasn't running changes only the setting), a check when the controller service starts,
 * when the page changes something, and when Shizuku or Root becomes ready after a skipped check.
 *
 * <p>A kept service that was switched off is switched back on ({@link KeepRunningPolicy}, a few times in ten
 * minutes, then paused; counts survive Toolkit restarts). One that is switched on but not running is only reported
 * ({@link #stalled}): the page offers to open the app and then reconnects it once.
 * Nothing happens without a ready helper. Never touches a service the user did not mark.
 */
final class AccessibilityKeepRunning {
    private static final String TAG = "INAIRKeepRunning";
    private static final String STORE = "toolkit_keep_running"; // device state only: not in settings backups
    private static final KeepRunningPolicy POLICY = new KeepRunningPolicy();
    private static final java.util.Map<String, Long> PAUSED = new ConcurrentHashMap<>(); // component -> paused at (elapsed)
    private static final Set<String> STALLED = ConcurrentHashMap.newKeySet();
    private static volatile AccessibilityKeepRunning active;
    private static boolean restored;

    private final Context context;
    private final PrivilegeBridge bridge;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final AccessibilityManager manager;
    private final Runnable check = this::checkNow;
    private final Runnable helperChanged = this::onHelperChanged;
    private AccessibilityManager.AccessibilityServicesStateChangeListener listener;
    private ContentObserver settingObserver;
    private boolean requestPending, started, owed;
    private String lastSkip = "";

    AccessibilityKeepRunning(Context context, PrivilegeBridge bridge) {
        this.context = context.getApplicationContext();
        this.bridge = bridge;
        this.manager = this.context.getSystemService(AccessibilityManager.class);
    }

    void start() {
        if (started || manager == null) return;
        started = true;
        active = this;
        restoreState();
        if (Build.VERSION.SDK_INT >= 33) {
            listener = changed -> schedule(500L);
            manager.addAccessibilityServicesStateChangeListener(context.getMainExecutor(), listener);
        }
        settingObserver = new ContentObserver(main) {
            @Override public void onChange(boolean selfChange) { schedule(200L); }
        };
        try {
            context.getContentResolver().registerContentObserver(
                    Settings.Secure.getUriFor(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES), false, settingObserver);
        } catch (RuntimeException unavailable) {
            settingObserver = null;
        }
        if (bridge != null) bridge.addStateListener(helperChanged);
        schedule(3_000L);
    }

    void stop() {
        started = false;
        if (active == this) active = null;
        main.removeCallbacks(check);
        if (listener != null && manager != null && Build.VERSION.SDK_INT >= 33) {
            manager.removeAccessibilityServicesStateChangeListener(listener);
        }
        listener = null;
        if (settingObserver != null) {
            try { context.getContentResolver().unregisterContentObserver(settingObserver); } catch (RuntimeException ignored) { }
            settingObserver = null;
        }
        if (bridge != null) bridge.removeStateListener(helperChanged);
    }

    /** The page changed a service or a Keep running choice: start counting again and check soon. */
    static void changed(Context context, String component) {
        String normal = AccessServiceList.normalize(component);
        if (normal != null) {
            POLICY.reset(normal);
            PAUSED.remove(normal);
            STALLED.remove(normal);
            if (context != null) saveState(context.getApplicationContext());
        }
        AccessibilityKeepRunning current = active;
        if (current != null) current.main.post(() -> current.schedule(2_500L));
    }

    static boolean paused(String component) {
        String normal = AccessServiceList.normalize(component);
        return normal != null && pausedNow(normal, SystemClock.elapsedRealtime());
    }

    /** Paused until the user changes it, or the ten-minute window passes. */
    private static boolean pausedNow(String normal, long now) {
        Long at = PAUSED.get(normal);
        if (at == null) return false;
        if (at > now || now - at > KeepRunningPolicy.WINDOW_MS) { PAUSED.remove(normal); return false; }
        return true;
    }

    /** On in Android's settings but Android isn't running it (on INAIR: the app was stopped). */
    static boolean stalled(String component) {
        String normal = AccessServiceList.normalize(component);
        return normal != null && STALLED.contains(normal);
    }

    private void onHelperChanged() {
        if (owed && started && bridge.isModeReady(AppPreferences.getPrivilegeMode(context))) {
            owed = false;
            Log.i(TAG, "Keep running: Shizuku or Root ready again; checking");
            schedule(1_000L);
        }
    }

    private void schedule(long delay) {
        if (!started) return;
        main.removeCallbacks(check);
        main.postDelayed(check, delay);
    }

    private void skip(String reason) {
        owed = true;
        if (!reason.equals(lastSkip)) Log.i(TAG, "Keep running check skipped: " + reason);
        lastSkip = reason;
    }

    private void checkNow() {
        if (!started) return;
        if (requestPending) { schedule(1_000L); return; }
        Set<String> keep = AppPreferences.getAccessibilityKeepRunning(context);
        if (keep.isEmpty()) { lastSkip = ""; owed = false; return; }
        if (!bridge.isModeReady(AppPreferences.getPrivilegeMode(context))) { skip("Shizuku or Root not ready"); return; }
        String enabledList = enabledSetting();
        if (enabledList == null) { skip("enabled services unreadable"); return; }
        lastSkip = "";
        owed = false;
        Set<String> running = running();
        long now = SystemClock.elapsedRealtime();
        long next = 0L;
        for (String kept : keep) {
            String normal = AccessServiceList.normalize(kept);
            if (normal == null) continue;
            boolean enabled = AccessServiceList.contains(enabledList, normal);
            boolean isRunning = running.contains(normal);
            if (!isRunning && pausedNow(normal, now)) continue;
            int decision = POLICY.check(normal, enabled, isRunning, now);
            switch (decision) {
                case KeepRunningPolicy.OK -> {
                    PAUSED.remove(normal);
                    if (STALLED.remove(normal)) Log.i(TAG, "Keep running: accessibility service running again");
                }
                case KeepRunningPolicy.WAIT -> next = earliest(next, enabled ? KeepRunningPolicy.STALL_MS + 300L : KeepRunningPolicy.CONFIRM_MS + 100L);
                case KeepRunningPolicy.STALLED -> {
                    if (STALLED.add(normal)) Log.w(TAG, "Keep running: accessibility service on but not running (its app is stopped); not switching it off and on");
                }
                case KeepRunningPolicy.PAUSE -> {
                    if (PAUSED.putIfAbsent(normal, now) == null) {
                        saveState(context);
                        Log.w(TAG, "Keep running paused: an accessibility service kept being switched off");
                    }
                }
                case KeepRunningPolicy.ENABLE -> {
                    STALLED.remove(normal);
                    saveState(context);
                    requestPending = true;
                    bridge.setAccessibilityServiceEnabled(normal, true, result -> {
                        requestPending = false;
                        if (AccessibilityAccessCommand.RESTRICTED.equals(result)) {
                            // Android restricts its app: not turned back on until the user allows it (no retries).
                            PAUSED.put(normal, SystemClock.elapsedRealtime());
                            saveState(context);
                            Log.w(TAG, "Keep running paused: Android restricts this app's settings");
                            return;
                        }
                        Log.i(TAG, "Keep running turned an accessibility service back on; result=" + result);
                        schedule("busy".equals(result) ? 5_000L : KeepRunningPolicy.STALL_MS + 500L);
                    });
                    return; // one at a time
                }
                default -> { }
            }
        }
        if (next > 0L) schedule(next);
    }

    private static long earliest(long current, long candidate) { return current == 0L ? candidate : Math.min(current, candidate); }

    /** Android's enabled list as apps can read it (a public setting), or null. */
    private String enabledSetting() {
        try {
            String value = Settings.Secure.getString(context.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            return value == null ? "" : value;
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    /** Accessibility services Android is running now ("package/full.Class"). */
    private Set<String> running() {
        Set<String> out = new HashSet<>();
        try {
            for (AccessibilityServiceInfo info : manager.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)) {
                String normal = AccessServiceList.normalize(info.getId());
                if (normal != null) out.add(normal);
            }
        } catch (RuntimeException unavailable) {
            // Treat as unknown: report every kept service as running, so nothing is changed on an unreadable list.
            out.clear();
            for (String kept : AppPreferences.getAccessibilityKeepRunning(context)) {
                String normal = AccessServiceList.normalize(kept);
                if (normal != null) out.add(normal);
            }
        }
        return out;
    }

    // ---- counts across Toolkit restarts (INAIR force-stops Toolkit when its window closes) ----------------------
    private void restoreState() {
        synchronized (AccessibilityKeepRunning.class) {
            if (restored) return;
            restored = true;
        }
        SharedPreferences store = context.getSharedPreferences(STORE, Context.MODE_PRIVATE);
        long now = SystemClock.elapsedRealtime();
        for (String component : AppPreferences.getAccessibilityKeepRunning(context)) {
            String normal = AccessServiceList.normalize(component);
            if (normal == null) continue;
            POLICY.restore(normal, parseTimes(store.getString("t:" + normal, "")), now);
            long pausedAt = store.getLong("p:" + normal, -1L);
            if (pausedAt >= 0L && pausedAt <= now && now - pausedAt <= KeepRunningPolicy.WINDOW_MS) PAUSED.put(normal, pausedAt);
        }
    }

    private static void saveState(Context context) {
        SharedPreferences.Editor edit = context.getSharedPreferences(STORE, Context.MODE_PRIVATE).edit().clear();
        long now = SystemClock.elapsedRealtime();
        for (String component : AppPreferences.getAccessibilityKeepRunning(context)) {
            String normal = AccessServiceList.normalize(component);
            if (normal == null) continue;
            long[] times = POLICY.times(normal, now);
            if (times.length > 0) {
                StringBuilder text = new StringBuilder();
                for (long t : times) { if (text.length() > 0) text.append(','); text.append(t); }
                edit.putString("t:" + normal, text.toString());
            }
            Long pausedAt = PAUSED.get(normal);
            if (pausedAt != null) edit.putLong("p:" + normal, pausedAt);
        }
        edit.apply();
    }

    static long[] parseTimes(String text) {
        if (text == null || text.isEmpty()) return new long[0];
        long[] out = new long[KeepRunningPolicy.MAX_ENABLES];
        int n = 0;
        for (String part : text.split(",")) {
            if (n == out.length) break;
            try {
                long value = Long.parseLong(part.trim());
                out[n++] = value;
            } catch (NumberFormatException bad) {
                // skipped
            }
        }
        return java.util.Arrays.copyOf(out, n);
    }
}
