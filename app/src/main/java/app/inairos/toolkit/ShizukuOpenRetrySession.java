package app.inairos.toolkit;

import android.content.Context;
import android.content.pm.ApplicationInfo;

/**
 * One explicit Start. Start first asks Shizuku in the background, without opening it; a normal start
 * takes about 1.5 s on INAIR. Shizuku is opened only when it hasn't started within {@link #MANAGER_OPEN_DELAY_MS},
 * or at once on the Pod or when INAIR has force-stopped it (see {@link #opensFirstOnThisDevice}); then the
 * request goes 1.5 s after opening, to a running Shizuku. After 10 s without a server the user is told to tap Start
 * in Shizuku, the fast path. Opening only ever happens with Toolkit in front (the caller checks).
 */
final class ShizukuOpenRetrySession {
    static final String SHIZUKU_PACKAGE = "moe.shizuku.privileged.api";
    /** How long a background request gets before Shizuku is opened. */
    static final long MANAGER_OPEN_DELAY_MS = 5_000L;
    /** Time for Shizuku's window and process to come up, so the request reaches a running app. */
    static final long START_AFTER_OPEN_MS = 1_500L;
    /** How long after Shizuku opened before suggesting the user taps Start there. */
    static final long TAP_HINT_MS = 10_000L;
    static final long TIMEOUT_MS = 65_000L;

    enum Decision { WAIT, SEND_START, OPEN_MANAGER, TAP_HINT, CONNECTED, MISSING_KEY, TIMED_OUT, STALE }

    private int generation;
    private boolean active, opened, hinted, openFirst, startAfterOpen;
    private long beganAt, backgroundSentAt = -1L, openedAt = -1L;

    /** Times must come from the same nonnegative monotonic clock. */
    synchronized int begin(long nowMs) {
        return begin(nowMs, false, false);
    }

    /**
     * {@code foreground} = Toolkit's window is in front, so Shizuku can be opened; {@code shizukuStopped} =
     * INAIR force-stopped Shizuku, so a background request would be dropped and Shizuku opens first.
     */
    synchronized int begin(long nowMs, boolean foreground, boolean shizukuStopped) {
        if (nowMs < 0L) throw new IllegalArgumentException("Negative start time");
        beganAt = nowMs;
        backgroundSentAt = -1L;
        openedAt = -1L;
        opened = false;
        hinted = false;
        startAfterOpen = false;
        openFirst = foreground && shizukuStopped;
        generation++;
        active = true;
        return generation;
    }

    /**
     * OPEN_MANAGER came while Toolkit wasn't in front, so Shizuku didn't open: the background request goes now and
     * Shizuku opens later, once Toolkit is in front again.
     */
    synchronized void openNotShown(int ticket) {
        if (!active || ticket != generation || !opened) return;
        opened = false;
        openedAt = -1L;
        openFirst = false;
        startAfterOpen = true;  // The request may reach a stopped Shizuku: send it once more after it opens
    }

    /** Each side effect is claimed before dispatch; duplicate callbacks cannot resend. */
    synchronized Decision next(int ticket, long nowMs, boolean serverRunning, boolean hasKey) {
        if (!active || ticket != generation) return Decision.STALE;
        if (serverRunning) return finish(Decision.CONNECTED);
        if (nowMs < beganAt || nowMs - beganAt >= TIMEOUT_MS) return finish(Decision.TIMED_OUT);
        if (!hasKey) return finish(Decision.MISSING_KEY);
        if (openFirst && !opened) {
            opened = true;
            openedAt = nowMs;
            return Decision.OPEN_MANAGER;
        }
        if (backgroundSentAt < 0L && (!openFirst || nowMs - openedAt >= START_AFTER_OPEN_MS)) {
            backgroundSentAt = nowMs;
            return Decision.SEND_START;
        }
        if (!opened && nowMs - backgroundSentAt >= MANAGER_OPEN_DELAY_MS) {
            opened = true;
            openedAt = nowMs;
            return Decision.OPEN_MANAGER;
        }
        if (opened && startAfterOpen && nowMs - openedAt >= START_AFTER_OPEN_MS) {
            startAfterOpen = false;
            return Decision.SEND_START;
        }
        if (opened && !hinted && nowMs - openedAt >= TAP_HINT_MS) {
            hinted = true;
            return Decision.TAP_HINT;
        }
        return Decision.WAIT;
    }

    /**
     * On the INAIR Pod a background request can't start Shizuku while its app isn't running (INAIR won't start an
     * app's process for a broadcast), and Toolkit can't see another app's process; after a restart, or once its
     * window has closed, it isn't running. So on the Pod an explicit Start opens Shizuku first, which starts it.
     */
    static boolean opensFirstOnThisDevice() {
        return "INAIR".equals(android.os.Build.MANUFACTURER) && "Pod".equals(android.os.Build.MODEL);
    }

    /** This Start opens Shizuku first (Toolkit in front, and on the Pod or INAIR had force-stopped Shizuku). */
    synchronized boolean opensFirst() {
        return active && openFirst;
    }

    synchronized void cancel() {
        generation++;
        active = false;
    }

    private Decision finish(Decision result) {
        active = false;
        return result;
    }

    /**
     * Android reports another app's force-stopped state to apps that can see it. INAIR force-stops an app when
     * its window closes, and a force-stopped app receives no broadcasts until something opens it. Unknown = false.
     */
    static boolean forceStopped(Context context, String packageName) {
        if (context == null || packageName == null) return false;
        try {
            ApplicationInfo info = context.getPackageManager().getApplicationInfo(packageName, 0);
            return (info.flags & ApplicationInfo.FLAG_STOPPED) != 0;
        } catch (Exception unavailable) {
            return false;
        }
    }
}
