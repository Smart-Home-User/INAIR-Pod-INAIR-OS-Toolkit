package app.inairos.toolkit;

import android.content.Context;
import android.os.Binder;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.SystemClock;

/**
 * Toolkit's side of the helper's copy of Bluetooth Input's services (BluetoothInputStandby). Arms the helper once
 * Toolkit's services are registered, disarms it when they are removed for good, and releases a held copy through the
 * connected helper right before Toolkit adds its own. Right after Toolkit restarts (INAIR closed it, so the helper is
 * holding a copy) the helper connection isn't up yet: the release waits for it, at most a few seconds from the process
 * start, so the two sets don't overlap. Arming releases a copy too. A helper that connects after the arm went out
 * (Shizuku or Root started later than Toolkit, as after a reboot, or a new helper replaced the last one) gets the arm
 * when it connects.
 */
final class BluetoothStandbyBridge implements BluetoothMouseTransport.Standby {
    /** The helper calls an arm or disarm needs: PrivilegeBridge on the Pod; the emulator check passes its own. */
    interface Arms {
        int arm(IBinder owner, boolean keys, byte[] pnp, String[] addresses, int[] flags);
        int disarm();
        /** The connected helper's Binder, or null with none. */
        IBinder helper();
    }

    private static final class Request {
        final boolean keys;
        final byte[] pnp;
        final String[] addresses;
        final int[] flags;
        Request(boolean keys, byte[] pnp, String[] addresses, int[] flags) {
            this.keys = keys; this.pnp = pnp; this.addresses = addresses; this.flags = flags;
        }
    }

    /** Lives exactly as long as this process: when it dies the helper holds the services. */
    private static final IBinder TOKEN = new Binder();
    private static final long ARM_RETRY_MS = 500, CONNECT_WAIT_MS = 3_000, CONNECT_POLL_MS = 100;
    /** From this process's start: how long a release waits for a helper connection that hasn't begun yet. */
    static final long STARTUP_WAIT_MS = 4_000;
    /** How long an arm or disarm is retried (every 500 ms), counted again from a helper that connects meanwhile. */
    private static final long RETRY_WINDOW_MS = 30_000;
    private static final String TAG = "INAIRBtStandby";
    /**
     * Runtime only (not a setting, not backed up): the boot in which Toolkit last sent a helper an arm (written before
     * sending), or NOT_ARMED once a helper confirmed a disarm. Only an arm in this boot lets a helper still hold a copy when
     * this process starts; after a reboot it can't. No record (a first start, or an update from a build without it)
     * counts as unknown.
     */
    private static final String PREFS = "toolkit_bt_standby", ARMED_BOOT = "armed_boot";
    static final int NOT_ARMED = Integer.MIN_VALUE, UNKNOWN = -1;
    private static volatile boolean installed;

    private final Context app;
    private final Arms arms;
    private final Handler worker;
    private long armSerial;
    /** The arm Toolkit's registered services want; null once they are gone or a takeover replaces them. */
    private Request wanted;
    /** A disarm no helper has answered yet. */
    private boolean disarmWanted;
    /** The helper connection that answered the latest arm or disarm: it isn't sent again there. */
    private IBinder answeredBy;
    /** A helper that stayed connected through every attempt without answering: not asked again until a new request. */
    private IBinder triedOut;
    /** The latest request is still in its 30 s of retries: those reach a helper that connects meanwhile. */
    private boolean retrying;
    private final java.util.concurrent.atomic.AtomicBoolean recheckPosted = new java.util.concurrent.atomic.AtomicBoolean();

    BluetoothStandbyBridge(Context app, Arms arms) {
        this.app = app;
        this.arms = arms;
        HandlerThread thread = new HandlerThread("ToolkitBtStandbyBridge");
        thread.start();
        worker = new Handler(thread.getLooper());
    }

    static void install(Context context) {
        if (installed) return;
        synchronized (BluetoothStandbyBridge.class) {
            if (installed) return;
            Context app = context.getApplicationContext();
            PrivilegeBridge bridge = PrivilegeBridge.get(app);
            BluetoothStandbyBridge standby = new BluetoothStandbyBridge(app, new Arms() {
                @Override public int arm(IBinder owner, boolean keys, byte[] pnp, String[] addresses, int[] flags) {
                    return bridge.armBluetoothInputStandby(owner, keys, pnp, addresses, flags);
                }
                @Override public int disarm() { return bridge.disarmBluetoothInputStandby(); }
                @Override public IBinder helper() { return bridge.connectedHelperBinder(); }
            });
            BluetoothMouseTransport.setStandby(standby);
            bridge.addStateListener(standby::helperChanged);
            installed = true;
        }
    }

