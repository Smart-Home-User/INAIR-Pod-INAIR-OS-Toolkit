package app.inairos.toolkit;

import android.app.ActivityOptions;
import android.app.Notification;
import android.app.PendingIntent;
import android.app.RemoteInput;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.service.notification.StatusBarNotification;
import android.util.Log;
import java.util.ArrayList;
import java.util.List;
import app.inairos.toolkit.ShizukuPairingCodes.State;

/**
 * Hands a Shizuku pairing code to Shizuku without Root or Shizuku access.
 *
 * <p>Shizuku (all three builds) asks for the wireless-debugging pairing code in a notification whose reply
 * action (RemoteInput "paring_code") starts its pairing. Toolkit's notification listener sees that notification,
 * so Toolkit can take the code (its pairing-code reader, or its window when the person opens it; INAIR OS has no
 * text box for notification replies) and send it through that same reply action,
 * trimmed to the 6 digits (Shizuku itself uses the reply text as is). The code is never logged or stored.
 * Only a Shizuku whose signing key is one of the three known builds is answered.
 *
 * <p>Main thread only (the listener's callbacks and the window both run there).
 */
final class ShizukuPairingRelay {
    private ShizukuPairingRelay() {}

    static final String TAG = "INAIRShizukuPair";
    static final String CHANNEL = ShizukuPairingCodes.CHANNEL;
    static final String RESULT_KEY = ShizukuPairingCodes.RESULT_KEY;

    enum Send { SENT, BAD_CODE, NOT_WAITING, NOT_VERIFIED, ENDED }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final List<Runnable> LISTENERS = new ArrayList<>();
    private static State state = State.NONE;
    private static String key, title = "", text = "", buildName = "Shizuku";
    private static PendingIntent reply, retry, start;
    private static RemoteInput replyInput;
    /** Counts waiting periods (each new "enter the code" notification); the window opens once per period. */
    private static int waitingGeneration, popupShownGeneration = -1, popupDismissedGeneration = -1;
    private static boolean sentThisPeriod;
    /** The waiting period whose Shizuku start Toolkit sent (by itself after its pairing, or on a tap). */
    private static int startSentGeneration = -1;
    private static int notificationUid = -1;
    /** For Toolkit's own pairing notification (updated on every state change). */
    private static Context appContext;

    private static int switchGeneration = -1;
    private static String switchStatus = "";
    static String switchStatus() { return switchGeneration == waitingGeneration ? switchStatus : ""; }
    static void switchStatus(int generation, String message) {
        switchGeneration = generation;
        switchStatus = message;
        notifyListeners();
    }
    static int senderUid() { return notificationUid; }
    static boolean sameManager(Context context, int uid) {
        return verifiedBuild(context, uid) != null;
    }

    static State state() { return state; }
    /** Changes with every new waiting period (the window resets its field and flags then). */
    static int waitingGeneration() { return waitingGeneration; }
    static String title() { return title; }
    static String text() { return text; }
    static String buildName() { return buildName; }
    static boolean canRetry() { return state == State.FAILED && retry != null; }
    static boolean canStart() { return state == State.SUCCEEDED && start != null; }
    static boolean sentThisPeriod() { return sentThisPeriod; }
    /** Toolkit sent Shizuku's Start for this pairing (Shizuku then takes its notification down and starts). */
    static boolean startSent() { return startSentGeneration == waitingGeneration; }

    static void addListener(Runnable listener) { if (!LISTENERS.contains(listener)) LISTENERS.add(listener); }
    static void removeListener(Runnable listener) { LISTENERS.remove(listener); }

    /** The notification listener connected: read Shizuku's pairing notification if one is already showing. */
    static void scan(Context context, StatusBarNotification[] active) {
        appContext = context.getApplicationContext();
        StatusBarNotification found = null;
        if (active != null) for (StatusBarNotification sbn : active) if (isPairing(sbn)) found = sbn;
        if (found != null) posted(context, found);
        else if (state != State.NONE) clear("not showing");
    }

    static boolean isPairing(StatusBarNotification sbn) {
        return sbn != null && ShizukuBuildCatalog.PACKAGE.equals(sbn.getPackageName())
                && sbn.getNotification() != null && CHANNEL.equals(sbn.getNotification().getChannelId());
    }

