package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;

/**
 * Lines about Shizuku's Start on boot follow its switch while their page stays in front: {@code main}, {@code settings},
 * {@code popup}, {@code deck}, {@code guide} (its Start step) and {@code short} (the short Start Shizuku card). A real Shizuku-Next is installed; its boot receiver is switched as root
 * on the disposable emulator, which is what its own setting does.
 */
final class Checks1246 {
    private static final String RECEIVER = ShizukuBuildCatalog.PACKAGE + "/" + ShizukuBootStart.RECEIVER;
    private final Instrumentation inst;
    private final Context app;
    private final int width;
    private final List<String> problems = new ArrayList<>();
    private final List<Long> took = new ArrayList<>();
    private int checked;
    private Activity page;

    private Checks1246(Instrumentation inst) {
        this.inst = inst;
        app = inst.getTargetContext();
        width = app.getResources().getDisplayMetrics().widthPixels;
    }

    static String run(Instrumentation inst, String part) throws Exception {
        Checks1246 c = new Checks1246(inst);
        AppPreferences.PrivilegeMode was = AppPreferences.getPrivilegeMode(c.app);
        int method = WidgetStartup.method(c.app);
        boolean boot = AppPreferences.isStartOnBootEnabled(c.app), deck = AppPreferences.isWidgetDeckEnabled(c.app);
        try {
            c.boot(false);
            c.ui(() -> {
                AppPreferences.setPrivilegeMode(c.app, AppPreferences.PrivilegeMode.SHIZUKU);
                AppPreferences.setStartOnBootEnabled(c.app, true);
                AppPreferences.setWidgetDeckEnabled(c.app, true);
                return WidgetStartup.save(c.app, WidgetStartupPolicy.STANDARD);
            });
            switch (part) {
                case "main" -> c.mainPage();
                case "settings" -> c.settings();
                case "popup" -> c.popup();
                case "deck" -> c.deck();
                case "guide" -> c.guide(false);
                case "short" -> c.guide(true);
                default -> throw new IllegalArgumentException(part);
            }
        } finally {
            c.boot(false);
            if (c.page != null) inst.runOnMainSync(c.page::finish);
            c.ui(() -> {
                AppPreferences.setPrivilegeMode(c.app, was);
                AppPreferences.setStartOnBootEnabled(c.app, boot);
                AppPreferences.setWidgetDeckEnabled(c.app, deck);
                return WidgetStartup.save(c.app, method);
            });
        }
        if (!c.problems.isEmpty()) throw new AssertionError(c.problems.size() + " of " + c.checked + ": " + String.join(" | ", c.problems));
        return c.checked + " checks, updated after " + c.took + " ms on Android " + android.os.Build.VERSION.RELEASE;
    }

    private boolean check(boolean ok, String problem) {
        checked++;
        if (!ok) problems.add(problem);
        return ok;
    }

    // ---- the five places -----------------------------------------------------------------------------------------------

    private void mainPage() throws Exception {
        open(MainActivity.class);
        TextView line = ui(() -> (TextView) find(page.getWindow().getDecorView(), "pod-startup-hint"));
        ui(() -> {  // The cards are hidden until Shizuku runs
            for (View v = line; v != null; v = v.getParent() instanceof View up ? up : null) v.setVisibility(View.VISIBLE);
            line.requestRectangleOnScreen(new Rect(0, 0, line.getWidth(), line.getHeight()), true);
            return null;
        });
        follows("main", () -> line, "Turn on Start on boot in Shizuku-Next.", "podStartupWatch", page, MainActivity.class);
    }

    private void settings() throws Exception {
        open(SettingsHubActivity.class);
        follows("settings", () -> (TextView) find(page.getWindow().getDecorView(), "pod-startup-hint"), "Turn on Start on boot in Shizuku-Next.", "startupWatch", page, SettingsHubActivity.class);
    }

    private void popup() throws Exception {
        open(SettingsHubActivity.class);
        ui(() -> { WidgetStartupControls.show(page, () -> { }); return null; });
        inst.waitForIdleSync();
        TextView line = null;
        for (View root : ui(android.view.inspector.WindowInspector::getGlobalWindowViews)) if (line == null) line = (TextView) ui(() -> find(root, "widget-startup-status"));
        TextView shown = line;
        follows("popup", () -> shown, "Turn on Start on boot in Shizuku-Next.", "bootWatch", controls(line), WidgetStartupControls.class);
    }

    private void deck() throws Exception {
        open(WidgetDeckSettingsActivity.class);
        TextView line = ui(() -> (TextView) find(page.getWindow().getDecorView(), "widget-startup-status"));
        ui(() -> { line.requestRectangleOnScreen(new Rect(0, 0, line.getWidth(), line.getHeight()), true); return null; });
        follows("deck", () -> line, "Turn on Start on boot in Shizuku-Next.", "bootWatch", controls(line), WidgetStartupControls.class);
    }

