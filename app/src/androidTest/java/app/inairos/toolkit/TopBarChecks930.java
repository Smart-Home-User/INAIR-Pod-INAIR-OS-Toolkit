package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.view.View;
import android.view.ViewGroup;

/** The shared top bar, hidden Save, Settings tabs and the line that appears on scroll. */
final class TopBarChecks930 {
    private TopBarChecks930() {}

    static void check(Instrumentation host, Context context) {
        Activity qr = host.startActivitySync(new Intent(context, QrCardSettingsActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            host.waitForIdleSync();
            onUi(host, () -> {
                View decor = qr.getWindow().getDecorView();
                View frame = headerFrame(decor);
                require(frame != null, "Find the QR Card top bar");
                View row = ((ViewGroup) frame).getChildAt(0);
                require(frame.getBackground() == null && row.getBackground() == null,
                        "The top bar has no band of its own (Clear)");
                View save = decor.findViewWithTag("toolkit-header-save");
                require(save != null && !save.isEnabled() && save.getVisibility() == View.INVISIBLE
                                && save.getHeight() >= PodUi.dp(context, 44),
                        "Save stays hidden (but keeps its place) while nothing has changed");
                require(!PodUi.headerEdgeShown(frame), "No line under the top bar at the top of the page");
            });
        } finally {
            host.runOnMainSync(qr::finish);
            host.waitForIdleSync();
        }

        Activity hub = host.startActivitySync(new Intent(context, SettingsHubActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            host.waitForIdleSync();
            android.os.SystemClock.sleep(400L);
            host.waitForIdleSync();
            View[] scroll = new View[1];
            onUi(host, () -> {
                View decor = hub.getWindow().getDecorView();
                View frame = headerFrame(decor);
                View track = decor.findViewWithTag("settings-tab-track");
                require(track != null && track.getHeight() >= PodUi.dp(context, 48),
                        "Settings, Permissions and Resources share one slim track with 48 dp targets");
                boolean portrait = PodUi.windowClass(hub) == PodUi.WindowClass.PORTRAIT;
                require(isInside(track, frame) != portrait,
                        "The tabs sit in the top bar when wide and under the title in portrait");
                require(findDescription(decor, "Return to INAIR OS Toolkit home") == null,
                        "No Home logo at the right of the Settings top bar");
                View subtitle = decor.findViewWithTag("toolkit-page-subtitle");
                require(portrait || subtitle == null || subtitle.getVisibility() != View.VISIBLE,
                        "The subtitle steps aside when the tabs are in the bar");
                if (!portrait) {
                    int[] at = new int[2];
                    track.getLocationOnScreen(at);
                    int[] page = new int[2];
                    decor.getLocationOnScreen(page);
                    int trackCenter = at[0] + track.getWidth() / 2, pageCenter = page[0] + decor.getWidth() / 2;
                    require(Math.abs(trackCenter - pageCenter) <= PodUi.dp(context, 4),
                            "The tabs are centred on the page (track " + trackCenter + ", page " + pageCenter + ")");
                }
                int selected = 0;
                for (int i = 0; i < ((ViewGroup) track).getChildCount(); i++)
                    if (((ViewGroup) track).getChildAt(i).isSelected()) selected++;
                require(selected == 1, "Exactly one tab is selected");
                require(!PodUi.headerEdgeShown(frame), "No line at the top of Settings");
                scroll[0] = firstScrollable(decor, frame);
                require(scroll[0] != null, "Find the Settings page's scrolling content");
                scroll[0].scrollBy(0, PodUi.dp(context, 160));
            });
            host.waitForIdleSync();
            android.os.SystemClock.sleep(600L);
            onUi(host, () -> {
                View frame = headerFrame(hub.getWindow().getDecorView());
                int[] bar = new int[2], page = new int[2];
                frame.getLocationInWindow(bar);
                scroll[0].getLocationInWindow(page);
                boolean reaches = page[1] - bar[1] - frame.getHeight() <= PodUi.dp(context, 24);  // Portrait has its tabs in between
                require(scroll[0].canScrollVertically(-1) && PodUi.headerEdgeShown(frame) == reaches,
                        "The faint line appears under the top bar once a page right below it has scrolled");
            });
        } finally {
            host.runOnMainSync(hub::finish);
            host.waitForIdleSync();
        }
    }

    private static View headerFrame(View decor) {
        View back = decor.findViewWithTag("toolkit-page-back");
        View frame = back;
        while (frame != null && !"PageHeaderFrame".equals(frame.getClass().getSimpleName()))
            frame = frame.getParent() instanceof View parent ? parent : null;
        return frame;
    }

    private static boolean isInside(View view, View ancestor) {
        for (View at = view; at != null; at = at.getParent() instanceof View parent ? parent : null)
            if (at == ancestor) return true;
        return false;
    }

    private static View findDescription(View node, String description) {
        if (description.contentEquals(node.getContentDescription() == null ? "" : node.getContentDescription())) return node;
        if (node instanceof ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = findDescription(group.getChildAt(i), description);
                if (found != null) return found;
            }
        return null;
    }

    /** The first shown scroll view below the top bar that has room to scroll. */
    private static View firstScrollable(View node, View frame) {
        if (node == frame) return null;
        if (node instanceof android.widget.ScrollView scroll && scroll.isShown() && scroll.canScrollVertically(1))
            return scroll;
        if (node instanceof ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = firstScrollable(group.getChildAt(i), frame);
                if (found != null) return found;
            }
        return null;
    }

    private static void onUi(Instrumentation host, Runnable check) {
        java.util.concurrent.atomic.AtomicReference<Throwable> failure = new java.util.concurrent.atomic.AtomicReference<>();
        host.runOnMainSync(() -> {
            try { check.run(); }
            catch (RuntimeException | AssertionError error) { failure.set(error); }
        });
        if (failure.get() != null) throw new AssertionError(failure.get().getMessage(), failure.get());
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
