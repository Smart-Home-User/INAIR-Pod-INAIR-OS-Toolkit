package app.inairos.toolkit;

import android.app.Instrumentation;
import android.app.ForegroundServiceStartNotAllowedException;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import java.util.Locale;

/** Emulator-only: synthetic boot flags, no auth keys, privileged helpers or sensor/input readers. */
public final class BootRecoveryInstrumentation extends Instrumentation {
    @Override public void onCreate(Bundle args) { super.onCreate(args); start(); }

    @Override public void onStart() {
        Bundle result = new Bundle();
        boolean allowed = false;
        int code = 0;
        try {
            String fingerprint = Build.FINGERPRINT.toLowerCase(Locale.ROOT);
            check(fingerprint.contains("sdk_gphone") || fingerprint.contains("generic"),
                    "Isolated Android emulator required before any writes");
            allowed = true;
            Context context = getTargetContext();
            for (AppPreferences.PrivilegeMode backend : new AppPreferences.PrivilegeMode[]{
                    AppPreferences.PrivilegeMode.SHIZUKU, AppPreferences.PrivilegeMode.ROOT}) {
                prepare(context, backend);
                int boot = BootRecoveryCoordinator.boot(context);
                check(boot >= 1, "A valid emulator boot ID is required");
                check(!BootRecoveryCoordinator.onProcessAvailable(context, false), "First entry is baseline only");
                check(!AppPreferences.isControllerRequested(context), "Installing cannot start controls");
                state(context).edit().putInt("seen_boot", boot - 1).putInt("handled_boot", boot - 1).commit();
                runOnMainSync(() -> check(BootRecoveryCoordinator.onProcessAvailable(context, false),
                        "Missed boot must restore selected backend"));
                waitForService(true);
                check(AppPreferences.getPrivilegeMode(context) == backend, "Selected backend must not change");
                check(AppPreferences.isControllerRequested(context), "Boot must record startup intent");
                check(BootRecoveryCoordinator.awaitingReadiness(context), "Restoration waits for a real readiness event");
                JobInfo retry = context.getSystemService(JobScheduler.class).getPendingJob(12201);
                check(retry != null && retry.isPersisted() && retry.getExtras().getInt("boot", -1) == boot,
                        "Retry is durable and tied to this boot");
                check(!ControlOverlayService.isInputReady(), "Missing privilege cannot be announced ready");
                check(BootRecoveryCoordinator.widgetAction(context, false, false)
                        == BootRestorePolicy.WidgetAction.WAIT, "Widgets wait for actual touch readiness");
                check(!BootRecoveryCoordinator.onProcessAvailable(context, true), "Repeated unlock must deduplicate");
                check(BootRecoveryCoordinator.claimWidgetAttempt(context), "First widget attempt");
                check(BootRecoveryCoordinator.claimWidgetAttempt(context), "Second widget attempt");
                check(BootRecoveryCoordinator.claimWidgetAttempt(context), "Third widget attempt");
                check(!BootRecoveryCoordinator.claimWidgetAttempt(context), "Attempts must be bounded across recreation");
                runOnMainSync(() -> ControlOverlayService.stopController(context));
                waitForService(false);
                check(!BootRecoveryCoordinator.onProcessAvailable(context, true), "Stop wins over late unlock");
                check(!AppPreferences.isControllerRequested(context), "Late boot event cannot undo Stop");
                check(!BootRecoveryCoordinator.awaitingReadiness(context), "Stop clears stale boot-wait state");
                check(BootRecoveryCoordinator.widgetAction(context, false, true)
                        == BootRestorePolicy.WidgetAction.NONE, "Late readiness cannot open after Stop");
                testRejectedEarlyStart(context, backend, false);
                testRejectedEarlyStart(context, backend, true);
            }
            prepare(context, AppPreferences.PrivilegeMode.SHIZUKU);
            AppPreferences.setStartOnBootEnabled(context, false);
            check(!BootRecoveryCoordinator.onProcessAvailable(context, true), "Disabled startup rejects boot");
            check(!AppPreferences.isControllerRequested(context), "Disabled startup leaves controls stopped");
            prepare(context, AppPreferences.PrivilegeMode.SHIZUKU);
            int boot = BootRecoveryCoordinator.boot(context);
            state(context).edit().putInt("widget_boot", boot).putInt("widget_attempts", 0).commit();
            AppPreferences.setControllerRequested(context, true);
            check(BootRecoveryCoordinator.widgetAction(context, true, true)
                    == BootRestorePolicy.WidgetAction.CANCEL, "External display cancels automatic widgets");
            BootRecoveryCoordinator.finishWidgetRestore(context, "synthetic external display");
            check(BootRecoveryCoordinator.widgetAction(context, false, true)
                    == BootRestorePolicy.WidgetAction.NONE, "Later disconnect cannot replay startup");
            state(context).edit().putInt("widget_boot", boot).commit();
            AppPreferences.setWidgetDeckEnabled(context, false);
            AppPreferences.setWidgetDeckEnabled(context, true);
            check(!BootRecoveryCoordinator.claimWidgetAttempt(context), "Disabling then enabling deck cannot replay boot opening");
            state(context).edit().putInt("widget_boot", boot).commit();
            BootRecoveryCoordinator.finishWidgetRestore(context, "synthetic visible surface");
            check(!BootRecoveryCoordinator.claimWidgetAttempt(context), "Close/reconnect cannot reopen visible-once widgets");
            testRootBootKick(context);
            testRootBootDefaults(context);
            testRootBootInstallRace(context);
            code = -1;
            result.putString("result", "PASS: both backends, receiver/root kick rejected-start retry, root defaults, saved Off and install race, backend gates, next-boot-only, bounded duplicates, preserved state, Stop, missed boot, readiness, disabled boot and once-only widgets");
        } catch (Throwable failure) {
            result.putString("result", "FAIL: " + failure);
        } finally {
            if (allowed) {
                try {
                    runOnMainSync(() -> ControlOverlayService.stopController(getTargetContext()));
                    waitForService(false);
                    AppPreferences.setStartOnBootEnabled(getTargetContext(), false);
                    state(getTargetContext()).edit().clear().commit();
                    RootBootHelperSettings.state(getTargetContext()).edit().clear().commit();
                } catch (Throwable cleanup) { code = 0; result.putString("result", "FAIL: cleanup " + cleanup); }
            }
        }
        finish(code, result);
    }

