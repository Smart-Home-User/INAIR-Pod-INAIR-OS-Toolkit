package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Draw settings, from the gear on the Draw gestures page. "Gesture detection" holds Strictness as three radio stops across, names centred below; "On the external display"
 * chooses when the card after a drawing shows (radio rows with a short line each). Both apply to every drawn gesture
 * and are saved at once (no Save button).
 */
public final class DrawSettingsActivity extends ToolkitActivity {
    /** The strictness levels, loosest first (stops across, the card's line explains them). Very strict last. */
    static final int[] STRICTNESS = {DrawGestureMatcher.LOOSE, DrawGestureMatcher.NORMAL, DrawGestureMatcher.STRICT,
            DrawGestureMatcher.VERY_STRICT};
    static final int[] RESULT = {DrawGestureStore.RESULT_ALWAYS, DrawGestureStore.RESULT_RUNS, DrawGestureStore.RESULT_OFF};
    static final String[] RESULT_TITLES = {"Always", "Only when a gesture runs", "Off"};
    static final String[] RESULT_LINES = {
            "A card shows what ran, or why nothing did.",
            "No card when a drawing doesn't match or can't run.",
            "No card. Your gestures still run."};

    private RadioStops strictnessStops;
    private final RadioOptionRow[] resultRows = new RadioOptionRow[RESULT.length];
    private android.widget.Switch livePreview, liveHint;
    /** Back to Normal and Always; the gestures stay. */
    private Button reset;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        int inset = PodUi.windowClass(this) == PodUi.WindowClass.PORTRAIT ? 16 : 24;
        LinearLayout root = column(this);
        root.setBackground(PodUi.pageBackground(this));
        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setBackgroundColor(PodUi.SURFACE_RAISED);
        header.setPadding(dp(inset), dp(12), dp(inset), dp(10));
        Button back = PodUi.backButton(this);
        back.setOnClickListener(v -> onBackPressed());
        header.addView(back, PodUi.backLayout(this));
        TextView title = PodUi.readingText(this, "Draw settings", 21, PodUi.TEXT);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        title.setMaxLines(1);
        header.addView(title, new LinearLayout.LayoutParams(0, dp(46), 1));
        root.addView(PodUi.pageHeader(this, header, back, title, "For all your drawn gestures"),
                new LinearLayout.LayoutParams(-1, -2));
        // The Clear top bar draws its own line once the page scrolls.
        PodUi.addFixedSectionGap(root);

        ToolkitScrollView scroll = new ToolkitScrollView(this);
        scroll.setPalette(PodUi.BG, PodUi.BORDER, PodUi.BLUE);
        scroll.setAdaptiveRailGutter(true);
        scroll.setVerticalScrollBarEnabled(true);
        scroll.setScrollbarFadingEnabled(false);
        LinearLayout content = column(this);
        content.setPadding(dp(inset), 0, dp(inset), dp(24));
        LinearLayout cards = column(this);

        // Strictness as stops across (the card's line says what it is, so no line per level; Four).
        LinearLayout detection = card("Gesture detection",
                "Strictness: how closely a drawing must match its recording. Looser accepts rougher drawings but can mix "
                        + "up look-alike shapes.");
        detection.setTag("draw-settings-detection");
        String[] names = new String[STRICTNESS.length];
        int defaultIndex = 0, chosen = 0, strictness = DrawGestureStore.strictness(this);
        for (int i = 0; i < STRICTNESS.length; i++) {
            names[i] = DrawGestureMatcher.strictnessName(STRICTNESS[i]);
            if (STRICTNESS[i] == DrawGestureStore.DEFAULT_STRICTNESS) defaultIndex = i;
            if (STRICTNESS[i] == strictness) chosen = i;
        }
        strictnessStops = new RadioStops(this, names, defaultIndex, index -> {
            DrawGestureStore.setStrictness(this, STRICTNESS[index]);
            DrawModeController.pushHintChoice(this, PrivilegeBridge.get(this));
            updateReset();
        });
        strictnessStops.setTag("draw-strictness");
        for (int i = 0; i < STRICTNESS.length; i++)
            strictnessStops.stop(i).setTag("draw-strictness-"
                    + names[i].toLowerCase(java.util.Locale.ROOT).replace(' ', '-'));  // "very-strict"
        strictnessStops.setChecked(chosen);
        LinearLayout.LayoutParams stopsParams = new LinearLayout.LayoutParams(-1, -2);
        stopsParams.topMargin = dp(12);
        detection.addView(strictnessStops, stopsParams);
        cards.addView(detection);

