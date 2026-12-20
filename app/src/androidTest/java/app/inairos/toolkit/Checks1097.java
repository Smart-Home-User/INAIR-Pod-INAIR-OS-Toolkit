package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;

/**
 * 1097: forgetting a Samsung TV can't land between a key's last check and its send, and a paused first LG approval
 * carries over to Continue on Pod and Open setup on display (the TV is asked again without another tap). Forget's cleanup
 * can close a connection while a key for it waits (no deadlock). Synthetic records only; the LG remote uses an offline
 * connector, so no TV is contacted.
 */
final class Checks1097 {
    private static int checks;

    private static void require(boolean ok, String why) {
        if (!ok) throw new AssertionError(why);
        checks++;
    }

    /** For exact 1096: Forget lands between the check and the key. */
    static String previous(Instrumentation test) throws Exception {
        samsung(test.getTargetContext());
        return "Forget waits for a key already being checked";
    }

    static String run(Instrumentation test) throws Exception {
        checks = 0;
        Context app = test.getTargetContext();
        samsung(app);
        cleanup(test, app);
        lg(test, app);
        return checks + " checks: Samsung's key check and send can't be split by Forget (keys and typed channels), "
                + "Forget's cleanup can close a connection a key waits on, a paused first LG approval continues as an "
                + "approval request on the Pod and on the display";
    }

    // ---- Samsung: Forget can't land between a key's check and its send -------------------------------------------------
    private static void samsung(Context app) throws Exception {
        String id = SamsungTv.PREFIX + "checks1097";
        for (int round = 0; round < 2; round++) {
            boolean typed = round == 1;
            SamsungTv tv = new SamsungTv();
            CountDownLatch checking = new CountDownLatch(1);
            AtomicLong checked = new AtomicLong(), forgotten = new AtomicLong();
            Thread key = new Thread(() -> {
                java.util.function.BooleanSupplier valid = () -> {
                    checking.countDown();
                    SystemClock.sleep(400);  // A forget tried now must wait until the key is queued (or refused)
                    checked.set(SystemClock.elapsedRealtimeNanos());  // The check ends; the send comes next
                    return true;
                };
                try {
                    if (typed) tv.typeChannel("7", valid); else tv.click(SamsungTv.Key.VOLUP, valid);
                } catch (Exception expected) {
                    // No connection in the test: the send itself fails, after the check, still inside the step.
                }
            }, "Checks1097Key");
            Thread forget = new Thread(() -> {
                try { checking.await(5, TimeUnit.SECONDS); } catch (InterruptedException stopped) { return; }
                SystemClock.sleep(50);
                SamsungTv.forget(app, id);
                forgotten.set(SystemClock.elapsedRealtimeNanos());
            }, "Checks1097Forget");
            key.start(); forget.start();
            key.join(5_000); forget.join(5_000);
            require(checked.get() > 0 && forgotten.get() > 0, "Both finished");
            // Forget may only finish after the check-and-send step (the send follows the check inside it).
            if (forgotten.get() < checked.get())
                throw new AssertionError("Forget landed between the check and the key" + (typed ? " (typed channel)" : ""));
            checks++;
        }
    }

