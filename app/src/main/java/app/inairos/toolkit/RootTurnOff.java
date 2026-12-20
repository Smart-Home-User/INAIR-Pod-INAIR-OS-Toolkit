package app.inairos.toolkit;

import android.content.Context;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Remove root access for Toolkit, the same from the main app and the Pod's Manage root access page. The Root helper
 * removes Toolkit's boot script and its own Magisk entry (MagiskGrant), then Toolkit leaves Root mode and disconnects,
 * which stops the root daemon (a removed grant doesn't stop a running root process). Whatever the helper managed,
 * Toolkit stops using Root: that's what was asked.
 */
final class RootTurnOff {
    /** How long the app waits for the helper's own shutdown before going on without it (a stuck helper can't freeze it). */
    static final long DESTROY_WAIT_MS = 1500L;
    /** The answer when a removal or a Pod widget startup change is already running: nothing was changed. */
    static final String BUSY = "busy";
    private static final AtomicBoolean RUNNING = new AtomicBoolean();

    private RootTurnOff() {}

    /** A removal is under way: the boot script can't be put back meanwhile (PrivilegeBridge.configureRootBootHelper). */
    static boolean running() { return RUNNING.get(); }

    static void run(Context context, PrivilegeBridge privilege, Consumer<String> done) {
        // Not while a Pod widget startup change is on its way to the helper: it could put the script back after the
        // removal deleted it. Both start on the main thread, so this check and the flag below can't interleave.
        // Nor while Shizuku is being started with root (ShizukuRootStart): it runs su itself.
        if (privilege.rootBootChangeInFlight() || ShizukuRootStart.busy() || !RUNNING.compareAndSet(false, true)) {
            done.accept(BUSY);
            return;
        }
        privilege.cancelRootBootChanges();
        Context app = context.getApplicationContext();
        // The opt-out is saved before the helper call, so a crash or a stuck call can't leave the boot script armed
        // or Root to be requested again automatically. The boot script stays off if Root is chosen again later (it
        // isn't reinstalled on a reconnect); the Pod page offers to turn it back on once Root is granted again.
        boolean startupWasOn = RootBootHelperSettings.enabled(app);
        RootBootHelperSettings.setEnabled(app, false);
        if (startupWasOn) RootBootHelperSettings.setStartupHint(app, true);
        AppPreferences.setRootPreviouslyGranted(app, false);
        privilege.turnOffRootForToolkit(result -> {
            android.util.Log.i("INAIRRootTurnOff", "Turn off Root for Toolkit: " + result);
            AppPreferences.setPrivilegeMode(app, AppPreferences.PrivilegeMode.SHIZUKU);
            privilege.disconnectAfterRootRemoval(DESTROY_WAIT_MS, () -> {
                try {
                    privilege.closeRootShell();
                } finally {
                    RUNNING.set(false);
                }
                done.accept(result);
            });
        });
    }
}
