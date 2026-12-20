package app.inairos.toolkit;

import android.appwidget.AppWidgetProviderInfo;
import android.content.ComponentName;
import android.content.Context;
import android.os.SystemClock;

import java.lang.reflect.Field;

/**
 * Build 671 widget-loading checks on the isolated emulator: the Pod note, the helper's process
 * check (in the shell process), the 10-second loading clock, and the re-add that keeps the
 * layout. Binds real emulator widgets only after "appwidget grantbind" for Toolkit, and removes
 * them again. Run from WidgetPickerInstrumentation on the main thread.
 */
final class WidgetLoadingChecks {
    private static final ComponentName ANALOG = new ComponentName("com.google.android.deskclock",
            "com.android.alarmclock.AnalogAppWidgetProvider");
    private static final ComponentName STOPWATCH = new ComponentName("com.google.android.deskclock",
            "com.android.alarmclock.StopwatchAppWidgetProvider");
    private static int checks;

    static int run(Context context) throws Exception {
        checks = 0;
        footer();
        check(WidgetAppProcess.state("not a package; rm") == WidgetAppProcess.UNKNOWN,
                "Invalid package refused without running anything");
        store(context);
        return checks;
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
        checks++;
    }

    private static void footer() {
        check("Open Grok to load · Tap to fix".equals(AndroidWidgetStatus.footer(true, false, "Grok")),
                "Stuck note names the app");
        check(AndroidWidgetStatus.footer(true, true, "Grok").equals(AndroidWidgetStatus.footer(true, true)),
                "A loaded widget never shows the stuck note");
        check(AndroidWidgetStatus.footer(false, false, "Grok").equals(AndroidWidgetStatus.footer(false, false)),
                "No widget: set-up note, not the stuck note");
        check(AndroidWidgetStatus.footer(true, false, null).equals(AndroidWidgetStatus.footer(true, false)),
                "Not stuck yet: the ordinary note");
        String longName = AndroidWidgetStatus.shortName("A Very Long Widget App Name Indeed");
        check(longName.length() <= 16 && longName.endsWith("…"), "Long app names are shortened: " + longName);
        check("Grok".equals(AndroidWidgetStatus.shortName(" Grok ")), "Short names kept");
    }

    /** Run with the same UID as the shell helper on the isolated emulator while instrumentation is alive. */
    public static void main(String[] args) {
        if (android.os.Process.myUid() == 2000 && android.os.Build.MODEL.contains("sdk")
                && WidgetAppProcess.state("app.inairos.toolkit") == WidgetAppProcess.RUNNING
                && WidgetAppProcess.state("com.example.not.running.widget") == WidgetAppProcess.NOT_RUNNING)
            System.out.println("WIDGET_PROCESS_OK");
    }

    private static void store(Context context) throws Exception {
        AndroidWidgetStore store = AndroidWidgetStore.get(context);
        int original = store.id();
        check(original < 0, "Emulator store starts without a widget (test data only)");
        int first = bind(store, ANALOG);
        int second = -1, third = -1;
        try {
            check(store.replace(first), "First widget saved");
            // The clock provider publishes its views after binding; the cache is re-read without listening.
            boolean cached = false;
            for (int i = 0; i < 30 && !cached; i++) {
                cached = store.refreshContent();
                if (!cached) SystemClock.sleep(100);
            }
            check(cached, "Cached widget content re-read while not listening");
            store.visible("loading-test", true);
            store.render();
            Field received = AndroidWidgetStore.class.getDeclaredField("receivedContent");
            Field waiting = AndroidWidgetStore.class.getDeclaredField("waitingSince");
            Field verification = AndroidWidgetStore.class.getDeclaredField("verification");
            received.setAccessible(true); waiting.setAccessible(true); verification.setAccessible(true);
            check(received.getBoolean(store) || waiting.getLong(store) > 0,
                    "Creating the widget's view starts the loading clock (or content arrived)");

            long now = SystemClock.elapsedRealtime();
            received.setBoolean(store, false);
            waiting.setLong(store, now - 5_000L);
            check(!store.loadingStuck(), "Not stuck within 10 s");
            long remaining = store.loadingWaitRemaining();
            check(remaining > 3_000L && remaining <= 5_000L, "About 5 s left: " + remaining);
            verification.set(store, "blocked");
            check(store.loadingStuck(), "INAIR's logged block counts as stuck right away");
            verification.set(store, "unverified");
            waiting.setLong(store, now - 11_000L);
            check(store.loadingStuck() && store.loadingWaitRemaining() == 0, "Stuck after 10 s");
            received.setBoolean(store, true);
            check(!store.loadingStuck() && store.loadingWaitRemaining() == -1, "Content ends the wait");
            received.setBoolean(store, false);
            waiting.setLong(store, 0L);
            check(!store.loadingStuck() && store.loadingWaitRemaining() == -1, "No view shown yet: not waiting");
            check("com.google.android.deskclock".equals(store.providerPackage()), "Provider package");
            check(!store.providerAppLabel().isEmpty(), "Provider app name");

            // A user layout, then the stuck-widget re-add: same provider keeps it all.
            AppWidgetProviderInfo info = store.info();
            int width = Math.min(AndroidWidgetStore.maximumWidth(info), store.width() + 20);
            store.resize(width, store.height());
            store.setScalePercent(80);
            store.setTrim(new int[]{5, 0, 5, 0});
            int savedWidth = store.width(), savedHeight = store.height();
            second = bind(store, ANALOG);
            check(store.replace(second, true), "Re-added widget saved");
            check(store.id() == second, "New widget swapped in");
            check(store.manager.getAppWidgetInfo(first) == null, "Old widget deleted after the swap");
            first = -1;
            check(store.width() == savedWidth && store.height() == savedHeight, "Size kept");
            check(store.scalePercent() == 80 && store.trim(0) == 5 && store.trim(2) == 5, "Scale and trim kept");
            check(!received.getBoolean(store) && waiting.getLong(store) == 0L, "Loading clock restarts");

            // A different provider never inherits the old layout, even when asked to keep it.
            third = bind(store, STOPWATCH);
            check(store.replace(third, true), "Different provider saved");
            check(store.scalePercent() == 100 && !store.hasTrim(), "Layout reset for another provider");
            check(store.manager.getAppWidgetInfo(second) == null, "Previous widget deleted");
            second = -1;
        } finally {
            store.visible("loading-test", false);
            if (store.id() >= 0) store.remove();
            for (int id : new int[]{first, second, third})
                if (id >= 0 && store.manager.getAppWidgetInfo(id) != null) store.host.deleteAppWidgetId(id);
            store.setScalePercent(100);
            store.setTrim(new int[]{0, 0, 0, 0});
        }
        check(store.id() < 0, "Test widgets removed");
    }

    private static int bind(AndroidWidgetStore store, ComponentName provider) {
        int id = store.host.allocateAppWidgetId();
        if (!store.manager.bindAppWidgetIdIfAllowed(id, provider)) {
            store.host.deleteAppWidgetId(id);
            throw new AssertionError("Grant bind first: adb shell appwidget grantbind --package app.inairos.toolkit");
        }
        return id;
    }

    private WidgetLoadingChecks() {}
}
