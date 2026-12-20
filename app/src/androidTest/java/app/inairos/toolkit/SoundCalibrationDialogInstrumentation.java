package app.inairos.toolkit;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Instrumentation;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;

/** Emulator-only calibration editor checks; no profile is persisted. */
public final class SoundCalibrationDialogInstrumentation extends Instrumentation {
    private int checks;
    private Activity activity;

    private void check(boolean condition, String label) {
        checks++;
        if (!condition) throw new AssertionError(label);
    }

    @Override public void onCreate(Bundle arguments) {
        super.onCreate(arguments);
        try {
            check("1".equals(Class.forName("android.os.SystemProperties")
                    .getMethod("get", String.class).invoke(null, "ro.kernel.qemu"))
                    && android.os.Build.VERSION.SDK_INT == 35, "Disposable API 35 emulator only");
            check(!rikka.shizuku.Shizuku.pingBinder()
                    && !ControlOverlayService.isRunning(), "No real backend or controller");
            getTargetContext().getSharedPreferences("inair_os_toolkit", 0).edit()
                    .putBoolean("start_on_boot", false)
                    .putBoolean("controller_requested", false).commit();
            BootRecoveryCoordinator.startupSettingChanged(getTargetContext(), false);
            start();
        } catch (Throwable error) {
            Bundle result = new Bundle();
            result.putString("result", "FAIL: " + error);
            finish(0, result);
        }
    }

