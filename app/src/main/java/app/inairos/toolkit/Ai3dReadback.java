package app.inairos.toolkit;

import android.content.ComponentName;
import android.os.Binder;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;
import android.os.IInterface;
import android.os.Parcel;
import android.os.RemoteException;
import android.os.SystemClock;
import java.io.FileInputStream;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.security.MessageDigest;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

/** Serialized, firmware-gated per-window AI3D operations. Never changes depth or output mode. */
final class Ai3dReadback {
    private static final String CALLBACK = "android.duoping.IDpManagerCallback";
    private static final long CHANNEL = 0x20L;
    private final AtomicBoolean busy = new AtomicBoolean();
    private final Ai3dFirmwareGate firmware = new Ai3dFirmwareGate();
    // A failed unregister prevents another subscription in this helper lifetime.
    private boolean cleanupUncertain;

    int query(int display, int task, String pkg, BooleanSupplier current) {
        if (!Ai3dReadPolicy.validTarget(display, task, pkg)) return Ai3dReadPolicy.DENIED;
        if (!busy.compareAndSet(false, true)) return Ai3dReadPolicy.BUSY;
        try {
            if (cleanupUncertain || !current.getAsBoolean()) return Ai3dReadPolicy.UNAVAILABLE;
            int compatible=firmware.check(SystemClock.elapsedRealtime(),this::readFirmware);
            if (compatible!=Ai3dFirmwareGate.MATCH) return compatible==Ai3dFirmwareGate.MISMATCH
                    ? Ai3dReadPolicy.UNSUPPORTED : Ai3dReadPolicy.UNAVAILABLE;
            if (!targetMatches(display, task, pkg)) return Ai3dReadPolicy.TARGET_CHANGED;
            return read(display, task, pkg, current);
        } finally { busy.set(false); }
    }

    /** One conditional set, then readback. Unknown dispatch is never replayed. */
    int apply(int display, int task, String pkg, boolean enabled, BooleanSupplier current,
            BooleanSupplier launchFresh, BooleanSupplier verified3d) {
        return apply(display, task, pkg, enabled, current, launchFresh, verified3d, () -> true);
    }

    /** The optional automatic-rule scope is checked again immediately before dispatch. */
    int apply(int display, int task, String pkg, boolean enabled, BooleanSupplier current,
            BooleanSupplier launchFresh, BooleanSupplier verified3d, BooleanSupplier windowScopeAllowed) {
        if (!Ai3dReadPolicy.validTarget(display, task, pkg) || Ai3dRules.excluded(pkg))
            return Ai3dReadPolicy.DENIED;
        if (!busy.compareAndSet(false, true)) return Ai3dReadPolicy.BUSY;
        try {
            return applyLocked(display, task, pkg, enabled, current, launchFresh, verified3d,
                    windowScopeAllowed, null, () -> {});
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt(); return Ai3dReadPolicy.UNKNOWN;
        } finally { busy.set(false); }
    }

    /** One exact set for the focused window (a spoken "AI 3D on/off"): read, set only if different, read back. */
    int set(int display, int task, String pkg, boolean enabled, BooleanSupplier current, BooleanSupplier verified3d,
            Runnable mayHaveDispatched) {
        if (!Ai3dReadPolicy.validTarget(display, task, pkg) || Ai3dRules.excluded(pkg))
            return Ai3dReadPolicy.DENIED;
        if (!busy.compareAndSet(false, true)) return Ai3dReadPolicy.BUSY;
        try {
            return applyLocked(display, task, pkg, enabled, current, () -> true, verified3d, () -> true, null,
                    mayHaveDispatched);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt(); return Ai3dReadPolicy.UNKNOWN;
        } finally { busy.set(false); }
    }

    /** Holds the same gate across read, inversion and conditional set; never replays a mutation. */
    int toggle(int display, int task, String pkg, BooleanSupplier current, BooleanSupplier verified3d) {
        return toggle(display, task, pkg, current, verified3d, () -> {});
    }

