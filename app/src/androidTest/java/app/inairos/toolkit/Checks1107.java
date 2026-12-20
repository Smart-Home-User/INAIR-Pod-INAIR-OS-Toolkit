package app.inairos.toolkit;

import android.app.Instrumentation;
import android.os.Binder;
import android.os.Handler;
import android.os.Looper;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/** Exercises the real disconnect scheduling with an emulator-only stand-in for the helper. */
final class Checks1107 {
    private Checks1107() {}

    static String run(Instrumentation test) throws Exception {
        PrivilegeBridge bridge = PrivilegeBridge.get(test.getTargetContext());
        Field connectionField = PrivilegeBridge.class.getDeclaredField("connection");
        connectionField.setAccessible(true);
        @SuppressWarnings("unchecked")
        RemoteConnection<IPrivilegedService, PrivilegeBridge.Backend> connection =
                (RemoteConnection<IPrivilegedService, PrivilegeBridge.Backend>) connectionField.get(bridge);
        Method async = null;
        Method legacy = null;
        try {
            async = PrivilegeBridge.class.getDeclaredMethod("disconnectAfterRootRemoval", long.class, Runnable.class);
            async.setAccessible(true);
        } catch (NoSuchMethodException olderApk) {
            legacy = PrivilegeBridge.class.getMethod("disconnect", long.class);
        }
        checkShutdown(test, bridge, connection, async, legacy, true);
        checkShutdown(test, bridge, connection, async, legacy, false);
        require(TcpModeNotes.SAFER.startsWith("Wireless debugging is safer")
                        && TcpModeNotes.BODY.contains("RSA key fingerprint")
                        && TcpModeNotes.CAUTION.contains("just started Shizuku"),
                "The TCP notice prefers pairing and identifies the authorization prompt");
        return "root shutdown is responsive, timeout completes once, late shutdown preserves a replacement, TCP wording";
    }

    private static void checkShutdown(Instrumentation test, PrivilegeBridge bridge,
            RemoteConnection<IPrivilegedService, PrivilegeBridge.Backend> connection,
            Method async, Method legacy, boolean timeOut) throws Exception {
        Handler main = new Handler(Looper.getMainLooper());
        CountDownLatch destroying = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch returned = new CountDownLatch(1);
        CountDownLatch completed = new CountDownLatch(1);
        AtomicInteger calls = new AtomicInteger();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Binder binder = new Binder();
        IPrivilegedService helper = (IPrivilegedService) Proxy.newProxyInstance(
                IPrivilegedService.class.getClassLoader(), new Class<?>[]{IPrivilegedService.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("asBinder")) return binder;
                    if (method.getName().equals("destroy")) {
                        destroying.countDown();
                        try {
                            release.await(12, TimeUnit.SECONDS);
                        } finally {
                            returned.countDown();
                        }
                    }
                    return null;
                });
        long deadline = timeOut ? RootTurnOff.DESTROY_WAIT_MS : 6000L;
        try {
            main.post(() -> {
                // No real Root, Sui or Shizuku service is bound in this test.
                connection.attach(helper, PrivilegeBridge.Backend.NONE);
                try {
                    if (async != null) {
                        async.invoke(bridge, deadline, (Runnable) () -> {
                            if (Looper.myLooper() != Looper.getMainLooper()) {
                                failure.set(new AssertionError("Result delivered off the main thread"));
                            }
                            calls.incrementAndGet();
                            completed.countDown();
                        });
                    } else {
                        legacy.invoke(bridge, deadline);
                    }
                } catch (ReflectiveOperationException e) {
                    failure.set(e);
                    completed.countDown();
                }
            });
            require(destroying.await(4, TimeUnit.SECONDS), "Helper shutdown did not start: " + failure.get());
            CountDownLatch marker = new CountDownLatch(1);
            main.post(marker::countDown);
            require(marker.await(700, TimeUnit.MILLISECONDS), "Helper shutdown blocked the main thread");
            require(connection.snapshot() == null, "The old helper was available while stopping");
            require(calls.get() == 0, "Shutdown finished before the worker or deadline");
            if (!timeOut) release.countDown();
            require(completed.await(3, TimeUnit.SECONDS), "Shutdown result was not delivered promptly");
            require(failure.get() == null, "Shutdown failed: " + failure.get());
            if (timeOut) {
                test.runOnMainSync(() -> connection.attach(helper, PrivilegeBridge.Backend.NONE));
                release.countDown();
                require(returned.await(3, TimeUnit.SECONDS), "The simulated worker was not released");
                // Run one more turn after the late worker has had a chance to post its completion.
                Thread.sleep(150L);
                test.runOnMainSync(() -> require(connection.remote() == helper, "Late shutdown detached a replacement"));
            }
            require(calls.get() == 1, "Shutdown delivered more than one result");
        } finally {
            release.countDown();
            test.runOnMainSync(connection::detach);
        }
    }

    private static void require(boolean passed, String description) {
        if (!passed) throw new AssertionError(description);
    }
}