    @Override public void arm(boolean keys, byte[] pnp, String[] addresses, int[] flags) {
        Request request = new Request(keys, pnp.clone(), addresses.clone(), flags.clone());
        long serial;
        synchronized (this) { serial = ++armSerial; wanted = request; disarmWanted = false; newRequest(); }
        worker.post(() -> sendArm(serial, request, 0, SystemClock.elapsedRealtime() + RETRY_WINDOW_MS, null));
    }

    /** A new arm or disarm: every helper may need it, and an older request's retries stop at their next check. */
    private void newRequest() { answeredBy = null; triedOut = null; retrying = false; }

    /**
     * Right after a restart the helper may not be connected yet: try again for up to 30 s (a helper that connects
     * meanwhile gets the full 30 s), then when one connects. {@code seen} is the helper of the previous attempt.
     */
    private void sendArm(long serial, Request request, int attempt, long until, IBinder seen) {
        synchronized (this) { if (serial != armSerial) return; }
        // Before the arm goes out: if this process ends right after the helper accepts it, the next one still waits.
        // Kept whatever the answer (an arm that timed out can still run in the helper).
        rememberArmed(bootCount());
        IBinder helper = arms.helper();
        long deadline = window(until, helper, seen);
        synchronized (this) { if (serial != armSerial) return; }  // Replaced meanwhile (a takeover or close): not sent
        int result = arms.arm(TOKEN, request.keys, request.pnp, request.addresses, request.flags);
        boolean retry = result == -1 && SystemClock.elapsedRealtime() + ARM_RETRY_MS <= deadline;
        // A helper that answered isn't sent it again; without an answer the next helper change sends it (helperChanged).
        finished(serial, helper, result, retry, false);
        if (retry) {
            worker.postDelayed(() -> sendArm(serial, request, attempt + 1, deadline, helper), ARM_RETRY_MS);
            return;
        }
        trace("app-arm result=" + result + " attempts=" + (attempt + 1) + " receivers=" + request.addresses.length);
    }

    /** The retries' end: a helper other than the previous attempt's (one that just connected) gets the full 30 s. */
    private static long window(long until, IBinder helper, IBinder seen) {
        return helper != null && helper != seen ? Math.max(until, SystemClock.elapsedRealtime() + RETRY_WINDOW_MS) : until;
    }

    /** Bookkeeping after each attempt of the latest request (an older request's answer changes nothing). */
    private synchronized void finished(long serial, IBinder helper, int result, boolean retry, boolean disarm) {
        if (serial != armSerial) return;
        retrying = retry;
        if (retry) return;
        if (result != -1) answeredBy = helper;
        else if (helper != null) triedOut = helper;
        if (disarm && result == 0) disarmWanted = false;
    }

    @Override public void disarm() {
        long serial;
        synchronized (this) { serial = ++armSerial; wanted = null; disarmWanted = true; newRequest(); } // A pending arm is dropped
        worker.post(() -> sendDisarm(serial, 0, SystemClock.elapsedRealtime() + RETRY_WINDOW_MS, null));
    }

    /**
     * Until the helper confirms it (or a newer arm replaces it): a lost disarm would let a later death bring the copy back.
     * A helper that answers 2 (its cleanup didn't run or a copy may be left) is asked again within the same 30 s (a time
     * limit: a slow answer doesn't stretch it).
     */
    private void sendDisarm(long serial, int attempt, long until, IBinder seen) {
        synchronized (this) { if (serial != armSerial) return; }
        IBinder helper = arms.helper();
        long deadline = window(until, helper, seen);
        int result = arms.disarm();
        boolean retry = (result == -1 || result == 2) && SystemClock.elapsedRealtime() + ARM_RETRY_MS <= deadline;
        finished(serial, helper, result, retry, true);
        if (retry) {
            worker.postDelayed(() -> sendDisarm(serial, attempt + 1, deadline, helper), ARM_RETRY_MS);
            return;
        }
        if (result == 0) rememberArmed(NOT_ARMED);  // The helper confirmed no copy is left
        trace("app-disarm result=" + result + " attempts=" + (attempt + 1));
    }

    /**
     * A PrivilegeBridge change (main thread): a helper that connected after the latest arm or disarm went out (Shizuku or
     * Root started after Toolkit, or a new helper replaced the last one) gets it now. Checked on the worker.
     */
    void helperChanged() {
        synchronized (this) { if (wanted == null && !disarmWanted) return; }
        if (recheckPosted.compareAndSet(false, true)) worker.post(this::resendToNewHelper);
    }

    private void resendToNewHelper() {
        recheckPosted.set(false);
        IBinder helper = arms.helper();
        Request request;
        long serial;
        synchronized (this) {
            // Retries still running reach it within half a second; a helper that answered or used up the retries waits
            // for a new request.
            if (retrying || helper == null || helper == answeredBy || helper == triedOut
                    || (wanted == null && !disarmWanted)) return;
            request = wanted;
            serial = ++armSerial;  // Goes out now, with its own 30 s of retries
        }
        trace(request != null ? "app-rearm helper-connected" : "app-redisarm helper-connected");
        long until = SystemClock.elapsedRealtime() + RETRY_WINDOW_MS;
        if (request != null) sendArm(serial, request, 0, until, helper);
        else sendDisarm(serial, 0, until, helper);
    }