    private void guide(boolean ranBefore) throws Exception {
        android.content.SharedPreferences store = app.getSharedPreferences("shizuku_setup", Context.MODE_PRIVATE);
        store.edit().clear().commit();
        if (ranBefore) ShizukuSetupGuide.markRan(app);
        try {
            open(MainActivity.class);
            Field field = MainActivity.class.getDeclaredField("shizukuGuide");
            field.setAccessible(true);
            ShizukuSetupGuide guide = (ShizukuSetupGuide) field.get(page);
            long opened = SystemClock.uptimeMillis();
            if (!check(until(guide::isShown, 15), "The setup page isn't shown; " + ui(() -> "connecting " + PrivilegedSetupGate.connecting(page) + ", ready " + PrivilegedSetupGate.ready(page) + ", finishing " + page.isFinishing() + ", destroyed " + page.isDestroyed()))) return;
            check(SystemClock.uptimeMillis() - opened < 8000L, "The setup card came after " + (SystemClock.uptimeMillis() - opened) + " ms");
            if (!ranBefore) {  // Paired by hand: the Start step
                Field confirmed = ShizukuSetupGuide.class.getDeclaredField("confirmedInstallTime");
                confirmed.setAccessible(true);
                ui(() -> { confirmed.setLong(guide, ShizukuSetupGuide.shizukuInstallTime(app)); guide.render(); return null; });
            }
            inst.waitForIdleSync();
            Field text = ShizukuSetupGuide.class.getDeclaredField(ranBefore ? "bootHintText" : "stepBootHintText");
            text.setAccessible(true);
            TextView line = (TextView) text.get(guide);
            if (!check(ui(line::isShown), "Its line isn't shown")) return;
            follows(ranBefore ? "short" : "guide", () -> line, "Start Shizuku after a restart, or turn on Start on boot in Shizuku-Next", "bootWatch", guide, ShizukuSetupGuide.class);
        } finally {
            store.edit().clear().commit();
        }
    }

    private WidgetStartupControls controls(View line) {
        View at = line;
        while (!(at instanceof WidgetStartupControls)) at = (View) at.getParent();
        return (WidgetStartupControls) at;
    }

    // ---- one line ------------------------------------------------------------------------------------------------------

    private interface Line { TextView get() throws Exception; }

    private void follows(String name, Line where, String asks, String watchField, Object owner, Class<?> in) throws Exception {
        where = settled(where);
        Line line = where;
        if (!check(until(() -> now(line.get(), asks, true), 5), name + ": it doesn't ask for Start on boot but says \"" + ui(() -> line.get().getText()) + "\"")) return;
        shot(name + "-off");
        if (!check(flips(line, asks, true), name + ": the line stays after turning Start on boot on in Shizuku")) return;
        shot(name + "-on");
        check(flips(line, asks, false), name + ": the line doesn't come back after turning it off");
        check(flips(line, asks, true), name + ": the line stays the second time");
        // The same without Android's announcement, which can come late: read again every two seconds.
        Field field = in.getDeclaredField(watchField);
        field.setAccessible(true);
        ShizukuBootWatch watch = (ShizukuBootWatch) field.get(owner);
        Field receiver = ShizukuBootWatch.class.getDeclaredField("changed"), watched = ShizukuBootWatch.class.getDeclaredField("page"), refresh = ShizukuBootWatch.class.getDeclaredField("refresh");
        receiver.setAccessible(true);
        watched.setAccessible(true);
        refresh.setAccessible(true);
        View at = (View) watched.get(watch);
        check(ui(at::isShown), name + ": the watched card isn't shown");
        ui(() -> { at.getContext().unregisterReceiver((BroadcastReceiver) receiver.get(watch)); return null; });
        try {
            for (boolean on : new boolean[]{false, true, false}) {
                check(flips(line, asks, on), name + ": without the announcement the line doesn't follow " + (on ? "on" : "off"));
                check(took.get(took.size() - 1) < 5000L, name + ": that took " + took.get(took.size() - 1) + " ms");
            }
        } finally {  // Leaving the page unregisters it again
            ui(() -> { androidx.core.content.ContextCompat.registerReceiver(at.getContext(), (BroadcastReceiver) receiver.get(watch), new android.content.IntentFilter("checks1246"), androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED); return null; });
        }
        if (!(owner instanceof ShizukuSetupGuide)) {  // Another startup method: Shizuku's setting doesn't matter
            for (int method : new int[]{WidgetStartupPolicy.OFF, WidgetStartupPolicy.STANDARD}) {
                ui(() -> { WidgetStartup.save(app, method); ((Runnable) refresh.get((ShizukuBootWatch) field.get(owner))).run(); return null; });
                check(repeating((ShizukuBootWatch) field.get(owner)) == (method == WidgetStartupPolicy.STANDARD), name + ": wrong repeat for startup method " + method);
            }
        }
        // Off screen nothing repeats and nothing stays registered.
        inst.runOnMainSync(page::finish);
        check(until(() -> !at.isAttachedToWindow(), 5), name + ": the page stays");
        check(!repeating(watch), name + ": it keeps checking after the page closed");
        Field listening = ShizukuBootWatch.class.getDeclaredField("listening");
        listening.setAccessible(true);
        check(!listening.getBoolean(watch), name + ": it still listens after the page closed");
        page = null;
    }

