package app.inairos.toolkit;

import android.content.Context;
import android.content.res.ColorStateList;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import java.util.Locale;

/**
 * Scroll settings: speed and direction for Scroll mode and Reader's up/down scrolling (and the
 * Trackpad's mouse-wheel scrolling). Done applies edited choices and sends them to a connected helper.
 */
final class ScrollSettingsPanel extends LinearLayout {
    static final String TITLE = "Scroll settings", SPEED_LABEL = "Scroll speed", NATURAL_LABEL = "Natural scrolling",
            RESET = "Reset Scroll defaults";
    private static final float STEP = .25f;
    private static final int MAX = Math.round((ScrollSettings.MAX_SPEED - ScrollSettings.MIN_SPEED) / STEP);
    private final SeekBar speed;
    private final Switch natural;
    private final TextView speedLabel;
    private Button reset;
    private final InputSettingsDraft draft;

    ScrollSettingsPanel(Context context) {
        this(new InputSettingsDraft(context, ScrollSettings.STORE));
    }

    private ScrollSettingsPanel(InputSettingsDraft context) {
        super(context);
        draft = context;
        setOrientation(VERTICAL);
        setClipToPadding(false);
        int side = dp(20);
        setPadding(side, dp(4), side, dp(8));
        addView(body("For Scroll and for Reader's up and down scrolling. The Trackpad uses them too when its two fingers "
                + "scroll like a mouse wheel."), lp(-1, -2, 0));
        speedLabel = PodUi.readingText(context, "", 14f, PodUi.TEXT);
        speedLabel.setTag("scroll-speed-label");
        addView(speedLabel, lp(-1, -2, 12));
        speed = new SeekBar(context);
        speed.setMax(MAX);
        speed.setProgress(progressFor(ScrollSettings.speed(context)));
        speed.setProgressTintList(ColorStateList.valueOf(PodUi.BLUE));
        speed.setThumbTintList(ColorStateList.valueOf(PodUi.BLUE));
        speed.setTag("scroll-speed");
        PodUi.hoverSelf(speed);
        addView(speed, lp(-1, 48, 2));
        addView(body("How far the page moves for the same finger movement."), lp(-1, -2, 4));
        natural = new Switch(context);
        natural.setText(NATURAL_LABEL);
        PodUi.styleSwitch(natural);
        natural.setMinHeight(dp(48));
        natural.setPadding(dp(10), 0, dp(10), 0);
        natural.setBackground(GlassSurface.optionRow(context, 12, false));
        natural.setDefaultFocusHighlightEnabled(false);
        natural.setChecked(ScrollSettings.natural(context));
        natural.setTag("scroll-natural");
        LayoutParams row = lp(-1, -2, 12);
        row.setMarginStart(-dp(10));
        row.setMarginEnd(-dp(10));
        addView(natural, row);
        addView(body("On (default): the page follows your finger, like a touch screen. Off: moving down scrolls down, "
                + "like a mouse wheel."), lp(-1, -2, 4));
        refresh();
        speed.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int value, boolean user) {
                ScrollSettings.setSpeed(draft, valueFor(value));
                refresh();
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
        });
        natural.setOnCheckedChangeListener((view, checked) -> {
            ScrollSettings.setNatural(draft, checked);
            refresh();
        });
    }

    private void resetDraft() {
        speed.setProgress(progressFor(ScrollSettings.DEFAULT_SPEED));
        natural.setChecked(ScrollSettings.DEFAULT_NATURAL);
        ScrollSettings.setSpeed(draft, ScrollSettings.DEFAULT_SPEED);
        ScrollSettings.setNatural(draft, ScrollSettings.DEFAULT_NATURAL);
        refresh();
    }

    static android.app.AlertDialog show(Context context) {
        ScrollSettingsPanel panel = new ScrollSettingsPanel(context);
        var dialog = GestureSettingsDialog.show(context, TITLE, "scroll-settings-scroll", panel, () -> {
            if (panel.draft.save()) {
                PrivilegeBridge bridge = PrivilegeBridge.get(context);
                if (bridge.isConnected()) ScrollSettings.push(context, bridge);
            }
        });
        panel.reset = dialog.getButton(android.content.DialogInterface.BUTTON_NEUTRAL);
        panel.reset.setContentDescription(RESET);
        panel.reset.setTag("scroll-reset");
        panel.reset.setOnClickListener(view -> panel.resetDraft());
        panel.refresh();
        return dialog;
    }

    static int progressFor(float value) {
        return Math.round((ScrollSettings.normalizeSpeed(value) - ScrollSettings.MIN_SPEED) / STEP);
    }

    static float valueFor(int progress) { return ScrollSettings.MIN_SPEED + Math.max(0, Math.min(MAX, progress)) * STEP; }

    static String speedText(float value) {
        return String.format(Locale.getDefault(), "%s · %.2f×%s", SPEED_LABEL, value,
                Math.abs(value - ScrollSettings.DEFAULT_SPEED) < .001f ? " (Default)" : "");
    }

    private void refresh() {
        String label = speedText(valueFor(speed.getProgress()));
        speedLabel.setText(label);
        speed.setContentDescription(label);
        if (reset != null) reset.setEnabled(!ScrollSettings.isDefault(draft));
    }

    private TextView body(String text) {
        TextView view = PodUi.text(getContext(), text, 13f, PodUi.SECONDARY);
        view.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        view.setLineSpacing(0, 1.12f);
        return view;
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
