package app.inairos.toolkit;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Rect;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Callable;
import java.util.ArrayList;
import java.util.List;

/**
 * The setup guide's yellow TCP box under a real pointer ({@code box}), the space around the folded rows in Manage Shizuku
 * ({@code manage}) and the two shortcut buttons staying level ({@code buttons}).
 */
final class Checks1245 {
    private static final String BOOT = "service.adb.tcp.port", KEPT = "persist.adb.tcp.port", BOX = "main-shizuku-guide-tcp";
    private final Instrumentation inst;
    private final Context app;
    private final int width;
    private final List<String> problems = new ArrayList<>();
    private int checked;
    private Activity page;

    private Checks1245(Instrumentation inst) {
        this.inst = inst;
        app = inst.getTargetContext();
        width = app.getResources().getDisplayMetrics().widthPixels;
    }

    static String run(Instrumentation inst, String part) throws Exception {
        Checks1245 c = new Checks1245(inst);
        try {
            switch (part) {
                case "box" -> c.box();
                case "manage" -> c.manage();
                case "buttons" -> c.buttons();
                default -> throw new IllegalArgumentException(part);
            }
        } finally {
            c.port("", "");
            if (c.page != null) inst.runOnMainSync(c.page::finish);
        }
        if (!c.problems.isEmpty()) throw new AssertionError(c.problems.size() + " of " + c.checked + ": " + String.join(" | ", c.problems));
        return c.checked + " checks";
    }

    private boolean check(boolean ok, String problem) {
        checked++;
        if (!ok) problems.add(problem);
        return ok;
    }

    // ---- the yellow box ------------------------------------------------------------------------------------------------

    private void box() throws Exception {
        View box = guideWithPort(), row = ui(() -> find(BOX + "-header")), notes = ui(() -> find(BOX + "-notes"));
        ui(() -> { box.requestRectangleOnScreen(new Rect(0, 0, box.getWidth(), box.getHeight()), true); return null; });
        level("with the port open");
        TextView name = ui(() -> texts(row).get(0)), label = ui(() -> texts(row).get(1));
        away();
        int quiet = ui(label::getCurrentTextColor);
        Bitmap rest = shot("box-rest");
        hover(row);
        check(ui(label::getCurrentTextColor) != quiet, "The label stays grey under the pointer");
        Bitmap hot = shot("box-hover");
        yellow(box, name, rest, hot, "Folded");
        away();
        Bitmap after = shot("box-after");
        Rect edge = ui(() -> at(box));
        check(near(after.getPixel(edge.left + dp(6), edge.centerY()), rest.getPixel(edge.left + dp(6), edge.centerY()), 6), "The highlight stays after the pointer left");
        // Opened: the same on its line, nothing on the text below it.
        ui(row::performClick);
        check(until(notes::isShown, 2), "It doesn't open");
        ui(() -> { box.requestRectangleOnScreen(new Rect(0, 0, box.getWidth(), box.getHeight()), true); return null; });
        away();
        rest = shot("open-rest");
        hover(row);
        yellow(box, name, rest, shot("open-hover"), "Opened");
        View text = ui(() -> find(BOX + "-notes-body"));
        hover(text);
        Bitmap below = shot("open-below");
        Rect open = ui(() -> at(box));
        check(near(below.getPixel(open.left + dp(6), open.centerY()), rest.getPixel(open.left + dp(6), open.centerY()), 6), "The text below the line highlights the box");
        ui(row::performClick);
        // The D-pad's focus line goes around the whole box.
        inst.setInTouchMode(false);
        away();
        ui(row::requestFocus);
        ui(() -> { box.requestRectangleOnScreen(new Rect(0, 0, box.getWidth(), box.getHeight()), true); return null; });
        Bitmap focus = shot("box-focus");
        Rect now = ui(() -> at(box));
        int line = focus.getPixel(now.centerX(), now.top + 1);
        check(near(line, PodUi.SELECTED_FOCUS, 40), "The focus line isn't around the box but " + Integer.toHexString(line));
        check(near(focus.getPixel(now.centerX(), now.bottom - 2), PodUi.SELECTED_FOCUS, 40), "The focus line isn't under the box");
    }

