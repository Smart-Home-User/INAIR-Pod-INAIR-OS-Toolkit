package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.os.Binder;
import android.os.Handler;
import android.os.IBinder;
import android.os.SystemClock;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * 1100 emulator checks: a helper that connects after Toolkit's arm went out gets it when it connects. On the Pod after a
 * reboot Toolkit started about 50 s before Shizuku, its arm retries ended after 30 s, and the helper held no copy when
 * INAIR closed Toolkit: the services were gone for 2.35 s while a connected computer read the Pod's database. The
 * bridge runs with a stand-in for the helper calls (which Binder is connected, what each call answers).
 */
final class Checks1100 {
    private Checks1100() { }

    private static void check(boolean ok, String text) { if (!ok) throw new AssertionError(text); }

    /** The stand-in helper. Each call is recorded with the connected helper's number, or "none". */
    private static final class Fake {
        volatile IBinder helper;
        volatile int armResult = 0, disarmResult = 0;
        /** A connected helper whose calls fail (-1), as when it is going away. */
        volatile boolean failing;
        private final List<IBinder> helpers = new ArrayList<>();
        private final List<String> calls = new ArrayList<>();
        volatile byte[] lastPnp;
        volatile String[] lastAddresses;

        synchronized IBinder connect() {
            IBinder binder = new Binder();
            helpers.add(binder);
            helper = binder;
            return binder;
        }

        private synchronized String record(String call) {
            IBinder current = helper;
            String name = call + "@" + (current == null ? "none" : String.valueOf(helpers.indexOf(current) + 1));
            calls.add(name);
            return name;
        }

        int arm(byte[] pnp, String[] addresses) {
            boolean connected = !record("arm").endsWith("@none");
            if (!connected || failing) return -1;
            lastPnp = pnp.clone();
            lastAddresses = addresses.clone();
            return armResult;
        }

        int disarm() { return record("disarm").endsWith("@none") ? -1 : disarmResult; }

        synchronized int count(String call) {
            int n = 0;
            for (String c : calls) if (c.equals(call)) n++;
            return n;
        }

        synchronized int size() { return calls.size(); }
    }

