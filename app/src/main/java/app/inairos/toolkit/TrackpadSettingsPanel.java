package app.inairos.toolkit;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.StateListDrawable;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import java.util.Locale;

/**
 * Trackpad speed, hold and slow-drag assist (tap to click is always on). The host controls when draft values are sent to a
 * connected helper, as they did on the old Settings card. INAIR's system pointer speed is unchanged.
 */
final class TrackpadSettingsPanel extends LinearLayout {
    private final SeekBar speed, assist;
    private final Switch smooth, hold, compensation;
    private final TrackpadSmoothingSlider pacing;
    private final TextView speedLabel, assistLabel, assistHelp;
    private final Button reset;
    private Button footerReset;

    TrackpadSettingsPanel(Context context) {
        super(context);
        setOrientation(VERTICAL);
        setClipToPadding(false);
        int side = dp(20);
        setPadding(side, dp(4), side, dp(8));
        addView(body("Finger-controlled cursor movement. INAIR's system speed setting is unchanged."),
                lp(-1, -2, 0));
        speedLabel = PodUi.readingText(context, "", 14f, PodUi.TEXT);
        addView(speedLabel, lp(-1, -2, 12));
        speed = slider(14, Math.round((TrackpadSettings.speed(context) - .5f) * 4));
        speed.setTag("trackpad-speed");
        addView(speed, lp(-1, 48, 2));
        // Pointer feel, in one run: precision, fast-swipe acceleration, smoothing, then the Gesture-only option.
        smooth = switchRow(PRECISION_LABEL, TrackpadSettings.smoothPointer(context));
        smooth.setTag("trackpad-smooth");
        addView(smooth, rowParams(4));
        addView(body("Makes slow movement finer and reduces cursor movement when tapping."),
                lp(-1, -2, 4));
        extraLabel = PodUi.readingText(context, "", 14f, PodUi.TEXT);
        extraLabel.setTag("trackpad-extra-label");
        addView(extraLabel, lp(-1, -2, 12));
        extra = slider(EXTRA_MAX, Math.round(TrackpadSettings.extraAcceleration(context) / EXTRA_STEP));
        extra.setTag("trackpad-extra");
        addView(extra, lp(-1, 48, 2));
        addView(body("Makes fast swipes go farther; slow movement stays the same. Held drags are unchanged."),
                lp(-1, -2, 4));
        pacing = new TrackpadSmoothingSlider(context, TrackpadSettings.pointerPacing(context));
        addView(pacing, lp(-1, -2, 12));
        addView(body("Spreads cursor movement into smaller steps. Higher smoothing adds more delay. Low and Balanced keep their existing feel. Held drags are unchanged."),
                lp(-1, -2, 4));
        compensation = switchRow(REDUCE_ACCELERATION_LABEL, TrackpadSettings.accelerationCompensation(context));
        compensation.setTag("trackpad-compensation");
        addView(compensation, rowParams(12));
        addView(body("Experimental. Reduces the difference in cursor travel between slow and fast swipes. If it feels slow, adjust Cursor speed. Held drags are unchanged."),
                lp(-1, -2, 4));
        // Each control keeps its own short description, directly below it.
        hold = switchRow("Hold to drag", TrackpadSettings.hold(context));
        hold.setTag("trackpad-hold");
        addView(hold, rowParams(12));
        addView(body("Hold one finger until the Pod vibrates, then move to drag or lift to right-click. When off, moving after the hold just moves the cursor."),
                lp(-1, -2, 4));
        assistLabel = PodUi.readingText(context, "", 14f, PodUi.TEXT);
        addView(assistLabel, lp(-1, -2, 16));
        assist = slider(TrackpadSlowDragAssist.EXTREME, TrackpadSettings.slowDragAssist(context));
        assist.setTag("trackpad-assist");
        assist.setTickMarkTintList(ColorStateList.valueOf(PodUi.SECONDARY));
        addView(assist, lp(-1, 48, 2));
        assistHelp = body("Extra cursor travel for slow drags. Fast drags and normal pointing are unchanged.");
        addView(assistHelp, lp(-1, -2, 4));
        // Two fingers drag the content (as before) or scroll like a mouse wheel.
        wheel = switchRow(WHEEL_LABEL, TrackpadSettings.twoFingerWheel(context));
        wheel.setTag("trackpad-wheel");
        addView(wheel, rowParams(12));
        addView(body("Off (default): two fingers drag the content, like a touch screen. On: they scroll where the cursor "
                + "is, like a mouse wheel, with Scroll's speed and direction. A two-finger tap still right-clicks."),
                lp(-1, -2, 4));
        // Flutter apps ignore INAIR's Trackpad clicks; Toolkit sends them again.
        flutter = switchRow(FLUTTER_LABEL, TrackpadSettings.flutterClickFix(context));
        flutter.setTag("trackpad-flutter-clicks");
        addView(flutter, rowParams(12));
        addView(body(FLUTTER_HELP), lp(-1, -2, 4));
        reset = PodUi.button(context, "Reset Trackpad defaults", false);
        reset.setTag("trackpad-reset");
        reset.setMinimumWidth(dp(168));
        LayoutParams resetParams = lp(-2, 44, 12);
        addView(reset, resetParams);

        refreshLabels();
        refreshReset();
        speed.setOnSeekBarChangeListener(listener());
        assist.setOnSeekBarChangeListener(listener());
        extra.setOnSeekBarChangeListener(listener());
        wheel.setOnCheckedChangeListener((view, checked) -> { save(); refreshReset(); });
        flutter.setOnCheckedChangeListener((view, checked) -> { save(); refreshReset(); });
        pacing.onSettingChanged(() -> { save(); refreshReset(); });
        // Keyboard/D-pad adjustments have no touch-stop callback.
        for (SeekBar bar : new SeekBar[]{speed, assist, extra}) bar.setOnKeyListener((view, code, event) -> {
            if (event.getAction() == KeyEvent.ACTION_UP) save();
            return false;
        });
        hold.setOnCheckedChangeListener((view, checked) -> { refreshLabels(); save(); refreshReset(); });
        smooth.setOnCheckedChangeListener((view, checked) -> { save(); refreshReset(); });
        compensation.setOnCheckedChangeListener((view, checked) -> { save(); refreshReset(); });
        reset.setOnClickListener(view -> {
            speed.setProgress(6); smooth.setChecked(true); hold.setChecked(true);
            compensation.setChecked(false);
            pacing.setSetting(TrackpadPointerPacing.OFF);
            assist.setProgress(TrackpadSlowDragAssist.STANDARD);
            extra.setProgress(0); wheel.setChecked(false);
            flutter.setChecked(TrackpadSettings.DEFAULT_FLUTTER_CLICKS);
            refreshLabels(); save(); refreshReset();
        });
    }

