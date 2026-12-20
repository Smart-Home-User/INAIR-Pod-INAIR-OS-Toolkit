package app.inairos.toolkit;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Two-way mode selector for the external-display shortcut assignments. Pure presentation:
 * it shows the selected mode and reports taps; the caller decides what each mode renders.
 * Selection is shown by a check mark, a heavier label and a blue outline, never by colour
 * alone. {@link #setSelectedMode} updates the view without firing the listener.
 */
final class ExternalModeTabs extends LinearLayout {
    static final int MODE_MULTI = 0;
    static final int MODE_SINGLE = 1;

    interface Listener { void onModeSelected(int mode); }

    private static final int SELECTED_FILL = Color.rgb(30, 52, 88);
    private static final int CHECK = Color.rgb(120, 170, 255);
    private static final int DISABLED_TEXT = Color.rgb(119, 123, 132);

    final TextView caption;
    private final Tab single;
    private final Tab multi;
    private final Listener listener;
    private int selected;

    ExternalModeTabs(Context context, int selectedMode, Listener listener) {
        this(context, selectedMode, listener, "Changes affect only the selected mode.");
    }

    /** Same tabs with caller-supplied helper text shown under them. */
    ExternalModeTabs(Context context, int selectedMode, Listener listener, String helperText) {
        super(context);
        this.listener = listener;
        setOrientation(VERTICAL);

        LinearLayout row = new LinearLayout(context);
        row.setOrientation(HORIZONTAL);
        row.setBaselineAligned(false);
        row.setGravity(Gravity.CENTER_VERTICAL);
        single = new Tab(context, "Single-window", MODE_SINGLE);
        multi = new Tab(context, "Multi-window", MODE_MULTI);
        row.addView(single, new LinearLayout.LayoutParams(0, -1, 1f));
        // A real gap keeps the two outlines from touching at narrow widths.
        LinearLayout.LayoutParams multiParams = new LinearLayout.LayoutParams(0, -1, 1f);
        multiParams.setMarginStart(PodUi.dp(context, 8));
        row.addView(multi, multiParams);
        addView(row, new LinearLayout.LayoutParams(-1, -2));

        TextView helper = caption = PodUi.readingText(context,
                helperText == null ? "" : helperText, 12f, PodUi.SECONDARY);
        helper.setMinHeight(PodUi.dp(context, 20));
        // A short caption for the two tabs, centered under them.
        helper.setGravity(Gravity.CENTER_HORIZONTAL);
        helper.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        helper.setTag("external-mode-tabs-caption");
        LinearLayout.LayoutParams helperParams = new LinearLayout.LayoutParams(-1, -2);
        helperParams.topMargin = PodUi.dp(context, 6);
        addView(helper, helperParams);

        selected = normalize(selectedMode);
        bind();
    }

    /** Updates the shown mode (0 multi, 1 single). Never fires the listener. */
    void setSelectedMode(int mode) {
        selected = normalize(mode);
        bind();
    }

    int selectedMode() { return selected; }

    @Override public void setEnabled(boolean enabled) {
        super.setEnabled(enabled);
        if (single == null || multi == null) return;
        single.setEnabled(enabled);
        multi.setEnabled(enabled);
    }

    private static int normalize(int mode) {
        return mode == MODE_SINGLE ? MODE_SINGLE : MODE_MULTI;
    }

    private void choose(int mode) {
        if (mode == selected) return;
        selected = mode;
        bind();
        if (listener != null) listener.onModeSelected(mode);
    }

    private void bind() {
        for (Tab tab : new Tab[] {single, multi}) {
            boolean active = tab.mode == selected;
            tab.setSelected(active);
            tab.setTypeface(Typeface.create("sans-serif-medium",
                    active ? Typeface.BOLD : Typeface.NORMAL));
            String description = tab.label + (active ? ", selected" : "");
            if (!description.contentEquals(String.valueOf(tab.getContentDescription()))) {
                tab.setContentDescription(description);
            }
        }
    }

    private static GradientDrawable shape(Context context, int fill, int stroke, int strokeDp) {
        return PodUi.roundRect(fill, stroke, 12, context, strokeDp);
    }

    private static StateListDrawable background(Context context) {
        StateListDrawable states = new StateListDrawable();
        int[] disabled = {-android.R.attr.state_enabled};
        states.addState(new int[] {-android.R.attr.state_enabled, android.R.attr.state_selected},
                shape(context, Color.rgb(34, 40, 52), Color.rgb(52, 54, 59), 2));
        states.addState(disabled, shape(context, GlassSurface.DISABLED_FILL, GlassSurface.DISABLED_EDGE, 1));
        states.addState(new int[] {android.R.attr.state_pressed},
                shape(context, Color.rgb(40, 60, 96), PodUi.BLUE, 2));
        // Keyboard focus outlines in cyan so it stays distinct from the blue selected outline.
        states.addState(new int[] {android.R.attr.state_focused, android.R.attr.state_selected},
                shape(context, SELECTED_FILL, PodUi.CYAN, 2));
        states.addState(new int[] {android.R.attr.state_focused},
                shape(context, Color.rgb(54, 58, 66), PodUi.CYAN, 2));
        states.addState(new int[] {android.R.attr.state_hovered, android.R.attr.state_selected},
                shape(context, Color.rgb(36, 62, 106), Color.rgb(140, 180, 250), 2));
        states.addState(new int[] {android.R.attr.state_hovered},
                shape(context, PodUi.HOVER_FILL, PodUi.HOVER_EDGE, 1));  // The shared blue
        states.addState(new int[] {android.R.attr.state_selected},
                shape(context, SELECTED_FILL, PodUi.BLUE, 2));
        states.addState(new int[] {}, shape(context, PodUi.GLASS_CONTROL_FILL, PodUi.GLASS_CONTROL_EDGE, 1));
        return states;
    }

    private final class Tab extends TextView {
        final String label;
        final int mode;
        private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path check = new Path();

        Tab(Context context, String label, int mode) {
            super(context);
            this.label = label;
            this.mode = mode;
            ink.setStyle(Paint.Style.STROKE);
            ink.setStrokeCap(Paint.Cap.ROUND);
            ink.setStrokeJoin(Paint.Join.ROUND);
            // A word boundary keeps narrow windows from splitting "window" mid-word.
            setText(label.replace('-', ' '));
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 14f * PodUi.scale(context));
            setTextColor(new ColorStateList(
                    new int[][] {new int[] {-android.R.attr.state_enabled}, new int[] {}},
                    new int[] {DISABLED_TEXT, PodUi.TEXT}));
            setIncludeFontPadding(false);
            setGravity(Gravity.CENTER);
            setMaxLines(2);
            setMinHeight(PodUi.dp(context, 48));
            // Both tabs reserve the same room on each side, so the check mark never shifts text.
            setPadding(PodUi.dp(context, 24), PodUi.dp(context, 6),
                    PodUi.dp(context, 24), PodUi.dp(context, 6));
            setClickable(true);
            setFocusable(true);
            setDefaultFocusHighlightEnabled(false);
            setBackground(background(context));
            setOnClickListener(view -> choose(this.mode));
            setAccessibilityDelegate(new View.AccessibilityDelegate() {
                @Override public void onInitializeAccessibilityNodeInfo(View host,
                        AccessibilityNodeInfo info) {
                    super.onInitializeAccessibilityNodeInfo(host, info);
                    info.setClassName(android.widget.RadioButton.class.getName());
                    info.setCheckable(true);
                    info.setChecked(host.isSelected());
                }
            });
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            if (!isSelected()) return;
            float s = PodUi.scale(getContext());
            ink.setStrokeWidth(2f * s);
            ink.setColor(isEnabled() ? CHECK : DISABLED_TEXT);
            float left = 10f * s;
            float cy = getHeight() / 2f;
            check.reset();
            check.moveTo(left, cy);
            check.lineTo(left + 4f * s, cy + 4f * s);
            check.lineTo(left + 12f * s, cy - 4f * s);
            canvas.drawPath(check, ink);
        }

        @Override protected void drawableStateChanged() {
            super.drawableStateChanged();
            invalidate();
        }
    }
}