    private void testRootBootKick(Context context) {
        prepare(context, AppPreferences.PrivilegeMode.ROOT);
        int boot = BootRecoveryCoordinator.boot(context);
        AppPreferences.setRootPreviouslyGranted(context, true);
        check(RootBootHelperSettings.setEnabled(context, true), "Synthetic opt-in is saved");
        RejectEarlyStartContext starts = new RejectEarlyStartContext(context, true);
        state(context).edit().putInt("seen_boot", boot).putInt("handled_boot", boot)
                .putInt("restore_boot", boot).putInt("widget_boot", boot).putInt("widget_attempts", 1).commit();
        AppPreferences.setControllerRequested(context, true);
        runOnMainSync(() -> BootRecoveryCoordinator.onRootBootKick(starts));
        check(starts.requests == 0, "Enabling/updating during this boot cannot launch");
        RootBootHelperSettings.state(context).edit().putInt("installed_boot", boot - 1).commit();
        AppPreferences.setPrivilegeMode(context, AppPreferences.PrivilegeMode.SHIZUKU);
        runOnMainSync(() -> BootRecoveryCoordinator.onRootBootKick(starts));
        check(starts.requests == 0 && !RootBootHelperSettings.state(context).getBoolean("armed", true),
                "Other backend disarms script and root activity");
        AppPreferences.setPrivilegeMode(context, AppPreferences.PrivilegeMode.ROOT);
        AppPreferences.setRootPreviouslyGranted(context, false);
        runOnMainSync(() -> BootRecoveryCoordinator.onRootBootKick(starts));
        check(starts.requests == 0, "Root grant required");
        AppPreferences.setRootPreviouslyGranted(context, true);
        long grace = context.getSharedPreferences("shizuku_start_fallback", Context.MODE_PRIVATE)
                .getLong("restore_started_at", -1);
        runOnMainSync(() -> BootRecoveryCoordinator.onRootBootKick(starts));
        check(starts.requests == 1, "Activity may retry a rejected pending boot start once");
        check(state(context).getInt("widget_attempts", -1) == 1, "Root kick preserves widget budget");
        check(state(context).getInt("broadcast_start_boot", -1) == -1, "Root kick is not a fabricated broadcast");
        check(context.getSharedPreferences("shizuku_start_fallback", Context.MODE_PRIVATE)
                .getLong("restore_started_at", -2) == grace, "Root kick cannot renew Shizuku grace");
        runOnMainSync(() -> BootRecoveryCoordinator.onRootBootKick(starts));
        check(starts.requests == 1, "Repeated rejection stays bounded");
        AppPreferences.setControllerRequested(context, false);
        BootRecoveryCoordinator.stopped(context);
        runOnMainSync(() -> BootRecoveryCoordinator.onRootBootKick(starts));
        check(starts.requests == 1 && !AppPreferences.isControllerRequested(context), "Stop defeats root kick");
        AppPreferences.setControllerRequested(context, true);
        state(context).edit().remove("root_kick_boot").commit();
        runOnMainSync(() -> BootRecoveryCoordinator.onRootBootKick(starts));
        check(starts.requests == 1, "Manual Start after Stop cannot revive stale boot restore");
        AppPreferences.setStartOnBootEnabled(context, false);
        check(!RootBootHelperSettings.state(context).getBoolean("armed", true), "Startup off disarms script");
        check(RootBootHelperInstaller.status(context).equals("root_required"), "Ordinary UID cannot manage root files");
        check(RootBootHelperInstaller.configure(context, true).equals("root_required"), "Ordinary UID cannot install");
        RootBootHelperSettings.state(context).edit().clear().commit();
    }