    static void posted(Context context, StatusBarNotification sbn) {
        if (!isPairing(sbn)) return;
        appContext = context.getApplicationContext();
        Notification n = sbn.getNotification();
        PendingIntent replyIntent = null, other = null;
        RemoteInput input = null;
        int actions = n.actions == null ? 0 : n.actions.length;
        if (n.actions != null) for (Notification.Action action : n.actions) {
            RemoteInput[] inputs = action == null ? null : action.getRemoteInputs();
            if (inputs != null) for (RemoteInput candidate : inputs) {
                if (candidate != null && RESULT_KEY.equals(candidate.getResultKey())) {
                    input = candidate; replyIntent = action.actionIntent;
                }
            }
            if (action != null && (inputs == null || inputs.length == 0) && other == null) other = action.actionIntent;
        }
        CharSequence body = n.extras == null ? null : n.extras.getCharSequence(Notification.EXTRA_TEXT);
        State next = ShizukuPairingCodes.classify(input != null && replyIntent != null, actions, n.contentIntent != null,
                (n.flags & Notification.FLAG_AUTO_CANCEL) != 0, (n.flags & Notification.FLAG_FOREGROUND_SERVICE) != 0,
                body != null && body.toString().trim().length() > 0,
                sentThisPeriod && (state == State.WAITING || state == State.WORKING));
        ShizukuBuildCatalog.Build build = verifiedBuild(context, sbn.getUid());
        if (build == null) {  // not one of the three known Shizuku builds: never hand it a code
            if (state != State.NONE) clear("unknown signing key");
            Log.w(TAG, "Pairing notification ignored: Shizuku's signing key is not a known build");
            return;
        }
        // The reply, Retry and Start actions must be Shizuku's own (created by the same app that posted it).
        if (!fromShizuku(replyIntent, sbn.getUid()) || !fromShizuku(other, sbn.getUid())) {
            if (state != State.NONE) clear("action not from Shizuku");
            Log.w(TAG, "Pairing notification ignored: an action was not created by Shizuku");
            return;
        }
        notificationUid = sbn.getUid();
        State previous = state;
        // A new waiting period starts only on the change into WAITING: Shizuku (or Android) can post the same
        // notification again, and every post brings new PendingIntent objects for the same request.
        boolean newPeriod = ShizukuPairingCodes.isNewWaitingPeriod(previous, next);
        key = sbn.getKey();
        state = next;
        buildName = build.fullName();
        title = ShizukuPairingCodes.shortText(n.extras == null ? null : n.extras.getCharSequence(Notification.EXTRA_TITLE));
        text = ShizukuPairingCodes.shortText(body);
        reply = next == State.WAITING ? replyIntent : null;
        replyInput = next == State.WAITING ? input : null;
        retry = next == State.FAILED ? other : null;
        start = next == State.SUCCEEDED ? other : null;
        if (newPeriod) { waitingGeneration++; sentThisPeriod = false; }
        if (newPeriod && !switchStatus.isEmpty()) {
            PrivilegeBridge.get(context).cancelPairSwitch(null);
            switchStatus = "";
        }
        if (switchGeneration == waitingGeneration && sentThisPeriod && !switchStatus.isEmpty()) {
            PrivilegeBridge.get(context).pairSignal(waitingGeneration, notificationUid, next);
        }
        if (previous != next) Log.i(TAG, "Pairing notification state=" + next + " build=" + build.id());
        // Toolkit entered this pairing's code, so it starts Shizuku right away instead of waiting for a tap.
        boolean autoStarted = ShizukuPairingCodes.autoStart(previous, next, sentThisPeriod, start != null)
                && startShizuku(context);
        if (autoStarted) {
            Log.i(TAG, "Shizuku start sent automatically after Toolkit's pairing");
            int generation = waitingGeneration;
            MAIN.postDelayed(() -> autoStartCheck(generation), ShizukuPairingCodes.AUTO_START_CHECK_MS);
        }
        notifyListeners();
        ShizukuPairingNotice.update(context);
        // No window while Shizuku waits: bringing it forward sends Settings to the background (INAIR OS shows one
        // app at a time; phones too) and Android closes its pairing dialog, which cancels the code (seen on the Pod).
        if (newPeriod) ShizukuPairingCodeReader.shizukuWaiting();  // Dialog already open → enter the code
        // Once Toolkit sent this period's code, the result opens the window (the dialog is done by then).
        // Not after the automatic start: Shizuku's own window opens then, and a window of Toolkit's would cover it.
        if (!autoStarted && sentThisPeriod && previous != next && ShizukuPairingCodes.isResult(next))
            openWindow(context, true);
    }

    /**
     * Shizuku takes its success notification down as soon as its Start opens it. Still showing means the automatic
     * start didn't go through (e.g. Android blocked the launch): the window then offers Start Shizuku as before.
     */
    private static void autoStartCheck(int generation) {
        if (state != State.SUCCEEDED || waitingGeneration != generation || appContext == null) return;
        Log.w(TAG, "Automatic Shizuku start didn't go through; showing Start Shizuku");
        startSentGeneration = -1;
        notifyListeners();
        ShizukuPairingNotice.update(appContext);
        openWindow(appContext, true);
    }

    static void removed(StatusBarNotification sbn) {
        if (sbn != null && sbn.getKey().equals(key)) clear("removed");
    }

    /** The listener disconnected or was destroyed: no more updates arrive, so drop the request and its actions. */
    static void listenerLost() {
        if (appContext != null && !switchStatus().isEmpty()) PrivilegeBridge.get(appContext).cancelPairSwitch(null);
        clear("listener disconnected");
    }

