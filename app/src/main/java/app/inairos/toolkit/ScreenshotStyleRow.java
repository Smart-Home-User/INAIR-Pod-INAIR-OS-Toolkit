package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Typeface;
import android.text.TextPaint;
import android.view.ViewGroup;
import android.widget.TextView;

/**
 * "Screenshot style" and its dropdown. The dropdown (and so its menu) is always sized to its
 * longest option. Both sit on one line unless the card is too narrow, then they stack. The
 * styles are explained in the card's help, not here. Grayed out while screenshots are off.
 * Shared by the Button remapping and Widget Deck screenshot cards.
 */
final class ScreenshotStyleRow extends ViewGroup {
    enum Mode { STACKED, ROW }
    /** Same height as the Button remapping Reset buttons and switch rows, in every layout. */
    static final int HEIGHT_DP = 36;
    private static final int GAP_DP = 12, LINE_GAP_DP = 6;
    private final TextView label;
    private final PodUi.Selector selector;
    private Mode mode = Mode.STACKED;

    ScreenshotStyleRow(Context context, String tag, TextView label) {
        super(context);
        this.label = label;
        setTag(tag + "-row");
        selector = new PodUi.Selector(context, PodWidgetSetupLayout.CAPTURE_TITLE, null);
        selector.setOpenAction(() -> CaptureStylesDialog.show(context, false, this::refresh));
        selector.setTag(tag);
        selector.setOptions(WidgetScreenshotSettings.STYLE_LABELS);
        selector.setTriggerHeight(HEIGHT_DP);
        addView(label, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
        addView(selector, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        refresh();
    }

    /** Shows the saved style and on/off state, e.g. after the switch or the other page changed them. */
    void refresh() {
        selector.setSelectedIndex(WidgetScreenshotSettings.style(getContext()));
        label.setTextColor(PodUi.TEXT);
    }

    PodUi.Selector selector() { return selector; }
    Mode mode() { return mode; }

    /** Wide enough for the longest option, like the trigger's own text and padding. */
    int fittedSelectorWidth() {
        TextPaint paint = new TextPaint(TextPaint.ANTI_ALIAS_FLAG);
        paint.setTextSize(14f * PodUi.scale(getContext()));
        paint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        float widest = 0;
        for (String option : WidgetScreenshotSettings.STYLE_LABELS) widest = Math.max(widest, paint.measureText(option));
        return (int) Math.ceil(widest) + dp(16 + 40 + 8);
    }

    private int dp(int value) { return PodUi.dp(getContext(), value); }

    private static int exactly(int size) { return MeasureSpec.makeMeasureSpec(Math.max(0, size), MeasureSpec.EXACTLY); }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int unspecified = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
        label.measure(unspecified, unspecified);
        int labelWidth = label.getMeasuredWidth(), gap = dp(GAP_DP), lineGap = dp(LINE_GAP_DP);
        boolean bounded = MeasureSpec.getMode(widthSpec) != MeasureSpec.UNSPECIFIED;
        int width = Math.max(0, MeasureSpec.getSize(widthSpec) - getPaddingLeft() - getPaddingRight());
        int fitted = fittedSelectorWidth();
        mode = !bounded || width >= labelWidth + gap + fitted ? Mode.ROW : Mode.STACKED;
        int height;
        if (mode == Mode.ROW) {
            selector.measure(exactly(fitted), unspecified);
            height = Math.max(label.getMeasuredHeight(), selector.getMeasuredHeight());
        } else {
            // Only a card narrower than the dropdown itself shrinks it.
            label.measure(exactly(width), unspecified);
            selector.measure(exactly(Math.min(fitted, width)), unspecified);
            height = label.getMeasuredHeight() + lineGap + selector.getMeasuredHeight();
        }
        int measuredWidth = bounded ? MeasureSpec.getSize(widthSpec)
                : labelWidth + gap + fitted + getPaddingLeft() + getPaddingRight();
        setMeasuredDimension(measuredWidth, resolveSize(height + getPaddingTop() + getPaddingBottom(), heightSpec));
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int left = getPaddingLeft(), top = getPaddingTop();
        if (mode == Mode.ROW) {
            int line = Math.max(label.getMeasuredHeight(), selector.getMeasuredHeight());
            int x = place(label, left, top, line);
            place(selector, x + dp(GAP_DP), top, line);
        } else {
            place(label, left, top, label.getMeasuredHeight());
            place(selector, left, top + label.getMeasuredHeight() + dp(LINE_GAP_DP), selector.getMeasuredHeight());
        }
    }

    /** Lays the child out vertically centred in a line of the given height; returns its right edge. */
    private static int place(android.view.View child, int x, int top, int line) {
        int y = top + (line - child.getMeasuredHeight()) / 2;
        child.layout(x, y, x + child.getMeasuredWidth(), y + child.getMeasuredHeight());
        return x + child.getMeasuredWidth();
    }
}
