package app.inairos.toolkit;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Display;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Isolated view measurements: no activities, input injection or density-setting writes. */
public final class MappingCardsInstrumentation extends android.app.Instrumentation {
    private static final String LONG_ACTION = "Long-press Home\n"
            + "Window / Display Controls with a much longer customized application name\n"
            + "Also assigned to Center + Home and another customized shortcut";

    @Override public void onCreate(android.os.Bundle args) { super.onCreate(args); start(); }

    @Override public void onStart() {
        android.os.Bundle result = new android.os.Bundle();
        Throwable[] failure = new Throwable[1];
        runOnMainSync(() -> {
            try {
                checkExplicitLayouts(getTargetContext());
                for (float uiScale : new float[] {1f, 1.5f, 2f}) {
                    for (float density : new float[] {1f, 1.5f, 2f}) {
                        Context context = measurementContext(getTargetContext(), uiScale, density);
                        check(Math.abs(PodUi.scale(context) - uiScale) < .001f,
                                "Fixture must use requested app visual scale " + uiScale
                                        + ", actual " + PodUi.scale(context));
                        checkAdaptiveLayouts(context);
                        checkScrollGutter(context);
                    }
                }
            } catch (Throwable problem) { failure[0] = problem; }
        });
        result.putString("result", failure[0] == null
                ? "PASS: explicit/stacked row matching, adaptive widen/shrink/reflow, rail gutter, RTL, and independent UI scales/densities 1/1.5/2"
                : "FAIL: " + failure[0]);
        finish(failure[0] == null ? -1 : 0, result);
    }

    private static void checkExplicitLayouts(Context context) {
        for (int width : new int[] {540, 960, 1440}) {
            boolean stacked = width == 540;
            Fixture fixture = new Fixture(context, false, stacked);
            measure(fixture.cards, width);
            check(fixture.cards.getOrientation() == (stacked ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL),
                    "Default mode must preserve explicit orientation");
            fixture.checkEqual();
            fixture.checkShrink(width);
        }
    }

    private static void checkAdaptiveLayouts(Context context) {
        Fixture fixture = new Fixture(context, true, true);
        int padding = fixture.cards.getPaddingLeft() + fixture.cards.getPaddingRight();
        int breakpoint = PodUi.dp(context, 720) + padding;
        // One pixel below the boundary also proves that content padding is excluded.
        for (int width : new int[] {
                PodUi.dp(context, 540) + padding,
                PodUi.dp(context, 960) + padding,
                breakpoint - 1, breakpoint,
                PodUi.dp(context, 1200) + padding,
                PodUi.dp(context, 600) + padding}) {
            measure(fixture.cards, width);
            fixture.checkAdaptive(width >= breakpoint);
        }
        fixture.checkShrink(PodUi.dp(context, 600) + padding);
        fixture.longRow().setText(LONG_ACTION);
        fixture.checkShrink(PodUi.dp(context, 960) + padding);

        fixture.cards.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        measure(fixture.cards, breakpoint);
        fixture.checkAdaptive(true);
        measure(fixture.cards, breakpoint - 1);
        fixture.checkAdaptive(false);

        fixture.cards.setAdaptiveColumns(false);
        measure(fixture.cards, PodUi.dp(context, 1200) + padding);
        check(fixture.cards.getOrientation() == LinearLayout.VERTICAL,
                "Disabling adaptive mode preserves the explicit layout");
        fixture.checkEqual();
    }