    /** The installed Shizuku's build when its key is one of the three known ones and it is the app with this UID. */
    private static ShizukuBuildCatalog.Build verifiedBuild(Context context, int uid) {
        android.content.pm.PackageInfo info = ShizukuSigners.installed(context.getPackageManager());
        if (info == null || info.applicationInfo == null || info.applicationInfo.uid != uid) return null;
        return ShizukuSigners.buildOf(info);
    }

    private static boolean fromShizuku(PendingIntent intent, int uid) {
        return intent == null || (ShizukuBuildCatalog.PACKAGE.equals(intent.getCreatorPackage())
                && intent.getCreatorUid() == uid);
    }

    private static void clear(String why) {
        if (appContext != null && !switchStatus().isEmpty()
                && (!"removed".equals(why) || !ShizukuPairingCodes.isResult(state)))
            PrivilegeBridge.get(appContext).cancelPairSwitch(null);
        if (state != State.NONE) Log.i(TAG, "Pairing notification gone (" + why + ")");
        state = State.NONE; key = null; reply = null; replyInput = null; retry = null; start = null;
        title = ""; text = ""; notificationUid = -1;
        notifyListeners();
        if (appContext != null) ShizukuPairingNotice.update(appContext);  // Removes it
    }

    /** Opens the pairing-code window: automatically once per waiting period (only for its result), or on request. */
    static void openWindow(Context context, boolean automatic) {
        if (automatic && (popupShownGeneration == waitingGeneration || popupDismissedGeneration == waitingGeneration))
            return;
        popupShownGeneration = waitingGeneration;
        try {
            Intent intent = new Intent(context, ShizukuPairingActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            context.startActivity(intent);
            Log.i(TAG, "Pairing window opened " + (automatic ? "automatically" : "on request"));
        } catch (RuntimeException blocked) {
            Log.w(TAG, "Pairing window could not open: " + blocked.getClass().getSimpleName());
        }
    }

    /** The person closed the window without pairing: it doesn't open by itself again until Shizuku asks again. */
    static void windowDismissed() { popupDismissedGeneration = waitingGeneration; }

    /** Sends the typed code through Shizuku's own reply action. */
    static Send send(Context context, CharSequence typed) {
        String code = ShizukuPairingCodes.normalizeCode(typed);
        if (code == null) return Send.BAD_CODE;
        if (state != State.WAITING || reply == null || replyInput == null) return Send.NOT_WAITING;
        if (verifiedBuild(context, notificationUid) == null) return Send.NOT_VERIFIED;
        Intent fill = new Intent();
        Bundle results = new Bundle();
        results.putCharSequence(RESULT_KEY, code);
        RemoteInput.addResultsToIntent(new RemoteInput[]{replyInput}, fill, results);
        try {
            reply.send(context, 0, fill);
        } catch (PendingIntent.CanceledException ended) {
            Log.w(TAG, "Pairing code not sent: Shizuku's request has ended");
            return Send.ENDED;
        }
        sentThisPeriod = true;
        Log.i(TAG, "Pairing code sent to " + buildName);  // never the code
        return Send.SENT;
    }

    /** Opens the Shizuku app (after a result without actions, e.g. RikkaApps, where Start isn't offered). */
    static boolean openShizuku(Context context) {
        Intent launch = context.getPackageManager().getLaunchIntentForPackage(ShizukuBuildCatalog.PACKAGE);
        if (launch == null) return false;
        try { context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return true; }
        catch (RuntimeException unavailable) { return false; }
    }

    /** "Retry" on Shizuku's failure notification (it searches for Android's pairing dialog again). */
    static boolean retry(Context context) {
        PendingIntent intent = canRetry() ? retry : null;
        if (intent == null || verifiedBuild(context, notificationUid) == null) return false;
        try { intent.send(context, 0, null); Log.i(TAG, "Pairing retry sent"); return true; }
        catch (PendingIntent.CanceledException ended) { return false; }
    }

    /** "Start" on Shizuku's success notification (opens Shizuku and starts its service over wireless debugging). */
    static boolean startShizuku(Context context) {
        if (startSent()) return false;
        PendingIntent intent = canStart() ? start : null;
        if (intent == null || verifiedBuild(context, notificationUid) == null) return false;
        try {
            Bundle options = null;
            if (android.os.Build.VERSION.SDK_INT >= 34) {
                options = ActivityOptions.makeBasic().setPendingIntentBackgroundActivityStartMode(
                        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED).toBundle();
            }
            intent.send(context, 0, null, null, null, null, options);
            startSentGeneration = waitingGeneration;
            Log.i(TAG, "Shizuku start sent from the pairing result");
            ShizukuSetupCleanup.startSent(context);  // Then offers to close Shizuku's and Settings' windows
            return true;
        } catch (PendingIntent.CanceledException ended) {
            return false;
        }
    }

    private static void notifyListeners() {
        for (Runnable listener : new ArrayList<>(LISTENERS)) MAIN.post(listener);
    }
}
