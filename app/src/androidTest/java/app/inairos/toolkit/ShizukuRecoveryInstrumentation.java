package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Locale;
import rikka.shizuku.Shizuku;

/**
 * Emulator-only integration test. Requires the counter-only fake Shizuku APK in
 * build/shizuku-recovery-fixture, never a real Shizuku installation or live Pod.
 * Build with -PtestRunner=app.inairos.toolkit.ShizukuRecoveryInstrumentation.
 * The fake app does not publish a Binder; the already-running case is policy-only.
 */
public final class ShizukuRecoveryInstrumentation extends Instrumentation {
    private static final String FIXTURE_PACKAGE = "moe.shizuku.privileged.api";
    private static final String FIXTURE_LABEL = "INAIR Shizuku Recovery Test Fixture";
    private static final String FIXTURE_MARKER = "counter-only-v1";
    private static final Uri COUNTERS = Uri.parse(
            "content://moe.shizuku.privileged.api.inair.recovery.fixture");
    private static final Runnable NO_REFRESH = () -> { };
    private MainActivity activity;
    private boolean syntheticKeyWritten;
    private String phase = "setup";

    @Override public void onCreate(Bundle args) { super.onCreate(args); start(); }

    @Override public void onStart() {
        Bundle result = new Bundle();
        int resultCode = 0;
        try {
            guardBeforeWrites();
            prepareEmulator();
            test("passive helper handoff", this::testPassiveHelperHandoff);
            test("owned helper connection recovery", () -> ShizukuHelperConnectorFixture.run(this));
            test("scoped return fallback", this::testScopedReturnFallback);
            test("already running", this::testAlreadyRunningPolicy);
            test("late Binder standby recovery", this::testLateBinderStandbyRecovery);
            test("one-tap Stop", this::testOneTapStop);
            test("interrupted startup feedback", this::testInterruptedStartupFeedback);
            test("Start opens Shizuku first, then its deadline", this::testBackgroundFirstAndTimeout);
            test("quiet Stop and Restart", this::testQuietStopAndRestart);
            test("unconfirmed Restart", this::testUnconfirmedRestart);
            test("cancellation", this::testEarlyCancellation);
            test("existing-window return", this::testReturnToExistingWindow);
            test("slow helper return wait", this::testSlowHelperReturnWait);
            test("explicit Open ownership", this::testExplicitOpenOwnership);
            test("background status", this::testBackgroundStatusMarkers);
            check(!ControlOverlayService.isRunning(), "Controller unexpectedly started");
            check(!AppPreferences.isControllerRequested(getTargetContext()),
                    "Controller became requested");
            check(!Shizuku.pingBinder(), "A real Shizuku Binder appeared");
            result.putString("result", "PASS: background-first Start/Stop; quick UI opening without early Start retry; "
                    + "real deadlines; simulated Stop confirmation gates Restart; cancel/key/destroy "
                    + "guards; same-instance/task normal-launch return after simulated success; "
                    + "multi-resume visibility guard; slow-helper wait; explicit Open stays open; "
                    + "cancelled/stale return fallback guards for both backends; helper guards; "
                    + "read-only interrupted-start feedback and cancellation; one-tap Stop; "
                    + "simulated late authorized Binder recovery without starting controller or changing backend");
            resultCode = -1;
        } catch (Throwable failure) {
            // Only our assertion labels are printed. Never dump an Intent or preferences.
            result.putString("result", failure instanceof AssertionError
                    ? "FAIL in " + phase + ": " + failure.getMessage()
                    : "FAIL in " + phase + ": " + failure.getClass().getSimpleName());
        } finally {
            try {
                finishActivity();
                if (syntheticKeyWritten) {
                    check(AppPreferences.setShizukuAutomationAuthKey(getTargetContext(), ""),
                            "Could not clear synthetic key");
                }
            } catch (Throwable cleanupFailure) {
                resultCode = 0;
                result.putString("result", "FAIL: emulator test cleanup failed");
            }
        }
        finish(resultCode, result);
    }

    private void test(String name, MainOperation operation) throws Exception {
        phase = name;
        Bundle progress = new Bundle();
        progress.putString("test", name);
        sendStatus(1, progress);
        operation.run();
    }