    private void testRootBootDefaults(Context context) throws Exception {
        prepare(context, AppPreferences.PrivilegeMode.SHIZUKU);
        check(!RootBootHelperSettings.hasChoice(context), "Existing armed mirror is not an explicit choice");
        check(!RootBootHelperSettings.shouldMaintain(context), "Shizuku cannot install root default");
        AppPreferences.setPrivilegeMode(context, AppPreferences.PrivilegeMode.ROOT);
        check(!RootBootHelperSettings.shouldMaintain(context), "Root selection alone is insufficient");
        AppPreferences.setRootPreviouslyGranted(context, true);
        check(RootBootHelperSettings.shouldMaintain(context), "Granted root with boot enabled defaults on");
        check(!RootBootHelperSettings.armed(context), "Default cannot arm before successful installation");
        AppPreferences.setStartOnBootEnabled(context, false);
        check(!RootBootHelperSettings.shouldMaintain(context), "Startup off blocks default setup");
        AppPreferences.setStartOnBootEnabled(context, true);
        check(RootBootHelperSettings.rememberChoice(context), "Manual enable attempt records choice");
        check(RootBootHelperSettings.hasChoice(context) && !RootBootHelperSettings.shouldMaintain(context),
                "Failed manual enable cannot trigger a surprise automatic enable");
        check(RootBootHelperSettings.setEnabled(context, true), "Successful install arms next-boot recovery");
        int baseline = RootBootHelperSettings.state(context).getInt("installed_boot", -1);
        check(baseline == BootRecoveryCoordinator.boot(context), "First install establishes boot baseline");
        check(RootBootHelperSettings.setEnabled(context, true), "Updating enabled helper succeeds");
        check(RootBootHelperSettings.state(context).getInt("installed_boot", -1) == baseline,
                "Ordinary updates preserve next-boot baseline");
        AppPreferences.setPrivilegeMode(context, AppPreferences.PrivilegeMode.SHIZUKU);
        java.util.concurrent.CountDownLatch callback = new java.util.concurrent.CountDownLatch(1);
        String[] answer = {null};
        runOnMainSync(() -> PrivilegeBridge.get(context).configureRootBootHelper(false, status -> {
            answer[0] = status;
            callback.countDown();
        }));
        check(callback.await(3, java.util.concurrent.TimeUnit.SECONDS), "Off callback without root completes");
        check("disabled_local".equals(answer[0]), "Off needs no active root connection");
        check(RootBootHelperSettings.hasChoice(context) && !RootBootHelperSettings.enabled(context)
                && !RootBootHelperSettings.state(context).getBoolean("armed", true), "Off disarms immediately");
        AppPreferences.setPrivilegeMode(context, AppPreferences.PrivilegeMode.ROOT);
        check(!RootBootHelperSettings.shouldMaintain(context), "Returning to Root preserves explicit Off");
        check(!AppPreferences.isControllerRequested(context), "Boot settings do not start the controller now");
        RootBootHelperSettings.state(context).edit().clear().commit();
    }