    @Override public void onStart() {
        Bundle result = new Bundle();
        try {
            parserChecks();
            activity = startActivitySync(new Intent(getTargetContext(), SettingsHubActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            Throwable[] failure = {null};
            runOnMainSync(() -> {
                try { dialogChecks(); }
                catch (Throwable error) { failure[0] = error; }
            });
            if (failure[0] != null) throw failure[0];
            renderPreview();
            check(!ControlOverlayService.isRunning(), "No service started from editor");
            result.putString("result", "PASS: " + checks
                    + " calibration parsing, bounds, draft-only reset/cancel, Save, field and layout checks");
            finish(-1, result);
        } catch (Throwable error) {
            result.putString("result", "FAIL: " + android.util.Log.getStackTraceString(error));
            finish(0, result);
        } finally {
            runOnMainSync(() -> { if (activity != null) activity.finish(); });
        }
    }

    private void parserChecks() {
        check(SoundCalibrationDialog.parseOffset("-20") == -20, "Minimum accepted");
        check(SoundCalibrationDialog.parseOffset("+20") == 20, "Maximum accepted");
        check(SoundCalibrationDialog.parseOffset("−5") == -5, "Display minus accepted");
        check(SoundCalibrationDialog.parseOffset("0") == 0, "Zero accepted");
        for (String invalid : new String[] {"", "-", "21", "-21", "2.5", "abc", "999"}) {
            check(SoundCalibrationDialog.parseOffset(invalid) == null,
                    "Invalid value rejected: " + invalid);
        }
    }

    private void dialogChecks() {
        ArrayList<Integer> saves = new ArrayList<>();
        AlertDialog dialog = SoundCalibrationDialog.show(activity, "Built-in microphone", 2,
                saves::add);
        EditText field = (EditText) dialog.getWindow().getDecorView()
                .findViewWithTag("sound-calibration-value");
        check(field != null && "+2".contentEquals(field.getText()), "Signed initial value");
        check(field.getBackground() == null && dialog.getWindow().getDecorView()
                        .findViewWithTag("sound-calibration-underline") != null,
                "Underlined editable field is distinct from stepper buttons");
        check((field.getInputType() & InputType.TYPE_CLASS_NUMBER) != 0
                        && (field.getInputType() & InputType.TYPE_NUMBER_FLAG_SIGNED) != 0,
                "Signed numeric keyboard requested");
        field.requestFocus();
        check(field.isFocusableInTouchMode() && field.hasFocus()
                        && field.getSelectionStart() == 0
                        && field.getSelectionEnd() == field.length(),
                "Tappable field selects current value");
        TextView unit = findText(dialog.getWindow().getDecorView(), "dB");
        check(unit != null && unit != field, "Unit is separate and after numeric field");
        Button minus = findButtonDescription(dialog.getWindow().getDecorView(),
                "Decrease calibration by 1 dB");
        Button plus = findButtonDescription(dialog.getWindow().getDecorView(),
                "Increase calibration by 1 dB");
        check(minus != null && plus != null && minus.isEnabled() && plus.isEnabled(),
                "Stepper controls available");
        check(minus.getBackground() instanceof android.graphics.drawable.InsetDrawable
                        && plus.getBackground() instanceof android.graphics.drawable.InsetDrawable,
                "Compact capsule artwork retains full button hit areas");
        plus.performClick();
        check("+3".contentEquals(field.getText()) && saves.isEmpty(),
                "Plus changes draft by one only");
        minus.performClick();
        check("+2".contentEquals(field.getText()) && saves.isEmpty(),
                "Minus changes draft by one only");
        field.setText("-20");
        check(!minus.isEnabled() && plus.isEnabled(), "Minimum stops decrement");
        field.setText("+20");
        check(!plus.isEnabled() && minus.isEnabled(), "Maximum stops increment");
        field.setText("21");
        clickText(dialog.getWindow().getDecorView(), "Save");
        check(dialog.isShowing() && saves.isEmpty() && field.getError() != null,
                "Invalid entry stays open and does not save");
        clickText(dialog.getWindow().getDecorView(), "Reset to 0 dB");
        check("0".contentEquals(field.getText()) && saves.isEmpty(),
                "Reset edits draft only");
        Button resetButton = findButton(dialog.getWindow().getDecorView(), "Reset to 0 dB");
        check(resetButton != null && !resetButton.isEnabled(), "Reset greys out at 0 dB");
        field.setText("+1");
        check(resetButton.isEnabled(), "Reset re-enables away from 0 dB");
        field.setText("0");
        clickText(dialog.getWindow().getDecorView(), "Cancel");
        check(!dialog.isShowing() && saves.isEmpty(), "Cancel discards draft");
        dialog = SoundCalibrationDialog.show(activity, "Built-in microphone", -4, saves::add);
        field = (EditText) dialog.getWindow().getDecorView().findViewWithTag("sound-calibration-value");
        field.setText("-7");
        clickText(dialog.getWindow().getDecorView(), "Save");
        check(!dialog.isShowing() && saves.size() == 1 && saves.get(0) == -7,
                "Save commits exactly one validated offset");
    }

    private void renderPreview() throws Exception {
        AlertDialog[] preview = {null};
        runOnMainSync(() -> preview[0] = SoundCalibrationDialog.show(activity,
                "Built-in microphone", 2, ignored -> { }));
        waitForIdleSync();
        Throwable[] failure = {null};
        runOnMainSync(() -> {
            try {
                View scrollView = preview[0].getWindow().getDecorView()
                        .findViewWithTag("sound-calibration-scroll");
                check(scrollView instanceof ToolkitScrollView && scrollView.getWidth() > 0
                                && scrollView.getHeight() > 0, "Rendered scroll has nonzero bounds");
                ToolkitScrollView scroll = (ToolkitScrollView) scrollView;
                check(scroll.getWidth() <= activity.getResources().getDisplayMetrics().widthPixels
                                && scroll.getHeight() <= activity.getResources().getDisplayMetrics().heightPixels,
                        "Dialog viewport fits the window");
                EditText field = (EditText) scroll.findViewWithTag("sound-calibration-value");
                check(field != null && field.getWidth() > field.getPaint().measureText("+20")
                                + field.getPaddingLeft() + field.getPaddingRight(),
                        "Numeric field remains readable in the rendered row");
                TextView unit = findText(scroll, "dB");
                int[] fieldPosition = new int[2];
                int[] unitPosition = new int[2];
                field.getLocationOnScreen(fieldPosition);
                unit.getLocationOnScreen(unitPosition);
                check(unitPosition[0] >= fieldPosition[0] + field.getWidth()
                                && unitPosition[0] - fieldPosition[0] - field.getWidth()
                                <= PodUi.dp(activity, 12),
                        "dB unit follows the editable number without a large gap");
                android.graphics.Rect unitVisible = new android.graphics.Rect();
                check(unit.getGlobalVisibleRect(unitVisible)
                                && unitVisible.width() >= unit.getWidth() - 1,
                        "dB unit is not clipped in narrow portrait");
                Bitmap bitmap = Bitmap.createBitmap(scroll.getWidth(), scroll.getHeight(),
                        Bitmap.Config.ARGB_8888);
                try {
                    scroll.draw(new Canvas(bitmap));
                    File output = new File(getTargetContext().getExternalCacheDir(),
                            "sound-calibration-497.png");
                    try (FileOutputStream file = new FileOutputStream(output)) {
                        check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, file),
                                "Render preview saved");
                    }
                } finally { bitmap.recycle(); }
                Button save = findButtonDescription(scroll, "Save calibration offset");
                check(save != null, "Save button remains inside scrollable content");
                if (scroll.canScrollVertically(1)) {
                    scroll.scrollTo(0, scroll.getChildAt(0).getHeight());
                    android.graphics.Rect visible = new android.graphics.Rect();
                    check(save.getGlobalVisibleRect(visible),
                            "Save button is reachable after scrolling");
                }
            } catch (Throwable error) { failure[0] = error; }
            finally { preview[0].dismiss(); }
        });
        if (failure[0] != null) throw new AssertionError(failure[0]);
    }

    private static TextView findText(View root, String text) {
        if (root instanceof TextView view && text.contentEquals(view.getText())) return view;
        if (root instanceof ViewGroup group) for (int index = 0; index < group.getChildCount(); index++) {
            TextView found = findText(group.getChildAt(index), text);
            if (found != null) return found;
        }
        return null;
    }

    private static Button findButtonDescription(View root, String description) {
        if (root instanceof Button button && button.getContentDescription() != null
                && description.contentEquals(button.getContentDescription()))
            return button;
        if (root instanceof ViewGroup group) for (int index = 0; index < group.getChildCount(); index++) {
            Button found = findButtonDescription(group.getChildAt(index), description);
            if (found != null) return found;
        }
        return null;
    }

    private static Button findButton(View root, String text) {
        if (root instanceof Button button && text.contentEquals(button.getText())) return button;
        if (root instanceof ViewGroup group) for (int index = 0; index < group.getChildCount(); index++) {
            Button found = findButton(group.getChildAt(index), text);
            if (found != null) return found;
        }
        return null;
    }

    private static void clickText(View root, String text) {
        if (root instanceof Button button && text.contentEquals(button.getText())) {
            button.performClick();
            return;
        }
        if (root instanceof ViewGroup group) for (int index = 0; index < group.getChildCount(); index++)
            clickText(group.getChildAt(index), text);
    }
}