    private void guardBeforeWrites() throws Exception {
        String fingerprint = Build.FINGERPRINT.toLowerCase(Locale.ROOT);
        boolean emulator = fingerprint.contains("generic") || fingerprint.contains("sdk_gphone");
        try {
            Class<?> properties = Class.forName("android.os.SystemProperties");
            emulator |= "1".equals(properties.getMethod("get", String.class)
                    .invoke(null, "ro.kernel.qemu"));
        } catch (ReflectiveOperationException ignored) { }
        check(emulator, "Refusing to run: an isolated Android emulator is required");
        PackageManager packages = getTargetContext().getPackageManager();
        ApplicationInfo fixture = packages.getApplicationInfo(
                FIXTURE_PACKAGE, PackageManager.GET_META_DATA);
        check((fixture.flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0,
                "Refusing to run against a non-test Shizuku package");
        check(FIXTURE_LABEL.contentEquals(packages.getApplicationLabel(fixture)),
                "Fake Shizuku fixture label does not match");
        check(fixture.metaData != null && FIXTURE_MARKER.equals(
                fixture.metaData.getString("inair.recovery.fixture")),
                "Fake Shizuku fixture metadata does not match");
        check(FIXTURE_MARKER.equals(counters("snapshot").getString("fixture")),
                "Fake Shizuku fixture handshake does not match");
        check(!Shizuku.pingBinder(), "Refusing to run with a live Shizuku Binder");
        check(!ControlOverlayService.isRunning(), "Use an emulator with controller stopped");
        SharedPreferences prefs = getTargetContext().getSharedPreferences(
                "inair_os_toolkit", Context.MODE_PRIVATE);
        // Do not read, migrate, replace, export or log any previously saved auth value.
        check(!prefs.contains(AutomationKeyStorage.LEGACY)
                        && !prefs.contains(AutomationKeyStorage.ENCRYPTED),
                "Use an emulator with no saved Shizuku automation key");
    }

    private void prepareEmulator() {
        Context context = getTargetContext();
        // A fresh isolated profile otherwise opens Android's notification dialog
        // over the first MainActivity and invalidates the focused-window fixture.
        if(Build.VERSION.SDK_INT>=33)getUiAutomation().grantRuntimePermission(
                context.getPackageName(),android.Manifest.permission.POST_NOTIFICATIONS);
        // Android's fresh-profile immersive-mode coach owns window focus too.
        // This method runs only after the isolated-emulator/fake-Manager guards.
        getUiAutomation().adoptShellPermissionIdentity(android.Manifest.permission.WRITE_SECURE_SETTINGS);
        try {
            check(android.provider.Settings.Secure.putString(context.getContentResolver(),
                    "immersive_mode_confirmations","confirmed"),"Emulator fullscreen coach setup failed");
        } finally {getUiAutomation().dropShellPermissionIdentity();}
        AppPreferences.setControllerState(context, AppPreferences.ControllerState.STOPPED);
        AppPreferences.setControllerRequested(context, false);
        AppPreferences.setStartOnBootEnabled(context, false);
        AppPreferences.setPrivilegeMode(context, AppPreferences.PrivilegeMode.SHIZUKU);
        syntheticKeyWritten = AppPreferences.setShizukuAutomationAuthKey(
                context, "emulator-only-recovery-fixture-not-a-real-key");
        check(syntheticKeyWritten, "Could not store the synthetic emulator key");
    }

    private void testAlreadyRunningPolicy() {
        ShizukuOpenRetrySession policy = new ShizukuOpenRetrySession();
        int ticket = policy.begin(0L);
        check(policy.next(ticket, 0L, true, true)
                        == ShizukuOpenRetrySession.Decision.CONNECTED,
                "Already-running policy did not finish immediately");
        check(policy.next(ticket, 30_000L, false, true)
                        == ShizukuOpenRetrySession.Decision.STALE,
                "Already-running policy permitted a later START");
    }

    private void testBackgroundFirstAndTimeout() throws Exception {
        launchActivity();
        counters("reset");
        long beganAt = SystemClock.elapsedRealtime();
        onMain(() -> { lifecycleAction("START"); lifecycleAction("START"); });
        // Start asks in the background first and opens Shizuku after 5 s without a server.
        await(() -> counters("snapshot").getInt("starts") == 1, 3_000L, "Background START missing");
        await(() -> counters("snapshot").getInt("launches") == 1, 8_000L, "Shizuku did not open after 5 s");
        check(SystemClock.elapsedRealtime() - beganAt >= ShizukuOpenRetrySession.MANAGER_OPEN_DELAY_MS,
                "Shizuku opened before the background request had 5 s");
        check(inFlight(), "Dispatch mistaken for success");
        SystemClock.sleep(2_500L);
        checkCounts(counters("snapshot"), 1, 1, 0);
        await(() -> !inFlight(), 40_000L, "Start did not reach its deadline");
        check(SystemClock.elapsedRealtime() - beganAt >= ShizukuOpenRetrySession.TIMEOUT_MS,
                "Deadline ended early");
        onMain(() -> {
            check(ShizukuControlStatus.isStartupUnconfirmed((String) readField("shizukuLifecycleFailure")),
                    "Start timeout status missing");
            check(!(Boolean) readField("activityResumed"), "Failure returned away from Shizuku");
            check(readField("shizukuLifecyclePoll") == null && readField("shizukuReturnPoll") == null,
                    "Failure left callbacks running");
        });
        checkCounts(counters("snapshot"), 1, 1, 0);
        finishActivity();
    }

    private void testInterruptedStartupFeedback() throws Exception {
        launchActivity();
        counters("reset");
        final int[] refreshes = {0};
        onMain(() -> {
            lifecycleAction("START");
            ShizukuStartupConnection feedback = (ShizukuStartupConnection) readField("shizukuStartupConnection");
            // Simulated observations only: do not write the emulator's debugging settings.
            feedback.begin(1);
            check(feedback.observe(0), "Simulated disconnect not observed");
            Runnable refresh = () -> refreshes[0]++;
            invoke("updateShizukuStartupFeedback", new Class<?>[]{String.class, Runnable.class}, "waiting", refresh);
            check(ShizukuControlStatus.START_INTERRUPTED_WAIT.equals(readField("shizukuLifecycleMessage")),
                    "Interrupted startup feedback not published");
            invoke("updateShizukuStartupFeedback", new Class<?>[]{String.class, Runnable.class}, "waiting", refresh);
            check(refreshes[0] == 1, "Unchanged feedback repeatedly refreshed controls");
            feedback.observe(-1);
            invoke("updateShizukuStartupFeedback", new Class<?>[]{String.class, Runnable.class}, "unknown", refresh);
            check("unknown".equals(readField("shizukuLifecycleMessage")), "Unknown observation claimed debugging off");
            invoke("cancelShizukuLifecycleAction", new Class<?>[0]);
            check(!feedback.wasInterrupted() && !feedback.wirelessOff(), "Cancelled Start retained feedback");
            check(readField("shizukuLifecyclePoll") == null, "Cancelled feedback retained polling");
        });
        SystemClock.sleep(1_000L);
        checkCounts(counters("snapshot"), 0, 0, 0);
        finishActivity();
    }

    private void testLateBinderStandbyRecovery() throws Exception {
        launchActivity();
        counters("reset");
        onMain(() -> {
            PrivilegeBridge bridge = (PrivilegeBridge) readField("privilege");
            Field field = PrivilegeBridge.class.getDeclaredField("shizukuReconnectWindow");
            field.setAccessible(true);
            ShizukuReconnectWindow window = (ShizukuReconnectWindow) field.get(bridge);
            Method arrived = PrivilegeBridge.class.getDeclaredMethod("handleShizukuServerAvailable", boolean.class, boolean.class);
            arrived.setAccessible(true);
            bridge.cancelAutomaticRecovery();
            arrived.invoke(bridge, false, false);
            check(window.remainingMs(SystemClock.elapsedRealtime()) == 0L, "Absent Binder reopened recovery");
            arrived.invoke(bridge, true, false);
            check(window.remainingMs(SystemClock.elapsedRealtime()) == 0L, "Unapproved Binder reopened recovery");
            AppPreferences.setPrivilegeMode(getTargetContext(), AppPreferences.PrivilegeMode.ROOT);
            arrived.invoke(bridge, true, true);
            check(window.remainingMs(SystemClock.elapsedRealtime()) == 0L, "Shizuku event changed Root recovery");
            check(AppPreferences.getPrivilegeMode(getTargetContext()) == AppPreferences.PrivilegeMode.ROOT,
                    "Late Binder switched the selected backend");
            AppPreferences.setPrivilegeMode(getTargetContext(), AppPreferences.PrivilegeMode.SHIZUKU);
            // Simulated observations only; the fixture still publishes no real Binder.
            arrived.invoke(bridge, true, true);
            check(window.remainingMs(SystemClock.elapsedRealtime()) > 0L, "Late authorized Binder didn't reopen bounded recovery");
            check(!AppPreferences.isControllerRequested(getTargetContext()), "Standby reconnect requested controller");
            check(AppPreferences.getControllerState(getTargetContext()) == AppPreferences.ControllerState.STOPPED,
                    "Standby reconnect changed stopped state");
            bridge.cancelAutomaticRecovery();
            check(window.remainingMs(SystemClock.elapsedRealtime()) == 0L, "Cancel failed to disarm late recovery");
        });
        SystemClock.sleep(1_000L);
        checkCounts(counters("snapshot"), 0, 0, 0);
        check(!ControlOverlayService.isRunning(), "Late server event started input controller");
        finishActivity();
    }

    private void testOneTapStop() throws Exception {
        launchActivity();
        counters("reset");
        onMain(() -> {
            invoke("showShizukuControls", new Class<?>[0]);
            android.app.AlertDialog dialog = (android.app.AlertDialog) readField("shizukuControlDialog");
            android.widget.Button button = findButton(dialog.getWindow().getDecorView(), "Stop Shizuku");
            check(button != null, "Stop control missing");
            // The fixture has no Binder, so enable only the UI path under test.
            button.setEnabled(true);
            button.performClick();
        });
        await(() -> counters("snapshot").getInt("stops") == 1, 3_000L,
                "Stop still required an extra confirmation");
        checkCounts(counters("snapshot"), 0, 0, 1);
        finishActivity();
    }

    private static android.widget.Button findButton(android.view.View view, String label) {
        if (view instanceof android.widget.Button button && label.contentEquals(button.getText())) return button;
        if (view instanceof android.view.ViewGroup group) {
            for (int index = 0; index < group.getChildCount(); index++) {
                android.widget.Button found = findButton(group.getChildAt(index), label);
                if (found != null) return found;
            }
        }
        return null;
    }

    private void testQuietStopAndRestart() throws Exception {
        for (String name : new String[]{"STOP", "RESTART"}) {
            launchActivity();
            counters("reset");
            onMain(() -> {
                lifecycleAction(name);
                // The counter-only fixture has no Binder. Feed the policy's prior live observation
                // directly; this is not actual service/receiver confirmation.
                Object policy = readField("shizukuStopRetry");
                Field observed = ShizukuStopSession.class.getDeclaredField("observedRunning");
                observed.setAccessible(true);
                observed.set(policy, true);
                lifecycleAction(name);
            });
            await(() -> counters("snapshot").getInt("stops") == 1, 3_000L, "Background STOP missing");
            if (name.equals("STOP")) {
                await(() -> !inFlight(), 3_000L, "Observed STOP did not finish");
                checkCounts(counters("snapshot"), 0, 0, 1);
            } else {
                await(() -> counters("snapshot").getInt("starts") == 1, 5_000L,
                        "Restart did not advance after Stop confirmation");
                checkCounts(counters("snapshot"), 1, 1, 0);  // Restart's Start asks in the background first
                check(inFlight(), "Restart Start confirmed without Binder");
            }
            finishActivity();
        }
    }

    private void testUnconfirmedRestart() throws Exception {
        launchActivity();
        counters("reset");
        onMain(() -> lifecycleAction("RESTART"));
        await(() -> counters("snapshot").getInt("stops") == 1, 3_000L, "Restart Stop missing");
        await(() -> !inFlight(), 50_000L, "Unconfirmed Stop did not time out");
        checkCounts(counters("snapshot"), 1, 0, 1);
        onMain(() -> check(ShizukuControlStatus.STOP_NOT_CONFIRMED.equals(readField("shizukuLifecycleFailure")),
                "Unconfirmed Stop permitted Restart"));
        finishActivity();
    }

    private void testEarlyCancellation() throws Exception {
        for (String name : new String[]{"START", "STOP", "RESTART"}) {
            launchActivity();
            counters("reset");
            onMain(() -> {
                lifecycleAction(name);
                int stale = (Integer) readField("shizukuLifecycleGeneration");
                invoke("cancelShizukuLifecycleAction", new Class<?>[0]);
                invoke("finishShizukuStartAction", new Class<?>[]{int.class, String.class, Runnable.class},
                        stale, "Shizuku started", (Runnable) () -> { throw new AssertionError("Stale completion"); });
            });
            SystemClock.sleep(700L);
            check(!inFlight(), "Cancellation left active operation");
            checkCounts(counters("snapshot"), 0, 0, 0);
            finishActivity();
        }
        launchActivity();
        counters("reset");
        onMain(() -> {
            lifecycleAction("START");
            check(AppPreferences.setShizukuAutomationAuthKey(getTargetContext(), ""), "Synthetic key removal failed");
        });
        await(() -> !inFlight(), 3_000L, "Key removal did not cancel dispatch");
        checkCounts(counters("snapshot"), 0, 0, 0);
        check(AppPreferences.setShizukuAutomationAuthKey(getTargetContext(),
                "emulator-only-recovery-fixture-not-a-real-key"), "Synthetic key restoration failed");
        finishActivity();
        launchActivity();
        counters("reset");
        MainActivity destroyed = activity;
        onMain(() -> { lifecycleAction("START"); activity.finish(); });
        await(destroyed::isDestroyed, 5_000L, "Activity not destroyed");
        SystemClock.sleep(700L);
        // Finishing Toolkit naturally resumes the old fixture window below it.
        // That is not a new automation launch; no pending request may be dispatched.
        Bundle afterDestroy = counters("snapshot");
        check(afterDestroy.getInt("starts") == 0 && afterDestroy.getInt("stops") == 0,
                "Destroyed Activity dispatched automation");
        activity = null;
    }

    private void testReturnToExistingWindow() throws Exception {
        launchActivity();
        counters("reset");
        int task = activity.getTaskId();
        onMain(() -> {
            invoke("showShizukuControls", new Class<?>[0]);
            lifecycleAction("STOP");
        });
        await(() -> counters("snapshot").getInt("launches") == 1, 35_000L,
                "Return test did not reach the real foreground fallback");
        await(() -> !resumed(), 5_000L, "Fixture did not foreground");
        MainActivity original = activity;
        onMain(() -> {
            Method builder = MainActivity.class.getDeclaredMethod("shizukuReturnIntent");
            builder.setAccessible(true);
            Intent launch = (Intent) builder.invoke(activity);
            check(Intent.ACTION_MAIN.equals(launch.getAction())
                            && launch.hasCategory(Intent.CATEGORY_LAUNCHER)
                            && launch.getComponent() != null
                            && MainActivity.class.getName().equals(launch.getComponent().getClassName()),
                    "Return must use the normal explicit Toolkit launcher route");
            check(launch.getExtras() == null && launch.getData() == null
                            && (launch.getFlags() & (Intent.FLAG_ACTIVITY_CLEAR_TASK
                                | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_MULTIPLE_TASK)) == 0,
                    "Return must not clear/create tasks or accept command extras");
            // Emulate multi-resume: resumed alone must not cancel a hidden-window return.
            Field resumed = MainActivity.class.getDeclaredField("activityResumed");
            resumed.setAccessible(true);
            resumed.set(activity, true);
            invoke("finishShizukuLifecycleAction",
                    new Class<?>[]{int.class, boolean.class, String.class, Runnable.class},
                    (Integer) readField("shizukuLifecycleGeneration"), true, "Simulated confirmed Stop", NO_REFRESH);
        });
        await(this::toolkitForeground, 8_000L, "Existing Toolkit window did not gain focus");
        await(() -> readField("shizukuReturnPoll") == null, 5_000L, "Return verification did not finish");
        onMain(() -> {
            check(activity == original && !original.isDestroyed(), "Return recreated MainActivity");
            check(task == activity.getTaskId(), "Return created a different task");
            check(((android.app.AlertDialog) readField("shizukuControlDialog")).isShowing(),
                    "Controls popup lost on return");
            check(readField("shizukuReturnPoll") == null, "Return left polling loop");
        });
        finishActivity();
    }

    private void testExplicitOpenOwnership() throws Exception {
        launchActivity();
        onMain(() -> {
            lifecycleAction("STOP");
            ((ShizukuReturnSession) readField("shizukuReturn")).cancel(); // Explicit Open's ownership reset.
            invoke("openShizukuForLifecycle", new Class<?>[]{int.class, Runnable.class, String.class},
                    (Integer) readField("shizukuLifecycleGeneration"), NO_REFRESH, "Stop");
        });
        await(() -> !resumed(), 5_000L, "Explicit Open fixture did not foreground");
        onMain(() -> invoke("finishShizukuLifecycleAction",
                new Class<?>[]{int.class, boolean.class, String.class, Runnable.class},
                (Integer) readField("shizukuLifecycleGeneration"), true, "Simulated confirmed Stop", NO_REFRESH));
        SystemClock.sleep(1_500L);
        check(!resumed(), "Explicit Open automatically returned");
        finishActivity();
    }

    private void testSlowHelperReturnWait() throws Exception {
        launchActivity();
        int task = activity.getTaskId();
        onMain(() -> {
            lifecycleAction("STOP");
            invoke("openShizukuForLifecycle", new Class<?>[]{int.class, Runnable.class, String.class},
                    (Integer) readField("shizukuLifecycleGeneration"), NO_REFRESH, "Stop");
        });
        await(() -> !resumed(), 5_000L, "Slow-helper fixture did not foreground");
        onMain(() -> invoke("finishShizukuLifecycleAction",
                new Class<?>[]{int.class, boolean.class, String.class, Runnable.class, boolean.class},
                (Integer) readField("shizukuLifecycleGeneration"), true,
                "Simulated success with helper pending", NO_REFRESH, true));
        SystemClock.sleep(6_000L);
        onMain(() -> {
            check(!(Boolean) readField("activityResumed"), "Returned before helper confirmation");
            check(task == activity.getTaskId(), "Slow-helper wait changed the original task");
            check(readField("shizukuReturnPoll") != null, "Slow-helper return gave up after five seconds");
            invoke("cancelShizukuReturnPoll", new Class<?>[0]);
            check(readField("shizukuReturnPoll") == null, "Explicit return cancellation left a callback");
        });
        finishActivity();
    }

    private boolean resumed() throws Exception {
        boolean[] value = new boolean[1];
        onMain(() -> value[0] = (Boolean) readField("activityResumed"));
        return value[0];
    }

    private boolean toolkitForeground() throws Exception {
        boolean[] value = new boolean[1];
        onMain(() -> {
            Method probe = MainActivity.class.getDeclaredMethod("isToolkitWindowInForeground");
            probe.setAccessible(true);
            value[0] = (Boolean) probe.invoke(activity);
        });
        return value[0];
    }

    private void testBackgroundStatusMarkers() throws Exception {
        // Never request the actual controller just to exercise startup-status preferences.
        Context context = new android.content.ContextWrapper(getTargetContext()) {
            @Override public SharedPreferences getSharedPreferences(String name, int mode) {
                return getBaseContext().getSharedPreferences("status_test_" + name, mode);
            }
        };
        counters("reset");
        try {
            check(AppPreferences.setShizukuAutomationAuthKey(context,
                    "emulator-only-recovery-fixture-not-a-real-key"),
                    "Could not save the isolated synthetic key");
            AppPreferences.setControllerRequested(context, true);
            ShizukuStartFallback.allowExplicitStart(context);
            ShizukuStartFallback.tryStart(context, false);
            ShizukuStartFallback.tryStart(context, false);
            await(() -> counters("snapshot").getInt("starts") == 1, 8_000L,
                    "Background request did not reach the fixture");
            checkCounts(counters("snapshot"), 0, 1, 0);
            check(ShizukuControlStatus.START_SENT.equals(ShizukuStartFallback.status(context)),
                    "Background dispatch was not shown as waiting for a connection");
            // Simulate only the production callback's confirmed-Binder observation.
            ShizukuStartFallback.confirmRunning(context);
            check(ShizukuStartFallback.status(context).isEmpty(),
                    "Confirmed connection left an obsolete startup message");
            ShizukuStartFallback.tryStart(context, false);
            checkCounts(counters("snapshot"), 0, 1, 0);
            check(ShizukuStartFallback.status(context).isEmpty(),
                    "Later connection loss resurrected an old startup message");
            ShizukuStartFallback.allowExplicitStart(context);
            ShizukuStartFallback.tryStart(context, false);
            await(() -> counters("snapshot").getInt("starts") == 2, 8_000L,
                    "New explicit request did not retain its own single attempt");
            check(ShizukuControlStatus.START_SENT.equals(ShizukuStartFallback.status(context)),
                    "Previous success concealed a new startup request");
        } finally {
            AppPreferences.setControllerRequested(context, false);
            ShizukuStartFallback.allowExplicitStart(context);
            check(AppPreferences.setShizukuAutomationAuthKey(context, ""),
                    "Could not clear the isolated synthetic key");
            context.getSharedPreferences("inair_os_toolkit", Context.MODE_PRIVATE).edit().clear().commit();
            context.getSharedPreferences("shizuku_start_fallback", Context.MODE_PRIVATE).edit().clear().commit();
        }
    }

    private void testPassiveHelperHandoff() throws Exception {
        // A null-context helper cannot inspect/retire processes or open raw input.
        // Verify construction and a dead callback do not authorize a handoff.
        onMain(() -> {
            PrivilegedUserService helper = new PrivilegedUserService();
            check("unavailable".equals(helper.returnToToolkitWindow(42)),
                    "A helper without a package context allowed a window launch");
            Field ready = PrivilegedUserService.class.getDeclaredField("helperHandoffComplete");
            ready.setAccessible(true);
            check(!(Boolean) ready.get(helper), "Constructor authorized helper retirement");
            helper.setGestureEventCallback(null);
            check(!(Boolean) ready.get(helper), "Null callback authorized helper retirement");
            android.os.IBinder dead = (android.os.IBinder) java.lang.reflect.Proxy.newProxyInstance(
                    getClass().getClassLoader(), new Class<?>[] {android.os.IBinder.class},
                    (proxy, method, arguments) -> {
                        if ("pingBinder".equals(method.getName())) return true;
                        if ("linkToDeath".equals(method.getName())) throw new android.os.RemoteException();
                        return null;
                    });
            IGestureEventCallback failed = callbackFor(dead);
            boolean rejected = false;
            try { helper.setGestureEventCallback(failed); }
            catch (IllegalStateException expected) { rejected = true; }
            check(rejected && !(Boolean) ready.get(helper), "Dead callback authorized retirement");
            IGestureEventCallback live = callbackFor(new android.os.Binder());
            helper.setGestureEventCallback(live);
            check((Boolean) ready.get(helper), "Live callback did not authorize handoff");
            helper.setGestureEventCallback(live);
            check((Boolean) ready.get(helper), "Repeated attachment lost handoff state");
            helper.setGestureEventCallback(null);
        });
    }

    private IGestureEventCallback callbackFor(android.os.IBinder binder) {
        return (IGestureEventCallback) java.lang.reflect.Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[] {IGestureEventCallback.class},
                (proxy, method, arguments) -> {
                    if ("asBinder".equals(method.getName())) return binder;
                    if ("getShizukuAuthorizationState".equals(method.getName())) return 1;
                    return null;
                });
    }

