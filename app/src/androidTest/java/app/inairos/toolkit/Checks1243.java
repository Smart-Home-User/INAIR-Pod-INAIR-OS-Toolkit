package app.inairos.toolkit;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.text.Layout;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;

/**
 * The open TCP port notice: {@code rules} reads its texts, the port rules and the searches, {@code look} draws Manage
 * Shizuku's row for every build and {@code live} opens and closes a made-up port under the real popup and setup guide.
 */
final class Checks1243 {
    private static final String BOOT = "service.adb.tcp.port", KEPT = "persist.adb.tcp.port";
    private static final String BODY = "This is fine on a network you trust. Any device on the network can make Android ask \"Allow USB debugging?\" with an RSA key fingerprint, but it can't connect unless you allow it.",
            CAUTION = "Only allow it if you just started Shizuku.", SAFER = "Wireless debugging is safer because it only accepts devices you paired with a code. ", STAYS = "If the port stays open, restart the Pod.";
    private final Instrumentation inst;
    private final Context app;
    private final int width;
    private final List<String> problems = new ArrayList<>();
    private int checked;
    private Activity page;

    private Checks1243(Instrumentation inst) {
        this.inst = inst;
        app = inst.getTargetContext();
        width = app.getResources().getDisplayMetrics().widthPixels;
    }

    static String run(Instrumentation inst, String part) throws Exception {
        Checks1243 checks = new Checks1243(inst);
        try {
            if ("live".equals(part)) checks.live();
            else if (checks.check(exists("TcpModeNotes"), "Nothing says how to turn TCP mode off")) {
                if ("look".equals(part)) Look.run(checks); else Rules.run(checks);
            }
        } finally {
            checks.port("", "");
            if (checks.page != null) inst.runOnMainSync(checks.page::finish);
        }
        if (!checks.problems.isEmpty()) throw new AssertionError(checks.problems.size() + " of " + checks.checked + ": " + String.join(" | ", checks.problems));
        return checks.checked + " checks (" + ShizukuApp.name() + ")";
    }

    private boolean check(boolean ok, String problem) {
        checked++;
        if (!ok) problems.add(problem);
        return ok;
    }
    private void same(Object want, Object got, String where) { check(want.equals(got), where + " says \"" + got + "\""); }
    private static boolean exists(String name) {
        try { Class.forName("app.inairos.toolkit." + name); return true; } catch (ClassNotFoundException missing) { return false; }
    }
    private static String off(String build, String name) {
        return switch (build) {
            case "next" -> "To turn TCP mode off: in " + name + ", open Settings → Wireless debugging and turn off TCP mode. " + STAYS;
            case "thedjchi" -> "To turn TCP mode off: in " + name + ", open Settings and turn off TCP mode under Behavior. If it asks to restart Shizuku, stay on Wi-Fi and tap OK. " + STAYS;
            case "rikka", "none" -> "To close the port, restart the Pod.";
            default -> "To close the port, turn off TCP mode in " + name + "'s settings if it has it, or restart the Pod.";
        };
    }

    // ---- texts and rules (apart, so the previous build reaches the check above) ----------------------------------------

