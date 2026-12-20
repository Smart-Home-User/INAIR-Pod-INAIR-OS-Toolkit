package app.inairos.toolkit;

import android.annotation.SuppressLint;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.UiAutomation;
import android.os.Build;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.view.Display;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import org.lsposed.hiddenapibypass.HiddenApiBypass;
import java.util.List;
import java.util.function.BooleanSupplier;

/** One foreground navigation request. Never reads device names or injects blind taps. */
@SuppressLint({"PrivateApi", "NewApi"})
final class PodCastNavigator {
    static final String OPENED = "opened", CANCELLED = "cancelled";
    static final String UNAVAILABLE = "Open Cast from INAIR's Pod home screen";
    static final String UNCONFIRMED = "Couldn’t confirm that Cast opened. Check the Pod screen.";
    private static final String PACKAGE = "com.android.dplauncher3";
    private static final String CAST_BUTTON = PACKAGE + ":id/btn_miracast";
    private static final String[] CAST_PAGES = {"page_searching", "page_no_device",
            "page_connecting", "page_result", "page_help"};

    /** Time to find and click INAIR's Cast button, then for its Cast page to show; poll interval. */
    static final long BUTTON_WAIT_MS = 4000L, PAGE_WAIT_MS = 3000L, POLL_MS = 50L;
    private static final String TAG = "INAIRPodCast";

    private PodCastNavigator() {}

    /** One line per Cast tap with how long each step took (ms from the start; -1 = never reached). */
    static final class Timing {
        final long start = SystemClock.uptimeMillis();
        long connected = -1, windows = -1, button = -1, clicked = -1;
        int rounds;
        long firstRoot = -1, page = -1;
        int launcher = -1;
        String action = "none";
        long since() { return SystemClock.uptimeMillis() - start; }
        String done(String result) {
            if (UNAVAILABLE.equals(result) && ("accepted".equals(action) || "uncertain".equals(action)))
                result = UNCONFIRMED;
            android.util.Log.i(TAG, "Pod Cast " + (OPENED.equals(result) ? "opened" : CANCELLED.equals(result)
                    ? "cancelled" : UNCONFIRMED.equals(result) ? "unconfirmed" : "unavailable") + " connectMs=" + connected + " hubMs=" + windows + " buttonMs="
                    + button + " clickMs=" + clicked + " totalMs=" + since() + " rounds=" + rounds + " action=" + action
                    + " pageMs=" + page + " rootMs=" + firstRoot + " lookup=" + (Build.VERSION.SDK_INT >= 34 ? "active" : "list"));
            return result;
        }
    }

    static String open(BooleanSupplier allowed) {
        if (!allowed.getAsBoolean()) return CANCELLED;
        // Older Android cannot explicitly restrict accessibility windows by display.
        if (Build.VERSION.SDK_INT < 30) return UNAVAILABLE;
        Timing timing = new Timing();
        HandlerThread callbacks = new HandlerThread("PodCastNavigation");
        callbacks.start();
        UiAutomation ui = null;
        try {
            Object connection = HiddenApiBypass.newInstance(
                    Class.forName("android.app.UiAutomationConnection"));
            ui = (UiAutomation) HiddenApiBypass.newInstance(
                    UiAutomation.class, callbacks.getLooper(), connection);
            HiddenApiBypass.invoke(UiAutomation.class, ui, "connect",
                    UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES);
            if (!allowed.getAsBoolean()) return timing.done(CANCELLED);
            AccessibilityServiceInfo info = ui.getServiceInfo();
            if (info == null) return timing.done(UNAVAILABLE);
            info.flags |= AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS
                    | AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS;
            ui.setServiceInfo(info);
            timing.connected = timing.since();
            // Give Home one poll to settle after Widget Deck disappears. Never carry a
            // button across that transition. Only a fresh button may consume the tap.
            long deadline = SystemClock.uptimeMillis() + BUTTON_WAIT_MS;
            boolean clicked = false;
            while (SystemClock.uptimeMillis() < deadline) {
                if (Thread.currentThread().isInterrupted() || !allowed.getAsBoolean())
                    return timing.done(CANCELLED);
                int outcome = inspect(ui, allowed, !clicked, timing, deadline);
                if (!allowed.getAsBoolean() || Thread.currentThread().isInterrupted())
                    return timing.done(CANCELLED);
                if (outcome == 2) {
                    timing.page = timing.since();
                    // The owner may have opened the page before or during our request.
                    return timing.done("accepted".equals(timing.action) ? OPENED : CANCELLED);
                }
                if (outcome < 0) return timing.done(UNAVAILABLE);
                if (outcome == 1) {
                    clicked = true;
                    timing.clicked = timing.since();
                    deadline = SystemClock.uptimeMillis() + PAGE_WAIT_MS;
                }
                Thread.sleep(POLL_MS);
            }
            return timing.done(UNAVAILABLE);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return timing.done(CANCELLED);
        } catch (ReflectiveOperationException | RuntimeException unavailable) {
            return timing.done(UNAVAILABLE);
        } finally {
            if (ui != null) try {
                HiddenApiBypass.invoke(UiAutomation.class, ui, "disconnect");
            } catch (ReflectiveOperationException | RuntimeException ignored) {}
            callbacks.quitSafely();
        }
    }

