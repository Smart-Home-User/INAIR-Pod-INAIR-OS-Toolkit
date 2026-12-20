package app.inairos.toolkit;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.service.notification.StatusBarNotification;
import app.inairos.toolkit.ShizukuPairingCodes.State;

/**
 * Toolkit's own "Pair Shizuku" notification. It follows the relay's state: while Shizuku asks for the code, then
 * "Pairing…", and the result. The waiting notice opens no window (a window in front closes Android's pairing
 * dialog); results open Toolkit's Pair Shizuku window (not exported, explicit). Needs no Root or Shizuku: Toolkit's
 * notification permission and notification access.
 *
 * <p>On INAIR OS the notification comes a little after Shizuku's own (INAIR shows one pop-up at a time, so they
 * would replace each other), stays up longer, and comes back while Shizuku still waits unless the person closed it.
 * See ShizukuPairingCodes for the times. Main thread only, like the relay.
 *
 * <p>No action buttons and no reply box. INAIR's pop-up and notification panel have no text box (a reply action
 * only sends an empty reply), and the pop-up puts action buttons in the same row as the text, so long buttons pushed
 * the row past the pop-up's edge and cut its left side off. Short texts; a tap on the notification does the next step
 * (turn on automatic code entry, start Shizuku, or open the result), never while the code is being read or sent.
 */
final class ShizukuPairingNotice {
    private ShizukuPairingNotice() {}

    static final String CHANNEL = "shizuku_pairing";
    static final int ID = 8531;
    static final String EXTRA_ACTION = "app.inairos.toolkit.extra.SHIZUKU_PAIRING_ACTION";
    static final String ACTION_START = "start";

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static Runnable pending;
    /** Waiting periods whose notice is scheduled or has been posted; reminders left for the posted one. */
    private static int pendingGeneration = -1, shownGeneration = -1, remindersLeft;

    /** Shows, updates or removes the notification for the relay's current state. */
    static void update(Context context) {
        Context app = context.getApplicationContext();
        NotificationManager manager = app.getSystemService(NotificationManager.class);
        if (manager == null) return;
        State state = ShizukuPairingRelay.state();
        int generation = ShizukuPairingRelay.waitingGeneration();
        if (state == State.WAITING) {
            if (shownGeneration == generation || pendingGeneration == generation) return;  // posted or on its way
            cancelPending();
            schedule(generation, ShizukuPairingCodes.NOTICE_DELAY_MS, () -> showWaiting(app, generation, false));
            return;
        }
        cancelPending();
        if (state == State.NONE || state == State.SEARCHING) { manager.cancel(ID); return; }
        // Toolkit started Shizuku by itself after its pairing: Shizuku's own window is the answer, and a "Paired"
        // pop-up would only cover it for the few milliseconds until Shizuku takes its notification down.
        if (state == State.SUCCEEDED && ShizukuPairingRelay.startSent()) { manager.cancel(ID); return; }
        if (ShizukuPairingCodes.noticeNow(state, showing(manager))) post(app, manager, state);
    }

    /** The waiting notice, or a reminder of it, while Shizuku still waits for this period's code. */
    private static void showWaiting(Context app, int generation, boolean reminder) {
        NotificationManager manager = app.getSystemService(NotificationManager.class);
        if (manager == null || ShizukuPairingRelay.state() != State.WAITING
                || ShizukuPairingRelay.waitingGeneration() != generation || ShizukuPairingRelay.sentThisPeriod()) return;
        if (reminder) {
            if (remindersLeft <= 0 || !showing(manager)) return;  // closed on INAIR (that removes it): stays closed
            remindersLeft--;
        } else {
            remindersLeft = ShizukuPairingCodes.NOTICE_REMINDERS;
        }
        shownGeneration = generation;
        post(app, manager, State.WAITING);
        if (remindersLeft > 0)
            schedule(generation, ShizukuPairingCodes.NOTICE_REMINDER_MS, () -> showWaiting(app, generation, true));
    }

