package app.inairos.toolkit;

import android.Manifest;
import android.app.Notification;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.service.notification.StatusBarNotification;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BooleanSupplier;

import rikka.shizuku.Shizuku;

/**
 * Whether Shizuku accepts Toolkit's saved auth key. Shizuku says nothing about a right key. For a wrong or missing one,
 * the builds Toolkit can start (Shizuku-Next and thedjchi's) post a notification, which Toolkit sees with
 * Notification access. The key is never logged or read from a notification.
 *
 * <p>A check sends Start while Shizuku already runs: Shizuku compares the key first, then ignores a Start it doesn't
 * need. Shizuku's app is woken quietly before that, because one that has only just started doesn't know yet that its
 * service runs and could start it again.
 *
 * <p>Main thread only; the quiet wake runs on its own thread.
 */
final class ShizukuKeyCheck {
    private ShizukuKeyCheck() {}

    enum State { NONE, CHECKING, LOOKS_RIGHT, REJECTED, NOT_CHECKED }

    /** The channel of Shizuku's "Invalid auth token" and "Auth token required" notifications. */
    static final String CHANNEL = "auth_errors";
    /** An error later than this after Toolkit's request belongs to another app's request. A check listens as long. */
    static final long ANSWER_WINDOW_MS = 5_000L;
    /** A Stop that was carried out shows within this time, whatever error came meanwhile. */
    static final long STOP_PROOF_MS = 1_000L;
    private static final long WAKE_DEADLINE_MS = 12_000L, SETTLE_MS = 2_000L;
    private static final String TAG = "INAIRShizukuControl";

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ExecutorService WAKER = Executors.newSingleThreadExecutor();
    private static final List<Runnable> LISTENERS = new ArrayList<>();
    private static volatile long sentAt = -1L;
    private static volatile int generation;
    private static int rejections;
    private static long rejectedAt;
    private static State state = State.NONE;
    private static String why = "";
    private static Runnable whenRejected;

    static State state() { return state; }
    /** Why a check couldn't run; empty otherwise. */
    static String why() { return why; }
    static void addListener(Runnable listener) { if (!LISTENERS.contains(listener)) LISTENERS.add(listener); }
    static void removeListener(Runnable listener) { LISTENERS.remove(listener); }

    // ---- Shizuku's answer ------------------------------------------------------------------------------------------

    /** Toolkit has just sent Start or Stop. */
    static void sent() { sentAt = SystemClock.elapsedRealtime(); }

    /** Pure. */
    static boolean answers(long sentAt, long now) { return sentAt >= 0L && now >= sentAt && now - sentAt <= ANSWER_WINDOW_MS; }

    static boolean isError(StatusBarNotification sbn) {
        Notification notification = sbn == null ? null : sbn.getNotification();
        return notification != null && ShizukuBuildCatalog.PACKAGE.equals(sbn.getPackageName())
                && CHANNEL.equals(notification.getChannelId());
    }

    /** Shizuku posted an auth error. It counts when it answers Toolkit's own request. */
    static void posted(Context context) {
        if (!answers(sentAt, SystemClock.elapsedRealtime())) return;
        sentAt = -1L;
        rejections++;
        rejectedAt = SystemClock.elapsedRealtime();
        AppPreferences.setShizukuKeyRejected(context, true);
        Log.i(TAG, "Shizuku rejected the saved auth key");
        if (state == State.CHECKING) {
            Runnable told = whenRejected;
            finish(State.REJECTED, "");
            if (told != null) told.run();
        } else {
            changed();
        }
    }

    /** For a Start or Stop in progress: whether Shizuku rejected the key since {@link #mark}. */
    static int mark() { return rejections; }
    static boolean rejectedSince(int mark) { return rejections != mark; }
    /** The same for a Stop, after it had time to show that it worked after all. */
    static boolean stopRejectedSince(int mark) {
        return rejectedSince(mark) && SystemClock.elapsedRealtime() - rejectedAt >= STOP_PROOF_MS;
    }

    /** Shizuku came up after Toolkit's Start. With no error since {@link #mark}, the key was accepted. */
    static void started(Context context, int mark) { if (!rejectedSince(mark) && canListen(context)) worked(context); }

    /** Shizuku did what Toolkit asked with the key. */
    static void worked(Context context) {
        sentAt = -1L;
        AppPreferences.setShizukuKeyRejected(context, false);
        changed();
    }

