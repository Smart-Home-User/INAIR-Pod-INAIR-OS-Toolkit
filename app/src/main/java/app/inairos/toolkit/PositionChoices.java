package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Visual header of the expandable "Set window position" row, in the action picker's style.
 * Presentation only: the owner supplies the background, the click handler, the expansion and
 * selection logic and the accessibility state. {@link #panel} lays out the three provided
 * option rows as one inline expansion, separate from the header.
 */
final class PositionChoices extends LinearLayout {
    static final String TITLE = "Set window position";
    static final String HINT = "Applies to the focused app window";
    private static final int TEXT = Color.rgb(220, 225, 233);
    private final TextView title;
    private final TextView detail;
    private final Chevron chevron;

    public PositionChoices(Context context) { this(context, false); }

    PositionChoices(Context context, boolean grid) {
        super(context);
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setMinimumHeight(PodUi.dp(context, 48));
        int start = PodUi.dp(context, grid ? 12 : 10), end = PodUi.dp(context, 10);
        int vertical = PodUi.dp(context, grid ? 8 : 9);
        setPaddingRelative(start, vertical, end, vertical);
        setClickable(true);
        setFocusable(true);
        setDefaultFocusHighlightEnabled(false);
        setTag("shortcut-menu-position-header");

        LinearLayout text = new LinearLayout(context);
        text.setOrientation(VERTICAL);
        text.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        title = PodUi.readingText(context, TITLE, 15f, TEXT);
        title.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        title.setBreakStrategy(android.graphics.text.LineBreaker.BREAK_STRATEGY_SIMPLE);
        title.setLineSpacing(PodUi.dp(context, 2), 1f);
        title.setMaxLines(Integer.MAX_VALUE);
        title.setEllipsize(null);
        text.addView(title, new LayoutParams(-1, -2));
        detail = PodUi.readingText(context, HINT, 12f, PodUi.SECONDARY);
        detail.setMaxLines(Integer.MAX_VALUE);
        detail.setEllipsize(null);
        detail.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        detail.setTag("shortcut-menu-position-detail");
        LayoutParams detailParams = new LayoutParams(-1, -2);
        detailParams.topMargin = PodUi.dp(context, 2);
        text.addView(detail, detailParams);
        addView(text, new LayoutParams(0, -2, 1f));

        chevron = new Chevron(context);
        LayoutParams chevronParams = new LayoutParams(PodUi.dp(context, 12), PodUi.dp(context, 12));
        chevronParams.setMarginStart(PodUi.dp(context, 10));
        addView(chevron, chevronParams);
        bind(null, false);
    }

    /** position is null (nothing chosen) or the exact selected name. */
    void bind(String position, boolean expanded) {
        boolean chosen = position != null && !position.trim().isEmpty();
        boolean summary = chosen && !expanded;
        detail.setText(summary ? position : HINT);
        detail.setTextColor(summary ? PodUi.ACTIVE : PodUi.SECONDARY);
        title.setTextColor(chosen || expanded ? PodUi.TEXT : TEXT);
        title.setTypeface(Typeface.create(chosen || expanded ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
        setSelected(chosen);
        setContentDescription(TITLE + ", " + (chosen ? position + ", " : "") + HINT + (expanded ? ", hide positions" : ", show positions"));
        chevron.setExpanded(expanded);
    }

    /** Always one list, with the same targets in portrait and landscape. */
    static LinearLayout panel(Context context, View[] options) {
        LinearLayout list = new LinearLayout(context);
        list.setTag("shortcut-menu-position-panel");
        list.setOrientation(VERTICAL);
        int inset = PodUi.dp(context, 6);
        list.setPadding(inset, 0, inset, inset);
        android.graphics.drawable.GradientDrawable line = new android.graphics.drawable.GradientDrawable();
        line.setColor(Color.rgb(57, 63, 73));
        line.setSize(-1, PodUi.dp(context, 1));
        list.setDividerDrawable(line);
        list.setDividerPadding(PodUi.dp(context, 12));
        list.setShowDividers(SHOW_DIVIDER_BEGINNING | SHOW_DIVIDER_MIDDLE);
        for (View option : options) {
            int side = PodUi.dp(context, 12);
            int vertical = PodUi.dp(context, 6);
            option.setPaddingRelative(side, vertical, side, vertical);
            list.addView(option, new LayoutParams(-1, -2));
        }
        return list;
    }

    /** Small chevron: points toward the end when closed and down when open; mirrors in RTL. */
    private static final class Chevron extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private boolean expanded;

        Chevron(Context context) {
            super(context);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
        }

        void setExpanded(boolean value) {
            if (value == expanded) return;
            expanded = value;
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight();
            paint.setStrokeWidth(Math.max(2f, w / 7f));
            paint.setColor(expanded ? PodUi.ACTIVE : PodUi.SECONDARY);
            path.reset();
            if (expanded) {
                path.moveTo(w * .22f, h * .38f);
                path.lineTo(w * .50f, h * .66f);
                path.lineTo(w * .78f, h * .38f);
            } else {
                boolean rtl = getLayoutDirection() == LAYOUT_DIRECTION_RTL;
                float near = rtl ? .66f : .34f, far = rtl ? .34f : .66f;
                path.moveTo(w * near, h * .22f);
                path.lineTo(w * far, h * .50f);
                path.lineTo(w * near, h * .78f);
            }
            canvas.drawPath(path, paint);
        }
    }
}