    // ---- Samsung: Forget's cleanup can close a connection while a key for it waits ----------------------------------------
    // The cleanup is a preferences listener: on the main thread it runs inside Forget's class lock and closes the
    // connection (the connection's own lock). A key waiting for the class lock must not hold that lock meanwhile.
    private static void cleanup(Instrumentation test, Context app) throws Exception {
        String id = SamsungTv.PREFIX + "checks1097-cleanup";
        SamsungTv tv = new SamsungTv();
        require(SamsungTv.records(app).edit().putString(id, "{}").commit(), "A synthetic Samsung record");
        CountDownLatch inForget = new CountDownLatch(1), keyWaiting = new CountDownLatch(1), closed = new CountDownLatch(1);
        AtomicBoolean underLock = new AtomicBoolean(), closedInTime = new AtomicBoolean(), keyBlocked = new AtomicBoolean();
        Thread[] keyThread = new Thread[1];
        SharedPreferences.OnSharedPreferenceChangeListener closing = (prefs, key) -> {
            if (!id.equals(key)) return;
            underLock.set(Thread.holdsLock(SamsungTv.class));
            inForget.countDown();
            try { keyWaiting.await(2, TimeUnit.SECONDS); } catch (InterruptedException stopped) { return; }
            // Probe only once the key really waits for the class lock.
            long until = SystemClock.uptimeMillis() + 2_000;
            while (keyThread[0].getState() != Thread.State.BLOCKED && SystemClock.uptimeMillis() < until) SystemClock.sleep(5);
            keyBlocked.set(keyThread[0].getState() == Thread.State.BLOCKED);
            new Thread(() -> { synchronized (tv) { closed.countDown(); } }, "Checks1097Close").start();  // As close() does
            // Closed while Forget still runs: once Forget returns, a waiting key goes on and the close gets through anyway.
            try { closedInTime.set(closed.await(2, TimeUnit.SECONDS)); } catch (InterruptedException stopped) { /* Checked below */ }
        };
        SamsungTv.records(app).registerOnSharedPreferenceChangeListener(closing);
        Thread key = new Thread(() -> {
            try { inForget.await(5, TimeUnit.SECONDS); } catch (InterruptedException stopped) { return; }
            keyWaiting.countDown();
            try { tv.click(SamsungTv.Key.VOLUP, () -> SamsungTv.saved(app, id)); } catch (Exception refused) { /* Forgotten */ }
        }, "Checks1097Key");
        keyThread[0] = key;
        key.start();
        try {
            test.runOnMainSync(() -> SamsungTv.forget(app, id));
        } finally {
            SamsungTv.records(app).unregisterOnSharedPreferenceChangeListener(closing);
        }
        key.join(5_000);
        require(underLock.get(), "The cleanup ran inside Forget's lock (the case that matters)");
        require(keyBlocked.get(), "The key waited for Forget's lock meanwhile");
        require(closedInTime.get(), "Forget's cleanup closed the connection while a key waited (no deadlock)");
        require(!SamsungTv.saved(app, id), "Forgotten");
    }