    /** Another key, another auth choice, or Start or Stop takes over: what was being checked no longer matters. */
    static void cancel() {
        sentAt = -1L;
        generation++;
        whenRejected = null;
        if (state == State.NONE) return;
        state = State.NONE;
        why = "";
        changed();
    }

    /** No errors arrive any more, so a check under way can't be answered. */
    static void listenerLost() { if (state == State.CHECKING) unknown(); }

    // ---- a check ---------------------------------------------------------------------------------------------------

    static boolean canListen(Context context) {
        return RemoteCastNotificationService.isAccessGranted(context) && RemoteCastNotificationService.isConnected();
    }

    /** What has to change before the key can be checked; null when nothing does. Needs {@link #canListen} as well. */
    static String blocked(Context context) {
        if (!running()) return "Start Shizuku to check the key.";
        if (!authorized()) return "Authorize Toolkit in Shizuku to check the key.";
        if (!canNotify(context)) return "Allow " + ShizukuApp.name() + "'s notifications to check the key.";
        return null;
    }

    /**
     * Checks the saved key. {@code idle} is asked again right before Start is sent: no Start or Stop may be under way.
     * {@code rejected} runs when Shizuku rejects the key.
     */
    static void run(Context from, BooleanSupplier idle, Runnable rejected) {
        Context context = from.getApplicationContext();
        if (state == State.CHECKING) return;
        String blocked = canListen(context) ? blocked(context) : "Toolkit needs Notification access to check the key.";
        if (blocked != null || !ShizukuAutomationAuth.ready(context)) {
            finish(State.NOT_CHECKED, blocked == null ? "" : blocked);
            return;
        }
        int check = ++generation;
        IBinder server = Shizuku.getBinder();
        state = State.CHECKING;
        why = "";
        whenRejected = rejected;
        changed();
        boolean[] woken = {false};
        MAIN.postDelayed(() -> { if (check == generation && !woken[0]) unknown(); }, WAKE_DEADLINE_MS);
        WAKER.execute(() -> {
            boolean awake = ShizukuManagerWake.start(context, server, () -> check == generation);
            MAIN.post(() -> {
                if (check != generation) return;
                woken[0] = true;
                if (awake) MAIN.postDelayed(() -> ask(context, check, server, idle), SETTLE_MS);
                else unknown();
            });
        });
    }

    private static void ask(Context context, int check, IBinder server, BooleanSupplier idle) {
        if (check != generation) return;
        Intent start = running() && Shizuku.getBinder() == server && idle.getAsBoolean()
                ? ShizukuAutomationAuth.command(context, true) : null;
        if (start == null) { unknown(); return; }
        try {
            context.sendBroadcast(start);
        } catch (RuntimeException unavailable) {
            unknown();
            return;
        }
        sent();
        // Shizuku-Next also answers a question, which shows that its app received what Toolkit sent.
        boolean[] heard = {!ShizukuIntents.declares(context.getPackageManager(), ShizukuIntents.WATCHDOG_STATUS)};
        if (!heard[0]) ShizukuIntents.requestWatchdogState(context, value -> heard[0] = value != ShizukuIntents.UNKNOWN);
        MAIN.postDelayed(() -> {
            if (check != generation || state != State.CHECKING) return;
            if (!heard[0] || !running() || !canListen(context)) { unknown(); return; }
            Log.i(TAG, "Shizuku reported no error for the saved auth key");
            worked(context);
            finish(State.LOOKS_RIGHT, "");
        }, ANSWER_WINDOW_MS);
    }

    private static void unknown() {
        sentAt = -1L;
        finish(State.NOT_CHECKED, "Couldn't check the key. Try again in a moment.");
    }

    private static void finish(State result, String reason) {
        generation++;
        state = result;
        why = reason;
        whenRejected = null;
        changed();
    }

    private static void changed() {
        for (Runnable listener : new ArrayList<>(LISTENERS)) MAIN.post(listener);
    }

    private static boolean running() {
        try { return Shizuku.pingBinder(); } catch (RuntimeException unavailable) { return false; }
    }

    private static boolean authorized() {
        try { return Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED; }
        catch (RuntimeException unavailable) { return false; }
    }

    /** Android lets any app ask this about another one. Older Androids have no such permission. */
    private static boolean canNotify(Context context) {
        return android.os.Build.VERSION.SDK_INT < 33 || context.getPackageManager().checkPermission(
                Manifest.permission.POST_NOTIFICATIONS, ShizukuBuildCatalog.PACKAGE) == PackageManager.PERMISSION_GRANTED;
    }
}