    /** A page may rebuild its cards just after opening: wait until the same line stays for a second. */
    private Line settled(Line where) throws Exception {
        for (int tries = 0; tries < 8; tries++) {
            TextView one = ui(where::get);
            SystemClock.sleep(1000L);
            if (one != null && one == ui(where::get)) break;
        }
        TextView shown = ui(where::get);
        ui(() -> { shown.requestRectangleOnScreen(new Rect(0, 0, shown.getWidth(), shown.getHeight()), true); return null; });
        return where;
    }

    /** A rebuilt page attaches its cards in the next layout pass; until then the line can't be found. */
    private static boolean now(TextView line, String asks, boolean asking) { return line != null && asking(line, asks) == asking; }

    private static boolean asking(TextView line, String asks) {
        return line.getVisibility() == View.VISIBLE && ((View) line.getParent()).getVisibility() == View.VISIBLE && line.getText().toString().replace('\u00a0', ' ').startsWith(asks) && hostShown(line);
    }
    /** The guide's line sits in a callout that hides as a whole. */
    private static boolean hostShown(View line) {
        for (View at = line; at != null && !(at instanceof ShizukuSetupGuide); at = at.getParent() instanceof View up ? up : null)
            if (at instanceof Callout && at.getVisibility() != View.VISIBLE) return false;
        return true;
    }

    private boolean flips(Line line, String asks, boolean on) throws Exception {
        boot(on);
        long start = SystemClock.uptimeMillis();
        boolean done = until(() -> now(line.get(), asks, !on), 12);  // Android may hold announcements for 10 s after it started
        took.add(SystemClock.uptimeMillis() - start);
        inst.waitForIdleSync();
        return done;
    }

    private boolean repeating(ShizukuBootWatch watch) throws Exception {
        Field check = ShizukuBootWatch.class.getDeclaredField("check");
        check.setAccessible(true);
        Field at = ShizukuBootWatch.class.getDeclaredField("page");
        at.setAccessible(true);
        return ui(() -> { android.os.Handler handler = ((View) at.get(watch)).getHandler(); return handler != null && handler.hasCallbacks((Runnable) check.get(watch)); });
    }

    // ---- helpers -------------------------------------------------------------------------------------------------------

    private void open(Class<? extends Activity> which) {
        page = inst.startActivitySync(new Intent(app, which).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        inst.waitForIdleSync();
    }
    private static View find(View root, String tag) { return root.findViewWithTag(tag); }
    private void boot(boolean on) throws Exception {
        ParcelFileDescriptor[] shell = inst.getUiAutomation().executeShellCommandRw("su 0 sh");
        try (OutputStream to = new ParcelFileDescriptor.AutoCloseOutputStream(shell[1])) {
            to.write(("pm " + (on ? "enable" : "disable") + " --user 0 " + RECEIVER + "\n").getBytes(StandardCharsets.UTF_8));
        }
        try (InputStream from = new ParcelFileDescriptor.AutoCloseInputStream(shell[0])) { while (from.read() >= 0) { } }
        int now = ShizukuBootStart.read(app);
        if (now != (on ? ShizukuSetupSteps.BOOT_ON : ShizukuSetupSteps.BOOT_OFF)) throw new AssertionError("The made-up switch didn't work: " + now);
    }
    private void shot(String name) throws Exception {
        inst.waitForIdleSync();
        SystemClock.sleep(360L);
        Bitmap image = inst.getUiAutomation().takeScreenshot();
        if (image == null) return;
        try (FileOutputStream out = new FileOutputStream(new File(app.getExternalFilesDir(null), "new46-" + name + "-" + width + ".png"))) { image.compress(Bitmap.CompressFormat.PNG, 100, out); }
        image.recycle();
    }
    private boolean until(Callable<Boolean> what, int seconds) throws Exception {
        long end = SystemClock.uptimeMillis() + seconds * 1000L;
        do { if (ui(what)) return true; SystemClock.sleep(50L); } while (SystemClock.uptimeMillis() < end);
        return false;
    }
    private <T> T ui(Callable<T> what) throws Exception {
        Object[] got = new Object[2];
        inst.runOnMainSync(() -> { try { got[0] = what.call(); } catch (Throwable problem) { got[1] = problem; } });
        if (got[1] instanceof Error error) throw error;
        if (got[1] != null) throw (Exception) got[1];
        @SuppressWarnings("unchecked") T result = (T) got[0];
        return result;
    }
}