    @SuppressWarnings("unchecked")
    private void testRootBootInstallRace(Context context) throws Exception {
        // Only an in-process fake Binder: no root request or /data/adb file writes.
        PrivilegeBridge bridge = PrivilegeBridge.get(context);
        java.lang.reflect.Field connectionField = PrivilegeBridge.class.getDeclaredField("connection");
        connectionField.setAccessible(true);
        RemoteConnection<IPrivilegedService, PrivilegeBridge.Backend> connection =
                (RemoteConnection<IPrivilegedService, PrivilegeBridge.Backend>) connectionField.get(bridge);
        java.util.concurrent.CountDownLatch entered = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.atomic.AtomicInteger installs = new java.util.concurrent.atomic.AtomicInteger();
        java.util.concurrent.atomic.AtomicInteger removes = new java.util.concurrent.atomic.AtomicInteger();
        android.os.Binder binder = new android.os.Binder();
        IPrivilegedService fake = (IPrivilegedService) java.lang.reflect.Proxy.newProxyInstance(
                IPrivilegedService.class.getClassLoader(), new Class<?>[]{IPrivilegedService.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("asBinder")) return binder;
                    if (method.getName().equals("getRemoteUid")) return 0;
                    if (method.getName().equals("getRootBootHelperStatus")) return "installed";
                    if (method.getName().equals("configureRootBootHelper")) {
                        if (Boolean.TRUE.equals(args[0])) {
                            installs.incrementAndGet();
                            entered.countDown();
                            check(release.await(4, java.util.concurrent.TimeUnit.SECONDS), "Fake install released");
                            return "installed";
                        }
                        removes.incrementAndGet();
                        return "removed";
                    }
                    if (method.getReturnType() == boolean.class) return false;
                    if (method.getReturnType() == int.class) return 0;
                    return null;
                });
        try {
            runOnMainSync(() -> {
                prepare(context, AppPreferences.PrivilegeMode.ROOT);
                AppPreferences.setRootPreviouslyGranted(context, true);
                connection.attach(fake, PrivilegeBridge.Backend.ROOT);
                PrivilegeBridge.bootHelperSettingsChanged();
            });
            check(entered.await(3, java.util.concurrent.TimeUnit.SECONDS), "Default install begins after root is ready");
            check(!RootBootHelperSettings.enabled(context), "In-flight installation cannot arm gate");
            java.util.concurrent.CountDownLatch off = new java.util.concurrent.CountDownLatch(1);
            String[] answer = {null};
            runOnMainSync(() -> bridge.configureRootBootHelper(false, status -> {
                answer[0] = status;
                off.countDown();
            }));
            check(!RootBootHelperSettings.enabled(context) && RootBootHelperSettings.hasChoice(context),
                    "Off is saved before waiting for in-flight install");
            release.countDown();
            check(off.await(3, java.util.concurrent.TimeUnit.SECONDS), "Queued owned removal completes");
            check("removed".equals(answer[0]) && installs.get() == 1 && removes.get() == 1,
                    "Setup and removal are serialized and bounded");
            check(!RootBootHelperSettings.enabled(context)
                    && !RootBootHelperSettings.state(context).getBoolean("armed", true),
                    "Late automatic completion cannot undo Off");
            java.util.concurrent.CountDownLatch queried = new java.util.concurrent.CountDownLatch(1);
            runOnMainSync(() -> {
                connection.attach(fake, PrivilegeBridge.Backend.ROOT);
                PrivilegeBridge.bootHelperSettingsChanged();
            });
            // Queue behind the settings callback, then use the same executor as a barrier.
            runOnMainSync(() -> bridge.rootBootHelperStatus(status -> queried.countDown()));
            check(queried.await(3, java.util.concurrent.TimeUnit.SECONDS), "Reconnected status query completes");
            check(installs.get() == 1 && !RootBootHelperSettings.shouldMaintain(context),
                    "Reconnect cannot reinstall after explicit Off");
            runOnMainSync(() -> {
                prepare(context, AppPreferences.PrivilegeMode.ROOT);
                AppPreferences.setRootPreviouslyGranted(context, true);
                connection.attach(fake, PrivilegeBridge.Backend.ROOT);
                PrivilegeBridge.bootHelperSettingsChanged();
            });
            long deadline = SystemClock.elapsedRealtime() + 3000;
            while (!RootBootHelperSettings.enabled(context) && SystemClock.elapsedRealtime() < deadline) {
                SystemClock.sleep(20);
            }
            check(RootBootHelperSettings.enabled(context) && RootBootHelperSettings.hasChoice(context)
                    && installs.get() == 2, "Successful default setup persists enabled setting");
            check(RootBootHelperSettings.state(context).getInt("installed_boot", -1)
                    == BootRecoveryCoordinator.boot(context), "Automatic setup is next-boot-only");
            check(!AppPreferences.isControllerRequested(context), "Maintaining boot helper never starts controls now");
        } finally {
            release.countDown();
            runOnMainSync(() -> connection.detach());
            RootBootHelperSettings.setEnabled(context, false);
        }
    }

    private static SharedPreferences state(Context context) {
        return context.createDeviceProtectedStorageContext().getSharedPreferences("boot_recovery_state", Context.MODE_PRIVATE);
    }

    private void testRejectedEarlyStart(Context context, AppPreferences.PrivilegeMode backend,
            boolean rejectReceiverToo) {
        prepare(context, backend);
        int boot = BootRecoveryCoordinator.boot(context);
        state(context).edit().putInt("seen_boot", boot - 1).putInt("handled_boot", boot - 1).commit();
        RejectEarlyStartContext starts = new RejectEarlyStartContext(context, rejectReceiverToo);
        runOnMainSync(() -> check(BootRecoveryCoordinator.onProcessAvailable(starts, false),
                "Early restoration still records intent when Android rejects its FGS"));
        check(starts.requests == 1 && !ControlOverlayService.isRunning(), "First rejected request cannot announce startup");
        check(BootRecoveryCoordinator.awaitingReadiness(context), "Early rejection retains pending restoration");
        state(context).edit().putInt("widget_attempts", 1).commit();
        long graceAt = context.getSharedPreferences("shizuku_start_fallback", Context.MODE_PRIVATE)
                .getLong("restore_started_at", -1L);
        runOnMainSync(() -> new BootReceiver().onReceive(starts, new Intent(Intent.ACTION_BOOT_COMPLETED)));
        check(starts.requests == 2, "Real boot receiver must retry after pre-receiver rejection");
        if (!rejectReceiverToo) waitForService(true);
        check(AppPreferences.getPrivilegeMode(context) == backend, "Retry cannot change selected backend");
        check(state(context).getInt("widget_attempts", -1) == 1, "Retry cannot reset widget attempts");
        check(context.getSharedPreferences("shizuku_start_fallback", Context.MODE_PRIVATE)
                .getLong("restore_started_at", -2L) == graceAt, "Retry cannot renew Shizuku grace");
        runOnMainSync(() -> {
            new BootReceiver().onReceive(starts, new Intent(Intent.ACTION_BOOT_COMPLETED));
            new BootReceiver().onReceive(starts, new Intent(Intent.ACTION_USER_UNLOCKED));
        });
        check(starts.requests == 2, "Duplicates cannot retry again, even when the second start was rejected");
        JobInfo retry = context.getSystemService(JobScheduler.class).getPendingJob(12201);
        check(retry != null && retry.getExtras().getInt("attempt", -1) == 0,
                "Receiver retry preserves the already scheduled budget");
        if (!rejectReceiverToo) {
            runOnMainSync(() -> ControlOverlayService.stopController(context));
            waitForService(false);
        } else {
            AppPreferences.setControllerRequested(context, false);
            BootRecoveryCoordinator.stopped(context);
            BootRecoveryJob.cancel(context);
        }
        runOnMainSync(() -> new BootReceiver().onReceive(starts, new Intent(Intent.ACTION_BOOT_COMPLETED)));
        check(starts.requests == 2 && !AppPreferences.isControllerRequested(context), "Stop defeats late boot receiver retry");
    }

    private static final class RejectEarlyStartContext extends ContextWrapper {
        private final boolean rejectReceiverToo;
        int requests;

        RejectEarlyStartContext(Context base, boolean rejectReceiverToo) {
            super(base);
            this.rejectReceiverToo = rejectReceiverToo;
        }

        @Override public ComponentName startForegroundService(Intent intent) {
            ++requests;
            if (requests == 1 || rejectReceiverToo) {
                throw new ForegroundServiceStartNotAllowedException("Synthetic early/receiver startup rejection");
            }
            return super.startForegroundService(intent);
        }
    }

    private void prepare(Context context, AppPreferences.PrivilegeMode backend) {
        RootBootHelperSettings.state(context).edit().clear().commit();
        AppPreferences.setControllerRequested(context, false);
        AppPreferences.setControllerState(context, AppPreferences.ControllerState.STOPPED);
        AppPreferences.setStartOnBootEnabled(context, true);
        AppPreferences.setWidgetDeckEnabled(context, true);
        AppPreferences.setRootPreviouslyGranted(context, false);
        AppPreferences.setPrivilegeMode(context, backend);
        state(context).edit().clear().commit();
    }

    private void waitForService(boolean running) {
        long end = SystemClock.elapsedRealtime() + 6000L;
        while (ControlOverlayService.isRunning() != running && SystemClock.elapsedRealtime() < end) {
            SystemClock.sleep(50L);
        }
        check(ControlOverlayService.isRunning() == running, "Service lifecycle confirmation timed out");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