    /** Brighter and more yellow than at rest, left of the bar and on the line alike, and no blue box inside. */
    private void yellow(View box, TextView name, Bitmap rest, Bitmap hot, String when) throws Exception {
        Rect all = ui(() -> at(box)), title = ui(() -> at(name));
        int y = title.top - dp(4);
        for (int x : new int[]{all.left + dp(6), all.centerX(), all.right - dp(8)}) {
            int before = rest.getPixel(x, y), now = hot.getPixel(x, y);
            String spot = when + " at " + (x - all.left) + " of " + all.width() + ": ";
            check(Color.red(now) >= Color.red(before) + 8, spot + "it doesn't get brighter (" + Integer.toHexString(before) + " to " + Integer.toHexString(now) + ")");
            check(warm(now) >= warm(before) + 4, spot + "it isn't more yellow (" + Integer.toHexString(before) + " to " + Integer.toHexString(now) + ")");
        }
        int edge = hot.getPixel(all.centerX(), all.top + 1);
        check(warm(edge) >= 40, when + ": the border isn't bright yellow but " + Integer.toHexString(edge));
    }
    private static int warm(int color) { return Color.red(color) - Color.blue(color); }
    private static boolean near(int a, int b, int by) {
        return Math.abs(Color.red(a) - Color.red(b)) <= by && Math.abs(Color.green(a) - Color.green(b)) <= by && Math.abs(Color.blue(a) - Color.blue(b)) <= by;
    }

    // ---- the two shortcut buttons --------------------------------------------------------------------------------------

    private void buttons() throws Exception {
        guideWithPort();
        level("at this width");
        View row = ui(() -> (View) find("shizuku-pairing-wireless").getParent());
        ui(() -> { row.requestRectangleOnScreen(new Rect(0, 0, row.getWidth(), row.getHeight()), true); return null; });
        shot("buttons");
    }

    private void level(String when) throws Exception {
        ui(() -> {
            TextView one = (TextView) find("shizuku-pairing-wireless"), two = (TextView) find("shizuku-pairing-accessibility");
            View row = (View) one.getParent();
            check(one.getTop() == two.getTop() && one.getHeight() == two.getHeight(), "The buttons aren't level " + when + " (" + width + "): " + one.getTop() + " and " + two.getTop());
            check(two.getBottom() <= row.getHeight() && one.getBottom() <= row.getHeight(), "A button is cut off " + when + " (" + width + ")");
            if (width >= 600) for (TextView text : new TextView[]{one, two})
                check(text.getLayout().getHeight() <= text.getHeight(), "\"" + text.getText() + "\" doesn't fit its button at " + width);
            return null;
        });
    }

    // ---- Manage Shizuku ------------------------------------------------------------------------------------------------

