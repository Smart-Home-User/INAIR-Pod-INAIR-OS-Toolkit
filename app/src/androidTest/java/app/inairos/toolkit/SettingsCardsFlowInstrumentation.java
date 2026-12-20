package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;

/** Isolated layout-only check; no Toolkit activity, service, or device settings. */
public final class SettingsCardsFlowInstrumentation extends Instrumentation {
    private int checks;

    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        try {
            String qemu = (String) Class.forName("android.os.SystemProperties")
                    .getMethod("get", String.class).invoke(null, "ro.kernel.qemu");
            check("1".equals(qemu) && Build.MODEL.contains("sdk")
                    && "app.inairos.toolkit".equals(getTargetContext().getPackageName()),
                    "Owned Toolkit emulator fixture only");
            start();
        } catch (Throwable error) {
            fail(error);
        }
    }

    @Override public void onStart() {
        try {
            Context context = getTargetContext();
            LinearLayout source = new LinearLayout(context);
            FixedCard[] cards = {
                    new FixedCard(context, 200), new FixedCard(context, 60),
                    new FixedCard(context, 300), new FixedCard(context, 70),
                    new FixedCard(context, 500), new FixedCard(context, 80),
                    new FixedCard(context, 400)
            };
            for (View card : cards) source.addView(card);
            SettingsCardsLayout grid = new SettingsCardsLayout(context, source);

            measure(grid, context, 1080);
            check(grid.getChildCount() == 2, "Wide layout has two columns");
            check(stack(grid, 0).getChildCount() == 3
                    && stack(grid, 0).getChildAt(0) == cards[0]
                    && stack(grid, 0).getChildAt(1) == cards[2]
                    && stack(grid, 0).getChildAt(2) == cards[4],
                    "Paired left cards keep source order");
            check(stack(grid, 1).getChildCount() == 4
                    && stack(grid, 1).getChildAt(0) == cards[1]
                    && stack(grid, 1).getChildAt(1) == cards[3]
                    && stack(grid, 1).getChildAt(2) == cards[5]
                    && stack(grid, 1).getChildAt(3) == cards[6],
                    "Unmatched final card fills shorter right stack");

            measure(grid, context, 600);
            check(grid.getChildCount() == 1 && stack(grid, 0).getChildCount() == cards.length,
                    "Narrow layout stays one column");
            for (int i = 0; i < cards.length; i++)
                check(stack(grid, 0).getChildAt(i) == cards[i], "Narrow reading order " + i);

            cards[1].height = 1200;
            measure(grid, context, 1080);
            check(stack(grid, 0).getChildCount() == 4
                    && stack(grid, 0).getChildAt(3) == cards[6]
                    && stack(grid, 1).getChildCount() == 3,
                    "Height changes move only the unmatched card");
            Bundle result = new Bundle();
            result.putString("result", "PASS: " + checks + " paired card-flow checks");
            finish(-1, result);
        } catch (Throwable error) {
            fail(error);
        }
    }

    private static LinearLayout stack(SettingsCardsLayout grid, int index) {
        return (LinearLayout) grid.getChildAt(index);
    }

    private static void measure(View view, Context context, int dpWidth) {
        int width = PodUi.dp(context, dpWidth);
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        view.layout(0, 0, view.getMeasuredWidth(), view.getMeasuredHeight());
    }

    private void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
        checks++;
    }

    private void fail(Throwable error) {
        Bundle result = new Bundle();
        result.putString("result", "FAIL: " + android.util.Log.getStackTraceString(error));
        finish(0, result);
    }

    private static final class FixedCard extends View {
        int height;
        FixedCard(Context context, int height) { super(context); this.height = height; }
        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            setMeasuredDimension(View.MeasureSpec.getSize(widthSpec), PodUi.dp(getContext(), height));
        }
    }
}
