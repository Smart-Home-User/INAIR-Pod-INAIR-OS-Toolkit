package app.inairos.toolkit;

import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import java.util.List;

/**
 * After Toolkit starts Shizuku from a pairing (by itself, or on a tap), Shizuku's window and Android
 * Settings are usually still open on the glasses. Once Shizuku is running and Toolkit's helper is connected, Toolkit
 * checks which of the two are open and asks, in its notification (INAIR's pop-up), whether to close them: a tap closes
 * them (the way the app drawer's Close window does: the task is removed, no force-stop) and brings Toolkit back;
 * ignoring it keeps them open. Shizuku's service keeps running: it isn't part of Shizuku's app window.
 *
 * <p>The helper lists and closes windows only while Toolkit's controller is on; otherwise nothing is asked.
 * The rules and texts are in ShizukuPairingCodes (pure). Main thread only.
 */
final class ShizukuSetupCleanup {
    private ShizukuSetupCleanup() {}

    static final String ACTION_CLOSE = "close-setup-apps";
    static final int NOTICE_ID = 8532;
    /** The helper may list no windows for a moment after connecting (controller not on yet): looks again. */
    static final int LIST_ATTEMPTS = 3;
    static final long LIST_RETRY_MS = 2_000;
    /** How long the question stays in the notification panel after INAIR's pop-up. */
    static final long NOTICE_TIMEOUT_MS = 5 * 60_000L;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static long startSentAt = -1;
    private static boolean asked;
    private static int attemptsLeft;
    private static Runnable listener;
    private static Runnable expiry;

    /** Toolkit sent Shizuku's Start: asks about the open windows once Shizuku runs (within CLOSE_ASK_WINDOW_MS). */
    static void startSent(Context context) {
        Context app = context.getApplicationContext();
        startSentAt = SystemClock.elapsedRealtime();
        asked = false;
        attemptsLeft = LIST_ATTEMPTS;
        if (listener == null) {
            listener = () -> MAIN.post(() -> check(app));
            PrivilegeBridge.get(app).addStateListener(listener);
        }
        if (expiry != null) MAIN.removeCallbacks(expiry);
        expiry = () -> stop(app);
        MAIN.postDelayed(expiry, ShizukuPairingCodes.CLOSE_ASK_WINDOW_MS);
        check(app);
    }

    private static void check(Context app) {
        if (asked || !ShizukuPairingCodes.closeAskable(startSentAt, SystemClock.elapsedRealtime())) return;
        PrivilegeBridge bridge = PrivilegeBridge.get(app);
        if (!bridge.isModeReady(AppPreferences.PrivilegeMode.SHIZUKU)) return;  // not running (or not allowed) yet
        asked = true;
        attemptsLeft--;
        bridge.openWindowPackages(packages -> {
            List<String> open = ShizukuPairingCodes.openSetupApps(packages);
            if (open.isEmpty() && attemptsLeft > 0
                    && ShizukuPairingCodes.closeAskable(startSentAt, SystemClock.elapsedRealtime())) {
                MAIN.postDelayed(() -> { asked = false; check(app); }, LIST_RETRY_MS);
                return;
            }
            stop(app);
            Log.i(ShizukuPairingRelay.TAG, "Shizuku running; setup apps open: " + open.size());
            if (!open.isEmpty()) post(app, open);
        });
    }

    private static void stop(Context app) {
        if (listener != null) PrivilegeBridge.get(app).removeStateListener(listener);
        listener = null;
        if (expiry != null) MAIN.removeCallbacks(expiry);
        expiry = null;
    }

    private static void post(Context app, List<String> open) {
        NotificationManager manager = app.getSystemService(NotificationManager.class);
        if (manager == null) return;
        NotificationChannel channel = new NotificationChannel(ShizukuPairingNotice.CHANNEL, "Shizuku pairing",
                NotificationManager.IMPORTANCE_HIGH);
        channel.setSound(null, null);
        channel.setShowBadge(false);
        manager.createNotificationChannel(channel);
        Bundle popup = new Bundle();
        popup.putLong(ShizukuPairingCodes.INAIR_POPUP_TIME_EXTRA, ShizukuPairingCodes.NOTICE_RESULT_POPUP_MS);
        Intent intent = new Intent(app, ShizukuPairingActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(ShizukuPairingNotice.EXTRA_ACTION, ACTION_CLOSE);
        Notification notice = new Notification.Builder(app, ShizukuPairingNotice.CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("Shizuku is running")
                // The key reminder only for a build that has a key Toolkit can use (not the original Shizuku).
                .setContentText(ShizukuPairingCodes.closeText(open, ShizukuAutomationAuth.ready(app)
                        || !ShizukuStartSupport.of(app).canStart()))
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setAutoCancel(true)
                .setTimeoutAfter(NOTICE_TIMEOUT_MS)
                .setCategory(Notification.CATEGORY_STATUS)
                .addExtras(popup)
                .setContentIntent(PendingIntent.getActivity(app, 4, intent,
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE))
                .build();
        try {
            manager.notify(NOTICE_ID, notice);
        } catch (SecurityException noPermission) {
            // No notification permission: nothing is asked; the windows stay open.
        }
    }

    /**
     * The notification was tapped (Toolkit's non-exported pairing window receives it): closes Shizuku's and Android
     * Settings' windows and opens Toolkit's main page. False when the intent isn't this request.
     */
    static boolean handle(Activity activity, Intent intent) {
        String action = intent == null ? null : intent.getStringExtra(ShizukuPairingNotice.EXTRA_ACTION);
        if (!ACTION_CLOSE.equals(action)) return false;
        intent.removeExtra(ShizukuPairingNotice.EXTRA_ACTION);
        NotificationManager manager = activity.getSystemService(NotificationManager.class);
        if (manager != null) manager.cancel(NOTICE_ID);
        PrivilegeBridge bridge = PrivilegeBridge.get(activity);
        for (String p : new String[]{ShizukuPairingCodes.SHIZUKU_PACKAGE, ShizukuPairingCodes.SETTINGS_PACKAGE}) {
            bridge.closeWindowsOf(p, closed -> Log.i(ShizukuPairingRelay.TAG, "Closed setup app windows: " + closed));
        }
        try {
            activity.startActivity(new Intent(activity, MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
        } catch (RuntimeException blocked) {
            Log.w(ShizukuPairingRelay.TAG, "Main page could not open: " + blocked.getClass().getSimpleName());
        }
        return true;
    }
}