    private static void schedule(int generation, long delayMs, Runnable action) {
        pendingGeneration = generation;
        pending = () -> { pending = null; pendingGeneration = -1; action.run(); };
        MAIN.postDelayed(pending, delayMs);
    }

    private static void cancelPending() {
        if (pending != null) MAIN.removeCallbacks(pending);
        pending = null;
        pendingGeneration = -1;
    }

    private static boolean showing(NotificationManager manager) {
        try {
            for (StatusBarNotification posted : manager.getActiveNotifications()) if (posted.getId() == ID) return true;
        } catch (RuntimeException unavailable) {
            // Treated as not showing: no reminder, and no "Pairing…" notice of its own.
        }
        return false;
    }

    private static void post(Context app, NotificationManager manager, State state) {
        NotificationChannel channel = new NotificationChannel(CHANNEL, "Shizuku pairing", NotificationManager.IMPORTANCE_HIGH);
        channel.setSound(null, null);
        channel.setShowBadge(false);
        manager.createNotificationChannel(channel);
        Bundle popup = new Bundle();
        popup.putLong(ShizukuPairingCodes.INAIR_POPUP_TIME_EXTRA, ShizukuPairingCodes.noticePopupMillis(state));
        Notification.Builder notice = new Notification.Builder(app, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("Pair Shizuku")
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setCategory(Notification.CATEGORY_STATUS)
                .addExtras(popup);
        // While Shizuku waits or pairs, nothing here opens a window: bringing any window forward sends Settings to
        // the background and Android closes its pairing dialog, which cancels the code. No action buttons (see
        // the class comment); the texts fit INAIR's pop-up (one title line, two text lines).
        switch (state) {
            case WAITING:
                if (ShizukuPairingCodeReader.isEnabled(app)) {
                    notice.setContentText("Reading the code from the pairing dialog. Don't tap outside it.");
                } else {  // Toolkit's window (multi-window mode) or the reader; turning it on closes the dialog
                    notice.setContentText("Type the code in Toolkit's Pair Shizuku window, or tap here for automatic entry.")
                            .setContentIntent(accessibilitySettings(app));
                }
                break;
            case WORKING:
                notice.setContentText("Pairing…");
                break;
            case SUCCEEDED:
                boolean start = ShizukuPairingRelay.canStart();
                notice.setContentText(start ? "Paired. Tap here to start Shizuku." : "Paired. Start Shizuku in its app.")
                        .setContentIntent(start ? window(app, ACTION_START, 3) : window(app, null, 1));
                break;
            case FAILED:
                String reason = ShizukuPairingRelay.text();
                notice.setContentText((ShizukuPairingRelay.title().isEmpty() ? "Pairing failed" : ShizukuPairingRelay.title())
                        + (reason.isEmpty() ? "" : ": " + reason))
                        .setContentIntent(window(app, null, 1));
                break;
            default:  // FINISHED: Shizuku's own result text
                notice.setContentText(ShizukuPairingRelay.text().isEmpty() ? ShizukuPairingRelay.title() : ShizukuPairingRelay.text())
                        .setContentIntent(window(app, null, 1));
                break;
        }
        try {
            manager.notify(ID, notice.build());
        } catch (SecurityException noPermission) {
            // The window that opens by itself is the permission-free way.
        }
    }

    /** Android's Accessibility settings, where Toolkit's pairing-code reader is turned on. */
    private static PendingIntent accessibilitySettings(Context app) {
        Intent intent = new Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return PendingIntent.getActivity(app, 5, intent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    /** An explicit, immutable PendingIntent to Toolkit's own non-exported window (results; Start Shizuku). */
    private static PendingIntent window(Context app, String action, int requestCode) {
        Intent intent = new Intent(app, ShizukuPairingActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        if (action != null) intent.putExtra(EXTRA_ACTION, action);
        return PendingIntent.getActivity(app, requestCode, intent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }
}