    static String run(Instrumentation test) {
        Class<?> armsType;
        try {
            armsType = Class.forName("app.inairos.toolkit.BluetoothStandbyBridge$Arms");
        } catch (ClassNotFoundException missing) {
            throw new AssertionError("No arm for a helper that connects later");
        }
        Fake fake = new Fake();
        Object arms = Proxy.newProxyInstance(armsType.getClassLoader(), new Class<?>[]{armsType}, (proxy, method, args) -> {
            switch (method.getName()) {
                case "helper": return fake.helper;
                case "arm": return fake.arm((byte[]) args[2], (String[]) args[3]);
                case "disarm": return fake.disarm();
                case "hashCode": return System.identityHashCode(proxy);
                case "equals": return proxy == args[0];
                case "toString": return "Checks1100 helper";
                default: throw new UnsupportedOperationException(method.getName());
            }
        });
        Object bridge;
        Method arm, disarm, changed, beginTakeOver;
        try {
            Constructor<?> make = BluetoothStandbyBridge.class.getDeclaredConstructor(Context.class, armsType);
            make.setAccessible(true);
            bridge = make.newInstance(test.getTargetContext().getApplicationContext(), arms);
            arm = method("arm", boolean.class, byte[].class, String[].class, int[].class);
            disarm = method("disarm");
            changed = method("helperChanged");
            beginTakeOver = method("beginTakeOver");
        } catch (ReflectiveOperationException missing) {
            throw new AssertionError("No arm for a helper that connects later: " + missing);
        }
        byte[] pnp = {2, 0x00, 0x00, 0x01, 0x00, 0x01, 0x00};
        String[] addresses = {"00:11:22:33:44:55"};
        int[] flags = {BluetoothMouseTransport.STANDBY_INPUT};
        try {
            // The Pod after a reboot: Toolkit's services are in and no helper is connected. The arm is tried for 30 s.
            call(arm, bridge, true, pnp, addresses, flags);
            check(waitFor(() -> fake.count("arm@none") >= 2, 2_000), "The arm wasn't tried again while no helper was connected");
            long until = SystemClock.elapsedRealtime() + 40_000;
            int seen = -1;
            while (SystemClock.elapsedRealtime() < until) {
                int now = fake.count("arm@none");
                if (now == seen) break;  // No new attempt for 1.5 s: the retries ended
                seen = now;
                SystemClock.sleep(1_500);
            }
            check(seen >= 55 && seen <= 60, "The arm's retries didn't end after about 30 s (" + seen + " attempts)");
            // Shizuku starts 20 s later: its helper connects and must get the arm now.
            SystemClock.sleep(1_000);
            fake.connect();
            call(changed, bridge);
            check(waitFor(() -> fake.count("arm@1") == 1, 3_000), "A helper that connected after the retries ended didn't get the arm");
            check(Arrays.equals(fake.lastPnp, pnp) && Arrays.equals(fake.lastAddresses, addresses),
                    "The later arm wasn't the one Toolkit's services want");
            // More changes with the same helper: it already has the arm.
            call(changed, bridge);
            call(changed, bridge);
            SystemClock.sleep(1_200);
            check(fake.count("arm@1") == 1, "The same helper got the arm again (" + fake.count("arm@1") + ")");
            // A new helper replaced it (Shizuku restarted, or the helper was handed over): armed again.
            fake.connect();
            call(changed, bridge);
            check(waitFor(() -> fake.count("arm@2") == 1, 3_000), "A helper that replaced the last one didn't get the arm");
            // A helper that refuses the arm isn't asked again and again.
            fake.armResult = 1;
            fake.connect();
            call(changed, bridge);
            check(waitFor(() -> fake.count("arm@3") == 1, 3_000), "A third helper didn't get the arm");
            call(changed, bridge);
            SystemClock.sleep(1_200);
            check(fake.count("arm@3") == 1, "A helper that refused the arm was asked again");
            fake.armResult = 0;
            // Toolkit's services removed for good: the connected helper is disarmed and a later helper gets nothing.
            call(disarm, bridge);
            check(waitFor(() -> fake.count("disarm@3") == 1, 3_000), "The connected helper wasn't disarmed");
            fake.connect();
            call(changed, bridge);
            SystemClock.sleep(1_200);
            check(fake.count("arm@4") == 0 && fake.count("disarm@4") == 0, "A helper that connected after a disarm got a call");
            // A disarm no helper answered reaches the next helper that connects (and no arm goes with it).
            call(arm, bridge, true, pnp, addresses, flags);
            check(waitFor(() -> fake.count("arm@4") == 1, 3_000), "The connected helper didn't get a new arm");
            fake.helper = null;
            int before = fake.size();
            call(disarm, bridge);
            check(waitFor(() -> fake.count("disarm@none") >= 1, 2_000), "The disarm wasn't tried without a helper");
            fake.connect();
            call(changed, bridge);
            check(waitFor(() -> fake.count("disarm@5") == 1, 3_000), "A disarm no helper answered didn't reach the next one");
            SystemClock.sleep(800);
            check(fake.count("arm@5") == 0 && fake.count("disarm@5") == 1, "The next helper got more than the disarm");
            check(fake.size() > before, "No calls recorded");
            // A takeover (Toolkit adds its own services again) drops the old arm: a helper connecting meanwhile gets none.
            fake.helper = null;
            int tried = fake.count("arm@none");
            call(arm, bridge, true, pnp, addresses, flags);
            check(waitFor(() -> fake.count("arm@none") > tried, 2_000), "The new arm wasn't tried");
            call(beginTakeOver, bridge);
            fake.connect();
            call(changed, bridge);
            SystemClock.sleep(1_500);
            check(fake.count("arm@6") == 0, "A helper connecting during a takeover got the old services' arm");
            // a takeover keeps a disarm no helper confirmed (until the new arm replaces it).
            fake.helper = null;
            call(disarm, bridge);
            check(waitFor(() -> fake.count("disarm@none") >= 2, 2_000), "The disarm wasn't tried without a helper");
            call(beginTakeOver, bridge);
            fake.connect();
            call(changed, bridge);
            check(waitFor(() -> fake.count("disarm@7") == 1, 3_000), "A takeover dropped a disarm no helper had confirmed");
            check(fake.count("arm@7") == 0, "A helper connecting during a takeover got an arm");
            // a disarm answered 2 (cleanup didn't run, a copy may be left) is asked again, then done on 0.
            fake.disarmResult = 2;
            call(disarm, bridge);
            check(waitFor(() -> fake.count("disarm@7") >= 3, 2_500), "A disarm answered 2 wasn't asked again");
            // a takeover cancels only a pending arm; this disarm's retries keep going.
            call(beginTakeOver, bridge);
            int during = fake.count("disarm@7");
            check(waitFor(() -> fake.count("disarm@7") > during, 1_500), "A takeover stopped a disarm still being retried");
            fake.disarmResult = 0;
            check(waitFor(() -> settled(fake, "disarm@7"), 3_000), "The disarm kept going after the helper confirmed it");
            fake.connect();
            call(changed, bridge);
            SystemClock.sleep(1_200);
            check(fake.count("disarm@8") == 0 && fake.count("arm@8") == 0, "A confirmed disarm was sent to the next helper");
            // helper changes don't restart the retries of an arm a connected helper keeps failing.
            fake.failing = true;
            call(arm, bridge, true, pnp, addresses, flags);
            for (int i = 0; i < 6; i++) { call(changed, bridge); SystemClock.sleep(200); }
            SystemClock.sleep(300);
            int failed = fake.count("arm@8");
            check(failed >= 2 && failed <= 5, "Helper changes restarted the retries (" + failed + " arms in 1.5 s)");
            fake.failing = false;
            check(waitFor(() -> fake.count("arm@8") > failed && settled(fake, "arm@8"), 3_000),
                    "The retries didn't stop once the helper answered");
            int answered = fake.count("arm@8");
            check(answered <= failed + 2, "More arms than retries (" + answered + ")");
            call(changed, bridge);
            SystemClock.sleep(1_200);
            check(fake.count("arm@8") == answered, "The helper got the arm again after answering");
        } finally {
            try {
                Field worker = BluetoothStandbyBridge.class.getDeclaredField("worker");
                worker.setAccessible(true);
                ((Handler) worker.get(bridge)).getLooper().quitSafely();
            } catch (ReflectiveOperationException | RuntimeException ignored) { }
        }
        return "a helper connecting after the arm's 30 s of retries is armed at once; not again for the same helper or one "
                + "that refused; a replacing helper is armed; an unanswered disarm reaches the next helper, also across a "
                + "takeover; a disarm answered 2 is asked again; no arm after a disarm or during a takeover; helper changes "
                + "don't restart retries";
    }

    /** No new call of this kind for 700 ms. */
    private static boolean settled(Fake fake, String call) {
        int before = fake.count(call);
        SystemClock.sleep(700);
        return fake.count(call) == before;
    }

    private static Method method(String name, Class<?>... types) throws NoSuchMethodException {
        Method m = BluetoothStandbyBridge.class.getDeclaredMethod(name, types);
        m.setAccessible(true);
        return m;
    }

    private static void call(Method m, Object target, Object... args) {
        try { m.invoke(target, args); }
        catch (InvocationTargetException failure) { throw new AssertionError(m.getName() + ": " + failure.getCause()); }
        catch (IllegalAccessException failure) { throw new AssertionError(failure); }
    }

    private static boolean waitFor(BooleanSupplier condition, long ms) {
        long until = SystemClock.elapsedRealtime() + ms;
        while (SystemClock.elapsedRealtime() < until) {
            if (condition.getAsBoolean()) return true;
            SystemClock.sleep(50);
        }
        return condition.getAsBoolean();
    }
}
