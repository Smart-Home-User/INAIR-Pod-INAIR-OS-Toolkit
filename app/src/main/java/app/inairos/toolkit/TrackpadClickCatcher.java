package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.PixelFormat;
import android.graphics.Point;
import android.hardware.display.DisplayManager;
import android.os.Handler;
import android.os.SystemClock;
import android.util.Log;
import android.view.Choreographer;
import android.view.Display;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import java.lang.reflect.Method;

/**
 * Trackpad taps in apps built with Flutter. INAIR delivers Toolkit's left click to
 * app windows as a touch-style DOWN/UP with tool type mouse and no button pressed (its XRDisplayPanel sends button 1
 * through onFingerActionDown, and MouseStateManager resets the button state on DOWN); ordinary apps click on UP anyway,
 * but Flutter drops a mouse tap without a pressed button. INAIR patches this for one app only.
 *
 * <p>Catch and re-send: when the cursor is over a Flutter app, the helper first puts an invisible, touchable,
 * not-focusable window over that app's display (the same kind as the Window Controls shield), waits until it can take
 * input, then sends the click. INAIR's DOWN/UP lands on this window instead of the app, which gives the spot. The window
 * is removed and one normal left click (DOWN with the primary button, BUTTON_PRESS, BUTTON_RELEASE, UP; mouse source) is
 * injected there. If the window never becomes ready the click goes as it always did; if no click arrives (it went to
 * another window) nothing is sent. Main thread only; at most one click at a time.
 */
final class TrackpadClickCatcher {
    interface Host {
        boolean enabled();
        /** {display, width, height} of the INAIR app window that has focus, or null. */
        int[] target();
        /** The app shown on that display, or null. */
        String packageOn(int display);
        /** Targets the display and injects the event asynchronously; recycles it. */
        boolean inject(MotionEvent event, int display);
        /** Whether that app is built with Flutter (the emulator check supplies its own answer). */
        default boolean isFlutter(Context context, String packageName) {
            return FlutterApps.isFlutter(context, packageName);
        }
        /** The catching window's type: a system window in the helper (an overlay in the emulator check). */
        default int windowType() { return WindowManager.LayoutParams.TYPE_SYSTEM_DIALOG; }
    }

    static final String TAG = "INAIRClickFix";
    /** Longest wait for the catching window to take input before the click goes the normal way. */
    static final long READY_TIMEOUT_MS = 250L;
    /** Longest wait for INAIR's click to arrive once it was sent. */
    static final long CATCH_TIMEOUT_MS = 450L;
    /** Between the re-sent press and release, as a real click. */
    static final long CLICK_GAP_MS = 40L;

    private final Context context;
    private final Handler main;
    private final Host host;
    private View shield;
    private WindowManager windows;
    private int display = -1;
    private long generation;
    private boolean sent, caughtDown;
    private float downX, downY;
    private Runnable readyTimeout, catchTimeout;

    TrackpadClickCatcher(Context context, Handler main, Host host) {
        this.context = context;
        this.main = main;
        this.host = host;
    }

    boolean busy() { return shield != null; }

    /** True when it took the click; it then sends it itself ({@code send}) once its window is ready. */
    boolean take(int button, Runnable send) {
        if (button != 1 || shield != null || context == null || android.os.Build.VERSION.SDK_INT < 30
                || !host.enabled()) return false;
        int[] target = host.target();
        if (target == null) return false;
        String packageName = host.packageOn(target[0]);
        if (packageName == null || !host.isFlutter(context, packageName)) return false;
        long owner = ++generation;
        if (!addShield(target[0], owner, send)) return false;
        sent = false;
        caughtDown = false;
        readyTimeout = () -> {
            if (owner != generation || sent) return;
            Log.i(TAG, "Catching window not ready in " + READY_TIMEOUT_MS + " ms; click sent as before");
            removeShield();
            send.run();
        };
        main.postDelayed(readyTimeout, READY_TIMEOUT_MS);
        return true;
    }

    // The catching window is invisible and only takes INAIR's one click; it is not a control, so no performClick.
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    @androidx.annotation.RequiresApi(30)
    private boolean addShield(int displayId, long owner, Runnable send) {
        try {
            DisplayManager displays = context.getSystemService(DisplayManager.class);
            Display target = displays == null ? null : displays.getDisplay(displayId);
            if (target == null) return false;
            int type = host.windowType();
            Context wc = context.createDisplayContext(target).createWindowContext(type, null);
            WindowManager manager = wc.getSystemService(WindowManager.class);
            if (manager == null) return false;
            View view = new View(wc) {
                private boolean drawn;
                @Override protected void onDraw(Canvas canvas) {
                    super.onDraw(canvas);
                    if (drawn) return;
                    drawn = true;
                    // Drawn; two more frames so the window is registered for input before the click goes out.
                    Choreographer.getInstance().postFrameCallback(first ->
                            Choreographer.getInstance().postFrameCallback(second -> ready(owner, send)));
                }
                @Override public boolean onTouchEvent(MotionEvent event) { caught(owner, event); return true; }
                @Override public boolean onGenericMotionEvent(MotionEvent event) { return true; }
                @Override public boolean onHoverEvent(MotionEvent event) { return true; }
            };
            view.setWillNotDraw(false);
            view.setBackgroundColor(0x01000000);
            Point size = new Point();
            target.getRealSize(size);
            WindowManager.LayoutParams params = new WindowManager.LayoutParams(size.x, size.y, type,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                            | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                    PixelFormat.TRANSLUCENT);
            params.gravity = Gravity.TOP | Gravity.START;
            params.windowAnimations = 0;
            params.setTitle("INAIR OS Toolkit Click Catcher");
            manager.addView(view, params);
            shield = view;
            windows = manager;
            display = displayId;
            return true;
        } catch (RuntimeException unavailable) {
            Log.w(TAG, "Catching window unavailable; click sent as before");
            return false;
        }
    }