        LinearLayout glasses = card("On the external display", "With live preview on, pause at the end of a drawing to see the action. Lift to run it.");
        glasses.setTag("draw-settings-glasses");
        // While drawing: a switch on its own bordered strip, apart from the after-lift radio rows below.
        glasses.addView(subgroup("While drawing"), subgroupParams(12));
        livePreview = drawingSwitch(R.string.draw_live_preview_label, "draw-settings-live-preview");
        livePreview.setChecked(DrawGestureStore.livePreview(this));
        livePreview.setOnCheckedChangeListener((button, enabled) -> {
            if (DrawGestureStore.livePreview(this) != enabled) {
                DrawGestureStore.setLivePreview(this, enabled);
                DrawModeController.pushHintChoice(this, PrivilegeBridge.get(this));
                DrawModeController.pushPreviewChoice(this, PrivilegeBridge.get(this));
            }
            updateReset();
        });
        glasses.addView(livePreview, rowParams(6));
        liveHint = drawingSwitch(R.string.draw_live_hint_label, "draw-settings-live-hint");
        liveHint.setChecked(DrawGestureStore.liveHint(this));
        liveHint.setOnCheckedChangeListener((button, enabled) -> {
            if (DrawGestureStore.liveHint(this) != enabled) {
                DrawGestureStore.setLiveHint(this, enabled);
                DrawModeController.pushHintChoice(this, PrivilegeBridge.get(this));
            }
            updateReset();
        });
        glasses.addView(liveHint, rowParams(4));
        glasses.addView(subgroup("After you lift"), subgroupParams(14));
        int result = DrawGestureStore.resultCard(this);
        for (int i = 0; i < RESULT.length; i++) {
            final int choice = RESULT[i];
            RadioOptionRow row = new RadioOptionRow(this, RESULT_TITLES[i], RESULT_LINES[i],
                    choice == DrawGestureStore.RESULT_ALWAYS);
            row.setTag("draw-result-" + i);
            row.setChecked(choice == result);
            row.setOnClickListener(v -> {
                v.performHapticFeedback(android.view.HapticFeedbackConstants.CONTEXT_CLICK);
                DrawGestureStore.setResultCard(this, choice);
                check(resultRows, RESULT, choice);
                updateReset();
            });
            resultRows[i] = row;
            glasses.addView(row, rowParams(i == 0 ? 6 : 4));
        }
        cards.addView(glasses);

        content.addView(new SettingsCardsLayout(this, cards), new LinearLayout.LayoutParams(-1, -2));
        // The same Reset settings button as Gesture settings; saved at once, like the rest.
        reset = PodUi.button(this, "Reset settings", false);
        reset.setTag("draw-settings-reset");
        reset.setContentDescription("Reset Draw settings");
        reset.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 14f * PodUi.scale(this));
        reset.setBackground(PodUi.interactiveRect(android.graphics.Color.TRANSPARENT, PodUi.BORDER, 12, this));
        reset.setMinimumWidth(dp(120));
        reset.setOnClickListener(v -> {
            DrawGestureStore.resetSettings(this);
            for (int i = 0; i < STRICTNESS.length; i++)
                if (STRICTNESS[i] == DrawGestureStore.DEFAULT_STRICTNESS) strictnessStops.setChecked(i);
            check(resultRows, RESULT, DrawGestureStore.RESULT_ALWAYS);
            livePreview.setChecked(true);
            liveHint.setChecked(false);
            DrawModeController.pushPreviewChoice(this, PrivilegeBridge.get(this));
            DrawModeController.pushHintChoice(this, PrivilegeBridge.get(this));
            updateReset();
        });
        LinearLayout.LayoutParams resetParams = new LinearLayout.LayoutParams(-2, dp(48));
        resetParams.topMargin = dp(16);
        resetParams.gravity = Gravity.CENTER_HORIZONTAL;  // Centred under the cards
        content.addView(reset, resetParams);
        updateReset();
        scroll.addView(content, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER_HORIZONTAL));
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
        PodUi.immersive(root);
    }

    private void updateReset() { if (reset != null) reset.setEnabled(DrawGestureStore.settingsChanged(this)); }

    private android.widget.Switch drawingSwitch(int label, String tag) {
        android.widget.Switch control = new android.widget.Switch(this);
        control.setText(label);
        control.setTag(tag);
        PodUi.styleSwitch(control);
        control.setMinHeight(dp(48));
        control.setPadding(dp(12), dp(6), dp(12), dp(6));
        control.setBackground(PodUi.interactiveRect(PodUi.CONTROL_FILL, PodUi.CONTROL_BORDER, 12, this));
        return control;
    }

    private static void check(RadioOptionRow[] rows, int[] values, int chosen) {
        for (int i = 0; i < rows.length; i++) rows[i].setChecked(values[i] == chosen);
    }

    /** A card with its bold title and one short grey line under it. */
    private LinearLayout card(String title, String line) {
        LinearLayout card = column(this);
        card.setPadding(dp(16), dp(14), dp(16), dp(12));
        card.setClipToPadding(false);  // the rows' highlight reaches into the padding (rowParams)
        card.setBackground(PodUi.pageCard(18, this));
        TextView heading = PodUi.readingText(this, title, 15, PodUi.TEXT);
        heading.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        androidx.core.view.ViewCompat.setAccessibilityHeading(heading, true);
        card.addView(heading);
        TextView note = PodUi.readingText(this, line, 13, PodUi.SECONDARY);
        LinearLayout.LayoutParams noteParams = new LinearLayout.LayoutParams(-1, -2);
        noteParams.topMargin = dp(2);
        card.addView(note, noteParams);
        return card;
    }

    /** The rows' text lines up with the card's text; their highlight reaches a little past it. */
    private LinearLayout.LayoutParams rowParams(int top) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(top);
        params.setMarginStart(-dp(8));
        params.setMarginEnd(-dp(8));
        return params;
    }

    /** A small grey label that names a group of choices inside a card. */
    private TextView subgroup(String label) {
        TextView view = PodUi.readingText(this, label, 12, PodUi.SECONDARY);
        view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        androidx.core.view.ViewCompat.setAccessibilityHeading(view, true);
        return view;
    }

    private LinearLayout.LayoutParams subgroupParams(int top) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(top);
        return params;
    }

    private static LinearLayout column(Context context) {
        LinearLayout column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        return column;
    }

    private int dp(int value) { return PodUi.dp(this, value); }
}
