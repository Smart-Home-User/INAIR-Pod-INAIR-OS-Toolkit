package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ScrollView;

/**
 * Button remapping in the Pod's landscape window (960x720 units) with different Single-window and
 * Multi-window choices on every external shortcut, so each row shows three lines: the whole page
 * should fit without scrolling. Saved settings are restored afterwards. Emulator only.
 */
public final class RemappingFitInstrumentation extends Instrumentation {
    private int checks;

    private void check(boolean ok, String label) { checks++; if (!ok) throw new AssertionError(label); }

    @Override public void onCreate(Bundle args) { super.onCreate(args); start(); }

    private static boolean resetState(View root, String tag, boolean enabled) {
        View v = root.findViewWithTag(tag);
        if (!(v instanceof android.widget.TextView) || v.isEnabled() != enabled) return false;
        return ((android.widget.TextView) v).getCurrentTextColor() == (enabled ? PodUi.TEXT : PodUi.DISABLED_TEXT);
    }

    @Override public void onStart() {
        Bundle result = new Bundle();
        Context c = getTargetContext();
        SettingsBackup.Snapshot before = null;
        Activity[] page = {null};
        try {
            check(Build.MODEL.contains("sdk") || Build.FINGERPRINT.contains("generic"), "Isolated emulator required");
            before = SettingsBackup.capture(c);
            for (int source : new int[]{ExternalShortcutPolicy.LONG_HOME, ExternalShortcutPolicy.CENTER_HOME,
                    ExternalShortcutPolicy.CENTER_VOLUME}) {
                AppPreferences.setExternalActionCode(c, ExternalShortcutPolicy.SINGLE, source,
                        AppPreferences.ShortcutAction.WINDOW_CONTROLS.code);
                AppPreferences.setExternalActionCode(c, ExternalShortcutPolicy.MULTI, source,
                        AppPreferences.ShortcutAction.GESTURE_CONTROLS.code);
            }
            AppPreferences.setExternalActionCode(c, ExternalShortcutPolicy.SINGLE, ExternalShortcutPolicy.TOP_HOLD,
                    AppPreferences.ShortcutAction.WINDOW_CONTROLS.code);
            AppPreferences.setExternalActionCode(c, ExternalShortcutPolicy.SINGLE, ExternalShortcutPolicy.LEFT_HOLD,
                    AppPreferences.ShortcutAction.WINDOW_CONTROLS.code);
            AppPreferences.setCenterHomeAction(c, false, AppPreferences.ShortcutAction.NATIVE_DEFAULT);
            page[0] = startActivitySync(new Intent(c, ButtonRemappingActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            waitForIdleSync();
            int[] measured = new int[2];
            Throwable[] failure = {null};
            runOnMainSync(() -> {
                try {
                    View root = ((ViewGroup) page[0].findViewById(android.R.id.content)).getChildAt(0);
                    int w = PodUi.dp(page[0], 960), h = PodUi.dp(page[0], 720);
                    for (int pass = 0; pass < 2; pass++) {
                        root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                                View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
                        root.layout(0, 0, w, h);
                    }
                    ScrollView scroll = root.findViewWithTag("remapping-scroll");
                    View content = scroll.getChildAt(0);
                    measured[0] = content.getHeight();
                    measured[1] = scroll.getHeight() - scroll.getPaddingTop() - scroll.getPaddingBottom();
                    float density = page[0].getResources().getDisplayMetrics().density;
                    check(measured[0] <= measured[1], "split-mode page fits without scrolling: overflow="
                            + Math.round((measured[0] - measured[1]) / density) + " units");
                    // Side-by-side edge holds share a row height, like the context cards' rows.
                    for (String[] pair : new String[][]{{"remapping-top-hold", "remapping-bottom-hold"},
                            {"remapping-left-hold", "remapping-right-hold"}}) {
                        View a = ((ViewGroup) root.findViewWithTag(pair[0])).getChildAt(0);
                        View b = ((ViewGroup) root.findViewWithTag(pair[1])).getChildAt(0);
                        check(a.getHeight() == b.getHeight() && a.getHeight() >= PodUi.dp(page[0], 48),
                                "matched edge rows " + pair[0] + "=" + a.getHeight() + " " + pair[1] + "=" + b.getHeight());
                    }
                    for (String tag : new String[]{"remapping-edge-reset", "remapping-touch-zones",
                            "remapping-external-reset", "remapping-pod-reset"}) {
                        View v = root.findViewWithTag(tag);
                        check(v != null && v.getHeight() >= PodUi.dp(page[0], 36), "compact header action " + tag);
                    }
                    // Customized cards offer an enabled white Reset.
                    for (String tag : new String[]{"remapping-external-reset", "remapping-edge-reset"})
                        check(resetState(root, tag, true), "enabled white " + tag);
                    // The edge-hold Reset is the same size as the context cards' Reset, with Touch zones
                    // 8dp to its left; below the title (narrow card) neither is stretched.
                    View external = root.findViewWithTag("remapping-external-reset");
                    View pod = root.findViewWithTag("remapping-pod-reset");
                    View edge = root.findViewWithTag("remapping-edge-reset");
                    View zones = root.findViewWithTag("remapping-touch-zones");
                    int gap = PodUi.dp(page[0], 8);
                    check(edge.getWidth() == external.getWidth() && edge.getWidth() == pod.getWidth()
                            && edge.getHeight() == external.getHeight(),
                            "edge Reset matches card Reset size: edge=" + edge.getWidth() + "x" + edge.getHeight()
                                    + " card=" + external.getWidth() + "x" + external.getHeight());
                    check(zones.getRight() + gap == edge.getLeft() && zones.getTop() == edge.getTop(),
                            "Touch zones keeps an 8dp gap beside Reset");
                    ViewGroup head = root.findViewWithTag("remapping-edge-actions");
                    int narrow = PodUi.dp(page[0], 320);
                    head.measure(View.MeasureSpec.makeMeasureSpec(narrow, View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
                    head.layout(0, 0, narrow, head.getMeasuredHeight());
                    check(edge.getWidth() == external.getWidth() && zones.getLeft() == 0
                            && zones.getRight() + gap == edge.getLeft() && zones.getTop() == edge.getTop(),
                            "narrow card keeps natural-width actions side by side, left-aligned");
                } catch (Throwable t) { failure[0] = t; }
            });
            if (failure[0] != null) throw failure[0];
            // One tap on a card's Reset restores that whole card (both window modes for external)
            // and leaves the other cards untouched.
            runOnMainSync(() -> {
                try {
                    View root = ((ViewGroup) page[0].findViewById(android.R.id.content)).getChildAt(0);
                    check(resetState(root, "remapping-pod-reset", true), "enabled white remapping-pod-reset");
                    root.findViewWithTag("remapping-external-reset").performClick();
                    root = ((ViewGroup) page[0].findViewById(android.R.id.content)).getChildAt(0);
                    for (int mode : new int[]{ExternalShortcutPolicy.SINGLE, ExternalShortcutPolicy.MULTI}) {
                        check(AppPreferences.getExternalActionCode(c, mode, ExternalShortcutPolicy.LONG_HOME) == AppPreferences.HomeAction.INAIR_DEFAULT.code
                                && AppPreferences.getExternalActionCode(c, mode, ExternalShortcutPolicy.CENTER_HOME) == AppPreferences.ShortcutAction.WINDOW_CONTROLS.code
                                && AppPreferences.getExternalActionCode(c, mode, ExternalShortcutPolicy.CENTER_VOLUME) == AppPreferences.ShortcutAction.GESTURE_CONTROLS.code,
                                "external Reset restores defaults in one tap, mode=" + mode);
                    }
                    check(resetState(root, "remapping-external-reset", false), "external Reset greys after reset");
                    check(resetState(root, "remapping-pod-reset", true) && resetState(root, "remapping-edge-reset", true),
                            "external Reset leaves Pod and edge cards alone");
                    root.findViewWithTag("remapping-pod-reset").performClick();
                    root = ((ViewGroup) page[0].findViewById(android.R.id.content)).getChildAt(0);
                    check(AppPreferences.getCenterHomeAction(c, false) == AppPreferences.ShortcutAction.PREFERRED_WIDGET,
                            "Pod Reset restores defaults in one tap");
                    check(resetState(root, "remapping-pod-reset", false) && resetState(root, "remapping-edge-reset", true),
                            "Pod Reset greys after reset and leaves edge holds alone");
                } catch (Throwable t) { failure[0] = t; }
            });
            if (failure[0] != null) throw failure[0];
            runOnMainSync(page[0]::finish);
            // Everything at defaults: every Reset is disabled and greyed; Touch zones stays usable.
            AppPreferences.resetExternalActions(c, ExternalShortcutPolicy.SINGLE, ExternalShortcutPolicy.MULTI);
            AppPreferences.resetExternalEdgeHolds(c, ExternalShortcutPolicy.SINGLE, ExternalShortcutPolicy.MULTI);
            AppPreferences.setStandaloneHomeAction(c, AppPreferences.HomeAction.INAIR_DEFAULT);
            AppPreferences.setCenterHomeAction(c, false, AppPreferences.ShortcutAction.PREFERRED_WIDGET);
            AppPreferences.setCenterVolumeAction(c, false, AppPreferences.ShortcutAction.NATIVE_DEFAULT);
            page[0] = startActivitySync(new Intent(c, ButtonRemappingActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            waitForIdleSync();
            runOnMainSync(() -> {
                try {
                    View root = ((ViewGroup) page[0].findViewById(android.R.id.content)).getChildAt(0);
                    for (String tag : new String[]{"remapping-external-reset", "remapping-pod-reset",
                            "remapping-edge-reset"})
                        check(resetState(root, tag, false), "disabled grey " + tag);
                    View zones = root.findViewWithTag("remapping-touch-zones");
                    check(zones != null && zones.isEnabled(), "Touch zones stays enabled at defaults");
                } catch (Throwable t) { failure[0] = t; }
            });
            if (failure[0] != null) throw failure[0];
            result.putString("result", "PASS: " + checks + " split-mode landscape fit checks; spare="
                    + Math.round((measured[1] - measured[0]) / c.getResources().getDisplayMetrics().density) + " units");
            finish(-1, result);
        } catch (Throwable error) {
            result.putString("result", "FAIL: " + android.util.Log.getStackTraceString(error));
            finish(0, result);
        } finally {
            if (page[0] != null) runOnMainSync(page[0]::finish);
            try { if (before != null) SettingsBackup.restore(c, before); } catch (Exception ignored) { }
        }
    }
}
