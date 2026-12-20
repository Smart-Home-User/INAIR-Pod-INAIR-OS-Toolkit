package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;

/** Synthetic geometry only; never loads a provider, QR secret, or physical display. */
public final class WidgetWideLayoutInstrumentation extends Instrumentation {
    private int checks;

    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        try {
            String emulator = (String) Class.forName("android.os.SystemProperties")
                    .getMethod("get", String.class).invoke(null, "ro.kernel.qemu");
            if (!"1".equals(emulator) || Build.VERSION.SDK_INT != 35)
                throw new AssertionError("Owned API35 emulator only");
            start();
        } catch (Throwable failure) { result(failure); }
    }

    @Override public void onStart() {
        Throwable[] failure = {null};
        runOnMainSync(() -> {
            try { verifySetup(); verifyEditor(); verifyPreview(); }
            catch (Throwable error) { failure[0] = error; }
        });
        result(failure[0]);
    }

    private void verifySetup() {
        Context context = getTargetContext();
        LinearLayout picture = new LinearLayout(context);
        LinearLayout controls = new LinearLayout(context);
        picture.setMinimumHeight(dp(440));
        controls.setMinimumHeight(dp(680));
        PodSetupLayout setup = new PodSetupLayout(context, picture, controls);
        ScrollView host = new ScrollView(context);
        host.addView(setup, new FrameLayout.LayoutParams(-1, -2,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL));
        for (int available : new int[] {320, 840, 1440, 320}) {
            int width = dp(available);
            host.measure(exact(width), exact(dp(760)));
            host.layout(0, 0, width, dp(760));
            check(setup.getWidth() == dp(Math.min(available, PodSetupLayout.MAX_WIDTH_DP)),
                    "setup width " + available);
            check(setup.getOrientation() == (available < 720
                    ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL),
                    "setup orientation " + available);
            check(picture.getLayoutParams().width == (available < 720 ? -1
                    : dp(available < 1100 ? 360 : PodSetupLayout.WIDE_PREVIEW_DP)),
                    "setup preview column " + available);
            if (available == 1440)
                check(setup.getLeft() == (width - setup.getWidth()) / 2,
                        "wide setup centered inside scrolling window");
            check(picture.getParent() == setup && controls.getParent() == setup,
                    "setup preserved both views");
        }
    }

    private void verifyEditor() {
        Context context = getTargetContext();
        for (boolean sizing : new boolean[] {false, true}) {
            LinearLayout head = new LinearLayout(context);
            android.widget.FrameLayout frame = new android.widget.FrameLayout(context);
            LinearLayout tail = new LinearLayout(context);
            LinearLayout controls = new LinearLayout(context);
            WidgetEditorLayout editor = new WidgetEditorLayout(context, head, frame, tail, controls, sizing);
            String mode = sizing ? "resize " : "interact ";
            for (int[] size : new int[][] {{500, 700}, {840, 700}, {1440, 700}, {1440, 420}, {840, 700}, {500, 700}}) {
                int available = size[0];
                editor.measure(exact(dp(available)), exact(dp(size[1])));
                editor.layout(0, 0, editor.getMeasuredWidth(), editor.getMeasuredHeight());
                boolean columns = available - 48 >= 720;
                check(editor.getPaddingLeft() == dp(24) && editor.getPaddingRight() == dp(24),
                        "editor keeps subpage side margins");
                check(editor.getChildCount() == (columns ? 2 : 1), mode + "reflow " + available);
                int expectedContent = columns ? Math.min(dp(available) - 2 * dp(24), dp(WidgetEditorLayout.MAX_WIDTH_DP))
                        : Math.min(dp(available) - 2 * dp(24), dp(sizing ? WidgetEditorLayout.MAX_WIDTH_DP : 600));
                check(content(editor) == expectedContent, mode + "canvas width " + available);
                if (columns) {
                    View circle = editor.getChildAt(0), side = editor.getChildAt(1);
                    int diameter = circle.getLayoutParams().width;
                    check(frame.getLayoutParams().width == diameter, mode + "circle fills its column");
                    check(diameter >= dp(WidgetEditorLayout.MIN_CIRCLE_DP)
                            && diameter <= dp(WidgetEditorLayout.MAX_CIRCLE_DP), mode + "circle bounds " + available);
                    check(diameter <= dp(size[1]) - dp(8) || diameter == dp(WidgetEditorLayout.MIN_CIRCLE_DP),
                            mode + "circle fits window height " + size[1]);
                    check(side.getWidth() >= dp(WidgetEditorLayout.MIN_SIDE_DP), mode + "side column readable");
                    check(side.getLeft() - circle.getRight() == dp(WidgetEditorLayout.COLUMN_GAP_DP), mode + "column gap");
                    check(frame.getParent() != null && ((View) frame.getParent()).getParent() == circle,
                            mode + "circle alone on the left");
                    check(head.getParent() == tail.getParent()
                            && ((View) head.getParent()).getParent() == side, mode + "tabs and actions on the right");
                    check(sizing == (controls.getParent() == head.getParent()), mode + "sizing controls only in Resize");
                    check(tail.getTop() - head.getBottom() == dp(16), mode + "gap between tabs and actions");
                } else {
                    android.view.ViewGroup column = (android.view.ViewGroup) head.getParent();
                    check(column.indexOfChild(head) == 0 && column.indexOfChild(frame) == 1
                            && column.indexOfChild(tail) == 2, mode + "stacked order unchanged");
                }
                check(head.getParent() != null && frame.getParent() != null && tail.getParent() != null
                        && (!sizing || controls.getParent() != null), mode + "preserved live views");
            }
        }
    }

    private static int content(View view) {
        return view.getMeasuredWidth() - view.getPaddingLeft() - view.getPaddingRight();
    }

    private void verifyPreview() {
        PodPagePreview preview = new PodPagePreview(getTargetContext());
        preview.measure(exact(dp(600)), exact(dp(600)));
        check(preview.getMeasuredWidth() == dp(480)
                        && preview.getMeasuredHeight() == dp(480),
                "app-side Pod preview is 480dp without changing logical Pod bitmap");
    }

    private void result(Throwable failure) {
        Bundle output = new Bundle();
        output.putString("result", failure == null
                ? "PASS: " + checks + " centered/reflowed widget geometry checks"
                : "FAIL: " + android.util.Log.getStackTraceString(failure));
        finish(failure == null ? -1 : 0, output);
    }

    private int dp(int value) { return PodUi.dp(getTargetContext(), value); }
    private static int exact(int size) { return View.MeasureSpec.makeMeasureSpec(size,
            View.MeasureSpec.EXACTLY); }
    private void check(boolean value, String label) {
        checks++;
        if (!value) throw new AssertionError(label);
    }
}