    private static final class Rules {
        static void run(Checks1243 c) {
            c.same(BODY, TcpModeNotes.BODY, "The notice");
            c.same(CAUTION, TcpModeNotes.CAUTION, "The yellow line");
            c.same(SAFER.trim(), TcpModeNotes.SAFER, "The reason");
            for (String build : new String[]{"next", "thedjchi", "rikka", "custom-someone", ""})
                c.same(off(build, "the Shizuku app"), NumberedSteps.plain(TcpModeNotes.steps(true, build, "the Shizuku app", false)), "Steps for " + build);
            c.same(off("none", ""), TcpModeNotes.steps(false, "", "the Shizuku app", false), "Steps without Shizuku");
            c.same("To turn TCP mode off: in Shizuku-Next, open Settings → Wireless debugging and turn off TCP mode and Keep the ADB port after reboot. " + STAYS,
                    NumberedSteps.plain(TcpModeNotes.steps(true, "next", "Shizuku-Next", true)), "Steps for a port kept after restarts");
            c.check(!TcpModeNotes.steps(true, "thedjchi", "the Shizuku app", true).contains("restart the Pod"), "A kept port isn't closed by a restart");
            // As adbd reads them: the kept port counts only while this boot has no value of its own.
            int[] want = {0, 5555, 0, 5555, 0, 5555, 0, 5555, 0};
            String[][] values = {{"", ""}, {"5555", ""}, {"0", "5555"}, {"", "5555"}, {"-1", "5555"}, {" ", "5555"}, {"0", ""}, {"5555", "7777"}, {null, null}};
            for (int i = 0; i < want.length; i++) c.same(want[i], AdbTcpPort.open(values[i][0], values[i][1]), "Port for " + java.util.Arrays.toString(values[i]));
            for (String typed : new String[]{"turn off tcp mode", "close tcp port", "tcp mode security risks", "rsa fingerprint", "5555"})
                c.check(SettingsSearch.search(typed).stream().anyMatch(entry -> entry.title().equals("Manage Shizuku")), "Searching \"" + typed + "\" doesn't find Manage Shizuku");
        }
    }

    // ---- Manage Shizuku's row for each build ---------------------------------------------------------------------------

