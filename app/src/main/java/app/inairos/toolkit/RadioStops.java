package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.StateListDrawable;
import android.view.Gravity;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * An ordered single choice across (Draw settings' Strictness: Loose, Normal, Strict): a radio mark on top of
 * each stop with its name centred below, a faint line joining the marks (the levels are a scale), the chosen name in
 * bold white, the others grey, and a small grey "Default" under the default's name. Each stop is a whole column target
 * (64 units or taller) with the Settings rows' hover, press and focus; screen readers hear radio buttons.
 */
@android.annotation.SuppressLint("ViewConstructor")  // made in code with its stops, never from XML
final class RadioStops extends LinearLayout {
    interface Listener { void chosen(int index); }

    private final Stop[] stops;
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int checked = -1;

    RadioStops(Context context, String[] labels, int defaultIndex, Listener listener) {
        this(context, labels, defaultIndex, true, listener);
    }

    RadioStops(Context context, String[] labels, int defaultIndex, boolean tapFeedback, Listener listener) {
        this(context, labels, defaultIndex, tapFeedback, false, listener);
    }

    RadioStops(Context context, String[] labels, int defaultIndex, boolean tapFeedback,
            boolean compact, Listener listener) {
        super(context);
        setOrientation(HORIZONTAL);
        setWillNotDraw(false);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeCap(Paint.Cap.ROUND);
        line.setStrokeWidth(PodUi.dp(context, 2));
        line.setColor(compact ? Color.rgb(60, 65, 72) : PodUi.BORDER);
        stops = new Stop[labels.length];
        for (int i = 0; i < labels.length; i++) {
            final int index = i;
            Stop stop = new Stop(context, labels[i], i == defaultIndex, compact);
            stop.setOnClickListener(v -> {
                if (tapFeedback) v.performHapticFeedback(android.view.HapticFeedbackConstants.CONTEXT_CLICK);
                setChecked(index);
                listener.chosen(index);
            });
            LayoutParams params = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) params.setMarginStart(PodUi.dp(context, 6));
            addView(stop, params);
            stops[i] = stop;
        }
        addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            if (right - left == oldRight - oldLeft) return;
            post(() -> {
                java.util.List<TextView> names = new java.util.ArrayList<>();
                for (Stop stop : stops) names.add(stop.name);
                PodUi.fitOneLine(names, Stop.NAME_SIZE, 2);
            });
        });
    }

    void setChecked(int index) {
        checked = index;
        for (int i = 0; i < stops.length; i++) stops[i].setChecked(i == index);
    }

    int checked() { return checked; }

    Stop stop(int index) { return stops[index]; }

    /** The line between neighbouring marks, stopping a little short of each ring (drawn over the stops' fills). */
    @Override protected void dispatchDraw(Canvas canvas) {
        super.dispatchDraw(canvas);
        float density = getResources().getDisplayMetrics().density;
        float gap = (RadioMark.RADIUS_DP + 6f) * density;
        for (int i = 0; i + 1 < stops.length; i++) {
            float[] a = stops[i].markCentre(), b = stops[i + 1].markCentre();
            float x0 = a[0] + gap, x1 = b[0] - gap;
            if (x1 > x0) canvas.drawLine(x0, a[1], x1, b[1], line);
        }
    }

    /** One stop: the mark over its name (and "Default"). */
    @android.annotation.SuppressLint("ViewConstructor")  // made in code with its name, never from XML
    static final class Stop extends LinearLayout {
        private static final float NAME_SIZE = 14.5f;
        private final RadioMark mark;
        private final TextView name;
        private final String label;
        private final boolean isDefault;
        private final int idleTextColor;

        Stop(Context context, String label, boolean isDefault, boolean compact) {
            super(context);
            this.label = label;
            this.isDefault = isDefault;
            idleTextColor = compact ? Color.rgb(199, 205, 212) : PodUi.SECONDARY;
            setOrientation(VERTICAL);
            setGravity(compact ? Gravity.CENTER : Gravity.CENTER_HORIZONTAL);
            setMinimumHeight(PodUi.dp(context, compact ? 48 : 64));
            int verticalPadding = PodUi.dp(context, compact ? 2 : 10);
            int sidePadding = PodUi.dp(context, compact ? 1 : 6);
            setPadding(sidePadding, verticalPadding, sidePadding, verticalPadding);
            setClickable(true);
            setFocusable(true);
            setDefaultFocusHighlightEnabled(false);
            setBackground(background(context));
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
            mark = new RadioMark(context, compact);
            addView(mark, new LayoutParams(PodUi.dp(context, 24), PodUi.dp(context, 24)));
            name = PodUi.text(context, label, NAME_SIZE, PodUi.SECONDARY);
            name.setMaxLines(1);
            name.setGravity(Gravity.CENTER_HORIZONTAL);
            name.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            // Keep the label centered in the full stop even when the selected typeface changes its width.
            LayoutParams nameParams = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
            nameParams.topMargin = PodUi.dp(context, compact ? 2 : 6);
            addView(name, nameParams);
            if (isDefault) {
                TextView note = PodUi.text(context, "Default", 11.5f, PodUi.SECONDARY);
                note.setGravity(Gravity.CENTER_HORIZONTAL);
                note.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
                addView(note, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
            }
            setChecked(false);
        }

        void setChecked(boolean checked) {
            setSelected(checked);
            mark.setChecked(checked);
            name.setTextColor(checked ? PodUi.TEXT : idleTextColor);
            name.setTypeface(Typeface.DEFAULT, checked ? Typeface.BOLD : Typeface.NORMAL);
            setContentDescription(label + (isDefault ? ", default" : ""));
        }

        /** The mark's centre in the parent's coordinates. */
        float[] markCentre() {
            return new float[]{getLeft() + mark.getLeft() + mark.getWidth() / 2f, getTop() + mark.getTop() + mark.getHeight() / 2f};
        }

        @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(info);
            info.setClassName(android.widget.RadioButton.class.getName());
            info.setCheckable(true);
            info.setChecked(isSelected());
        }

        /** Invisible at rest; blue focus and press, neutral hover (the Settings rows'; the chosen mark is blue). */
        private static StateListDrawable background(Context context) {
            return GlassSurface.optionRow(context, 12, false);  // See-through, the shared blue
        }
    }
}