    private int bootCount() {
        try { return android.provider.Settings.Global.getInt(app.getContentResolver(), android.provider.Settings.Global.BOOT_COUNT, -1); }
        catch (RuntimeException unavailable) { return -1; }
    }

    private int armedBoot() {
        try { return app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(ARMED_BOOT, UNKNOWN); }
        catch (RuntimeException unreadable) { return UNKNOWN; }  // A copy may be held
    }

    /**
     * Worker thread. Written only when it changes (an arm follows every subscription change), and to disk before it
     * returns, so it holds even if this process ends at once. An unknown boot count (-1) is stored as unknown.
     */
    @android.annotation.SuppressLint("ApplySharedPref")  // commit: on disk before the arm goes out (worker thread)
    private void rememberArmed(int boot) {
        try {
            android.content.SharedPreferences prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            int value = boot == NOT_ARMED ? NOT_ARMED : Math.max(UNKNOWN, boot);
            if (prefs.contains(ARMED_BOOT) && prefs.getInt(ARMED_BOOT, UNKNOWN) == value) return;
            prefs.edit().putInt(ARMED_BOOT, value).commit();
        } catch (RuntimeException unwritable) { /* An older record stays; at worst a startup waits a few seconds */ }
    }

    /**
     * Whether a helper can still be holding a copy: armed in this boot and not disarmed since. No record, an unknown
     * boot count or an unreadable record counts as possible.
     */
    static boolean copyPossible(int armedBoot, int bootCount) {
        if (armedBoot == NOT_ARMED) return false;
        return armedBoot < 0 || bootCount < 0 || armedBoot == bootCount;
    }

    @Override public void beginTakeOver() {
        dropArm(); // An arm already posted is dropped
    }

    /**
     * Toolkit arms again once its own set is complete; until then a connecting helper isn't armed. A disarm still on its
     * way (or one no helper confirmed) keeps going until that arm replaces it.
     */
    private synchronized void dropArm() {
        if (wanted == null) return;
        armSerial++;
        wanted = null;
        retrying = false;
    }

    @Override public void takeOver() {
        dropArm();
        PrivilegeBridge bridge = PrivilegeBridge.get(app);
        long started = SystemClock.elapsedRealtime();
        int result = bridge.releaseBluetoothInputStandby(TOKEN);
        AppPreferences.PrivilegeMode mode = AppPreferences.getPrivilegeMode(app);
        long processStart = android.os.Process.getStartElapsedRealtime();
        // A helper armed in this boot (and not disarmed since) may still hold a copy; read once, only when needed.
        boolean mayHold = result == -1 && copyPossible(armedBoot(), bootCount());
        // No helper yet: its copy may be up. Wait (bounded) while Shizuku or Root is connecting, and right after this
        // process started even before that connection has begun; a helper that isn't coming is not waited for.
        while (result == -1 && keepWaiting(SystemClock.elapsedRealtime(), started, processStart,
                mode != AppPreferences.PrivilegeMode.NONE, bridge.isModeConnecting(mode),
                mayHold && AppPreferences.isControllerRequested(app))) {
            try { Thread.sleep(CONNECT_POLL_MS); }
            catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); break; }
            // Only once connected: a call to a helper still connecting returns at once (-1), so the loop stays in time.
            if (bridge.isConnected()) result = bridge.releaseBluetoothInputStandby(TOKEN);
        }
        trace("app-takeover result=" + result + " waitedMs=" + (SystemClock.elapsedRealtime() - started)
                + " sinceStartMs=" + (started - processStart));
    }

    /**
     * Whether a release that found no helper keeps waiting for one: while Shizuku or Root is connecting (3 s from the
     * takeover), or, when a helper may still hold a copy (armed in this boot, the controller on), until
     * {@link #STARTUP_WAIT_MS} after this process started (that helper is still running and reconnects shortly).
     * Never without a Shizuku or Root choice.
     */
    static boolean keepWaiting(long now, long started, long processStart, boolean modeSelected, boolean connecting,
            boolean helperMayHold) {
        if (!modeSelected) return false;
        if (connecting && now + CONNECT_POLL_MS < started + CONNECT_WAIT_MS) return true;
        return helperMayHold && now + CONNECT_POLL_MS < processStart + STARTUP_WAIT_MS;
    }

    /** Fixed words and small numbers only, never addresses or names. */
    private static void trace(String message) {
        if (BuildConfig.DIAGNOSTICS) try { android.util.Log.i(TAG, message); } catch (RuntimeException ignored) { }
    }
}