    private static final class Look {
        static void run(Checks1243 c) throws Exception {
            c.page = c.inst.startActivitySync(new Intent(c.app, SettingsHubActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            boolean next = "Shizuku-Next".equals(ShizukuApp.name());
            ShizukuBuildCatalog.Build custom = new ShizukuBuildCatalog.Build("custom-someone", "Shizuku", "someone", "Shizuku", "00");
            for (String id : next ? new String[]{"next"} : new String[]{"thedjchi", "rikka", "custom", "none"}) {
                ShizukuBuildCatalog.Build build = id.equals("custom") ? custom : id.equals("none") ? null : ShizukuBuildCatalog.byId(id);
                boolean installed = !id.equals("none");
                AlertDialog[] shown = new AlertDialog[1];
                ShizukuControlsView[] made = new ShizukuControlsView[1];
                c.ui(() -> {
                    ShizukuControlsView panel = made[0] = new ShizukuControlsView(c.page, true);
                    panel.scroll.setMaximumHeight(Math.min(PodUi.dp(c.page, 590), c.page.getResources().getDisplayMetrics().heightPixels - PodUi.dp(c.page, 100)));
                    AlertDialog dialog = shown[0] = new AlertDialog.Builder(c.page).create();
                    dialog.setView(panel, 0, 0, 0, 0);
                    dialog.show();
                    ShizukuControlsView.sizeWindow(dialog, true);
                    panel.setKind(installed ? ShizukuKind.NO_ROOT : null);
                    panel.setUninstall(build, installed);
                    panel.render(installed, installed, true, installed, true, true, false, false, false, new ShizukuControlStatus.Status("", ShizukuControlStatus.Tone.SUCCESS));
                    return null;
                });
                try {
                    View row = c.ui(() -> made[0].findViewWithTag("shizuku-tcp")), notes = c.ui(() -> made[0].findViewWithTag("shizuku-tcp-notes"));
                    c.check(!row.isShown() && !notes.isShown(), id + ": the row shows without an open port");
                    c.ui(() -> { made[0].setExpanded(false); made[0].setTcpPort(5555, false, installed, build); return null; });
                    c.inst.waitForIdleSync();
                    c.check(row.isShown() && !notes.isShown(), id + ": the row isn't there and folded");
                    c.same("TCP port 5555 is open|Security risk and how to turn it off", c.ui(() -> String.join("|", texts(row))), id + ": the row");
                    c.whole(row, id);
                    c.check(c.ui(() -> lines(row).get(0).getLineCount()) <= (c.width < 600 ? 2 : 1), id + ": the row's name is squeezed at " + c.width);
                    c.shot("manage-" + id + "-closed");
                    c.ui(() -> { row.performClick(); row.setPressed(false); return null; });
                    c.inst.waitForIdleSync();
                    c.ui(() -> { made[0].scroll.scrollTo(0, 0); notes.requestRectangleOnScreen(new Rect(0, 0, notes.getWidth(), notes.getHeight()), true); return null; });
                    c.inst.waitForIdleSync();
                    c.same(BODY + "|" + CAUTION + "|" + SAFER + off(id, ShizukuApp.theApp()) + "|" + TcpModeNotes.LINK, c.ui(() -> String.join("|", texts(notes))), id + ": the text");
                    c.whole(notes, id);
                    c.check(((TextView) notes.findViewWithTag("shizuku-tcp-notes-caution")).getCurrentTextColor() == PodUi.WARNING, id + ": the caution isn't yellow");
                    c.shot("manage-" + id + "-open");
                    c.ui(() -> { made[0].setTcpPort(0, false, installed, build); return null; });
                    c.inst.waitForIdleSync();
                    c.check(!row.isShown() && !notes.isShown(), id + ": the row stays after the port closed");
                    c.ui(() -> { made[0].setTcpPort(5555, false, installed, build); return null; });
                    c.check(row.isShown() && !notes.isShown(), id + ": a port that opens again isn't folded");
                } finally { c.ui(() -> { shown[0].dismiss(); return null; }); }
            }
        }
    }

    /** Every line is shown to its end and stays inside its popup. */
    private void whole(View at, String id) throws Exception {
        ui(() -> {
            for (TextView line : lines(at)) {
                Layout layout = line.getLayout();
                boolean cut = layout == null;
                for (int i = 0; !cut && i < layout.getLineCount(); i++)
                    cut = layout.getEllipsisCount(i) > 0 || layout.getLineMax(i) > line.getWidth() - line.getCompoundPaddingLeft() - line.getCompoundPaddingRight() + 1.5f;
                check(!cut && line.getHeight() >= layout.getHeight(), id + " cuts \"" + line.getText() + "\" at " + width);
            }
            return null;
        });
    }

    // ---- a real popup and guide, with a made-up port -------------------------------------------------------------------

    private void live() throws Exception {
        port("", "");
        page = inst.startActivitySync(new Intent(app, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        inst.waitForIdleSync();
        // The setup guide's Pair step, while Toolkit's window stays in front and nothing else changes.
        View guide = ui(() -> page.getWindow().getDecorView().findViewWithTag("main-shizuku-guide-tcp"));
        ui(() -> { ShizukuSetupGuide shown = guide(); if (shown != null) shown.showPairing(); return null; });
        inst.waitForIdleSync();
        check(guide != null && !guide.isShown(), "The guide shows the notice without a port");
        port("5555", "");
        ui(() -> { guide().render(); return null; });  // As coming back to Toolkit does
        inst.waitForIdleSync();
        check(until(() -> guide.isShown(), 4), "The guide doesn't show the notice for an open port");
        String name = ShizukuApp.theApp(), build = "Shizuku-Next".equals(name) ? "next" : "rikka";
        ui(() -> { guide.findViewWithTag("main-shizuku-guide-tcp-header").performClick(); return null; });  // It starts folded
        inst.waitForIdleSync();
        String said = ui(() -> String.join("|", texts(guide)));
        same("ADB TCP port 5555 is open|Security risk and how to turn it off|" + BODY + "|" + CAUTION + "|" + SAFER + off(build, name) + "|TCP mode and its security risks", said, "The guide's notice");
        whole(guide, "guide");
        ui(() -> { guide.requestRectangleOnScreen(new Rect(0, 0, guide.getWidth(), guide.getHeight()), true); return null; });
        shot("guide-" + build);
        port("0", "");
        check(until(() -> !guide.isShown(), 5), "The guide keeps the notice after the port closed");
        port("0", "5555");
        ui(() -> { guide().render(); return null; });
        inst.waitForIdleSync();
        check(!guide.isShown(), "The guide shows a port that only opens after a restart");
        port("", "");
        // Manage Shizuku reads it again by itself.
        ui(() -> { Method show = MainActivity.class.getDeclaredMethod("showShizukuControls"); show.setAccessible(true); show.invoke(page); return null; });
        SystemClock.sleep(1200L);
        check(row() == null || !row().isShown(), "Manage Shizuku shows the row without a port");
        port("7777", "");
        if (check(until(() -> row() != null && row().isShown(), 4), "Manage Shizuku doesn't say a port is open")) {
            same("TCP port 7777 is open|Security risk and how to turn it off", ui(() -> String.join("|", texts(row()))), "Manage Shizuku's row");
            ui(() -> row().performClick());
            SystemClock.sleep(1200L);  // A refresh later it's still open
            View notes = ui(() -> dialog().getWindow().getDecorView().findViewWithTag("shizuku-tcp-notes"));
            check(notes.isShown(), "A refresh folds the row");
            same(BODY + "|" + CAUTION + "|" + SAFER + off(build, name) + "|TCP mode and its security risks", ui(() -> String.join("|", texts(notes))), "Manage Shizuku's text");
            shot("live-" + build);
            port("0", "");
            check(until(() -> !row().isShown() && !notes.isShown(), 4), "Manage Shizuku keeps the row after the port closed");
        }
        ui(() -> { dialog().dismiss(); return null; });
    }

    private ShizukuSetupGuide guide() throws Exception {
        Field field = MainActivity.class.getDeclaredField("shizukuGuide");
        field.setAccessible(true);
        return (ShizukuSetupGuide) field.get(page);
    }
    private AlertDialog dialog() throws Exception {
        Field field = MainActivity.class.getDeclaredField("shizukuControlDialog");
        field.setAccessible(true);
        return (AlertDialog) field.get(page);
    }
    private View row() throws Exception { return dialog().getWindow().getDecorView().findViewWithTag("shizuku-tcp"); }

    // ---- helpers -------------------------------------------------------------------------------------------------------

    private static List<TextView> lines(View at) {
        List<TextView> all = new ArrayList<>();
        if (at instanceof TextView line && line.isShown() && line.length() > 0) all.add(line);
        if (at instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) all.addAll(lines(group.getChildAt(i)));
        return all;
    }
    private static List<String> texts(View at) {
        List<String> all = new ArrayList<>();
        for (TextView line : lines(at)) all.add(line.getText().toString().replace('\u00a0', ' ').replace("\u2060", "").replace("\u200b", "").trim());
        return all;
    }
    /** Sets the two properties as root on the disposable emulator; its real ADB connection isn't touched. */
    private void port(String boot, String kept) {
        ParcelFileDescriptor[] shell = inst.getUiAutomation().executeShellCommandRw("su 0 sh");  // A shell of its own can set an empty value
        try (java.io.OutputStream to = new ParcelFileDescriptor.AutoCloseOutputStream(shell[1])) {
            to.write(("setprop " + BOOT + " '" + boot + "'; setprop " + KEPT + " '" + kept + "'\n").getBytes(StandardCharsets.UTF_8));
        } catch (java.io.IOException failed) { throw new AssertionError(failed); }
        try (InputStream from = new ParcelFileDescriptor.AutoCloseInputStream(shell[0])) { while (from.read() >= 0) { } } catch (java.io.IOException ended) { }
    }
    private void shot(String name) throws Exception {
        inst.waitForIdleSync();
        SystemClock.sleep(360L);
        Bitmap image = inst.getUiAutomation().takeScreenshot();
        if (image == null) return;
        try (FileOutputStream out = new FileOutputStream(new File(app.getExternalFilesDir(null), "new43-" + name + "-" + width + ".png"))) { image.compress(Bitmap.CompressFormat.PNG, 100, out); }
        image.recycle();
    }
    private boolean until(Callable<Boolean> what, int seconds) throws Exception {
        long end = SystemClock.uptimeMillis() + seconds * 1000L;
        do { if (ui(what)) return true; SystemClock.sleep(100L); } while (SystemClock.uptimeMillis() < end);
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