    int toggle(int display, int task, String pkg, BooleanSupplier current, BooleanSupplier verified3d,
            Runnable mayHaveDispatched) {
        if (!Ai3dReadPolicy.validTarget(display, task, pkg) || Ai3dRules.excluded(pkg))
            return Ai3dReadPolicy.DENIED;
        if (!busy.compareAndSet(false, true)) return Ai3dReadPolicy.BUSY;
        try {
            if (cleanupUncertain || !current.getAsBoolean()) return Ai3dReadPolicy.UNAVAILABLE;
            int compatible = firmware.check(SystemClock.elapsedRealtime(), this::readFirmware);
            if (compatible != Ai3dFirmwareGate.MATCH) return compatible == Ai3dFirmwareGate.MISMATCH
                    ? Ai3dReadPolicy.UNSUPPORTED : Ai3dReadPolicy.UNAVAILABLE;
            if (!targetMatches(display, task, pkg)) return Ai3dReadPolicy.TARGET_CHANGED;
            return Ai3dToggleOperation.run(new Ai3dToggleOperation.Port() {
                public boolean current() { return current.getAsBoolean() && targetMatches(display, task, pkg); }
                public int read() { return Ai3dReadback.this.read(display, task, pkg, current); }
                public boolean verified3d() { return verified3d != null && verified3d.getAsBoolean(); }
                public int write(boolean enabled) {
                    try { return applyLocked(display, task, pkg, enabled, current, () -> true,
                            verified3d, () -> true, enabled ? Ai3dReadPolicy.OFF : Ai3dReadPolicy.ON,
                            mayHaveDispatched); }
                    catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt(); return Ai3dReadPolicy.UNKNOWN;
                    }
                }
            });
        } finally { busy.set(false); }
    }

    /** Caller owns busy. Shared with automatic rules and the manual toggle. */
    private int applyLocked(int display, int task, String pkg, boolean enabled, BooleanSupplier current,
            BooleanSupplier launchFresh, BooleanSupplier verified3d, BooleanSupplier windowScopeAllowed,
            Integer observedBefore, Runnable mayHaveDispatched)
            throws InterruptedException {
            if (cleanupUncertain || !current.getAsBoolean() || !launchFresh.getAsBoolean())
                return Ai3dReadPolicy.UNAVAILABLE;
            if (!windowScopeAllowed.getAsBoolean()) return Ai3dReadPolicy.WINDOW_MODE_NOT_SELECTED;
            if (!Ai3dDisplayGate.allows(enabled, verified3d)) return Ai3dReadPolicy.REQUIRES_3D;
            int compatible = firmware.check(SystemClock.elapsedRealtime(), this::readFirmware);
            if (compatible != Ai3dFirmwareGate.MATCH) return compatible == Ai3dFirmwareGate.MISMATCH
                    ? Ai3dReadPolicy.UNSUPPORTED : Ai3dReadPolicy.UNAVAILABLE;
            if (!targetMatches(display, task, pkg)) return Ai3dReadPolicy.TARGET_CHANGED;
            int before = observedBefore == null
                    ? read(display, task, pkg, () -> current.getAsBoolean() && launchFresh.getAsBoolean())
                    : observedBefore;
            if (before != Ai3dReadPolicy.ON && before != Ai3dReadPolicy.OFF) return before;
            if (before == (enabled ? Ai3dReadPolicy.ON : Ai3dReadPolicy.OFF)) return before;
            if (!windowScopeAllowed.getAsBoolean()) return Ai3dReadPolicy.WINDOW_MODE_NOT_SELECTED;
            if (!current.getAsBoolean() || !launchFresh.getAsBoolean()
                    || !targetMatches(display, task, pkg)) return Ai3dReadPolicy.TARGET_CHANGED;
            // INAIR resolves by display. Check the exact sole visible task again immediately
            // before dispatch. Its native eligibility and single-AI-window checks remain intact.
            if (!switchOnce(display, pkg, enabled, () -> windowScopeAllowed.getAsBoolean()
                    && current.getAsBoolean() && launchFresh.getAsBoolean()
                    && targetMatches(display, task, pkg) && Ai3dDisplayGate.allows(enabled, verified3d)
                    // The format check may await a fresh snapshot; revalidate after it too.
                    && current.getAsBoolean() && launchFresh.getAsBoolean()
                    && targetMatches(display, task, pkg)
                    && current.getAsBoolean(), mayHaveDispatched)) return Ai3dReadPolicy.UNKNOWN;
            long until = SystemClock.elapsedRealtime() + 1500L;
            while (current.getAsBoolean() && SystemClock.elapsedRealtime() < until) Thread.sleep(50L);
            if (!current.getAsBoolean() || !targetMatches(display, task, pkg)) return Ai3dReadPolicy.UNKNOWN;
            return Ai3dReadPolicy.afterMutation(read(display, task, pkg, current));
    }

    private static boolean switchOnce(int display, String pkg, boolean enabled, BooleanSupplier current,
            Runnable mayHaveDispatched) {
        try {
            Class<?> api = Class.forName("android.duoping.IDpManager");
            Class<?> channel = Class.forName("android.service.duoping.ChannelData");
            Object service = Class.forName("android.duoping.DpManager").getMethod("getService").invoke(null);
            if (!api.isInstance(service)) return false;
            IBinder binder = ((IInterface) service).asBinder();
            if (!binder.isBinderAlive() || !"android.duoping.IDpManager".equals(binder.getInterfaceDescriptor())) return false;
            Bundle bundle = new Bundle();
            bundle.putString("action", "switch_ai3d");
            bundle.putString("package_name", pkg);
            bundle.putInt("display_id", display);
            bundle.putBoolean("is_open_ai3d", enabled);
            Object request = channel.getMethod("createInstance").invoke(null);
            channel.getMethod("setAction", int.class).invoke(request, 1020);
            channel.getMethod("setBundle", Bundle.class).invoke(request, bundle);
            Method write = api.getMethod("writeChannel", long.class, channel);
            if (!current.getAsBoolean()) return false;
            // From here a thrown/failed reply may still mean that the vendor applied the set.
            mayHaveDispatched.run();
            return Integer.valueOf(0).equals(write.invoke(service, CHANNEL, request));
        } catch (Exception uncertain) { return false; }
    }

    private int read(int display, int task, String pkg, BooleanSupplier current) {
        Object service = null, callback = null;
        Method unregister = null;
        Observer observer = null;
        boolean attempted = false, removed = true, dispatched = false;
        try {
            Class<?> api = Class.forName("android.duoping.IDpManager");
            Class<?> callbacks = Class.forName(CALLBACK);
            Class<?> channel = Class.forName("android.service.duoping.ChannelData");
            service = Class.forName("android.duoping.DpManager").getMethod("getService").invoke(null);
            if (!api.isInstance(service)) return Ai3dReadPolicy.UNAVAILABLE;
            IBinder remote = ((IInterface) service).asBinder();
            if (!remote.isBinderAlive() || !"android.duoping.IDpManager".equals(remote.getInterfaceDescriptor()))
                return Ai3dReadPolicy.UNAVAILABLE;
            observer = new Observer(display, pkg);
            final Observer sink = observer;
            callback = Proxy.newProxyInstance(callbacks.getClassLoader(), new Class<?>[]{callbacks},
                    (proxy, method, args) -> {
                        if ("asBinder".equals(method.getName())) return sink;
                        if ("hashCode".equals(method.getName())) return System.identityHashCode(proxy);
                        if ("equals".equals(method.getName())) return proxy == args[0];
                        if ("toString".equals(method.getName())) return "ToolkitAi3dReadback";
                        throw new UnsupportedOperationException();
                    });
            unregister = api.getMethod("unregisterDpManagerCallback", long.class, callbacks);
            attempted = true; removed = false;
            if (!Integer.valueOf(0).equals(api.getMethod("registerDpManagerCallback", long.class, callbacks)
                    .invoke(service, CHANNEL, callback))) return Ai3dReadPolicy.UNAVAILABLE;
            if (!current.getAsBoolean() || !targetMatches(display, task, pkg)) return Ai3dReadPolicy.TARGET_CHANGED;
            Bundle bundle = new Bundle();
            bundle.putString("action", "get_ai3d");
            bundle.putString("package_name", pkg);
            bundle.putInt("display_id", display);
            Object request = channel.getMethod("createInstance").invoke(null);
            channel.getMethod("setAction", int.class).invoke(request, 1020);
            channel.getMethod("setBundle", Bundle.class).invoke(request, bundle);
            observer.accepting = true;
            dispatched = Integer.valueOf(0).equals(api.getMethod("writeChannel", long.class, channel)
                    .invoke(service, CHANNEL, request));
            if (dispatched) {
                long deadline = SystemClock.elapsedRealtime() + 1800L;
                while (current.getAsBoolean() && SystemClock.elapsedRealtime() < deadline) {
                    if (observer.answer.await(50, TimeUnit.MILLISECONDS)) {
                        Thread.sleep(250); // Reject duplicate/conflicting immediate replies.
                        break;
                    }
                }
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (Exception unavailable) {
            // Do not log vendor bundles or arbitrary exception text.
        } finally {
            if (observer != null) observer.stop();
            if (attempted) {
                try { removed = Boolean.TRUE.equals(unregister.invoke(service, CHANNEL, callback)); }
                catch (Exception unavailable) { removed = false; }
                if (!removed) cleanupUncertain = true;
            }
        }
        return Ai3dReadPolicy.result(current.getAsBoolean() && targetMatches(display, task, pkg),
                dispatched, removed, observer == null ? 0 : observer.count,
                observer == null ? null : observer.value);
    }

    private int readFirmware() {
        // Read-only system artifacts; no native loading or runtime modification.
        if(Build.VERSION.SDK_INT!=34 || !"Pod".equals(Build.MODEL) || !"INAIR".equals(Build.MANUFACTURER))
            return Ai3dFirmwareGate.MISMATCH;
        String[][] artifacts={
                {"/system/priv-app/UnitySecondLauncher/UnitySecondLauncher.apk",
                    "9afb5613ccdbe8a31c0fc93e48c29e4bd4c192b471e3960ebd2790eb5dab137b"},
                {"/system/framework/framework.jar",
                    "b33e00c4d1ab6fc4654c5f73e997e600664678a18d402266f97777de8642c3df"},
                {"/system/framework/services.jar",
                    "1beb1c46b986d920a93646313646cfd0fa6f36f2173f757b6e73aa568da14ed7"}};
        long deadline=SystemClock.elapsedRealtime()+4000L;
        for(String[] artifact:artifacts) {
            int result=matches(artifact[0],artifact[1],deadline);
            if(result!=Ai3dFirmwareGate.MATCH) return result;
        }
        return Ai3dFirmwareGate.MATCH;
    }

    private static int matches(String path, String expected, long deadline) {
        try (FileInputStream file = new FileInputStream(path)) {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[65536];
            long total = 0;
            for (int n; (n = file.read(buffer)) != -1;) {
                total += n;
                if (total > 256L * 1024 * 1024 || SystemClock.elapsedRealtime() > deadline) return Ai3dFirmwareGate.UNAVAILABLE;
                digest.update(buffer, 0, n);
            }
            StringBuilder result = new StringBuilder(64);
            for (byte b : digest.digest()) result.append(String.format(java.util.Locale.ROOT, "%02x", b & 255));
            return expected.contentEquals(result) ? Ai3dFirmwareGate.MATCH : Ai3dFirmwareGate.MISMATCH;
        } catch (Exception unavailable) { return Ai3dFirmwareGate.UNAVAILABLE; }
    }

    private static boolean targetMatches(int display, int task, String pkg) {
        try {
            Object manager = Class.forName("android.app.ActivityTaskManager").getMethod("getService").invoke(null);
            Method method = manager.getClass().getMethod("getAllRootTaskInfos");
            method.setAccessible(true);
            Object value = method.invoke(manager);
            if (!(value instanceof List<?> tasks)) return false;
            int matches = 0;
            for (Object info : tasks) {
                if (info.getClass().getField("displayId").getInt(info) != display) continue;
                // Any additional root in this display makes the target ambiguous.
                if (++matches != 1 || info.getClass().getField("taskId").getInt(info) != task
                        || !info.getClass().getField("visible").getBoolean(info)) return false;
                Object top = info.getClass().getField("topActivity").get(info);
                if (!(top instanceof ComponentName component) || !pkg.equals(component.getPackageName())) return false;
            }
            return matches == 1;
        } catch (Exception unavailable) { return false; }
    }

    private static final class Observer extends Binder {
        private final int display;
        private final String pkg;
        final CountDownLatch answer = new CountDownLatch(1);
        volatile boolean accepting;
        int count;
        Boolean value;
        Observer(int display, String pkg) {
            this.display=display; this.pkg=pkg;
            attachInterface(null, CALLBACK);
        }
        synchronized void stop() { accepting=false; }
        @Override protected synchronized boolean onTransact(int code, Parcel data, Parcel reply, int flags)
                throws RemoteException {
            if (code == INTERFACE_TRANSACTION) {
                if (reply != null) reply.writeString(CALLBACK);
                return true;
            }
            if (code != 2) return super.onTransact(code, data, reply, flags);
            if (Binder.getCallingUid()!=1000 || data.dataSize()>16384 || data.hasFileDescriptors()) return false;
            try {
                data.enforceInterface(CALLBACK);
                if (data.readLong()!=CHANNEL || !accepting) return true;
                Boolean enabled=Ai3dReplyDecoder.decode(data.marshall(),data.dataPosition(),display,pkg);
                if(enabled==null) return true;
                count=Math.min(2,count+1); value=enabled; answer.countDown();
            } catch (Exception malformed) { /* Reject; timeout is unknown, never OFF. */ }
            return true;
        }
    }
}
