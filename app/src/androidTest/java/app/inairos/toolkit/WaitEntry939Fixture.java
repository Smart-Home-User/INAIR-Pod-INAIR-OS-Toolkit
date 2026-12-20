package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.text.InputType;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;

/**
 * The wait editor's minutes and seconds boxes (tap one, Android's number pad opens, as for the Shizuku
 * pairing code) replace 938's number keys; Done turns blue like the top-bar Save once the time changed; the chip shows
 * the set time with no "+"; a set wait replaces the built-in time, which stays the shortest wait.
 */
final class WaitEntry939Fixture {
    private static final String TAG = "automation-connect-wait";
    private final Instrumentation inst;
    private int checks;

    private WaitEntry939Fixture(Instrumentation inst) { this.inst = inst; }

    static int run(Instrumentation inst) throws Exception {
        WaitEntry939Fixture fixture = new WaitEntry939Fixture(inst);
        fixture.model();
        fixture.editor();
        return fixture.checks;
    }

    private void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        checks++;
    }

    /** The timing rule and the boxes' arithmetic. */
    private void model() {
        check(AutomationWait.atLeast(1500L, 0L) == 1500L && AutomationWait.atLeast(1500L, 1000L) == 1500L
                && AutomationWait.atLeast(1500L, 5000L) == 5000L && AutomationWait.atLeast(0L, 3000L) == 3000L,
                "A set wait replaces the built-in time; the built-in time is the shortest wait");
        check(WaitControl.secondsOf("", "") == 0 && WaitControl.secondsOf("01", "30") == 90
                && WaitControl.secondsOf("1", "5") == 65 && WaitControl.secondsOf("10", "00") == 600
                && WaitControl.secondsOf("10", "01") == 601 && WaitControl.secondsOf("00", "75") == 59,
                "Minutes and seconds boxes add up; seconds stop at 59");
        check("00".equals(WaitControl.twoDigits(0)) && "05".equals(WaitControl.twoDigits(5))
                && "30".equals(WaitControl.twoDigits(30)) && "10".equals(WaitControl.twoDigits(10)), "Two digits per box");
        check("min".equals(WaitControl.MINUTES_LABEL) && "sec".equals(WaitControl.SECONDS_LABEL), "min and sec labels");
        for (String line : new String[]{PerAppAutomationsActivity.BUILT_IN_AFTER_APP, PerAppAutomationsActivity.BUILT_IN_GESTURE,
                PerAppAutomationsActivity.BUILT_IN_OPEN, PerAppAutomationsActivity.BUILT_IN_AFTER_RECENTER,
                PerAppAutomationsActivity.BUILT_IN_AFTER_DESKTOP})
            check(line.contains("Shortest") && !line.contains("adds to"), "Editor line names the shortest time: " + line);
        check(!PerAppAutomationsActivity.BUILT_IN_CONNECT.contains("adds to")
                && PerAppAutomationsActivity.BUILT_IN_CONNECT.startsWith("Counts from when it's ready"),
                "The trigger wait counts from when it's ready");
    }

    private void editor() throws Exception {
        Context context = inst.getTargetContext();
        ConnectAutomation.Trigger connect = ConnectAutomation.Trigger.CONNECT;
        ConnectAutomation.Rule original = ConnectAutomation.load(context, connect);
        Activity[] page = new Activity[1];
        try {
            check(ConnectAutomation.save(context, connect, ConnectAutomation.DEFAULT.withGesture(4)
                    .withOpen(ConnectAutomation.WINDOW_CONTROLS)), "Set up a rule");
            page[0] = inst.startActivitySync(new Intent(context, PerAppAutomationsActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            inst.waitForIdleSync();
            View decor = page[0].getWindow().getDecorView();
            inst.runOnMainSync(() -> decor.findViewWithTag("automation-connect-card").performClick());
            inst.waitForIdleSync();
            inst.runOnMainSync(() -> decor.findViewWithTag(TAG).performClick());
            inst.waitForIdleSync();

            boolean[] layout = new boolean[8];
            String[] text = new String[3];
            inst.runOnMainSync(() -> {
                View editor = decor.findViewWithTag(TAG + "-editor");
                EditText minutes = decor.findViewWithTag(TAG + "-min"), seconds = decor.findViewWithTag(TAG + "-sec");
                layout[0] = editor != null && editor.isShown() && minutes != null && minutes.isShown()
                        && seconds != null && seconds.isShown();
                layout[1] = minutes != null && seconds != null
                        && (minutes.getInputType() & InputType.TYPE_MASK_CLASS) == InputType.TYPE_CLASS_NUMBER
                        && (seconds.getInputType() & InputType.TYPE_MASK_CLASS) == InputType.TYPE_CLASS_NUMBER;
                layout[2] = minutes != null && (minutes.getImeOptions() & EditorInfo.IME_FLAG_NO_FULLSCREEN) != 0
                        && (seconds.getImeOptions() & EditorInfo.IME_FLAG_NO_FULLSCREEN) != 0
                        && (seconds.getImeOptions() & EditorInfo.IME_MASK_ACTION) == EditorInfo.IME_ACTION_DONE;
                layout[3] = minutes != null && minutes.getHeight() >= PodUi.dp(context, 48) - 1
                        && seconds.getHeight() >= PodUi.dp(context, 48) - 1;
                layout[4] = decor.findViewWithTag(TAG + "-key1") == null && decor.findViewWithTag(TAG + "-delete") == null;
                layout[5] = hasLabel(editor, WaitControl.MINUTES_LABEL) && hasLabel(editor, WaitControl.SECONDS_LABEL);
                if (minutes != null) {
                    int[] a = new int[2], b = new int[2];
                    minutes.getLocationOnScreen(a);
                    seconds.getLocationOnScreen(b);
                    layout[6] = Math.abs(a[1] - b[1]) <= 2 && b[0] > a[0];  // side by side, minutes first
                }
                Button done = decor.findViewWithTag(TAG + "-done");
                layout[7] = done != null && done.getCurrentTextColor() != Color.WHITE;
                text[0] = minutes == null ? null : minutes.getText().toString();
                text[1] = seconds == null ? null : seconds.getText().toString();
                TextView builtIn = decor.findViewWithTag(TAG + "-builtin");
                text[2] = builtIn == null ? null : builtIn.getText().toString().replace(' ', ' ');
            });
            check(layout[0], "The editor shows a minutes and a seconds box");
            check(layout[1], "Both boxes take digits only (Android's number pad)");
            check(layout[2], "No fullscreen keyboard; the pad's Done finishes");
            check(layout[3], "48 dp boxes");
            check(layout[4], "938's number keys are gone");
            check(layout[5], "min and sec labels under the boxes");
            check(layout[6], "Minutes then seconds, side by side");
            check(layout[7], "Done is quiet before anything changed");
            check("00".equals(text[0]) && "00".equals(text[1]), "No wait reads 00:00: " + text[0] + ":" + text[1]);
            check(PerAppAutomationsActivity.BUILT_IN_CONNECT.equals(text[2]), "The editor says what the wait counts from");

            // Tap minutes, type two digits: on to seconds. Seconds over 59 become 59. Done turns blue.
            String[] typed = new String[5];
            boolean[] focus = new boolean[3];
            inst.runOnMainSync(() -> {
                EditText minutes = decor.findViewWithTag(TAG + "-min"), seconds = decor.findViewWithTag(TAG + "-sec");
                focus[0] = minutes.requestFocus();
                minutes.setText("01");
                focus[1] = seconds.hasFocus();
                seconds.setText("75");
                typed[0] = seconds.getText().toString();
                typed[1] = ((Button) decor.findViewWithTag(TAG)).getText().toString();
                focus[2] = ((Button) decor.findViewWithTag(TAG + "-done")).getCurrentTextColor() == Color.WHITE;
            });
            check(focus[0] && focus[1], "Two digits of minutes move on to seconds");
            check("59".equals(typed[0]), "Seconds over 59 read 59: " + typed[0]);
            check("1:59".equals(typed[1]), "The chip shows the time, no '+': " + typed[1]);
            check(focus[2], "Done turns blue once the time changed");
            capture(context, "wait-939-editor");

            // Over 10:00: amber message, not kept, Done stays open; 10:00 itself is fine; the pad's Done closes.
            inst.runOnMainSync(() -> {
                EditText minutes = decor.findViewWithTag(TAG + "-min"), seconds = decor.findViewWithTag(TAG + "-sec");
                minutes.setText("10");
                seconds.setText("30");
                TextView error = decor.findViewWithTag(TAG + "-error");
                typed[2] = error.isShown() ? error.getText().toString().replace(' ', ' ') : null;
                decor.findViewWithTag(TAG + "-done").performClick();
                typed[3] = decor.findViewWithTag(TAG + "-editor").isShown() ? "open" : "closed";
                seconds.setText("00");
                seconds.onEditorAction(EditorInfo.IME_ACTION_DONE);
            });
            inst.waitForIdleSync();
            inst.runOnMainSync(() -> typed[4] = ((Button) decor.findViewWithTag(TAG)).getText().toString()
                    + (decor.findViewWithTag(TAG + "-editor").isShown() ? " open" : " closed"));
            check(WaitControl.TOO_LONG.equals(typed[2]), "Over 10:00 shows 'Up to 10:00': " + typed[2]);
            check("open".equals(typed[3]), "Done keeps an over-10:00 time open");
            check("10:00 closed".equals(typed[4]), "The pad's Done takes 10:00 and closes: " + typed[4]);

            // Reopen: the boxes show the kept time, Done is quiet again; Default goes back to the built-in time.
            String[] again = new String[4];
            inst.runOnMainSync(() -> {
                decor.findViewWithTag(TAG).performClick();
                again[0] = ((TextView) decor.findViewWithTag(TAG + "-min")).getText().toString();
                again[1] = ((TextView) decor.findViewWithTag(TAG + "-sec")).getText().toString();
                again[2] = ((Button) decor.findViewWithTag(TAG + "-done")).getCurrentTextColor() == Color.WHITE ? "blue" : "quiet";
                decor.findViewWithTag(TAG + "-none").performClick();
                again[3] = ((Button) decor.findViewWithTag(TAG)).getText().toString();
            });
            check("10".equals(again[0]) && "00".equals(again[1]), "Reopened boxes read 10:00");
            check("quiet".equals(again[2]), "Done is quiet again on reopening");
            check(PerAppAutomationsActivity.CHIP_CONNECT.equals(again[3]), "Default shows the built-in time: " + again[3]);
        } finally {
            if (page[0] != null) {
                Activity open = page[0];
                inst.runOnMainSync(open::finish);
                inst.waitForIdleSync();
            }
            ConnectAutomation.save(context, connect, original);
        }
    }

    private static boolean hasLabel(View view, String text) {
        if (view instanceof TextView label && !(view instanceof Button) && !(view instanceof EditText) && label.isShown()
                && text.contentEquals(label.getText())) return true;
        if (view instanceof android.view.ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++) if (hasLabel(group.getChildAt(i), text)) return true;
        return false;
    }

    private void capture(Context context, String name) throws java.io.IOException {
        inst.waitForIdleSync();
        android.os.SystemClock.sleep(360L);
        android.graphics.Bitmap image = inst.getUiAutomation().takeScreenshot();
        if (image == null) return;
        int width = context.getResources().getDisplayMetrics().widthPixels;
        try (java.io.FileOutputStream out = new java.io.FileOutputStream(
                new java.io.File(context.getExternalFilesDir(null), name + "-" + width + ".png"))) {
            image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out);
        } finally {
            image.recycle();
        }
    }
}