    // ---- 980 ----
    static final String FLUTTER_LABEL = "Fix clicks in Flutter apps";
    static final String FLUTTER_HELP = "Some apps built with Flutter ignore Trackpad taps. Toolkit "
            + "catches the tap and sends it again as a normal click. Other apps are unchanged.";
    private final Switch flutter;

    // ---- 971 ----
    static final String WHEEL_LABEL = "Two fingers scroll like a mouse wheel";
    // Visible labels (shared with Bluetooth Input); the earlier wording stays as search aliases.
    static final String PRECISION_LABEL = "Slow movement precision", PRECISION_ALIAS = "Slow-speed precision",
            EXTRA_LABEL = "Fast swipe acceleration", EXTRA_ALIAS = "Extra acceleration",
            REDUCE_ACCELERATION_LABEL = "Reduce system acceleration", REDUCE_ACCELERATION_ALIAS = "Consistent cursor speed";
    private static final float EXTRA_STEP = .25f;
    private static final int EXTRA_MAX = Math.round(TrackpadPointerFeel.MAX_EXTRA / .25f);
    private final SeekBar extra;
    private final Switch wheel;
    private final TextView extraLabel;

    static String extraText(float value) {
        return EXTRA_LABEL + " · " + TrackpadPointerFeel.extraLabel(value) + (value < .001f ? " (Default)" : "");
    }

    /** Opens the panel in a Toolkit dialog with a Done button. */
    static android.app.AlertDialog show(Context context) {
        InputSettingsDraft draft = new InputSettingsDraft(context, TrackpadSettings.STORE);
        TrackpadSettingsPanel panel = new TrackpadSettingsPanel(draft);
        android.app.AlertDialog dialog = GestureSettingsDialog.show(context, "Trackpad settings", "trackpad-settings-scroll",
                panel, () -> {
                    if (draft.save()) {
                        PrivilegeBridge bridge = PrivilegeBridge.get(context);
                        if (bridge.isConnected()) TrackpadSettings.push(context, bridge);
                    }
                });
        panel.reset.setVisibility(GONE);
        panel.footerReset = dialog.getButton(android.content.DialogInterface.BUTTON_NEUTRAL);
        panel.footerReset.setContentDescription("Reset Trackpad defaults");
        panel.footerReset.setOnClickListener(view -> panel.reset.performClick());
        panel.refreshReset();
        return dialog;
    }

