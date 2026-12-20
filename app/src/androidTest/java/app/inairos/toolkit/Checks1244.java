package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.text.Layout;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;

/**
 * The pairing code's number pad, its eye and the folded TCP port message, with real touches and a made-up request:
 * {@code guide} on the main page's setup guide, {@code window} in the Pair Shizuku window and {@code tcp} for the message.
 */
final class Checks1244 {
    private static final String BOOT = "service.adb.tcp.port", KEPT = "persist.adb.tcp.port", PAD = "shizuku-pairing-keypad";
    private static final String OPENS = "Security risk and how to turn it off";
    private final Instrumentation inst;
    private final Context app;
    private final int width, height;
    private final List<String> problems = new ArrayList<>();
    private int checked;
    private Activity page;

    private Checks1244(Instrumentation inst) {
        this.inst = inst;
        app = inst.getTargetContext();
        width = app.getResources().getDisplayMetrics().widthPixels;
        height = app.getResources().getDisplayMetrics().heightPixels;
    }

    static String run(Instrumentation inst, String part) throws Exception {
        Checks1244 c = new Checks1244(inst);
        try {
            switch (part) {
                case "guide" -> c.guidePad();
                case "window" -> c.windowPad();
                case "tcp" -> c.tcp();
                case "search" -> c.search();
                default -> throw new IllegalArgumentException(part);
            }
        } finally {
            c.port("", "");
            c.request("NONE");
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
    private void same(Object want, Object got, String where) { check(want.equals(got), where + " is \"" + got + "\""); }

    // ---- the number pad and the eye ------------------------------------------------------------------------------------

    private void guidePad() throws Exception {
        page = inst.startActivitySync(new Intent(app, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        inst.waitForIdleSync();
        ui(() -> { guide().showPairing(); return null; });
        request("WAITING");
        EditText code = ui(() -> (EditText) find("shizuku-pairing-code"));
        if (!check(until(code::isShown, 4), "The code field doesn't show")) return;
        if (!check(find(PAD) != null, "The code field has no number pad of its own")) return;
        check(!shown(PAD), "The number pad is open before a tap");
        ui(() -> { code.requestRectangleOnScreen(new Rect(0, 0, code.getWidth(), code.getHeight()), true); return null; });
        shot("guide-closed");
        pad(code, "guide");
        // Back closes the pad only.
        tap(code);
        check(until(() -> shown(PAD), 3), "A tap doesn't open the pad again");
        inst.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
        check(until(() -> !shown(PAD), 3) && !page.isFinishing(), "Back doesn't just close the number pad");
        // Sent or ended: no pad, no digits, dots again next time.
        tap(code);
        press("1");
        tap(eye(code));
        check(until(() -> code.getTransformationMethod() == null, 2), "The eye doesn't show the digit");
        request("NONE");
        check(until(() -> !code.isShown() && !shown(PAD) && code.length() == 0, 3), "The end of the request keeps the pad or the code");
        request("WAITING");
        check(until(() -> code.isShown() && !shown(PAD), 3), "A new request opens the pad by itself");
        check(masked(code) && !secure(), "A new request starts with visible digits");
    }

    private void windowPad() throws Exception {
        ui(() -> { AppPreferences.setPrivilegeMode(app, AppPreferences.PrivilegeMode.ROOT); return null; });
        try {
            request("WAITING");
            page = inst.startActivitySync(new Intent(app, ShizukuPairingActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            inst.waitForIdleSync();
            EditText code = ui(() -> (EditText) find("shizuku-pairing-code"));
            if (!check(code != null && until(code::isShown, 4), "The window has no code field")) return;
            check(!until(() -> keyboard(), 2), "The window opens the system keyboard");
            if (!check(find(PAD) != null, "The window's code field has no number pad of its own")) return;
            check(until(() -> shown(PAD), 3), "The window doesn't open with its number pad");
            tap(ui(() -> find(PAD + "-Close")));
            check(until(() -> !shown(PAD), 3), "Close keeps the pad open");
            pad(code, "window");
            tap(code);
            check(until(() -> shown(PAD), 3), "A tap doesn't open the pad again");
            inst.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
            check(until(() -> !shown(PAD), 3) && !page.isFinishing(), "Back closes the window instead of the pad");
            inst.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
            check(until(() -> page.isFinishing(), 3), "A second Back doesn't close the window");
        } finally {
            ui(() -> { AppPreferences.setPrivilegeMode(app, AppPreferences.PrivilegeMode.SHIZUKU); return null; });
        }
    }

    /** Opens the closed pad with a touch, types, reads, deletes and closes it. */
    private void pad(EditText code, String where) throws Exception {
        TextView pair = ui(() -> (TextView) find("shizuku-pairing-primary"));
        tap(code);
        if (!check(until(() -> shown(PAD), 3), where + ": a tap on the field doesn't open the pad")) return;
        SystemClock.sleep(400L);
        check(!keyboard(), where + ": the system keyboard opens too");
        check(ui(code::hasFocus), where + ": the field isn't focused");
        places(code, pair, where);
        for (String digit : new String[]{"4", "8", "1", "5", "0"}) press(digit);
        same("48150", ui(() -> code.getText().toString()), where + ": typed");
        check(!ui(pair::isEnabled), where + ": Pair works with five digits");
        press("9");
        same("481509", ui(() -> code.getText().toString()), where + ": typed six");
        check(ui(pair::isEnabled), where + ": Pair doesn't work with six digits");
        press("7");
        same("481509", ui(() -> code.getText().toString()), where + ": a seventh digit");
        check(masked(code), where + ": the digits aren't dots");
        Rect middle = ui(() -> digits(code));
        check(width < 600 || Math.abs(middle.centerX() - ui(() -> code.getWidth() / 2)) <= PodUi.dp(page, 4), where + ": the dots aren't centred");
        shot(where + "-typed");
        // The eye, by touch.
        View eye = eye(code);
        same("Show code", String.valueOf(ui(eye::getContentDescription)), where + ": the eye's name");
        tap(eye);
        check(until(() -> code.getTransformationMethod() == null, 2), where + ": the eye doesn't show the digits");
        same("Hide code", String.valueOf(ui(eye::getContentDescription)), where + ": the open eye's name");
        check(secure(), where + ": visible digits aren't protected from screenshots");
        check(shown(PAD) && ui(() -> code.getText().toString()).equals("481509"), where + ": the eye closes the pad or changes the code");
        tap(eye);
        check(until(() -> masked(code), 2), where + ": the eye doesn't hide the digits again");
        check(until(() -> !secure(), 3), where + ": the window stays protected");
        // Delete, at the cursor, and held.
        press("delete");
        same("48150", ui(() -> code.getText().toString()), where + ": after Delete");
        check(!ui(pair::isEnabled), where + ": Pair still works after Delete");
        ui(() -> { code.setSelection(2); return null; });
        press("delete");
        press("3");
        same("43150", ui(() -> code.getText().toString()), where + ": edited in the middle");
        View delete = ui(() -> find(PAD + "-delete"));
        hold(delete, 900L);
        same("", ui(() -> code.getText().toString()), where + ": after holding Delete");
        press("delete");
        // A keyboard that is plugged in or paired still types.
        inst.sendKeyDownUpSync(KeyEvent.KEYCODE_6);
        check(until(() -> code.getText().toString().equals("6"), 2), where + ": a real keyboard can't type");
        // Close keeps what was typed.
        tap(ui(() -> find(PAD + "-Close")));
        check(until(() -> !shown(PAD), 2), where + ": Close keeps the pad open");
        same("6", ui(() -> code.getText().toString()), where + ": after Close");
        check(!keyboard(), where + ": the system keyboard opens after Close");
        // With a D-pad: the middle button on the field opens it.
        inst.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER);
        check(until(() -> shown(PAD), 2) && !keyboard(), where + ": the D-pad doesn't open the pad");
        tap(ui(() -> find(PAD + "-Close")));
        check(until(() -> !shown(PAD), 2), where + ": Close doesn't work after the D-pad");
    }

    /** Every key whole, apart and inside the card; field, keys and Pair on the screen together where they fit. */
    private void places(EditText code, View pair, String where) throws Exception {
        ui(() -> {
            View pad = find(PAD);
            Rect field = at((View) code.getParent()), keys = at(pad), go = at(pair);
            check(field.bottom <= keys.top && keys.bottom <= go.top, where + ": the pad isn't between the field and Pair");
            check(Math.abs(field.left - keys.left) <= 1 && Math.abs(field.right - keys.right) <= 1, where + ": the pad isn't as wide as the field");
            if (go.bottom - field.top <= height - PodUi.dp(page, 150))
                check(whole((View) code.getParent()) && whole(pad) && whole(pair), where + ": field, keys and Pair aren't on screen together");
            List<Rect> places = new ArrayList<>();
            for (String name : new String[]{"1", "2", "3", "4", "5", "6", "7", "8", "9", "Close", "0", "delete"}) {
                View key = find(PAD + "-" + name);
                Rect spot = at(key);
                check(spot.width() >= PodUi.dp(page, width < 600 ? 22 : 48) && spot.height() >= PodUi.dp(page, 43), where + ": " + name + " is too small");
                for (Rect other : places) check(!Rect.intersects(spot, other), where + ": " + name + " overlaps another key");
                places.add(spot);
                if (width >= 600 && key instanceof TextView text) cut(text, where);
            }
            return null;
        });
    }

    // ---- the folded TCP port message -----------------------------------------------------------------------------------

    private void tcp() throws Exception {
        port("", "");
        page = inst.startActivitySync(new Intent(app, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        inst.waitForIdleSync();
        ui(() -> { guide().showPairing(); return null; });
        View box = ui(() -> find("main-shizuku-guide-tcp"));
        check(box != null && !ui(box::isShown), "The message shows without a port");
        port("5555", "");
        ui(() -> { guide().render(); return null; });
        if (!check(until(box::isShown, 4), "The message doesn't show for an open port")) return;
        View row = ui(() -> find("main-shizuku-guide-tcp-header")), notes = ui(() -> find("main-shizuku-guide-tcp-notes"));
        if (!check(row != null, "The message takes the whole text's space (" + ui(box::getHeight) + " px)")) return;
        ui(() -> { box.requestRectangleOnScreen(new Rect(0, 0, box.getWidth(), box.getHeight()), true); return null; });
        inst.waitForIdleSync();
        check(!ui(notes::isShown), "The message isn't folded");
        same("ADB TCP port 5555 is open|" + OPENS, ui(() -> String.join("|", texts(box))), "The folded message");
        boolean oneLine = width >= 1440;  // In portrait the label goes under the name
        ui(() -> {
            List<TextView> lines = lines(box);
            for (TextView line : lines) { cut(line, "folded"); check(width < 810 || line.getLineCount() == 1, "\"" + line.getText() + "\" wraps at " + width); }
            boolean beside = Math.abs(at(lines.get(0)).centerY() - at(lines.get(1)).centerY()) <= PodUi.dp(page, 3);
            if (oneLine) check(beside, "The label isn't on the same line at " + width);
            check(width < 810 || box.getHeight() <= PodUi.dp(page, beside ? 46 : 58), "The folded message is " + box.getHeight() + " px high at " + width);
            return null;
        });
        shot("tcp-folded");
        tap(row);
        if (!check(until(notes::isShown, 2), "A tap doesn't open the message")) return;
        inst.waitForIdleSync();
        String said = ui(() -> String.join("|", texts(box)));
        check(said.startsWith("ADB TCP port 5555 is open|" + OPENS + "|This is fine on a network you trust.") && said.contains("Only allow it if you just started Shizuku.") && said.endsWith("TCP mode and its security risks"), "The opened message is \"" + said + "\"");
        ui(() -> { for (TextView line : lines(box)) cut(line, "opened"); return null; });
        check(String.valueOf(ui(row::getContentDescription)).endsWith("expanded"), "The opened message isn't read as expanded");
        shot("tcp-open");
        SystemClock.sleep(2600L);  // The port is read again every two seconds
        check(ui(notes::isShown), "Reading the port again folds the message");
        tap(row);
        check(until(() -> !notes.isShown(), 2) && String.valueOf(ui(row::getContentDescription)).endsWith("collapsed"), "A second tap doesn't fold it");
        tap(row);
        check(until(notes::isShown, 2), "It doesn't open again");
        port("0", "");
        check(until(() -> !box.isShown(), 5), "The message stays after the port closed");
        port("7777", "");
        ui(() -> { guide().render(); return null; });
        check(until(box::isShown, 4) && !ui(notes::isShown), "A port that opens again isn't folded");
        same("ADB TCP port 7777 is open|" + OPENS, ui(() -> String.join("|", texts(box))), "The message for another port");
    }

    private void search() {
        for (String typed : new String[]{"security risk", "turn off tcp mode", "tcp port"})
            check(SettingsSearch.search(typed).stream().anyMatch(entry -> entry.title().equals("Manage Shizuku")), "Searching \"" + typed + "\" doesn't find Manage Shizuku");
        for (String typed : new String[]{"pairing code", "number pad", "show pairing code"})
            check(SettingsSearch.search(typed).stream().anyMatch(entry -> entry.title().equals("Shizuku pairing code")), "Searching \"" + typed + "\" doesn't find the pairing code");
    }

    // ---- helpers -------------------------------------------------------------------------------------------------------

    /** A pairing request as Shizuku's notification would start or end it (nothing is sent anywhere). */
    private void request(String state) throws Exception {
        ui(() -> {
            Object next = null;
            for (Object value : ShizukuPairingCodes.State.values()) if (value.toString().equals(state)) next = value;
            set("state", next);
            set("buildName", ShizukuBuildCatalog.NEXT.fullName());
            if (state.equals("WAITING")) set("waitingGeneration", ShizukuPairingRelay.waitingGeneration() + 1);
            Method tell = ShizukuPairingRelay.class.getDeclaredMethod("notifyListeners");
            tell.setAccessible(true);
            tell.invoke(null);
            return null;
        });
        inst.waitForIdleSync();
    }
    private static void set(String name, Object value) throws Exception {
        Field field = ShizukuPairingRelay.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(null, value);
    }
    private ShizukuSetupGuide guide() throws Exception {
        Field field = MainActivity.class.getDeclaredField("shizukuGuide");
        field.setAccessible(true);
        return (ShizukuSetupGuide) field.get(page);
    }
    private View find(String tag) { return page.getWindow().getDecorView().findViewWithTag(tag); }
    private boolean shown(String tag) { View view = find(tag); return view != null && view.isShown(); }
    private View eye(EditText code) throws Exception {
        return ui(() -> { ViewGroup box = (ViewGroup) code.getParent(); return box.getChildAt(box.getChildCount() - 1); });
    }
    private boolean masked(EditText code) throws Exception {
        return ui(() -> code.getTransformationMethod() != null && code.getLayout().getText().toString().replace("\u2022", "").isEmpty());
    }
    private boolean secure() throws Exception {
        return ui(() -> (page.getWindow().getAttributes().flags & WindowManager.LayoutParams.FLAG_SECURE) != 0);
    }
    private boolean keyboard() throws Exception {
        return ui(() -> { WindowInsets insets = page.getWindow().getDecorView().getRootWindowInsets(); return insets != null && insets.isVisible(WindowInsets.Type.ime()); });
    }
    private static Rect digits(EditText code) {
        Layout layout = code.getLayout();
        return new Rect(code.getTotalPaddingLeft() + Math.round(layout.getLineLeft(0)) - code.getScrollX(), 0, code.getTotalPaddingLeft() + Math.round(layout.getLineRight(0)) - code.getScrollX(), 1);
    }
    private static Rect at(View view) {
        int[] spot = new int[2];
        view.getLocationOnScreen(spot);
        return new Rect(spot[0], spot[1], spot[0] + view.getWidth(), spot[1] + view.getHeight());
    }
    private static boolean whole(View view) {
        Rect seen = new Rect();
        return view.getGlobalVisibleRect(seen) && seen.height() >= view.getHeight() - 1 && seen.width() >= view.getWidth() - 1;
    }
    private void cut(TextView line, String where) {
        Layout layout = line.getLayout();
        boolean cut = layout == null;
        for (int i = 0; !cut && i < layout.getLineCount(); i++)
            cut = layout.getEllipsisCount(i) > 0 || layout.getLineMax(i) > line.getWidth() - line.getCompoundPaddingLeft() - line.getCompoundPaddingRight() + 1.5f;
        check(!cut && line.getHeight() >= layout.getHeight(), where + " cuts \"" + line.getText() + "\" at " + width);
    }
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
    private void press(String key) throws Exception { tap(ui(() -> find(PAD + "-" + key))); }
    private void tap(View view) throws Exception { hold(view, 60L); }
    private void hold(View view, long ms) throws Exception {
        if (!ui(() -> whole(view))) {
            ui(() -> { view.requestRectangleOnScreen(new Rect(0, 0, view.getWidth(), view.getHeight()), true); return null; });
            inst.waitForIdleSync();
            SystemClock.sleep(150L);
        }
        Rect spot = ui(() -> at(view));
        long down = SystemClock.uptimeMillis();
        if (view instanceof EditText) spot.right = spot.left + spot.width() / 2;  // Clear of the eye, also in a very narrow window
        touch(down, MotionEvent.ACTION_DOWN, spot);
        SystemClock.sleep(ms);
        touch(down, MotionEvent.ACTION_UP, spot);
        inst.waitForIdleSync();
        SystemClock.sleep(90L);
    }
    private void touch(long down, int action, Rect spot) {
        MotionEvent event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, spot.centerX(), spot.centerY(), 0);
        event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        inst.getUiAutomation().injectInputEvent(event, true);
        event.recycle();
    }
    /** Sets the two properties as root on the disposable emulator; its real ADB connection isn't touched. */
    private void port(String boot, String kept) throws Exception {
        ParcelFileDescriptor[] shell = inst.getUiAutomation().executeShellCommandRw("su 0 sh");
        try (OutputStream to = new ParcelFileDescriptor.AutoCloseOutputStream(shell[1])) {
            to.write(("setprop " + BOOT + " '" + boot + "'; setprop " + KEPT + " '" + kept + "'\n").getBytes(StandardCharsets.UTF_8));
        }
        try (InputStream from = new ParcelFileDescriptor.AutoCloseInputStream(shell[0])) { while (from.read() >= 0) { } }
    }
    private void shot(String name) throws Exception {
        inst.waitForIdleSync();
        SystemClock.sleep(360L);
        Bitmap image = inst.getUiAutomation().takeScreenshot();
        if (image == null) return;
        try (FileOutputStream out = new FileOutputStream(new File(app.getExternalFilesDir(null), "new44-" + name + "-" + width + ".png"))) { image.compress(Bitmap.CompressFormat.PNG, 100, out); }
        image.recycle();
    }
    private boolean until(Callable<Boolean> what, int seconds) throws Exception {
        long end = SystemClock.uptimeMillis() + seconds * 1000L;
        do { if (ui(what)) return true; SystemClock.sleep(100L); } while (SystemClock.uptimeMillis() < end);
        return false;
    }
    private <T> T ui(Callable<T> what) throws Exception {
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) return what.call();
        Object[] got = new Object[2];
        inst.runOnMainSync(() -> { try { got[0] = what.call(); } catch (Throwable problem) { got[1] = problem; } });
        if (got[1] instanceof Error error) throw error;
        if (got[1] != null) throw (Exception) got[1];
        @SuppressWarnings("unchecked") T result = (T) got[0];
        return result;
    }
}
