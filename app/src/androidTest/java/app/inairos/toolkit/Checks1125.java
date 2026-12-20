package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** Disposable emulator only. The fake button never opens a socket or changes the radio. */
final class Checks1125 {
    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    static String run(Instrumentation test) throws Exception {
        Context app = test.getTargetContext();
        queue(app);
        reconnect();
        hub();
        check(FanCurve.slowsNote(true).contains("9 °F") && FanCurve.slowsNote(false).contains("5 °C"), "Cooling units");
        check(FanSpeed.STAYS_NOTE.contains("external display") && PerAppAutomationsActivity.HEAT_DETAIL.contains("external display"),
                "Fan applies to displays");
        String[][] terms = {
            {"hdmi connect", "When an external display connects"},
            {"usb c displayport connect", "When an external display connects"},
            {"dp displayport disconnect", "When an external display disconnects"},
            {"glasses close apps", "Close apps on the external display"},
            {"draw glasses result", "Draw result on the external display"},
            {"draw external display result", "Draw result on the external display"},
            {"fan curve cooling", FanCurve.SEARCH_TITLE},
            {"le retry", "Bluetooth Input connection"},
            {"ir hub reconnect", "IR hub"},
            {"playback button expired", "Media Controls"}
        };
        for (String[] pair : terms) {
            var found = SettingsSearch.search(pair[0]);
            check(found.stream().anyMatch(e -> e.title().equals(pair[1])), "Search " + pair[0]);
            check(AllSettingsCatalog.rows().stream().anyMatch(r -> r.name().equals(pair[1])
                    && !r.description().isEmpty() && r.foundIn(found)), "All settings " + pair[0]);
        }
        return "Slow remote, stale visit, normal key, LE retry gates, hub burst and expiry, fan units, 10 queries in both searches";
    }

    private static void queue(Context app) throws Exception {
        boolean previous = AppPreferences.areRemoteCastControlsEnabled(app);
        var controller = new LgRemoteController(app, () -> {});
        var keys = LgRemoteController.class.getDeclaredField("navigationKeys");
        var visits = LgRemoteController.class.getDeclaredField("visits");
        var send = LgRemoteController.class.getDeclaredMethod("sendKey", LanSetup.Job.class);
        keys.setAccessible(true);
        visits.setAccessible(true);
        send.setAccessible(true);
        ThreadPoolExecutor worker = (ThreadPoolExecutor) keys.get(controller);
        AtomicInteger count = new AtomicInteger();
        LanSetup.Job button = count::incrementAndGet;
        try {
            AppPreferences.setRemoteCastControlsEnabled(app, true);
            CountDownLatch release = new CountDownLatch(1);
            worker.execute(() -> {
                try { release.await(8, TimeUnit.SECONDS); }
                catch (InterruptedException stop) { Thread.currentThread().interrupt(); }
            });
            send.invoke(controller, button);
            android.os.SystemClock.sleep(2750);
            release.countDown();
            worker.submit(() -> {}).get(4, TimeUnit.SECONDS);
            check(count.get() == 0, "Expired remote tap was sent");
            CountDownLatch change = new CountDownLatch(1);
            worker.execute(() -> {
                try { change.await(8, TimeUnit.SECONDS); }
                catch (InterruptedException stop) { Thread.currentThread().interrupt(); }
            });
            send.invoke(controller, button);
            visits.setInt(controller, visits.getInt(controller) + 1);
            change.countDown();
            send.invoke(controller, button);
            worker.submit(() -> {}).get(4, TimeUnit.SECONDS);
            check(count.get() == 1, "Only current visit may send");
        } finally {
            worker.shutdownNow();
            AppPreferences.setRemoteCastControlsEnabled(app, previous);
        }
    }

    private static void reconnect() {
        for (int reason = 0; reason < 7; reason++) {
            BondedReconnect link = new BondedReconnect();
            check(!link.begin(false) && link.begin(true) && !link.begin(true), "Only selected receiver");
            check(!link.scheduleRetry(), "No retry pending or uncertain");
            if (reason == 1) link.rejected();
            else check(link.failedBeforeLink(), "Known failure");
            check(link.scheduleRetry() && !link.scheduleRetry(), "One retry scheduled");
            if (reason == 2) link.connected();
            boolean ok = link.retry(reason != 3, 50_000, reason == 4 ? 81_999 : reason == 5 ? 0 : 82_000);
            check(ok == (reason < 2 || reason == 6), "Retry conditions " + reason);
            if (reason == 6) {
                link.connected();
                check(link.usedOutbound() && !link.failedBeforeLink(), "Retry still requires HID evidence");
            } else link.rejected();
            check(!link.scheduleRetry() && !link.retry(true, 60_000, 120_000), "No third attempt");
        }
    }

    private static void hub() {
        var queue = new IrHub.PendingSends();
        var first = queue.offer(new byte[]{1}, "tv", 100);
        for (int i = 0; i < 150; i++) check(queue.offer(new byte[]{1}, "tv", 110) == null, "Held key bounded");
        var second = queue.offer(new byte[]{2}, "tv", 120);
        var third = queue.offer(new byte[]{3}, "tv", 130);
        check(second != null && third != null && queue.offer(new byte[]{4}, "tv", 140) == null, "Three distinct buttons");
        check(queue.begin(first, 2600) && !queue.begin(first, 2600), "Only once");
        check(queue.ready(first, "tv", 8100) && !queue.ready(first, "tv", 8101)
                && !queue.ready(first, "new", 200), "Limit reconnect and bind to hub");
        check(queue.begin(second, 2600) && !queue.begin(third, 2631), "Old taps expire");
        queue.invalidate();
        var current = queue.offer(new byte[]{1}, "new", 3000);
        queue.failed(first);
        check(queue.begin(current, 3010) && !queue.ready(first, "tv", 3020), "Previous send cannot affect new pairing");
        var waiting = queue.offer(new byte[]{2}, "new", 3020);
        queue.failed(current);
        check(!queue.begin(waiting, 3030) && !queue.ready(current, "new", 3040), "Unknown delivery cancels backlog");
    }
}