    private void ready(long owner, Runnable send) {
        if (owner != generation || sent || shield == null) return;
        sent = true;
        if (readyTimeout != null) main.removeCallbacks(readyTimeout);
        send.run();
        catchTimeout = () -> {
            if (owner != generation) return;
            if (caughtDown) {
                Log.i(TAG, "INAIR's click had no UP in " + CATCH_TIMEOUT_MS + " ms; re-sending it anyway");
                finish(true);
            } else {
                Log.i(TAG, "No click arrived on the Flutter app's window; it went elsewhere");
                finish(false);
            }
        };
        main.postDelayed(catchTimeout, CATCH_TIMEOUT_MS);
    }

    private void caught(long owner, MotionEvent event) {
        if (owner != generation) return;
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN && !caughtDown) {
            caughtDown = true;
            downX = event.getRawX();
            downY = event.getRawY();
        } else if (action == MotionEvent.ACTION_UP && caughtDown) {
            finish(true);
        } else if (action == MotionEvent.ACTION_CANCEL) {
            finish(caughtDown);
        }
    }

    private void finish(boolean resend) {
        int target = display;
        float x = downX, y = downY;
        long owner = ++generation;
        if (catchTimeout != null) main.removeCallbacks(catchTimeout);
        if (readyTimeout != null) main.removeCallbacks(readyTimeout);
        removeShield();
        if (!resend) return;
        // Let the window leave input before the click goes to the app under it.
        Choreographer.getInstance().postFrameCallback(first -> Choreographer.getInstance().postFrameCallback(second -> {
            if (owner != generation) return;
            sendClick(target, x, y);
        }));
    }

    private void sendClick(int target, float x, float y) {
        long down = SystemClock.uptimeMillis();
        boolean ok = host.inject(mouseEvent(MotionEvent.ACTION_DOWN, down, down, x, y, MotionEvent.BUTTON_PRIMARY, 0),
                target);
        ok &= host.inject(mouseEvent(MotionEvent.ACTION_BUTTON_PRESS, down, down, x, y, MotionEvent.BUTTON_PRIMARY,
                MotionEvent.BUTTON_PRIMARY), target);
        long owner = generation;
        boolean pressed = ok;
        main.postDelayed(() -> {
            long up = SystemClock.uptimeMillis();
            boolean released = host.inject(mouseEvent(MotionEvent.ACTION_BUTTON_RELEASE, down, up, x, y, 0,
                    MotionEvent.BUTTON_PRIMARY), target);
            released &= host.inject(mouseEvent(MotionEvent.ACTION_UP, down, up, x, y, 0, 0), target);
            Log.i(TAG, "Re-sent the Trackpad click as a normal left click on display " + target
                    + " pressed=" + pressed + " released=" + released + (owner == generation ? "" : " (newer click)"));
        }, CLICK_GAP_MS);
    }

    /** A one-pointer mouse event: tool type mouse, mouse source, the given button state and action button. */
    static MotionEvent mouseEvent(int action, long downTime, long eventTime, float x, float y, int buttonState,
            int actionButton) {
        MotionEvent.PointerProperties properties = new MotionEvent.PointerProperties();
        properties.id = 0;
        properties.toolType = MotionEvent.TOOL_TYPE_MOUSE;
        MotionEvent.PointerCoords coords = new MotionEvent.PointerCoords();
        coords.x = x;
        coords.y = y;
        coords.pressure = buttonState != 0 ? 1f : 0f;
        coords.size = 1f;
        MotionEvent event = MotionEvent.obtain(downTime, eventTime, action, 1,
                new MotionEvent.PointerProperties[]{properties}, new MotionEvent.PointerCoords[]{coords},
                0, buttonState, 1f, 1f, 0, 0, InputDevice.SOURCE_MOUSE, 0);
        if (actionButton != 0) setActionButton(event, actionButton);
        return event;
    }

    private static Method actionButtonSetter;

    // Runs in the shell helper (hidden APIs allowed); without it the press/release just carry no action button.
    @android.annotation.SuppressLint("DiscouragedPrivateApi")
    private static void setActionButton(MotionEvent event, int button) {
        try {
            if (actionButtonSetter == null) {
                actionButtonSetter = MotionEvent.class.getDeclaredMethod("setActionButton", int.class);
                actionButtonSetter.setAccessible(true);
            }
            actionButtonSetter.invoke(event, button);
        } catch (ReflectiveOperationException | RuntimeException unavailable) {
            // BUTTON_PRESS/RELEASE then carry no action button; Flutter reads only DOWN/UP and the button state.
        }
    }

    /** Teardown (controller stopped, helper destroyed): drops a click in progress and removes the window. */
    void cancel() {
        generation++;
        if (readyTimeout != null) main.removeCallbacks(readyTimeout);
        if (catchTimeout != null) main.removeCallbacks(catchTimeout);
        removeShield();
    }

    private void removeShield() {
        View old = shield;
        WindowManager manager = windows;
        shield = null;
        windows = null;
        display = -1;
        if (old == null || manager == null) return;
        try { manager.removeViewImmediate(old); }
        catch (RuntimeException alreadyGone) { /* Own window only. */ }
    }
}