    private void save() {
        Context context = getContext();
        TrackpadSettings.save(context, .5f + speed.getProgress() * .25f,
                smooth.isChecked(), hold.isChecked(), assist.getProgress(), pacing.setting(),
                compensation.isChecked());
        TrackpadSettings.saveFeel(context, extra.getProgress() * EXTRA_STEP, wheel.isChecked());
        TrackpadSettings.saveFlutterClickFix(context, flutter.isChecked());
        if (context instanceof InputSettingsDraft) return;
        PrivilegeBridge bridge = PrivilegeBridge.get(context);
        if (bridge.isConnected()) TrackpadSettings.push(context, bridge);
    }

    private void refreshLabels() {
        float value = .5f + speed.getProgress() * .25f;
        String label = String.format(Locale.getDefault(), "Cursor speed · %.2f×%s", value,
                value == 2f ? " (Default)" : "");
        speedLabel.setText(label); speed.setContentDescription(label);
        String assistText = "Slow-drag assist · " + TrackpadSlowDragAssist.label(assist.getProgress());
        assistLabel.setText(assistText); assist.setContentDescription(assistText);
        String extraValue = extraText(extra.getProgress() * EXTRA_STEP);
        extraLabel.setText(extraValue); extra.setContentDescription(extraValue);
        boolean enabled = hold.isChecked();
        assist.setEnabled(enabled);
        assistLabel.setAlpha(enabled ? 1f : .55f);
        assistHelp.setAlpha(enabled ? 1f : .55f);
    }

    /** Enabled only while something differs from the defaults Reset restores. */
    private void refreshReset() {
        reset.setEnabled(speed.getProgress() != 6 || !smooth.isChecked() || !hold.isChecked()
                || compensation.isChecked() || pacing.setting() != TrackpadPointerPacing.OFF
                || assist.getProgress() != TrackpadSlowDragAssist.STANDARD
                || extra.getProgress() != 0 || wheel.isChecked()
                || flutter.isChecked() != TrackpadSettings.DEFAULT_FLUTTER_CLICKS);
        if (footerReset != null) footerReset.setEnabled(reset.isEnabled());
    }
    private SeekBar.OnSeekBarChangeListener listener() {
        return new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int value, boolean user) {
                refreshLabels(); refreshReset();
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) { save(); }
        };
    }

    private SeekBar slider(int max, int progress) {
        SeekBar bar = new SeekBar(getContext());
        bar.setMax(max);
        bar.setProgress(progress);
        bar.setProgressTintList(ColorStateList.valueOf(PodUi.BLUE));
        bar.setThumbTintList(ColorStateList.valueOf(PodUi.BLUE));
        PodUi.hoverSelf(bar);  // Hover
        return bar;
    }

    private Switch switchRow(String label, boolean checked) {
        Switch control = new Switch(getContext());
        control.setText(label);
        PodUi.styleSwitch(control);
        control.setMinHeight(dp(48));
        control.setPadding(dp(10), 0, dp(10), 0);
        control.setBackground(rowBackground());
        control.setDefaultFocusHighlightEnabled(false);
        control.setChecked(checked);
        return control;
    }

    /** Invisible at rest; blue focus and press, neutral hover (as on the Settings rows). */
    private StateListDrawable rowBackground() {
        Context context = getContext();
        return GlassSurface.optionRow(context, 12, false);  // See-through, the shared blue
    }

    private TextView body(String text) {
        TextView view = PodUi.text(getContext(), text, 13f, PodUi.SECONDARY);
        view.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        view.setLineSpacing(0, 1.12f);
        return view;
    }

    private LayoutParams rowParams(int top) {
        LayoutParams params = lp(-1, -2, top);
        params.setMarginStart(-dp(10));
        params.setMarginEnd(-dp(10));
        return params;
    }

    private LayoutParams lp(int width, int height, int top) {
        LayoutParams params = new LayoutParams(
                width == -1 ? ViewGroup.LayoutParams.MATCH_PARENT
                        : width == -2 ? ViewGroup.LayoutParams.WRAP_CONTENT : dp(width),
                height == -1 ? ViewGroup.LayoutParams.MATCH_PARENT
                        : height == -2 ? ViewGroup.LayoutParams.WRAP_CONTENT : dp(height));
        params.topMargin = dp(top);
        return params;
    }

    private int dp(float value) { return PodUi.dp(getContext(), value); }
}
