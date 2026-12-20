package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.graphics.Rect;
import android.os.Build;
import android.os.Bundle;
import android.view.ContextThemeWrapper;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Build 636 audit fixes: compact link highlights, button pairs, setup widths, preview panels, row rule. */
public final class Audit636Instrumentation extends Instrumentation {
    private int checks;
    private void check(boolean ok, String label) { checks++; if (!ok) throw new AssertionError(label); }

    @Override public void onCreate(Bundle args) { super.onCreate(args); start(); }

    @Override public void onStart() {
        Bundle result = new Bundle();
        Throwable[] failure = {null};
        runOnMainSync(() -> { try { run(); } catch (Throwable t) { failure[0] = t; } });
        if (failure[0] == null) {
            result.putString("result", "PASS: " + checks + " build-636 audit checks");
            finish(-1, result);
        } else {
            result.putString("result", "FAIL: " + android.util.Log.getStackTraceString(failure[0]));
            finish(0, result);
        }
    }

    private static View sized(Context c, int heightDp) {
        View view = new View(c);
        view.setMinimumHeight(PodUi.dp(c, heightDp));
        return view;
    }

    private void run() throws Exception {
        check(Build.MODEL.contains("sdk") || Build.FINGERPRINT.contains("generic"), "Isolated emulator required");
        Context c = new ContextThemeWrapper(getTargetContext(), R.style.Theme_INAIROSToolkit);
        int dp7 = PodUi.dp(c, 7);

        // Compact highlights: inset 7 top and bottom, own padding kept.
        for (TextView link : new TextView[]{PodUi.guidesLink(c, true), PodUi.gestureModesLink(c, true), PodUi.gesturesLink(c)}) {
            Rect pad = new Rect();
            check(link.getBackground() instanceof android.graphics.drawable.InsetDrawable && link.getBackground().getPadding(pad)
                    && pad.top == dp7 && pad.bottom == dp7, "Compact highlight on " + link.getContentDescription());
            check(link.getPaddingTop() == 0 && link.getPaddingLeft() > 0, "Link keeps its own padding " + link.getContentDescription());
        }
        TextView iconOnly = PodUi.guidesLink(c, false);
        // Unattached views don't resolve relative compound drawables, so add the icon's own width.
        int icon = 0;
        for (android.graphics.drawable.Drawable d : iconOnly.getCompoundDrawablesRelative())
            if (d != null) icon = Math.max(icon, d.getIntrinsicWidth());
        int target = iconOnly.getPaddingLeft() + iconOnly.getPaddingRight() + icon;
        check(icon > 0 && iconOnly.getPaddingLeft() == iconOnly.getPaddingRight()
                && target >= PodUi.dp(c, 44) - 1, "Icon-only link keeps a 44-unit target (" + target + ")");

        // Reset/Show all side by side whenever both labels fit.
        WidgetDeckSettingsActivity.ResetActions pair = new WidgetDeckSettingsActivity.ResetActions(c);
        pair.addView(PodUi.button(c, "Reset page order", false));
        pair.addView(PodUi.button(c, "Show all pages", false));
        for (int[] w : new int[][]{{320, 1}, {360, 1}, {240, 0}}) {
            pair.measure(View.MeasureSpec.makeMeasureSpec(PodUi.dp(c, w[0]), View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            boolean sideBySide = pair.getMeasuredHeight() < PodUi.dp(c, 60);
            check(sideBySide == (w[1] == 1), "Reset pair side by side=" + (w[1] == 1) + " at " + w[0]);
        }

        // Setup layout: default stacks below 720; Utilities/QR go side by side from 600.
        for (int from : new int[]{720, 600}) {
            View preview = new View(c), controls = new View(c);
            PodSetupLayout setup = new PodSetupLayout(c, preview, controls);
            if (from == 600) setup.setSideBySideFrom(600);
            setup.measure(View.MeasureSpec.makeMeasureSpec(PodUi.dp(c, 680), View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(PodUi.dp(c, 600), View.MeasureSpec.AT_MOST));
            check(setup.getOrientation() == (from == 600 ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL), "Setup at 680 units with threshold " + from);
            if (from == 600) check(preview.getLayoutParams().width <= PodUi.dp(c, 360)
                    && preview.getLayoutParams().width >= Math.round(PodUi.dp(c, 680) * .42f) - 1, "Narrow side-by-side preview is 42%");
        }

        // Preview panels only when Automatic shows two previews.
        GesturePopupPreview preview = new GesturePopupPreview(c);
        preview.show(AppPreferences.GesturePopupStyle.AUTOMATIC, AppPreferences.PopupDuration.BRIEF);
        View full = preview.findViewWithTag("gesture-popup-preview-full-panel"), compact = preview.findViewWithTag("gesture-popup-preview-compact-panel");
        check(full.getBackground() != null && compact.getBackground() != null && compact.getVisibility() == View.VISIBLE, "Automatic: two bordered panels");
        check(preview.findViewWithTag("gesture-popup-preview-compact-reason").getParent() == compact
                && preview.findViewWithTag("gesture-popup-preview-full-label").getParent() == full, "Labels and explanation sit in their panel");
        preview.show(AppPreferences.GesturePopupStyle.COMPACT, AppPreferences.PopupDuration.BRIEF);
        check(full.getBackground() == null && compact.getVisibility() == View.GONE, "Single style: no panel border");

        // Landscape form row: the two Automatic panels sit side by side; narrower or framed, stacked.
        int unspecified = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED);
        preview.show(AppPreferences.GesturePopupStyle.AUTOMATIC, AppPreferences.PopupDuration.BRIEF);
        preview.setFramed(false);
        preview.measure(View.MeasureSpec.makeMeasureSpec(PodUi.dp(c, 640), View.MeasureSpec.EXACTLY), unspecified);
        check(preview.panelsSideBySide() && full.getMeasuredHeight() == compact.getMeasuredHeight()
                && full.getMeasuredWidth() > PodUi.dp(c, 280), "Wide form row: panels side by side, same height");
        preview.measure(View.MeasureSpec.makeMeasureSpec(PodUi.dp(c, 400), View.MeasureSpec.EXACTLY), unspecified);
        check(!preview.panelsSideBySide(), "Narrow: panels stacked");
        preview.setFramed(true);
        preview.measure(View.MeasureSpec.makeMeasureSpec(PodUi.dp(c, 640), View.MeasureSpec.EXACTLY), unspecified);
        check(!preview.panelsSideBySide(), "Side column (framed): panels stacked");

        // Style/Duration pair with a preview slot: stacked, under Style, or its own spanning row.
        for (int mode = 0; mode < 3; mode++) {
            View first = sized(c, 120), second = sized(c, 80), slot = sized(c, 200);
            MainGestureControlPair pair2 = new MainGestureControlPair(c, first, second, mode == 0, 320, 250);
            pair2.setSlot(slot);
            pair2.setSlotSpans(mode == 2);
            int w = PodUi.dp(c, 640);
            pair2.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), unspecified);
            pair2.layout(0, 0, w, pair2.getMeasuredHeight());
            if (mode == 0) check(slot.getTop() >= first.getBottom() && second.getTop() >= slot.getBottom()
                    && slot.getWidth() == w, "Stacked: Style, preview, Duration");
            else if (mode == 1) check(slot.getTop() >= first.getBottom() && slot.getLeft() == first.getLeft()
                    && slot.getWidth() == first.getWidth() && second.getTop() == 0, "Side by side: preview under Style");
            else check(slot.getTop() >= Math.max(first.getBottom(), second.getBottom()) && slot.getWidth() == w
                    && pair2.getMeasuredHeight() == slot.getBottom(), "Automatic: preview row spans both columns");
        }

        // Rows with and without a gear switch between inline and stacked together.
        for (int widthDp : new int[]{300, 360, 400, 440, 520}) {
            WidgetPageRow plain = new WidgetPageRow(c), gear = new WidgetPageRow(c);
            gear.setSettingsAction("Settings", () -> {});
            for (WidgetPageRow row : new WidgetPageRow[]{plain, gear})
                row.measure(View.MeasureSpec.makeMeasureSpec(PodUi.dp(c, widthDp), View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            check(plain.stacked() == gear.stacked(), "Rows with and without a gear match at " + widthDp);
        }
    }
}
