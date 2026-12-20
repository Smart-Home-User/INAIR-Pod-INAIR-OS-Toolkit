package app.inairos.toolkit;

import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import java.util.ArrayList;
import java.util.List;

/**
 * Removes a nearly-pointless scroll: when a page overflows its viewport by only a small amount,
 * the vertical gaps between stacked items are tightened (never below {@link #MIN_GAP_DP}) until
 * the content fits. Real overflow keeps its original spacing and scrolls as before.
 *
 * <p>Margins are adjusted in place during measurement and restored at the start of every pass,
 * so the result always follows the current content and no layout request is issued.
 */
final class ScrollSlackFit {
    /** Overflow at or below this is absorbed instead of scrolled. */
    static final int MAX_SLACK_DP = 48;
    /** Gaps at or below this are left alone; larger ones shrink no further than this. */
    static final int MIN_GAP_DP = 4;
    private static final float[] STEPS = {0.25f, 0.5f, 0.75f, 1f};

    interface Measure { void run(); }

    private final List<Gap> applied = new ArrayList<>();
    /** A subtree whose height drives other layout decisions (for example a pinnable header). */
    private View excluded;

    void exclude(View view) { excluded = view; }

    private static final class Gap {
        final ViewGroup.MarginLayoutParams params; final int top, bottom;
        int appliedTop, appliedBottom;
        Gap(ViewGroup.MarginLayoutParams params) {
            this.params = params; top = params.topMargin; bottom = params.bottomMargin;
        }
    }

    /**
     * Call from the scroll view's {@code onMeasure}: {@code measure} runs the normal measurement.
     * Returns true when the content was tightened to fit.
     */
    boolean measure(ScrollView scroll, Measure measure) {
        restore();
        measure.run();
        int overflow = overflow(scroll);
        int slack = PodUi.dp(scroll.getContext(), MAX_SLACK_DP);
        if (overflow <= 0 || overflow > slack) return false;
        int floor = PodUi.dp(scroll.getContext(), MIN_GAP_DP);
        List<Gap> gaps = new ArrayList<>();
        collect(scroll.getChildAt(0), floor, excluded, gaps);
        if (gaps.isEmpty()) return false;
        for (float step : STEPS) {
            for (Gap gap : gaps) {
                gap.appliedTop = shrink(gap.top, floor, step);
                gap.appliedBottom = shrink(gap.bottom, floor, step);
                gap.params.topMargin = gap.appliedTop;
                gap.params.bottomMargin = gap.appliedBottom;
            }
            applied.clear(); applied.addAll(gaps);
            measure.run();
            if (overflow(scroll) <= 0) return true;
        }
        restore();
        measure.run();
        return false;
    }

    void restore() {
        for (Gap gap : applied) {
            // Leave margins alone if someone else changed them since this pass tightened them.
            if (gap.params.topMargin == gap.appliedTop) gap.params.topMargin = gap.top;
            if (gap.params.bottomMargin == gap.appliedBottom) gap.params.bottomMargin = gap.bottom;
        }
        applied.clear();
    }

    private static int shrink(int gap, int floor, float step) {
        if (gap <= floor) return gap;
        return Math.round(gap - (gap - floor) * step);
    }

    private static int overflow(ScrollView scroll) {
        if (scroll.getChildCount() == 0) return 0;
        return scroll.getChildAt(0).getMeasuredHeight()
                - (scroll.getMeasuredHeight() - scroll.getPaddingTop() - scroll.getPaddingBottom());
    }

    /** Vertical gaps between items of every vertical stack inside the scrolled content. */
    private static void collect(View view, int floor, View excluded, List<Gap> out) {
        if (!(view instanceof ViewGroup) || view.getVisibility() == View.GONE || view == excluded) return;
        ViewGroup group = (ViewGroup) view;
        boolean vertical = group instanceof LinearLayout
                && ((LinearLayout) group).getOrientation() == LinearLayout.VERTICAL;
        for (int index = 0; index < group.getChildCount(); index++) {
            View child = group.getChildAt(index);
            if (child.getVisibility() == View.GONE) continue;
            if (child == excluded) continue;
            if (vertical && child.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) {
                ViewGroup.MarginLayoutParams params =
                        (ViewGroup.MarginLayoutParams) child.getLayoutParams();
                if (params.topMargin > floor || params.bottomMargin > floor)
                    out.add(new Gap(params));
            }
            // Nested scrolling regions fit themselves; their headers can drive pinning decisions.
            if (!(child instanceof ScrollView) && !(child instanceof PinnedHeaderScroll))
                collect(child, floor, excluded, out);
        }
    }
}