    // ---- LG: a paused first approval carries over ------------------------------------------------------------------------
    private static void lg(Instrumentation test, Context app) throws Exception {
        boolean controls = AppPreferences.areRemoteCastControlsEnabled(app);
        AppPreferences.setRemoteCastControlsEnabled(app, true);
        String id = WebOsDevices.save(app, "192.168.29.97", "A".repeat(43) + "=", "synthetic-1097");
        String host = WebOsDevices.record(app, id).getString("host");
        // Offline: records each attempt and fails it, so no TV is contacted.
        List<String> attempts = Collections.synchronizedList(new ArrayList<>());
        CountDownLatch attempted = new CountDownLatch(1);
        LgRemoteController.Connector offline = new LgRemoteController.Connector() {
            @Override public void connect(WebOsWire wire, Context context, String to, String pin) throws Exception {
                attempts.add(to);
                attempted.countDown();
                throw new IOException("synthetic, no TV");
            }
            @Override public void wake(Context context, String device, BooleanSupplier current) { }
            @Override public void pointer(WebOsWire wire, Context c, String to, String pin, String endpoint) throws Exception {
                throw new IOException("synthetic, no TV");
            }
        };
        LgRemoteController widget = onMain(test, () -> {
            LgRemoteController made = new LgRemoteController(app, () -> {}, offline);
            made.visible(true);
            return made;
        });
        try {
            require(!WebOsDevices.remoteApproved(app, id), "A saved LG TV without remote approval");
            LgRemoteController.ForegroundSearch approval = LgRemoteController.ForegroundSearch.lgApproval(id);
            LgRemoteController.ForegroundSearch remote = LgRemoteController.ForegroundSearch.androidRemote(id);
            require(approval.approval() && approval.savedRemote() && approval.androidId().equals(id)
                    && "LG TV remote".equals(approval.title()), "An approval request for that LG remote");
            require(!remote.approval() && !approval.equals(remote), "Kept apart from a plain reconnect");
            require(approval.intent(app).getBooleanExtra("approval", false)
                    && !remote.intent(app).getBooleanExtra("approval", true), "The display's page is told which");

            // The paused page and the request it hands on.
            set(widget, "selected", id);
            set(widget, "blockedAndroid", id);
            set(widget, "blockedApproval", id);
            require(approval.equals(widget.blockedForegroundSearch()), "A paused approval hands on an approval request");
            set(widget, "blockedApproval", "");
            require(remote.equals(widget.blockedForegroundSearch()), "A paused reconnect hands on a reconnect");
            set(widget, "blockedApproval", id);
            Method paused = LgRemoteController.class.getDeclaredMethod("networkPaused",
                    LgRemoteController.ForegroundSearch.class, WebOsDiscovery.Stage.class, Runnable.class, Runnable.class);
            paused.setAccessible(true);
            onMain(test, () -> paused.invoke(widget, approval, WebOsDiscovery.Stage.BLOCKED, (Runnable) () -> {}, (Runnable) () -> {}));
            List<String> rows = Arrays.asList(widget.frame().rows());
            boolean external = ExternalDisplayMonitor.isExternalOrMiracastActive(app);
            require(rows.contains(external ? LgRemoteController.OPEN_ON_DISPLAY : LgRemoteController.CONTINUE_ON_POD),
                    "Continue on Pod or Open setup on display: " + rows);

            // Continued on the Pod (or resumed from the display): the TV is asked again, no Request access page.
            String[] asked = onMain(test, () -> { widget.retryInForeground(approval); return widget.frame().rows(); });
            require(Arrays.asList(asked).contains("Approve on your LG TV"),
                    "The approval request goes out right away: " + Arrays.toString(asked));
            require(attempted.await(5, TimeUnit.SECONDS) && attempts.contains(host), "It reached the saved TV's address: " + attempts);
            onMain(test, () -> { widget.visible(false); widget.visible(true); return null; });
            set(widget, "selected", id);
            String[] plain = onMain(test, () -> { widget.retryInForeground(remote); return widget.frame().rows(); });
            require(!Arrays.asList(plain).contains("Approve on your LG TV"), "A plain reconnect doesn't ask for approval");
            onMain(test, () -> { widget.visible(false); widget.visible(true); return null; });
            set(widget, "selected", id);
            SystemClock.sleep(500);  // Let the plain reconnect's attempts settle
            int before = attempts.size();
            boolean[] sent = new boolean[1];
            String[] resumed = onMain(test, () -> { sent[0] = widget.resumeSavedRemote(id, true); return widget.frame().rows(); });
            require(sent[0] && Arrays.asList(resumed).contains("Approve on your LG TV"),
                    "Resumed from the display page as an approval: " + Arrays.toString(resumed));
            long until = SystemClock.uptimeMillis() + 5_000;
            while (attempts.size() == before && SystemClock.uptimeMillis() < until) SystemClock.sleep(20);
            require(attempts.size() > before, "That approval reached the connector too");
            onMain(test, () -> { widget.visible(false); widget.visible(true); return null; });
            set(widget, "selected", "");
            require(!onMain(test, () -> widget.resumeSavedRemote(id, true)),
                    "Not shown on the Pod: nothing sent, so the display page says what to tap");
            List<String> tried;
            synchronized (attempts) { tried = new ArrayList<>(attempts); }
            require(!tried.isEmpty() && Collections.frequency(tried, host) == tried.size(), "Only the synthetic TV was tried: " + tried);
        } finally {
            onMain(test, () -> { widget.visible(false); return null; });
            WebOsDevices.forget(app, id);
            AppPreferences.setRemoteCastControlsEnabled(app, controls);
        }
    }

    private static void set(Object target, String name, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    private static <T> T onMain(Instrumentation test, Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        test.runOnMainSync(task);
        return task.get();
    }
}
