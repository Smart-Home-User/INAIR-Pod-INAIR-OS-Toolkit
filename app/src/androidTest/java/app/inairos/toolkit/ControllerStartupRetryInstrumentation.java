package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.os.Binder;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/** Emulator-only detached service and fake RPCs; never starts a privileged input reader. */
public final class ControllerStartupRetryInstrumentation extends Instrumentation {
    private Context fixture;
    private PrivilegeBridge bridge;
    private ControlOverlayService service;
    private int checks, reads, mutations, replies;
    private boolean deckOpen = true;
    private Runnable rawHook;
    private int reportedState = RawPodInputController.STATE_STARTING;
    private String foregroundText;
    private final java.util.List<String> order = new java.util.concurrent.CopyOnWriteArrayList<>();

    @Override public void onCreate(Bundle args) { super.onCreate(args); start(); }
    @Override public void onStart() {
        Bundle result = new Bundle();
        try {
            check("1".equals(Class.forName("android.os.SystemProperties").getMethod("get", String.class)
                    .invoke(null, "ro.kernel.qemu")) && Build.MODEL.contains("sdk"), "owned emulator only");
            fixture = new ContextWrapper(getTargetContext()) {
                public Context getApplicationContext() { return this; }
                public Context createDeviceProtectedStorageContext() { return this; }
                public SharedPreferences getSharedPreferences(String n, int m) {
                    return getBaseContext().getSharedPreferences("retry449_fixture_" + n, m);
                }
            };
            main(this::setup);
            Object original = bridge.getConnectionIdentity();
            main(() -> {
                set(service, "rawStartupGeneration", 10);
                set(service, "controllerStateSyncGeneration", 20);
                set(service, "controllerStateSyncPending", true);
                set(service, "requestSent", true);
                set(service, "bootRestore", true);
                result(10, original, RawPodInputController.STATE_NATIVE, true);
            });
            drain();
            check(reads == 1 && mutations == 0, "queued acceptance only reads actual readiness");
            check((boolean) field(service, "requestSent"), "acceptance cannot rearm Native mutation");
            Handler handler = (Handler) field(service, "main");
            Runnable retry = (Runnable) field(service, "reconnectAction");
            main(() -> {
                handler.postDelayed(retry, 1000);
                invoke("markInputReady", new Class[0]);
            });
            drain();
            check(!handler.hasCallbacks(retry), "verified readiness removes old startup timer");
            check((boolean) field(service, "controllerInputReady") && (boolean) field(service, "requestSent")
                    && (boolean) field(service, "controllerStateSynced")
                    && !(boolean) field(service, "controllerStateSyncPending"), "verified readiness settles bootstrap flags");
            main(() -> {
                result(10, original, RawPodInputController.STATE_NATIVE, true);
                result(10, original, RawPodInputController.STATE_NATIVE, false);
                invoke("adoptPersistentControllerState", new Class[]{int.class, int.class, String.class},
                        20, RawPodInputController.STATE_NATIVE, "AIR_MOUSE");
                invoke("onControllerStateSyncTimeout", new Class[]{int.class}, 20);
                retry.run();
            });
            drain();
            check(mutations == 0 && deckOpen && reads == 1, "late retry/ack/rejection/state reply cannot close full deck");
            check((boolean) field(service, "bootRestore"), "boot policy not silently disabled");
            check(!handler.hasCallbacks(retry), "late callbacks cannot rearm retry");

            int settled = (int) field(service, "rawStartupGeneration");
            main(() -> invoke("invalidateInputReadiness", new Class[0]));
            check(!(boolean) field(service, "controllerInputReady")
                    && (int) field(service, "rawStartupGeneration") != settled, "real loss invalidates readiness and old operation");
            main(() -> result(settled, original, RawPodInputController.STATE_NATIVE, false));
            check(!handler.hasCallbacks(retry), "old rejection after loss is not a fresh recovery owner");
            main(() -> {
                set(service, "rawStartupGeneration", 40);
                attach();
                result(40, original, RawPodInputController.STATE_NATIVE, false);
            });
            check(!handler.hasCallbacks(retry), "replacement helper rejects old connection callback");
            Object replacement = bridge.getConnectionIdentity();
            main(() -> {
                set(service, "requestedRawState", RawPodInputController.STATE_ACTIVE);
                result(40, replacement, RawPodInputController.STATE_NATIVE, false);
                set(service, "requestedRawState", RawPodInputController.STATE_NATIVE);
                ((ControllerServiceSession) field(service, "controllerSession")).beginStop();
                result(40, replacement, RawPodInputController.STATE_NATIVE, false);
                ((ControllerServiceSession) field(service, "controllerSession")).beginStart();
                invoke("invalidateInputReadiness", new Class[0]);
                result(40, replacement, RawPodInputController.STATE_NATIVE, false);
            });
            check(!handler.hasCallbacks(retry) && mutations == 0, "changed mode/Stop/new Start reject obsolete result");
            main(() -> result((int) field(service, "rawStartupGeneration"), replacement, RawPodInputController.STATE_NATIVE, false));
            drain();
            check(!handler.hasCallbacks(retry) && mutations == 0,
                    "current rejection reconciles with reads, not a Native replay timer");

            // Positive actual callback path, not a direct markInputReady invocation.
            reportedState = RawPodInputController.STATE_NATIVE;
            main(() -> invoke("confirmInputReadiness", new Class[0])); drain();
            check((boolean) field(service, "controllerInputReady") && (boolean) field(service, "requestSent")
                    && foregroundText != null && foregroundText.startsWith("Native controls"),
                    "actual Native readiness query settles service and foreground status");
            reportedState = RawPodInputController.STATE_STARTING;
            main(() -> { invoke("invalidateInputReadiness", new Class[0]);
                set(service, "controllerStateSynced", true); set(service, "requestSent", true); });
            for (int i = 0; i < StartupReadinessProbe.MAX_ATTEMPTS; i++) {
                main(() -> invoke("confirmInputReadiness", new Class[0])); drain();
                main(() -> handler.removeCallbacksAndMessages(null)); // Deterministic fixture; no production timeout changes.
            }
            check(!(boolean) field(service, "controllerInputReady") && mutations == 0
                    && "Input not ready · Stop and start service to retry".equals(foregroundText),
                    "exhaustion gives actionable status without mutation or endless polling");
            int exhaustedReads = reads;
            main(() -> invoke("confirmInputReadiness", new Class[0])); drain();
            check(reads == exhaustedReads, "exhausted automatic probe does not restart itself");
            main(() -> {
                reportedState = RawPodInputController.STATE_NATIVE;
                ((PrivilegeBridge.GestureListener) field(service, "gestureListener")).onNativeTrackpad(0);
            }); drain();
            check((boolean) field(service, "controllerInputReady") && mutations == 0,
                    "later real ready event can recover after bounded probe exhaustion");

            AtomicBoolean valid = new AtomicBoolean(true);
            CountDownLatch release = blockWorker();
            main(() -> bridge.setRawGestureState(RawPodInputController.STATE_NATIVE, valid::get, accepted -> replies++));
            valid.set(false); release.countDown(); drain();
            check(mutations == 0 && replies == 0, "cancelled queued startup never dispatches");
            valid.set(true); release = blockWorker();
            main(() -> {
                bridge.setRawGestureState(RawPodInputController.STATE_NATIVE, valid::get, accepted -> replies++);
                attach();
            });
            release.countDown(); drain();
            check(mutations == 0 && replies == 0, "queued startup cannot dispatch to replaced helper");
            CountDownLatch entered = new CountDownLatch(1), finish = new CountDownLatch(1);
            rawHook = () -> { entered.countDown(); await(finish); };
            main(() -> bridge.setRawGestureState(RawPodInputController.STATE_NATIVE, valid::get, accepted -> replies++));
            check(entered.await(5, TimeUnit.SECONDS), "in-flight fake mutation entered");
            valid.set(false); finish.countDown(); drain(); rawHook = null;
            check(mutations == 1 && replies == 0, "in-flight obsolete acknowledgement suppressed; no replay");
            main(() -> bridge.setRawGestureState(RawPodInputController.STATE_NATIVE, accepted -> replies++));
            drain();
            check(mutations == 2 && replies == 1, "explicit non-startup action keeps original result contract");
            order.clear(); valid.set(true); release = blockWorker();
            main(() -> {
                bridge.setRawGestureState(RawPodInputController.STATE_NATIVE, valid::get, accepted -> {});
                bridge.updatePodWidgetDeck(new byte[]{0});
            });
            release.countDown(); drain();
            check(order.equals(java.util.Arrays.asList("raw", "atlas")), "raw acquisition and atlas share FIFO worker ordering");
            result.putString("result", "PASS: " + checks + " startup settlement, late callback, read-only reconciliation, Stop/loss/session and queued RPC checks; fake backend only");
            finish(-1, result);
        } catch (Throwable error) {
            result.putString("result", "FAIL: " + error); finish(0, result);
        } finally { try { main(this::cleanup); } catch (Exception ignored) {} }
    }

