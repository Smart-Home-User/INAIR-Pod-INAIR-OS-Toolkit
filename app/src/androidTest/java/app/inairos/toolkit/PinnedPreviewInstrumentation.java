package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.view.ContextThemeWrapper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import java.lang.reflect.Field;

/**
 * On the setup pages with a preview column (Custom gestures, Utilities, Sketchpad,
 * Media Controls), side-by-side layouts keep the preview in place while only the settings
 * column scrolls. Stacked layouts keep one page scroll. Synthetic views only; nothing is saved.
 */
public final class PinnedPreviewInstrumentation extends Instrumentation {
    private int checks;
    private static final int[][] SIZES = {{1280, 720, 1}, {1920, 1080, 1}, {960, 720, 1}, {540, 900, 0}};

    private void check(boolean ok, String label) { checks++; if (!ok) throw new AssertionError(label); }

    @Override public void onCreate(Bundle args) { super.onCreate(args); start(); }

    @Override public void onStart() {
        Bundle result = new Bundle();
        Activity[] page = {null};
        try {
            check(Build.MODEL.contains("sdk") || Build.FINGERPRINT.contains("generic"), "Isolated emulator required");
            Context target = getTargetContext();
            page[0] = startActivitySync(new Intent(target, CustomGesturesActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            waitForIdleSync();
            Throwable[] failure = {null};
            runOnMainSync(() -> {
                try {
                    View gestures = ((ViewGroup) page[0].findViewById(android.R.id.content)).getChildAt(0);
                    verifyStackedNoGap(gestures);
                    verifyGesturesFit(gestures);
                    addFiller(gestures);
                    for (int[] size : SIZES) verify("Custom gestures", gestures, size[0], size[1], size[2] == 1);
                    Context c = new ContextThemeWrapper(target, R.style.Theme_INAIROSToolkit);
                    View utilities = new UtilitiesSettingsView(c, new View(c), new NoUtilityActions());
                    addFiller(utilities);
                    for (int[] size : SIZES) verify("Utilities", utilities, size[0], size[1], size[2] == 1);
                    View sketch = new SketchpadSettingsView(c, new View(c), new NoSketchActions());
                    addFiller(sketch);
                    for (int[] size : SIZES) verify("Sketchpad", sketch, size[0], size[1], size[2] == 1);
                    View media = new MediaControlsSettingsView(c, new View(c), new NoMediaActions());
                    addFiller(media);
                    for (int[] size : SIZES) verify("Media Controls", media, size[0], size[1], size[2] == 1);
                    // Narrow again after wide: the settings return to the single page scroll.
                    verify("Media Controls (reflow)", media, 540, 900, false);
                    verify("Media Controls (reflow)", media, 1280, 720, true);
                } catch (Throwable t) { failure[0] = t; }
            });
            if (failure[0] != null) throw failure[0];
            result.putString("result", "PASS: " + checks + " pinned preview checks (Custom gestures, Utilities, Sketchpad, Media Controls)");
            finish(-1, result);
        } catch (Throwable error) {
            result.putString("result", "FAIL: " + android.util.Log.getStackTraceString(error));
            finish(0, result);
        } finally {
            if (page[0] != null) runOnMainSync(page[0]::finish);
        }
    }

    /**
     * In a Pod landscape window (960x720) the Popup & cursor card fits beside its
     * preview without scrolling. Save is in the page header, Reset ends the form.
     */
    private void verifyGesturesFit(View root) throws Exception {
        Context c = root.getContext();
        layout(root, PodUi.dp(c, 960), PodUi.dp(c, 720));
        PodSetupLayout setup = setup(root);
        View controls = field(setup, "controls");
        check(controls.getParent() instanceof ScrollView, "landscape settings column is pinned");
        ScrollView column = (ScrollView) controls.getParent();
        check(controls.getHeight() <= column.getHeight() - column.getPaddingTop() - column.getPaddingBottom(),
                "Popup & cursor fits without scrolling: content=" + controls.getHeight() + " column=" + column.getHeight());
        android.widget.Button reset = findButton(controls, "Reset settings");
        View save = root.findViewWithTag("toolkit-header-save");
        check(reset != null && save != null, "Reset in the form and Save in the header");
        check(findButton(controls, "Apply") == null && findButton(controls, "Discard changes") == null,
                "No Apply or Discard left in the form");
        int[] r = location(reset), s = location(save), col = location(column);
        check(reset.getHeight() >= PodUi.dp(c, 48), "Reset keeps its touch height");
        check(s[1] + save.getHeight() <= col[1], "Save sits above the settings, in the header");
    }

    /**
     * In portrait, Style and Duration stack and keep their own heights, so no style
     * (Automatic, Full gesture guide or Compact) leaves a blank area under Duration or Style.
     */
    private void verifyStackedNoGap(View root) throws Exception {
        Context c = root.getContext();
        if (PodUi.windowClass(c) != PodUi.WindowClass.PORTRAIT) return; // Emulator window decides.
        PodSetupLayout setup = setup(root);
        View panel = field(setup, "controls");
        View pair = root.findViewWithTag("main-gesture-controls");
        check(pair != null, "Style/Duration pair present");
        java.lang.reflect.Field stylesField = panel.getClass().getDeclaredField("styles");
        stylesField.setAccessible(true);
        Object styles = stylesField.get(panel);
        int count = java.lang.reflect.Array.getLength(styles);
        java.lang.reflect.Field selected = panel.getClass().getDeclaredField("selectedStyle");
        selected.setAccessible(true);
        java.lang.reflect.Method refresh = panel.getClass().getDeclaredMethod("refreshSelection");
        refresh.setAccessible(true);
        int saved = selected.getInt(panel);
        int slack = PodUi.dp(c, 2);
        try {
            for (int[] size : new int[][]{{400, 720}, {540, 900}, {600, 1000}}) {
                for (int i = 0; i < count; i++) {
                    selected.setInt(panel, i);
                    refresh.invoke(panel);
                    layout(root, PodUi.dp(c, size[0]), PodUi.dp(c, size[1]));
                    layout(root, PodUi.dp(c, size[0]), PodUi.dp(c, size[1]));
                    String label = java.lang.reflect.Array.get(styles, i) + " at " + size[0] + "x" + size[1];
                    check(((MainGestureControlPair) pair).stacked(), "portrait stacks Style and Duration " + label);
                    ViewGroup pairGroup = (ViewGroup) pair;
                    for (int column = 0; column < 2; column++) {
                        ViewGroup group = (ViewGroup) pairGroup.getChildAt(column);
                        int last = 0;
                        for (int k = 0; k < group.getChildCount(); k++) {
                            View child = group.getChildAt(k);
                            if (child.getVisibility() == View.GONE) continue;
                            ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) child.getLayoutParams();
                            last = Math.max(last, child.getBottom() + lp.bottomMargin);
                        }
                        int empty = group.getHeight() - group.getPaddingBottom() - last;
                        check(empty <= slack, (column == 0 ? "Style" : "Duration")
                                + " has no blank area below it (" + empty + "px) " + label);
                    }
                }
            }
        } finally {
            selected.setInt(panel, saved);
            refresh.invoke(panel);
        }
    }

    private static android.widget.Button findButton(View v, String text) {
        if (v instanceof android.widget.Button b && text.contentEquals(b.getText())) return b;
        if (v instanceof ViewGroup g)
            for (int i = 0; i < g.getChildCount(); i++) { android.widget.Button b = findButton(g.getChildAt(i), text); if (b != null) return b; }
        return null;
    }

    /** Makes the settings column taller than any test window so scrolling is always needed. */
    private void addFiller(View root) throws Exception {
        PodSetupLayout setup = setup(root);
        check(setup != null, "setup layout present");
        View controls = field(setup, "controls");
        controls.setVisibility(View.VISIBLE);
        View filler = new View(root.getContext());
        filler.setTag("pinned-test-filler");
        ((ViewGroup) controls).addView(filler, new LinearLayout.LayoutParams(-1, PodUi.dp(root.getContext(), 1600)));
    }

    private void verify(String name, View root, int widthDp, int heightDp, boolean side) throws Exception {
        Context c = root.getContext();
        int w = PodUi.dp(c, widthDp), h = PodUi.dp(c, heightDp);
        layout(root, w, h);
        String where = name + " " + widthDp + "x" + heightDp;
        PodSetupLayout setup = setup(root);
        View controls = field(setup, "controls");
        View preview = field(setup, "preview");
        check((setup.getOrientation() == LinearLayout.HORIZONTAL) == side, "layout direction " + where);
        ScrollView outer = enclosingScroll(setup);
        check(outer != null, "page scroll present " + where);
        if (!side) {
            check(controls.getParent() == setup || controls.getParent() instanceof LinearLayout
                            && !(controls.getParent() instanceof ScrollView),
                    "stacked settings stay in the page scroll " + where);
            check(root.findViewWithTag("setup-controls-scroll") == null
                    || ((View) root.findViewWithTag("setup-controls-scroll")).getParent() == null,
                    "no separate settings scroller when stacked " + where);
            return;
        }
        ScrollView column = (ScrollView) controls.getParent();
        check(column != null && "setup-controls-scroll".equals(column.getTag()) && column.getParent() == setup,
                "settings column scrolls on its own " + where);
        check(preview.getParent() == setup, "preview stays outside the settings scroller " + where);
        View content = outer.getChildAt(0);
        check(content.getHeight() <= outer.getHeight() - outer.getPaddingTop() - outer.getPaddingBottom(),
                "whole page does not scroll " + where + " content=" + content.getHeight() + " outer=" + outer.getHeight());
        check(controls.getHeight() > column.getHeight(), "tall settings overflow their column " + where);
        int[] root0 = location(root), column0 = location(column);
        check(column0[1] - root0[1] + column.getHeight() <= root.getHeight(), "settings column ends inside the window " + where);
        check(location(preview)[1] - root0[1] + preview.getHeight() <= root.getHeight(), "preview fits the window " + where);
        int[] previewBefore = location(preview), controlsBefore = location(controls);
        column.scrollTo(0, PodUi.dp(c, 300));
        layout(root, w, h);
        int[] previewAfter = location(preview), controlsAfter = location(controls);
        check(column.getScrollY() > 0, "settings column scrolled " + where);
        check(previewAfter[0] == previewBefore[0] && previewAfter[1] == previewBefore[1], "preview stays in place " + where);
        check(controlsAfter[1] < controlsBefore[1], "settings moved up " + where);
        check(outer.getScrollY() == 0, "page itself did not scroll " + where);
        column.scrollTo(0, 0);
    }

    /** Position within the topmost parent, including scrolling; works for detached test views. */
    private static int[] location(View v) {
        int x = 0, y = 0;
        for (View at = v; at != null; at = at.getParent() instanceof View p ? p : null) {
            x += at.getLeft(); y += at.getTop();
            if (at != v) { x -= at.getScrollX(); y -= at.getScrollY(); }
        }
        return new int[]{x, y};
    }

    private static void layout(View view, int w, int h) {
        for (int pass = 0; pass < 3; pass++) {
            view.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
            view.layout(0, 0, w, h);
        }
    }

    private static ScrollView enclosingScroll(View v) {
        for (Object p = v.getParent(); p instanceof View view; p = view.getParent())
            if (p instanceof ScrollView scroll) return scroll;
        return null;
    }

    private static PodSetupLayout setup(View v) {
        if (v instanceof PodSetupLayout s) return s;
        if (v instanceof ViewGroup g)
            for (int i = 0; i < g.getChildCount(); i++) { PodSetupLayout s = setup(g.getChildAt(i)); if (s != null) return s; }
        return null;
    }

    @SuppressWarnings("unchecked")
    private static <T> T field(Object owner, String name) throws Exception {
        Field f = PodSetupLayout.class.getDeclaredField(name);
        f.setAccessible(true);
        return (T) f.get(owner);
    }

    private static final class NoUtilityActions implements UtilitiesSettingsView.Actions {
        public void select(int s) { } public void relativeZero() { } public void soundToggle() { }
        public void soundCalibration() { } public void soundReset() { } public void compassGuide() { }
        public void magneticBaseline() { } public void magneticReset() { } public void openMain() { }
    }

    private static final class NoSketchActions implements SketchpadSettingsView.Actions {
        public void brushSize(int v) { } public void eraserSize(int v) { } public void brushColor(int c) { }
        public void backgroundColor(int c) { } public void shake(boolean e) { } public void apply() { }
        public void reset() { } public void guide() { }
    }

    private static final class NoMediaActions implements MediaControlsSettingsView.Actions {
        public boolean networkEnabled() { return false; } public boolean notificationGranted() { return false; }
        public String castStatus() { return "test"; } public void networkChanged(boolean e) { }
        public void pairedDevices() { } public void receivers() { } public void adbDevices() { } public void notificationAccess() { }
    }
}