    @SuppressWarnings("unchecked")
    private void testScopedReturnFallback() throws Exception {
        launchActivity();
        PrivilegeBridge bridge = (PrivilegeBridge) readField("privilege");
        Field field = PrivilegeBridge.class.getDeclaredField("connection");
        field.setAccessible(true);
        RemoteConnection<IPrivilegedService, PrivilegeBridge.Backend> connection =
                (RemoteConnection<IPrivilegedService, PrivilegeBridge.Backend>) field.get(bridge);
        check(connection.snapshot() == null, "Return fixture requires no real helper");
        java.util.concurrent.atomic.AtomicInteger calls = new java.util.concurrent.atomic.AtomicInteger();
        IPrivilegedService fixture = (IPrivilegedService) java.lang.reflect.Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[]{IPrivilegedService.class},
                (proxy, method, arguments) -> {
                    if ("returnToToolkitWindow".equals(method.getName())) {
                        check(((Integer) arguments[0]) == 42, "Return task changed in the bridge");
                        calls.incrementAndGet();
                        return "requested"; // Counter only: never executes a real helper launch.
                    }
                    if ("asBinder".equals(method.getName())) return new android.os.Binder();
                    return null;
                });
        try {
            for (PrivilegeBridge.Backend backend : new PrivilegeBridge.Backend[]{
                    PrivilegeBridge.Backend.SHIZUKU, PrivilegeBridge.Backend.ROOT}) {
                connection.attach(fixture, backend);
                java.util.concurrent.atomic.AtomicReference<String> result =
                        new java.util.concurrent.atomic.AtomicReference<>();
                int before = calls.get();
                onMain(() -> bridge.returnToToolkitWindow(42, () -> false, result::set));
                await(() -> result.get() != null, 5_000L, "Cancelled return did not finish");
                check("cancelled".equals(result.get()) && calls.get() == before,
                        "Cancelled ownership reached a helper");
                result.set(null);
                onMain(() -> bridge.returnToToolkitWindow(42, () -> true, result::set));
                await(() -> result.get() != null, 5_000L, "Owned return did not reach fixture");
                check("requested".equals(result.get()) && calls.get() == before + 1,
                        "Existing-connection return was not a single dispatch");
            }
            Field executorField = PrivilegeBridge.class.getDeclaredField("shizukuProviderExecutor");
            executorField.setAccessible(true);
            java.util.concurrent.ExecutorService executor =
                    (java.util.concurrent.ExecutorService) executorField.get(bridge);
            java.util.concurrent.CountDownLatch entered = new java.util.concurrent.CountDownLatch(1);
            java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
            executor.execute(() -> {
                entered.countDown();
                try { release.await(5L, java.util.concurrent.TimeUnit.SECONDS); }
                catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
            });
            check(entered.await(3L, java.util.concurrent.TimeUnit.SECONDS), "Return executor fence missing");
            java.util.concurrent.atomic.AtomicReference<String> result =
                    new java.util.concurrent.atomic.AtomicReference<>();
            int before = calls.get();
            try {
                onMain(() -> bridge.returnToToolkitWindow(42, () -> true, result::set));
                connection.attach(fixture, PrivilegeBridge.Backend.SHIZUKU);
            } finally { release.countDown(); }
            await(() -> result.get() != null, 5_000L, "Stale return did not finish");
            check("cancelled".equals(result.get()) && calls.get() == before,
                    "Queued return used a replaced helper connection");
        } finally {
            connection.detach();
            finishActivity();
        }
    }

    private void launchActivity() throws Exception {
        activity = (MainActivity) startActivitySync(new Intent(getTargetContext(), MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        waitForIdleSync();
        try {await(this::toolkitForeground, 10_000L, "Toolkit test window did not become visible and focused");}
        catch(AssertionError failure){
            final String[] ownState={"unknown"};
            onMain(()->ownState[0]="resumed="+readField("activityResumed")
                    +",focused="+activity.getWindow().getDecorView().hasWindowFocus()
                    +",shown="+activity.getWindow().getDecorView().isShown()
                    +",display="+(activity.getDisplay()==null?-1:activity.getDisplay().getState())
                    +",finishing="+activity.isFinishing());
            throw new AssertionError("Own test foreground unavailable: "+ownState[0]);
        }
    }

    private void finishActivity() throws Exception {
        if (activity == null) return;
        MainActivity finishing = activity;
        onMain(() -> {
            invoke("cancelShizukuLifecycleAction", new Class<?>[0]);
            finishing.finish();
        });
        waitForIdleSync();
        await(finishing::isDestroyed, 10_000L, "Previous Toolkit test activity was not destroyed");
        activity = null;
    }

    private void lifecycleAction(String name) throws Exception {
        lifecycleAction(name, NO_REFRESH);
    }

    private void lifecycleAction(String name, Runnable refreshState) throws Exception {
        Class<?> actionType = Class.forName(
                "app.inairos.toolkit.MainActivity$ShizukuLifecycleAction");
        Object action = null;
        for (Object value : actionType.getEnumConstants()) {
            if (((Enum<?>) value).name().equals(name)) action = value;
        }
        check(action != null, name + " action is missing");
        invoke("performShizukuLifecycleAction", new Class<?>[] {actionType, Runnable.class},
                action, refreshState);
    }

    private void invoke(String name, Class<?>[] types, Object... arguments) throws Exception {
        Method method = MainActivity.class.getDeclaredMethod(name, types);
        method.setAccessible(true);
        method.invoke(activity, arguments);
    }

    private Object readField(String name) throws Exception {
        Field field = MainActivity.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(activity);
    }

    private boolean inFlight() throws Exception {
        boolean[] value = new boolean[1];
        onMain(() -> value[0] = (Boolean) readField("shizukuLifecycleInFlight"));
        return value[0];
    }

    private Bundle counters(String operation) {
        Bundle result = getTargetContext().getContentResolver().call(COUNTERS, operation, null, null);
        check(result != null, "Fake Shizuku counter provider returned no result");
        return result;
    }

    private static void checkCounts(Bundle counters, int launches, int starts, int stops) {
        check(counters.getInt("launches") == launches, "Unexpected fake app resume count: expected "
                + launches + ", got " + counters.getInt("launches"));
        check(counters.getInt("starts") == starts, "Unexpected START count");
        check(counters.getInt("stops") == stops, "Unexpected STOP count");
    }

    private void onMain(MainOperation operation) throws Exception {
        Throwable[] failure = new Throwable[1];
        runOnMainSync(() -> {
            try { operation.run(); } catch (Throwable error) { failure[0] = error; }
        });
        if (failure[0] instanceof Exception exception) throw exception;
        if (failure[0] instanceof Error error) throw error;
    }

    private static void await(Probe probe, long timeoutMs, String failure) throws Exception {
        long deadline = SystemClock.elapsedRealtime() + timeoutMs;
        while (!probe.ready()) {
            check(SystemClock.elapsedRealtime() < deadline, failure);
            SystemClock.sleep(50L);
        }
    }

    private static void check(boolean condition, String failure) {
        if (!condition) throw new AssertionError(failure);
    }

    private interface MainOperation { void run() throws Exception; }
    private interface Probe { boolean ready() throws Exception; }
}