    private static void checkScrollGutter(Context context) {
        Fixture fixture = new Fixture(context, true, true);
        ToolkitScrollView scroll = new ToolkitScrollView(context);
        scroll.addView(fixture.cards, new android.widget.ScrollView.LayoutParams(-1, -2));
        int reserved = scroll.getPaddingLeft() + scroll.getPaddingRight()
                + fixture.cards.getPaddingLeft() + fixture.cards.getPaddingRight();
        int breakpoint = PodUi.dp(context, 720) + reserved;
        for (int width : new int[] {breakpoint - 1, breakpoint, breakpoint - 1}) {
            scroll.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(PodUi.dp(context, 320), View.MeasureSpec.EXACTLY));
            scroll.layout(0, 0, scroll.getMeasuredWidth(), scroll.getMeasuredHeight());
            fixture.checkAdaptive(width >= breakpoint);
            check(fixture.cards.getRight() <= scroll.getWidth() - scroll.getPaddingRight(),
                    "Cards must not occupy the reserved scroll rail");
        }
    }

    private static final class Fixture {
        final MatchedMappingCards cards;
        final LinearLayout[] columns = new LinearLayout[2];

        Fixture(Context context, boolean adaptive, boolean stacked) {
            cards = new MatchedMappingCards(context);
            cards.setOrientation(stacked ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
            cards.setAdaptiveColumns(adaptive);
            cards.setPadding(PodUi.dp(context, 7), 0,
                    PodUi.dp(context, 19), PodUi.dp(context, 5));
            for (int col = 0; col < 2; col++) {
                columns[col] = new LinearLayout(context);
                columns[col].setOrientation(LinearLayout.VERTICAL);
                columns[col].setPadding(PodUi.dp(context, 16), PodUi.dp(context, 14),
                        PodUi.dp(context, 16), PodUi.dp(context, 16));
                for (int row = 0; row < 6; row++) {
                    TextView text = new TextView(context);
                    text.setTextSize(TypedValue.COMPLEX_UNIT_PX, PodUi.dp(context, 20));
                    text.setPadding(PodUi.dp(context, 12), PodUi.dp(context, 10),
                            PodUi.dp(context, 12), PodUi.dp(context, 10));
                    text.setText(col == 0 && row == 2 ? LONG_ACTION : "Short action");
                    columns[col].addView(text, new LinearLayout.LayoutParams(-1, -2));
                }
                cards.addView(columns[col], stacked ? new LinearLayout.LayoutParams(-1, -2)
                        : new LinearLayout.LayoutParams(0, -2, 1f));
            }
        }

        TextView longRow() { return (TextView) columns[0].getChildAt(2); }

        void checkShrink(int width) {
            measure(cards, width);
            checkEqual();
            int oldHeight = longRow().getMeasuredHeight();
            longRow().setText("Short action");
            measure(cards, width);
            checkEqual();
            check(longRow().getMeasuredHeight() < oldHeight,
                    "Rows must shrink after replacing a long selection at width " + width);
        }

        void checkEqual() {
            check(columns[0].getMeasuredHeight() == columns[1].getMeasuredHeight(), "Unequal cards");
            for (int row = 0; row < 6; row++) {
                View left = columns[0].getChildAt(row), right = columns[1].getChildAt(row);
                check(left.getMeasuredHeight() == right.getMeasuredHeight(), "Unequal rows");
                for (View content : new View[] {left, right}) {
                    TextView text = (TextView) content;
                    check(text.getLayout() != null && text.getLayout().getHeight()
                                    <= text.getHeight() - text.getCompoundPaddingTop() - text.getCompoundPaddingBottom(),
                            "Matched row must contain all text lines");
                }
            }
        }

        void checkAdaptive(boolean horizontal) {
            check(cards.getOrientation() == (horizontal ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL),
                    "Measured usable width must control orientation");
            checkEqual();
            int gap = PodUi.dp(cards.getContext(), 12);
            for (int i = 0; i < 2; i++) {
                LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) columns[i].getLayoutParams();
                check(params.width == (horizontal ? 0 : -1) && params.weight == (horizontal ? 1f : 0f),
                        "Reflow must reset widths and weights");
                check(params.topMargin == (!horizontal && i == 1 ? gap : 0),
                        "Reflow must clear stale vertical spacing");
                check(params.getMarginStart() == (horizontal && i == 1 ? gap - gap / 2 : 0)
                                && params.getMarginEnd() == (horizontal && i == 0 ? gap / 2 : 0),
                        "Reflow must clear stale horizontal spacing");
                check(columns[i].getLeft() >= cards.getPaddingLeft()
                                && columns[i].getRight() <= cards.getWidth() - cards.getPaddingRight(),
                        "Card must remain inside available content width");
            }
            check(Math.abs(columns[0].getWidth() - columns[1].getWidth()) <= 1, "Card widths must match");
            if (horizontal) {
                check(columns[0].getTop() == columns[1].getTop(), "Columns must align");
                int measuredGap = cards.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL
                        ? columns[0].getLeft() - columns[1].getRight()
                        : columns[1].getLeft() - columns[0].getRight();
                check(measuredGap == gap, "Horizontal card gap must stay 12 visual units");
            } else {
                check(columns[1].getTop() - columns[0].getBottom() == gap, "Stacked card gap");
            }
        }
    }

    @SuppressWarnings("deprecation")
    private static Context measurementContext(Context base, float scale, float density) {
        // Private Resources simulate display size/density; shared Android resources
        // and system density/font settings are never modified.
        DisplayMetrics metrics = new DisplayMetrics();
        metrics.setTo(base.getResources().getDisplayMetrics());
        metrics.widthPixels = Math.round(960 * scale);
        metrics.heightPixels = Math.round(720 * scale);
        metrics.density = metrics.scaledDensity = density;
        metrics.densityDpi = Math.round(160 * density);
        Configuration configuration = new Configuration(base.getResources().getConfiguration());
        configuration.densityDpi = metrics.densityDpi;
        configuration.fontScale = 1f;
        // Resources may normalize constructor metrics against device settings.
        // This isolated fixture owns its metrics; never update shared resources.
        Resources resources = new Resources(base.getAssets(), metrics, configuration) {
            @Override public DisplayMetrics getDisplayMetrics() { return metrics; }
        };
        return new ContextWrapper(base) {
            @Override public Resources getResources() { return resources; }
            @Override public Display getDisplay() { return null; }
            @Override public Object getSystemService(String name) {
                return Context.WINDOW_SERVICE.equals(name) ? null : super.getSystemService(name);
            }
        };
    }

    private static void measure(View view, int width) {
        // An unattached fixture has no ViewRoot traversal. Matched TextViews
        // hold fixed row heights, so setText alone may not request that traversal.
        // Exercise an actual fresh measurement, as page rebuilds/resizes do.
        view.forceLayout();
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        view.layout(0, 0, view.getMeasuredWidth(), view.getMeasuredHeight());
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
