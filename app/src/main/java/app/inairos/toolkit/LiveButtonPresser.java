package app.inairos.toolkit;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.UiAutomation;
import android.os.Build;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.util.SparseArray;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

import androidx.annotation.RequiresApi;

import org.lsposed.hiddenapibypass.HiddenApiBypass;

import java.lang.reflect.Field;
import java.util.ArrayDeque;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

/**
 * Helper-side (shell/root) presser for {@link LiveButtonPlan}. Opens Android's accessibility
 * automation connection for one shortcut, presses the plan's buttons by exact label in the plan's
 * one app, then disconnects. The connection keeps the user's accessibility services running
 * (FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES). Only the plan's fixed labels are ever compared or
 * logged; no other screen text is read into logs. Runs on the calling (binder) thread; blocking.
 * Android 11+ (windows on all displays); the launcher itself only runs on the Pod's Android 14.
 */
@RequiresApi(Build.VERSION_CODES.R)
final class LiveButtonPresser {
    private static final String TAG = "INAIRLiveButtons";
    private static final AtomicBoolean RUNNING = new AtomicBoolean();
    private static final int FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES = 1;
    private static final long POLL_MS = 200L;
    private static final long SETTLE_MS = 300L;
    private static final int MAX_NODES = 1500;
    /** How long the screen share / camera may take to come on after the last press. A camera can
     *  take several seconds (Grok's camera library retries the lens first). */
    static final long SHARE_CONFIRM_MS = 5_000L, CAMERA_CONFIRM_MS = 10_000L;
    private static final long CAPTURE_POLL_MS = 250L;
    /** Longest a single state read may take. */
    private static final long CAPTURE_QUERY_MS = 2_500L;

    /** Reads whether an app has a capture on (screen share or camera): TRUE, FALSE or null. */
    interface CaptureState {
        Boolean active(LiveButtonPlan.Capture kind, String packageName, long timeoutMs)
                throws InterruptedException;
    }

    /**
     * Presses the plan's steps. Returns "accepted", "busy" (another press is running),
     * "automation_unavailable", "button_missing", "cancelled" or "interrupted"; for a plan with a
     * {@link LiveButtonPlan#capture} also "already_on" (that app already has it on, so nothing was
     * pressed), "capture_state_unknown" (couldn't tell, so it stopped there) or "capture_unconfirmed"
     * (pressed, but it didn't come on in time). The first step waits up to
     * {@code firstWaitMs} (the app is still opening); later steps {@code nextWaitMs}.
     * {@code stillWanted} and the overall deadline are checked during each scan and again right
     * before every press, so a Stop or a slow screen never leads to a late press.
     * {@code captureState} reads {@link ScreenShareState} / {@link CameraUseState} outside tests.
     * Gemini's buttons are toggles that Android can't read, so a share or camera started by someone
     * else in the instant between the last check and the press can still be turned off; the check
     * runs right before each press to keep that window as short as possible.
     */
    static String press(LiveButtonPlan plan, long firstWaitMs, long nextWaitMs,
            BooleanSupplier stillWanted, CaptureState captureState) {
        if (!RUNNING.compareAndSet(false, true)) return "busy";
        long hardDeadline = SystemClock.uptimeMillis() + firstWaitMs
                + nextWaitMs * Math.max(0, plan.steps.size() - 1);
        HandlerThread thread = new HandlerThread("INAIRLiveButtons");
        UiAutomation ui = null;
        boolean connected = false;
        try {
            if (!stillWanted.getAsBoolean()) return "cancelled";
            String capture = captureCheck(plan, captureState);
            if (capture != null) return capture;
            if (!stillWanted.getAsBoolean()) return "cancelled";
            thread.start();
            Object connection = HiddenApiBypass.newInstance(
                    Class.forName("android.app.UiAutomationConnection"));
            ui = (UiAutomation) HiddenApiBypass.newInstance(UiAutomation.class,
                    thread.getLooper(), connection);
            HiddenApiBypass.invoke(UiAutomation.class, ui, "connect",
                    FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES);
            connected = true;
            AccessibilityServiceInfo info = ui.getServiceInfo();
            if (info == null) return "automation_unavailable";
            info.flags |= AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS;
            ui.setServiceInfo(info);
            for (int i = 0; i < plan.steps.size(); i++) {
                LiveButtonPlan.Step step = plan.steps.get(i);
                long stepDeadline = Math.min(hardDeadline, SystemClock.uptimeMillis()
                        + (i == 0 ? firstWaitMs : nextWaitMs));
                String result = pressStep(ui, plan, step, stepDeadline, stillWanted, captureState);
                if (!"accepted".equals(result)) {
                    Log.w(TAG, "Step " + (i + 1) + " \"" + step.label() + "\": " + result);
                    return result;
                }
            }
            return plan.capture != null ? confirmCapture(plan, stillWanted, captureState) : "accepted";
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return "interrupted";
        } catch (ReflectiveOperationException | RuntimeException failure) {
            Log.w(TAG, "Accessibility automation unavailable: " + failure.getClass().getSimpleName());
            return "automation_unavailable";
        } finally {
            if (ui != null) release(ui, connected);
            thread.quitSafely();
            RUNNING.set(false);
        }
    }

