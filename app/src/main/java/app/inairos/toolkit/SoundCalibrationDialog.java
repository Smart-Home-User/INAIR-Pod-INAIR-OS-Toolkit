package app.inairos.toolkit;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.InsetDrawable;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.Locale;
import java.util.function.IntConsumer;

/** Draft-only Sound Meter offset editor; the owner Activity persists on Save. */
final class SoundCalibrationDialog {
    private static final int MIN_DB = -SoundCalibrationProfile.LIMIT_DB;  // +-40 dB
    private static final int MAX_DB = SoundCalibrationProfile.LIMIT_DB;

    private SoundCalibrationDialog() { }

    static AlertDialog show(Activity activity, String profileLabel, int initialDb,
            IntConsumer onSave) {
        boolean compact = activity.getResources().getDisplayMetrics().widthPixels
                < dp(activity, 420);
        int stepSize = compact ? 40 : 48;
        AlertDialog dialog = new AlertDialog.Builder(activity).create();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        }
        LinearLayout card = new LinearLayout(activity);
        card.setTag("sound-calibration-card");
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(activity, compact ? 12 : 20), dp(activity, 18),
                dp(activity, compact ? 12 : 20), dp(activity, 16));
        card.setFocusableInTouchMode(true);

        TextView title = PodUi.readingText(activity, "Calibrate Sound Meter", 20, PodUi.TEXT);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        title.setAccessibilityHeading(true);
        card.addView(title, lp(activity, -1, -2, 0));
        TextView scope = PodUi.readingText(activity, profileLabel, 14, PodUi.SECONDARY);
        card.addView(scope, lp(activity, -1, -2, 4));
        TextView help = PodUi.readingText(activity,
                "Match a trusted meter. Applies to this microphone only.",
                14, PodUi.SECONDARY);
        card.addView(help, lp(activity, -1, -2, 12));

        TextView label = PodUi.readingText(activity, "Calibration offset", 14, PodUi.TEXT);
        card.addView(label, lp(activity, -1, -2, 0));

        LinearLayout valueRow = new LinearLayout(activity);
        valueRow.setGravity(Gravity.CENTER_VERTICAL);
        Button decrease = stepButton(activity, "−", "Decrease calibration by 1 dB", compact);
        valueRow.addView(decrease, new LinearLayout.LayoutParams(
                dp(activity, stepSize), dp(activity, stepSize)));

        EditText value = new EditText(activity);
        value.setId(View.generateViewId());
        label.setLabelFor(value.getId());
        value.setTag("sound-calibration-value");
        value.setSingleLine(true);
        value.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_SIGNED);
        value.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        value.setSelectAllOnFocus(true);
        value.setText(formatDb(Math.max(MIN_DB, Math.min(MAX_DB, initialDb))));
        value.setTextSize(TypedValue.COMPLEX_UNIT_PX,
                (compact ? 16f : 18f) * PodUi.scale(activity));
        value.setTextColor(PodUi.TEXT);
        value.setHintTextColor(PodUi.SECONDARY);
        value.setGravity(Gravity.CENTER);
        value.setPadding(dp(activity, 4), 0, dp(activity, 4), 0);
        value.setBackground(null);
        value.setContentDescription("Calibration offset, minus " + MAX_DB + " to plus " + MAX_DB + " decibels");
        LinearLayout fieldGroup = new LinearLayout(activity);
        fieldGroup.setOrientation(LinearLayout.VERTICAL);
        fieldGroup.addView(value, new LinearLayout.LayoutParams(-1, 0, 1f));
        View underline = new View(activity);
        underline.setTag("sound-calibration-underline");
        underline.setBackgroundColor(PodUi.BORDER);
        fieldGroup.addView(underline, new LinearLayout.LayoutParams(-1, dp(activity, 2)));
        value.setOnFocusChangeListener((ignored, focused) ->
                underline.setBackgroundColor(focused ? PodUi.CYAN : PodUi.BORDER));
        LinearLayout numericGroup = new LinearLayout(activity);
        numericGroup.setGravity(Gravity.CENTER_VERTICAL);
        numericGroup.addView(fieldGroup, new LinearLayout.LayoutParams(
                dp(activity, compact ? 52 : 88), dp(activity, 48)));

        TextView unit = PodUi.text(activity, "dB", compact ? 14 : 16, PodUi.SECONDARY);
        unit.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        LinearLayout.LayoutParams unitParams = new LinearLayout.LayoutParams(-2, dp(activity, 48));
        unitParams.setMarginStart(dp(activity, compact ? 4 : 8));
        numericGroup.addView(unit, unitParams);
        FrameLayout centerZone = new FrameLayout(activity);
        centerZone.addView(numericGroup, new FrameLayout.LayoutParams(
                -2, -1, Gravity.CENTER));
        valueRow.addView(centerZone, new LinearLayout.LayoutParams(0, dp(activity, 48), 1f));

        Button increase = stepButton(activity, "+", "Increase calibration by 1 dB", compact);
        LinearLayout.LayoutParams increaseParams = new LinearLayout.LayoutParams(
                dp(activity, stepSize), dp(activity, stepSize));
        valueRow.addView(increase, increaseParams);
        card.addView(valueRow, lp(activity, -1, -2, 10));

        TextView range = PodUi.readingText(activity, "Allowed range: −" + MAX_DB + " to +" + MAX_DB + " dB", 12,
                PodUi.SECONDARY);
        card.addView(range, lp(activity, -1, -2, 7));
        Button reset = PodUi.button(activity, "Reset to 0 dB", false);
        reset.setContentDescription("Set draft calibration offset to zero decibels");
        reset.setOnClickListener(ignored -> value.setText("0"));
        LinearLayout.LayoutParams resetParams = lp(activity, -2, 44, 10);
        card.addView(reset, resetParams);

        TextView caution = PodUi.readingText(activity,
                "Readings remain estimates, not verified SPL or dBA.", 12, PodUi.WARNING);
        card.addView(caution, lp(activity, -1, -2, 12));
        // How to calibrate against a reference meter (same weighting, steady louder sound).
        card.addView(PodUi.readingText(activity, "To calibrate, place a reference sound level meter next to the Pod "
                + "with the same weighting (A), play a steady sound around 60–80 dB, and set the offset so the readings "
                + "match. Quiet rooms are less reliable. Tap Save to apply changes.", 12,
                PodUi.SECONDARY), lp(activity, -1, -2, 5));

        LinearLayout actions = new LinearLayout(activity);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        Button cancel = PodUi.button(activity, "Cancel", false);
        Button save = PodUi.button(activity, "Save", true);
        save.setContentDescription("Save calibration offset");
        actions.addView(cancel, new LinearLayout.LayoutParams(0, dp(activity, 48), 1f));
        LinearLayout.LayoutParams saveParams = new LinearLayout.LayoutParams(0, dp(activity, 48), 1f);
        saveParams.setMarginStart(dp(activity, 12));
        actions.addView(save, saveParams);
        card.addView(actions, lp(activity, -1, -2, 12));

        Runnable refreshSteps = () -> {
            Integer parsed = parseOffset(value.getText().toString());
            decrease.setEnabled(parsed != null && parsed > MIN_DB);
            increase.setEnabled(parsed != null && parsed < MAX_DB);
            // Grey out once the draft is already 0; invalid text keeps Reset usable.
            reset.setEnabled(parsed == null || parsed != 0);
        };
        value.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                value.setError(null);
                refreshSteps.run();
            }
            @Override public void afterTextChanged(Editable s) { }
        });
        decrease.setOnClickListener(ignored -> step(value, -1));
        increase.setOnClickListener(ignored -> step(value, 1));
        cancel.setOnClickListener(ignored -> dialog.dismiss());
        save.setOnClickListener(ignored -> {
            Integer parsed = parseOffset(value.getText().toString());
            if (parsed == null) {
                value.setError("Enter a whole number from −" + MAX_DB + " to +" + MAX_DB + ".");
                value.requestFocus();
                return;
            }
            dialog.dismiss();
            if (onSave != null) onSave.accept(parsed);
        });
        refreshSteps.run();

        ToolkitScrollView scroll = new ToolkitScrollView(activity);
        scroll.setTag("sound-calibration-scroll");
        scroll.setAdaptiveRailGutter(true);
        scroll.setPalette(PodUi.SURFACE_RAISED, PodUi.BORDER, PodUi.BLUE);
        scroll.setMaximumHeight(Math.round(activity.getResources().getDisplayMetrics()
                .heightPixels * .88f));
        scroll.setBackground(PodUi.roundRect(PodUi.DIALOG_FILL, PodUi.PAGE_CARD_BORDER, 20, activity));
        scroll.setClipToOutline(true);
        scroll.addView(card);
        dialog.setView(scroll, 0, 0, 0, 0);
        dialog.setCancelable(true);
        dialog.show();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setTitle("Calibrate Sound Meter");
            dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
                    | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            int screenWidth = activity.getResources().getDisplayMetrics().widthPixels;
            dialog.getWindow().setLayout(Math.min(dp(activity, 500), Math.round(screenWidth * .92f)),
                    ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        card.requestFocus();
        return dialog;
    }

    static Integer parseOffset(String raw) {
        if (raw == null) return null;
        String text = raw.trim().replace('−', '-');
        if (!text.matches("[+-]?\\d{1,2}")) return null;
        try {
            int parsed = Integer.parseInt(text);
            return parsed >= MIN_DB && parsed <= MAX_DB ? parsed : null;
        } catch (NumberFormatException invalid) {
            return null;
        }
    }

    private static void step(EditText value, int direction) {
        Integer current = parseOffset(value.getText().toString());
        if (current == null) return;
        int next = Math.max(MIN_DB, Math.min(MAX_DB, current + direction));
        value.setText(formatDb(next));
        value.setSelection(value.length());
    }

    private static String formatDb(int value) {
        return value > 0 ? String.format(Locale.US, "+%d", value) : Integer.toString(value);
    }

    private static Button stepButton(Activity activity, String glyph, String description,
            boolean compact) {
        Button button = PodUi.button(activity, glyph, false);
        button.setTextSize(TypedValue.COMPLEX_UNIT_PX,
                (compact ? 20f : 22f) * PodUi.scale(activity));
        int insetY = dp(activity, compact ? 6 : 8);
        button.setBackground(new InsetDrawable(
                PodUi.interactiveRect(PodUi.CONTROL_FILL, PodUi.CONTROL_BORDER, 16, activity),
                dp(activity, 2), insetY, dp(activity, 2), insetY));
        button.setContentDescription(description);
        return button;
    }

    private static LinearLayout.LayoutParams lp(Activity activity, int width, int height, int topDp) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(width,
                height < 0 ? height : dp(activity, height));
        params.topMargin = dp(activity, topDp);
        return params;
    }

    private static int dp(Activity activity, int amount) {
        return PodUi.dp(activity, amount);
    }
}