    // -1 = foreground lost, 0 = not yet, 1 = click attempted, 2 = Cast visible.
    private static int inspect(UiAutomation ui, BooleanSupplier allowed, boolean mayClick,
                               Timing timing, long deadline) {
        timing.rounds++;
        AccessibilityNodeInfo root = hubRoot(ui, timing);
        if (root == null) return timing.launcher < 0 ? 0 : -1;
        try {
            int id = root.getWindowId();
            if (timing.launcher < 0) {
                timing.launcher = id;
                timing.windows = timing.since();
                return 0;
            }
            if (id != timing.launcher) return -1;
            // The old Home button can coexist with an incoming fragment. Give the
            // page priority, even if the user got there while Home was settling.
            if (castVisible(root)) {
                AccessibilityNodeInfo current = hubRoot(ui, timing);
                if (current == null) return -1;
                try {
                    if (current.getWindowId() != id) return -1;
                    return castVisible(current) && SystemClock.uptimeMillis() < deadline ? 2 : 0;
                } finally { current.recycle(); }
            }
            if (!mayClick || !allowed.getAsBoolean() || SystemClock.uptimeMillis() >= deadline) return 0;
            List<AccessibilityNodeInfo> buttons = root.findAccessibilityNodeInfosByViewId(CAST_BUTTON);
            try {
                if (buttons.size() != 1 || !validButton(buttons.get(0), id)) return 0;
                AccessibilityNodeInfo fresh = hubRoot(ui, timing);
                if (fresh == null) return -1;
                try {
                    if (fresh.getWindowId() != id) return -1;
                    if (!allowed.getAsBoolean()) return 0;
                    List<AccessibilityNodeInfo> current = fresh.findAccessibilityNodeInfosByViewId(CAST_BUTTON);
                    try {
                        if (current.size() != 1) return 0;
                        AccessibilityNodeInfo button = current.get(0);
                        if (!validButton(button, id)) return 0;
                        // Queries can block while a dialog takes focus.
                        AccessibilityNodeInfo foreground = hubRoot(ui, timing);
                        if (foreground == null) return -1;
                        try {
                            if (foreground.getWindowId() != id) return -1;
                            if (castVisible(foreground)) return 0;
                        } finally { foreground.recycle(); }
                        if (!allowed.getAsBoolean() || Thread.currentThread().isInterrupted()
                                || SystemClock.uptimeMillis() >= deadline) return 0;
                        timing.button = timing.since();
                        timing.action = "uncertain";
                        timing.action = button.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                                ? "accepted" : "rejected";
                        return 1;
                    } finally { for (AccessibilityNodeInfo button : current) button.recycle(); }
                } finally { fresh.recycle(); }
            } finally { for (AccessibilityNodeInfo button : buttons) button.recycle(); }
        } finally { root.recycle(); }
    }

    private static boolean matches(AccessibilityNodeInfo node, int window, String resource) {
        if (!node.refresh() || node.getWindowId() != window
                || !resource.equals(node.getViewIdResourceName()) || !node.isVisibleToUser()) return false;
        CharSequence owner = node.getPackageName();
        return owner != null && PACKAGE.contentEquals(owner);
    }

    private static boolean validButton(AccessibilityNodeInfo button, int window) {
        return matches(button, window, CAST_BUTTON) && button.isEnabled() && button.isClickable();
    }

    // Listing every display can block on a missing secondary display for five
    // seconds. On API 34+ invalidate the automation cache for each focused lookup.
    private static AccessibilityNodeInfo hubRoot(UiAutomation ui, Timing timing) {
        boolean focused = Build.VERSION.SDK_INT >= 34;
        AccessibilityNodeInfo root;
        int listedId = -1;
        if (focused) {
            if (!ui.clearCache()) return null;
            root = ui.getRootInActiveWindow();
        } else {
            List<AccessibilityWindowInfo> windows = ui.getWindowsOnAllDisplays().get(Display.DEFAULT_DISPLAY);
            if (windows == null) return null;
            try {
                if (windows.isEmpty()) return null;
                AccessibilityWindowInfo top = windows.get(0);
                if (top.getType() != AccessibilityWindowInfo.TYPE_APPLICATION
                        || top.getDisplayId() != Display.DEFAULT_DISPLAY
                        || !top.isActive() || !top.isFocused()) return null;
                listedId = top.getId();
                root = top.getRoot();
            } finally {
                for (AccessibilityWindowInfo window : windows) window.recycle();
            }
        }
        if (root == null) return null;
        if (timing.firstRoot < 0) timing.firstRoot = timing.since();
        boolean keep = false;
        try {
            CharSequence owner = root.getPackageName();
            if (owner == null || !PACKAGE.contentEquals(owner) || root.getWindowId() < 0) return null;
            if (!focused && listedId != root.getWindowId()) return null;
            if (focused) {
                AccessibilityWindowInfo window = root.getWindow();
                if (window == null) return null;
                try {
                    if (window.getDisplayId() != Display.DEFAULT_DISPLAY
                            || window.getType() != AccessibilityWindowInfo.TYPE_APPLICATION
                            || window.getId() != root.getWindowId()
                            || !window.isActive() || !window.isFocused()) return null;
                } finally { window.recycle(); }
            }
            keep = true;
            return root;
        } finally {
            if (!keep) root.recycle();
        }
    }

    private static boolean castVisible(AccessibilityNodeInfo root) {
        for (String page : CAST_PAGES) {
            String id = PACKAGE + ":id/" + page;
            List<AccessibilityNodeInfo> nodes = root.findAccessibilityNodeInfosByViewId(id);
            try {
                for (AccessibilityNodeInfo node : nodes)
                    if (matches(node, root.getWindowId(), id)) return true;
            } finally { for (AccessibilityNodeInfo node : nodes) node.recycle(); }
        }
        return false;
    }
}