    private void manage() throws Exception {
        page = inst.startActivitySync(new Intent(app, SettingsHubActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        ShizukuControlsView[] made = new ShizukuControlsView[1];
        AlertDialog[] shown = new AlertDialog[1];
        ui(() -> {
            ShizukuControlsView panel = made[0] = new ShizukuControlsView(page, true);
            panel.scroll.setMaximumHeight(Math.min(PodUi.dp(page, 590), page.getResources().getDisplayMetrics().heightPixels - PodUi.dp(page, 100)));
            AlertDialog dialog = shown[0] = new AlertDialog.Builder(page).create();
            dialog.setView(panel, 0, 0, 0, 0);
            dialog.show();
            ShizukuControlsView.sizeWindow(dialog, true);
            panel.setKind(ShizukuKind.NO_ROOT);
            panel.setUninstall(ShizukuBuildCatalog.NEXT, true);
            panel.render(true, true, true, true, true, true, false, false, false, new ShizukuControlStatus.Status("", ShizukuControlStatus.Tone.SUCCESS));
            panel.setExpanded(false);
            return null;
        });
        try {
            ShizukuControlsView panel = made[0];
            View tcp = ui(() -> panel.findViewWithTag("shizuku-tcp")), advanced = ui(() -> panel.findViewWithTag("shizuku-advanced"));
            View buttons = field(panel, "openRow"), build = ui(() -> panel.findViewWithTag("shizuku-build-label"));
            View line = ui(() -> { ViewGroup body = (ViewGroup) build.getParent(); return body.getChildAt(body.indexOfChild(build) - 1); });
            check(gap(buttons, line) == dp(14), "Without a row the line is " + gap(buttons, line) + " px under the buttons");
            ui(() -> { panel.setTcpPort(5555, false, true, ShizukuBuildCatalog.NEXT); return null; });
            inst.waitForIdleSync();
            around(buttons, tcp, line, "TCP");
            shot("manage");
            hover(tcp);
            shot("manage-hover");
            away();
            ui(tcp::performClick);
            inst.waitForIdleSync();
            View notes = ui(() -> panel.findViewWithTag("shizuku-tcp-notes"));
            check(ui(notes::isShown) && gap(notes, line) == dp(6), "Opened, the line is " + gap(notes, line) + " px under the text");
            ui(tcp::performClick);
            ui(() -> { panel.setTcpPort(0, false, true, ShizukuBuildCatalog.NEXT); return null; });
            inst.waitForIdleSync();
            check(gap(buttons, line) == dp(14), "After the port closed the line is " + gap(buttons, line) + " px under the buttons");
            // A rooted Pod's Advanced row sits in the same place.
            ui(() -> { panel.setRunsAs(true, true, ShizukuKind.NO_ROOT, false, null); return null; });
            inst.waitForIdleSync();
            around(buttons, advanced, line, "Advanced");
            ui(() -> { panel.setTcpPort(5555, false, true, ShizukuBuildCatalog.NEXT); return null; });
            inst.waitForIdleSync();
            check(gap(advanced, tcp) == dp(6) && gap(tcp, line) == dp(6), "Both rows: " + gap(advanced, tcp) + " and " + gap(tcp, line) + " px");
            shot("manage-both");
            ui(() -> { panel.setTcpPort(0, false, true, ShizukuBuildCatalog.NEXT); return null; });
            ui(advanced::performClick);
            inst.waitForIdleSync();
            View group = field(panel, "runsAsGroup");
            check(ui(group::isShown) && gap(group, line) == dp(14), "Opened Advanced: the line is " + gap(group, line) + " px under its note");
        } finally { ui(() -> { shown[0].dismiss(); return null; }); }
    }

    private void around(View buttons, View row, View line, String name) throws Exception {
        check(gap(buttons, row) == dp(6), name + ": " + gap(buttons, row) + " px between the buttons and the highlight");
        check(gap(row, line) == dp(6), name + ": " + gap(row, line) + " px between the highlight and the line below");
        if (width < 715) return;  // Two lines there
        ui(() -> {
            check(row.getHeight() == dp(48), name + ": the row is " + row.getHeight() + " px high");
            Rect text = at(texts(row).get(0));
            int above = text.top - at(buttons).bottom, below = at(line).top - text.bottom;
            check(Math.abs(above - below) <= dp(2), name + ": " + above + " px above its text and " + below + " px below");
            return null;
        });
    }
    private int gap(View upper, View lower) throws Exception { return ui(() -> at(lower).top - at(upper).bottom); }
    private static View field(Object in, String name) throws Exception {
        Field field = in.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return (View) field.get(in);
    }

    // ---- helpers -------------------------------------------------------------------------------------------------------

    /** The setup guide's Pair step with a made-up open port; the TCP box. */
    private View guideWithPort() throws Exception {
        port("5555", "");
        page = inst.startActivitySync(new Intent(app, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        inst.waitForIdleSync();
        Field field = MainActivity.class.getDeclaredField("shizukuGuide");
        field.setAccessible(true);
        ui(() -> { ((ShizukuSetupGuide) field.get(page)).showPairing(); return null; });
        View box = ui(() -> find(BOX));
        if (!until(box::isShown, 4)) throw new AssertionError("The TCP box doesn't show");
        inst.waitForIdleSync();
        return box;
    }
    private View find(String tag) { return page.getWindow().getDecorView().findViewWithTag(tag); }
    private int dp(float value) { return PodUi.dp(page, value); }
    private static List<TextView> texts(View at) {
        List<TextView> all = new ArrayList<>();
        if (at instanceof TextView line && line.isShown() && line.length() > 0) all.add(line);
        if (at instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) all.addAll(texts(group.getChildAt(i)));
        return all;
    }
    private static Rect at(View view) {
        int[] spot = new int[2];
        view.getLocationOnScreen(spot);
        return new Rect(spot[0], spot[1], spot[0] + view.getWidth(), spot[1] + view.getHeight());
    }
    private void hover(View view) throws Exception {
        Rect spot = ui(() -> at(view));
        pointer(spot.centerX(), spot.centerY() + spot.height() / 4);
    }
    private void away() { pointer(2, 2); }
    private void pointer(int x, int y) {
        long now = SystemClock.uptimeMillis();
        MotionEvent event = MotionEvent.obtain(now, now, MotionEvent.ACTION_HOVER_MOVE, x, y, 0);
        event.setSource(InputDevice.SOURCE_MOUSE);
        inst.getUiAutomation().injectInputEvent(event, true);
        event.recycle();
        inst.waitForIdleSync();
    }
    /** Sets the two properties as root on the disposable emulator; its real ADB connection isn't touched. */
    private void port(String boot, String kept) throws Exception {
        ParcelFileDescriptor[] shell = inst.getUiAutomation().executeShellCommandRw("su 0 sh");
        try (OutputStream to = new ParcelFileDescriptor.AutoCloseOutputStream(shell[1])) {
            to.write(("setprop " + BOOT + " '" + boot + "'; setprop " + KEPT + " '" + kept + "'\n").getBytes(StandardCharsets.UTF_8));
        }
        try (InputStream from = new ParcelFileDescriptor.AutoCloseInputStream(shell[0])) { while (from.read() >= 0) { } }
    }
    private Bitmap shot(String name) throws Exception {
        inst.waitForIdleSync();
        SystemClock.sleep(360L);
        Bitmap image = inst.getUiAutomation().takeScreenshot().copy(Bitmap.Config.ARGB_8888, false);
        try (FileOutputStream out = new FileOutputStream(new File(app.getExternalFilesDir(null), "new45-" + name + "-" + width + ".png"))) { image.compress(Bitmap.CompressFormat.PNG, 100, out); }
        return image;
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