    /**
     * Presses one row of an app's own menu by its view id: once automation is connected,
     * {@code reveal} asks the app to show the menu, then the enabled, visible, clickable node with
     * {@code viewId} in {@code packageName}'s windows on {@code displayId} is clicked, waiting up to
     * {@code waitMs} for it. Only that view id is compared; no screen text is read or logged.
     * Returns "accepted", "busy", "automation_unavailable", "button_missing", "cancelled" or
     * "interrupted". Blocking; never call it on the main thread.
     */
    static String clickViewOnDisplay(String packageName, int displayId, String viewId,
            long waitMs, BooleanSupplier stillWanted, Runnable reveal) {
        if (!RUNNING.compareAndSet(false, true)) return "busy";
        HandlerThread thread = new HandlerThread("INAIRLiveButtons");
        UiAutomation ui = null;
        boolean connected = false;
        try {
            if (!stillWanted.getAsBoolean()) return "cancelled";
            thread.start();
            Object connection = HiddenApiBypass.newInstance(
                    Class.forName("android.app.UiAutomationConnection"));
            ui = (UiAutomation) HiddenApiBypass.newInstance(UiAutomation.class,
                    thread.getLooper(), connection);
            HiddenApiBypass.invoke(UiAutomation.class, ui, "connect",
                    FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES);
            connected = true;
            AccessibilityServiceInfo info = ui.getServiceInfo();
            if (info == null) return "automation_unavailable";
            info.flags |= AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
                    | AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS;
            ui.setServiceInfo(info);
            if (!stillWanted.getAsBoolean()) return "cancelled";
            reveal.run();
            long deadline = SystemClock.uptimeMillis() + waitMs;
            while (true) {
                if (!stillWanted.getAsBoolean()) return "cancelled";
                AccessibilityNodeInfo row = findView(ui, packageName, displayId, viewId);
                // Last check right before acting: never press after a Stop or a newer request.
                if (row != null && stillWanted.getAsBoolean()
                        && row.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    return "accepted";
                }
                long remaining = deadline - SystemClock.uptimeMillis();
                if (remaining <= 0) return "button_missing";
                Thread.sleep(Math.min(POLL_MS, remaining));
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return "interrupted";
        } catch (ReflectiveOperationException | RuntimeException failure) {
            Log.w(TAG, "Accessibility automation unavailable: " + failure.getClass().getSimpleName());
            return "automation_unavailable";
        } finally {
            if (ui != null) release(ui, connected);
            thread.quitSafely();
            RUNNING.set(false);
        }
    }

    private static AccessibilityNodeInfo findView(UiAutomation ui, String packageName,
            int displayId, String viewId) {
        List<AccessibilityWindowInfo> windows = ui.getWindowsOnAllDisplays().get(displayId);
        if (windows == null) return null;
        for (AccessibilityWindowInfo window : windows) {
            AccessibilityNodeInfo root = window.getRoot();
            if (root == null || !packageName.contentEquals(String.valueOf(root.getPackageName())))
                continue;
            for (AccessibilityNodeInfo node : root.findAccessibilityNodeInfosByViewId(viewId)) {
                if (node.isClickable() && node.isEnabled() && node.isVisibleToUser()) return node;
            }
        }
        return null;
    }

    /**
     * Disconnects and drops everything this connection left in the helper process: Android's
     * cached copies of the screens it read, its connection entry, and its callback thread.
     * Android's own disconnect skips the thread when the connection never finished (another
     * automation client was using it), and its asynchronous cache removal runs on the callback
     * thread that disconnect then stops, so these are done here explicitly.
     */
    private static void release(UiAutomation ui, boolean connected) {
        int connectionId = -1;
        if (connected) {
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) ui.clearCache();
            } catch (RuntimeException ignored) { }
            if (field(ui, "mConnectionId") instanceof Integer id) connectionId = id;
        }
        try { HiddenApiBypass.invoke(UiAutomation.class, ui, "disconnect"); }
        catch (ReflectiveOperationException | RuntimeException ignored) { }
        if (connectionId >= 0) {
            try {
                HiddenApiBypass.invoke(Class.forName(
                        "android.view.accessibility.AccessibilityInteractionClient"),
                        null, "removeConnection", connectionId);
            } catch (ReflectiveOperationException | RuntimeException ignored) { }
        }
        if (field(ui, "mRemoteCallbackThread") instanceof HandlerThread callbackThread)
            callbackThread.quit();
    }

    private static Object field(UiAutomation ui, String name) {
        try {
            for (Field field : HiddenApiBypass.getInstanceFields(UiAutomation.class)) {
                if (!name.equals(field.getName())) continue;
                field.setAccessible(true);
                return field.get(ui);
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) { }
        return null;
    }

    private static String captureName(LiveButtonPlan plan) {
        return plan.capture == LiveButtonPlan.Capture.CAMERA ? "Camera" : "Screen share";
    }

    /**
     * For a plan whose launch would end a capture that is already on
     * ({@link LiveButtonPlan#launchEndsCapture}): null when the launch may go ahead, otherwise the
     * result to stop with ("already_on", "capture_state_unknown" or "interrupted"). Nothing is
     * launched or pressed in that case.
     */
    static String checkBeforeLaunch(LiveButtonPlan plan, CaptureState captureState) {
        try {
            String result = captureCheck(plan, captureState);
            if ("already_on".equals(result)) Log.i(TAG, "Not reopening " + plan.watchPackage
                    + ": that would turn off its " + captureName(plan).toLowerCase(java.util.Locale.ROOT));
            return result;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return "interrupted";
        }
    }

    /**
     * For a plan with a capture: null when pressing may go ahead (the app doesn't have it on),
     * otherwise the result to stop with. A capture toggle is never pressed blind.
     */
    private static String captureCheck(LiveButtonPlan plan, CaptureState captureState)
            throws InterruptedException {
        if (plan.capture == null) return null;
        Boolean on = captureState.active(plan.capture, plan.watchPackage, CAPTURE_QUERY_MS);
        if (on == null) return "capture_state_unknown";
        if (on) {
            Log.i(TAG, captureName(plan) + " already on; nothing pressed");
            return "already_on";
        }
        return null;
    }

    /** After the last press: the capture must come on (Android's capture prompt closes by itself here). */
    private static String confirmCapture(LiveButtonPlan plan, BooleanSupplier stillWanted,
            CaptureState captureState) throws InterruptedException {
        long deadline = SystemClock.uptimeMillis() + (plan.capture == LiveButtonPlan.Capture.CAMERA
                ? CAMERA_CONFIRM_MS : SHARE_CONFIRM_MS);
        while (true) {
            if (!stillWanted.getAsBoolean()) return "cancelled";
            long remaining = deadline - SystemClock.uptimeMillis();
            if (remaining <= 0) return "capture_unconfirmed";
            // Each read gets only the time left, so the wait never runs past the deadline.
            if (Boolean.TRUE.equals(captureState.active(plan.capture, plan.watchPackage,
                    Math.min(CAPTURE_QUERY_MS, remaining)))) {
                Log.i(TAG, captureName(plan) + " confirmed");
                return "accepted";
            }
            remaining = deadline - SystemClock.uptimeMillis();
            if (remaining <= 0) return "capture_unconfirmed";
            Thread.sleep(Math.min(CAPTURE_POLL_MS, remaining));
        }
    }

    private static String pressStep(UiAutomation ui, LiveButtonPlan plan, LiveButtonPlan.Step step,
            long deadline, BooleanSupplier stillWanted, CaptureState captureState)
            throws InterruptedException {
        String watchPackage = plan.watchPackage;
        BooleanSupplier keepScanning = () -> stillWanted.getAsBoolean()
                && SystemClock.uptimeMillis() < deadline;
        while (true) {
            if (!stillWanted.getAsBoolean()) return "cancelled";
            if (SystemClock.uptimeMillis() >= deadline) return "button_missing";
            Scan scan = scan(ui, watchPackage, step.label(), step.skipWhenVisible(), keepScanning);
            if (scan == null) return stillWanted.getAsBoolean() ? "button_missing" : "cancelled";
            if (scan.skipVisible) {
                Log.i(TAG, "\"" + step.label() + "\" not needed");
                return "accepted";
            }
            AccessibilityNodeInfo target = scan.target;
            if (target != null) {
                if (step.skipWhenChecked() && target.isCheckable() && target.isChecked()) {
                    Log.i(TAG, "\"" + step.label() + "\" already on");
                    return "accepted";
                }
                // Last check before acting: never press after a Stop, past the deadline, or
                // while the app already has the capture on (the press would turn it off).
                if (!stillWanted.getAsBoolean()) return "cancelled";
                if (SystemClock.uptimeMillis() >= deadline) return "button_missing";
                String capture = captureCheck(plan, captureState);
                if (capture != null) return capture;
                // The state read can take a moment: Stop and the deadline are checked again after it.
                if (!stillWanted.getAsBoolean()) return "cancelled";
                if (SystemClock.uptimeMillis() >= deadline) return "button_missing";
                if (Thread.currentThread().isInterrupted()) return "interrupted";
                if (target.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    Log.i(TAG, "Pressed \"" + step.label() + "\"");
                    Thread.sleep(SETTLE_MS);
                    return "accepted";
                }
            }
            long remaining = deadline - SystemClock.uptimeMillis();
            if (remaining <= 0) return "button_missing";
            Thread.sleep(Math.min(POLL_MS, remaining));
        }
    }

    private record Scan(AccessibilityNodeInfo target, boolean skipVisible) { }

    /**
     * The enabled, visible, clickable button with the label in the app's windows, on any display.
     * Null when {@code keepScanning} turns false part-way (Stop or deadline). Without a skip label
     * the scan ends at the first match; with one it reads the app's windows to the end, since the
     * skip button can be in a later window (a pop-up over the screen holding the target).
     */
    private static Scan scan(UiAutomation ui, String watchPackage, String label, String skipLabel,
            BooleanSupplier keepScanning) {
        AccessibilityNodeInfo target = null;
        SparseArray<List<AccessibilityWindowInfo>> displays = ui.getWindowsOnAllDisplays();
        for (int d = 0; d < displays.size(); d++) {
            List<AccessibilityWindowInfo> windows = displays.valueAt(d);
            if (windows == null) continue;
            for (AccessibilityWindowInfo window : windows) {
                if (!keepScanning.getAsBoolean()) return null;
                AccessibilityNodeInfo root = window.getRoot();
                if (root == null || !watchPackage.contentEquals(String.valueOf(root.getPackageName())))
                    continue;
                ArrayDeque<AccessibilityNodeInfo> queue = new ArrayDeque<>();
                queue.add(root);
                int seen = 0;
                while (!queue.isEmpty() && seen++ < MAX_NODES) {
                    if ((seen & 31) == 0 && !keepScanning.getAsBoolean()) return null;
                    AccessibilityNodeInfo node = queue.removeFirst();
                    if (node.isClickable() && node.isEnabled() && node.isVisibleToUser()) {
                        if (skipLabel != null && named(node, skipLabel)) return new Scan(null, true);
                        if (target == null && named(node, label)) {
                            target = node;
                            if (skipLabel == null) return new Scan(target, false);
                        }
                    }
                    for (int c = 0; c < node.getChildCount(); c++) {
                        AccessibilityNodeInfo child = node.getChild(c);
                        if (child != null) queue.addLast(child);
                    }
                }
            }
        }
        return new Scan(target, false);
    }

    /** The node's own description or text, or a direct child's, equals the label exactly. */
    private static boolean named(AccessibilityNodeInfo node, String label) {
        if (label.contentEquals(String.valueOf(node.getContentDescription()))
                || label.contentEquals(String.valueOf(node.getText()))) return true;
        for (int c = 0; c < node.getChildCount(); c++) {
            AccessibilityNodeInfo child = node.getChild(c);
            if (child != null && (label.contentEquals(String.valueOf(child.getContentDescription()))
                    || label.contentEquals(String.valueOf(child.getText())))) return true;
        }
        return false;
    }

    private LiveButtonPresser() { }
}
