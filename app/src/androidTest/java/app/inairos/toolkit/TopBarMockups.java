package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;

/**
 * Compares real pages using the solid top bar and two transparent
 * options, by restyling the live header in the test process. Nothing here changes the app.
 */
final class TopBarMockups {
    private TopBarMockups() {}

    private static final String[] PAGES = {
            "SettingsHubActivity", "PerAppAutomationsActivity", "CustomGesturesActivity", "GestureModesActivity",
            "QrCardSettingsActivity", "RestrictedSettingsActivity", "BatteryBackgroundActivity", "GuideActivity",
            "UtilitiesSettingsActivity", "AllSettingsActivity", "DrawGesturesActivity", "RemoteControlsSettingsActivity"};
    private static final String[] VARIANTS = {"solid", "glass", "clear", "clear-scrolled"};

    static void capture(Instrumentation host, Context context, String width) throws Exception {
        capture(host, context, width, VARIANTS);
    }

    /** before/after renders use only the page as built ("solid" applies no restyle). */
    static void capture(Instrumentation host, Context context, String width, String[] variants) throws Exception {
        for (String page : PAGES) {
            Class<?> type;
            try { type = Class.forName("app.inairos.toolkit." + page); }
            catch (ClassNotFoundException missing) { continue; }
            for (String variant : variants) {
                Activity activity = host.startActivitySync(new Intent(context, type).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                try {
                    host.waitForIdleSync();
                    android.os.SystemClock.sleep(900L);
                    host.runOnMainSync(() -> apply(activity, variant));
                    host.waitForIdleSync();
                    android.os.SystemClock.sleep(500L);
                    save(host, context, "topbar-" + width + "-" + page + "-" + variant + ".png");
                } finally {
                    host.runOnMainSync(activity::finish);
                    host.waitForIdleSync();
                }
            }
        }
    }

    private static void apply(Activity activity, String variant) {
        View decor = activity.getWindow().getDecorView();
        View back = decor.findViewWithTag("toolkit-page-back");
        View frame = back;
        while (frame != null && !"PageHeaderFrame".equals(frame.getClass().getSimpleName()))
            frame = frame.getParent() instanceof View parent ? parent : null;
        if (frame == null || "solid".equals(variant)) return;
        ViewGroup row = (ViewGroup) ((ViewGroup) frame).getChildAt(0);
        row.setBackgroundColor(Color.TRANSPARENT);
        hideCleanSave(row);
        if ("glass".equals(variant)) {
            frame.setBackgroundColor(GlassSurface.FILL);
            edge(frame, GlassSurface.EDGE, 0);
        } else {
            frame.setBackgroundColor(Color.TRANSPARENT);
            boolean scrolled = "clear-scrolled".equals(variant);
            edge(frame, GlassSurface.EDGE, scrolled ? 0 : -1);
            if (scrolled) {
                android.widget.ScrollView scroll = firstScroll(decor);
                if (scroll != null) scroll.scrollBy(0, PodUi.dp(activity, 140));
                android.widget.AbsListView list = scroll == null ? firstList(decor) : null;
                if (list != null) list.scrollListBy(PodUi.dp(activity, 140));
            }
        }
        frame.invalidate();
    }

    /** "Save only when there is something to save": a disabled Save in the bar is hidden. */
    private static void hideCleanSave(View node) {
        if (node instanceof Button button && !button.isEnabled() && "Save".contentEquals(button.getText())) {
            button.setVisibility(View.GONE);
            return;
        }
        if (node instanceof ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++) hideCleanSave(group.getChildAt(i));
    }

    private static void edge(View frame, int color, int start) {
        try {
            java.lang.reflect.Field paint = frame.getClass().getDeclaredField("edge");
            paint.setAccessible(true);
            ((android.graphics.Paint) paint.get(frame)).setColor(color);
            java.lang.reflect.Field from = frame.getClass().getDeclaredField("edgeStart");
            from.setAccessible(true);
            from.setInt(frame, start);
        } catch (ReflectiveOperationException unavailable) {
            throw new AssertionError("PageHeaderFrame fields changed", unavailable);
        }
    }

    private static android.widget.ScrollView firstScroll(View node) {
        if (node instanceof android.widget.ScrollView scroll && scroll.isShown()) return scroll;
        if (node instanceof ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++) {
                android.widget.ScrollView found = firstScroll(group.getChildAt(i));
                if (found != null) return found;
            }
        return null;
    }

    private static android.widget.AbsListView firstList(View node) {
        if (node instanceof android.widget.AbsListView list && list.isShown()) return list;
        if (node instanceof ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++) {
                android.widget.AbsListView found = firstList(group.getChildAt(i));
                if (found != null) return found;
            }
        return null;
    }

    private static void save(Instrumentation host, Context context, String name) throws java.io.IOException {
        android.graphics.Bitmap image = host.getUiAutomation().takeScreenshot();
        if (image == null) return;
        try (java.io.FileOutputStream out = new java.io.FileOutputStream(
                new java.io.File(context.getExternalFilesDir(null), name))) {
            image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out);
        } finally {
            image.recycle();
        }
    }
}