    private void setup() throws Exception {
        fixture.getSharedPreferences("inair_os_toolkit", 0).edit().clear().putString("privilege_mode", "ROOT")
                .putBoolean("controller_requested", true).commit();
        fixture.getSharedPreferences(WidgetStartup.STORE, 0).edit().clear().putInt("method", WidgetStartupPolicy.STANDARD).commit();
        java.lang.reflect.Constructor<PrivilegeBridge> ctor = PrivilegeBridge.class.getDeclaredConstructor(Context.class);
        ctor.setAccessible(true); bridge = ctor.newInstance(fixture);
        service = new ControlOverlayService();
        Method attach = ContextWrapper.class.getDeclaredMethod("attachBaseContext", Context.class);
        attach.setAccessible(true); attach.invoke(service, fixture); set(service, "privilege", bridge);
        // Intercept only the detached Service's foreground RPC; never start a real service.
        Class<?> manager = Class.forName("android.app.IActivityManager");
        Field activityManager = android.app.Service.class.getDeclaredField("mActivityManager");
        activityManager.setAccessible(true);
        activityManager.set(service, Proxy.newProxyInstance(manager.getClassLoader(), new Class[]{manager}, (p, m, args) -> {
            if (m.getName().equals("setServiceForeground")) {
                for (Object arg : args) if (arg instanceof android.app.Notification)
                    foregroundText = ((android.app.Notification) arg).extras.getCharSequence(android.app.Notification.EXTRA_TEXT).toString();
                return null;
            }
            throw new AssertionError("unexpected foreground fixture RPC: " + m.getName());
        }));
        Field className = android.app.Service.class.getDeclaredField("mClassName");
        className.setAccessible(true); className.set(service, ControlOverlayService.class.getName());
        set(service, "requestedRawState", RawPodInputController.STATE_NATIVE);
        ((ControllerServiceSession) field(service, "controllerSession")).beginStart(); attach();
    }
    @SuppressWarnings("unchecked") private void attach() throws Exception {
        Binder binder = new Binder();
        IPrivilegedService remote = (IPrivilegedService) Proxy.newProxyInstance(IPrivilegedService.class.getClassLoader(),
                new Class[]{IPrivilegedService.class}, (p, m, args) -> {
                    if (m.getName().equals("asBinder")) return binder;
                    if (m.getName().equals("getGestureControllerState")) { reads++; return new String[]{"" + reportedState, "AIR_MOUSE"}; }
                    if (m.getName().equals("reconcileWidgetDisconnectRecovery")) return null;
                    if (m.getName().equals("setRawGestureState")) { order.add("raw"); mutations++; deckOpen = false; if (rawHook != null) rawHook.run(); return true; }
                    if (m.getName().equals("updatePodWidgetDeck")) { order.add("atlas"); return true; }
                    throw new AssertionError("unexpected fake RPC: " + m.getName());
                });
        ((RemoteConnection<IPrivilegedService, PrivilegeBridge.Backend>) field(bridge, "connection"))
                .attach(remote, PrivilegeBridge.Backend.ROOT);
        set(service, "privilegeConnectionIdentity", bridge.getConnectionIdentity());
    }
    private CountDownLatch blockWorker() throws Exception {
        CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1);
        ((ExecutorService) field(bridge, "inputExecutor")).execute(() -> { entered.countDown(); await(release); });
        check(entered.await(5, TimeUnit.SECONDS), "worker held"); return release;
    }
    private static void await(CountDownLatch latch) { try { if (!latch.await(5, TimeUnit.SECONDS)) throw new AssertionError("fixture deadline"); }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new AssertionError(e); } }
    private void result(int g, Object c, int s, boolean a) throws Exception {
        invoke("handleRawStartupResult", new Class[]{int.class, Object.class, int.class, boolean.class}, g, c, s, a);
    }
    private void drain() throws Exception { for (int i = 0; i < 2; i++) {
        ((ExecutorService) field(bridge, "inputExecutor")).submit(() -> {}).get(10, TimeUnit.SECONDS); waitForIdleSync(); } }
    private void cleanup() throws Exception {
        if (service != null) ((Handler) field(service, "main")).removeCallbacksAndMessages(null);
        if (bridge != null) {
            ((RemoteConnection<?, ?>) field(bridge, "connection")).detach();
            ((Handler) field(bridge, "main")).removeCallbacksAndMessages(null);
            rikka.shizuku.Shizuku.removeBinderReceivedListener((rikka.shizuku.Shizuku.OnBinderReceivedListener) field(bridge, "binderReceivedListener"));
            rikka.shizuku.Shizuku.removeBinderDeadListener((rikka.shizuku.Shizuku.OnBinderDeadListener) field(bridge, "binderDeadListener"));
            rikka.shizuku.Shizuku.removeRequestPermissionResultListener((rikka.shizuku.Shizuku.OnRequestPermissionResultListener) field(bridge, "permissionListener"));
            for (String n : new String[]{"inputExecutor", "bannerExecutor", "wifiExecutor", "rootBootExecutor", "shizukuProviderExecutor"})
                ((ExecutorService) field(bridge, n)).shutdownNow();
        }
        if (fixture != null) for (String n : new String[]{"inair_os_toolkit", WidgetStartup.STORE, "boot_recovery_state", "recovery_diagnostics"})
            fixture.getSharedPreferences(n, 0).edit().clear().commit();
    }
    private void invoke(String name, Class<?>[] types, Object... args) throws Exception {
        Method m = ControlOverlayService.class.getDeclaredMethod(name, types); m.setAccessible(true); m.invoke(service, args);
    }
    private interface Work { void run() throws Exception; }
    private void main(Work work) throws Exception { AtomicReference<Throwable> error = new AtomicReference<>();
        runOnMainSync(() -> { try { work.run(); } catch (Throwable e) { error.set(e); } });
        if (error.get() != null) throw new AssertionError(error.get()); }
    private static Object field(Object o, String n) throws Exception { Field f = o.getClass().getDeclaredField(n); f.setAccessible(true); return f.get(o); }
    private static void set(Object o, String n, Object v) throws Exception { Field f = o.getClass().getDeclaredField(n); f.setAccessible(true); f.set(o, v); }
    private void check(boolean value, String text) { checks++; if (!value) throw new AssertionError(text); }
}
