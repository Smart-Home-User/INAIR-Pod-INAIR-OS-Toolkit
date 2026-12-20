package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;

/** Full owned frames: no private ViewRoot traversal or continuously running redraw. */
final class NativePopupSurface extends SurfaceView implements SurfaceHolder.Callback {
    interface Content {
        void draw(Canvas canvas, int width, int height);
        default boolean pointer(MotionEvent event) { return true; }
        default void cancelContact() {}
        default boolean containsPointer(float x, float y, int width, int height) { return true; }
        default void outsideClick() {}
        default boolean handlesBack() { return false; }
        default void back() {}
        default boolean key(android.view.KeyEvent event) { return false; }
    }

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable frame = this::paintFrame;
    private Content content;
    private final Runnable unavailable;
    private boolean ready, closed, framePending;
    private final NativePopupLocalEvidence localEvidence = new NativePopupLocalEvidence();
    private enum SurfaceStage { NEW, CREATED, CHANGED, DESTROYED, CLOSED }
    private SurfaceStage diagnosticStage = SurfaceStage.NEW;
    private boolean frameEverPosted;
    private int diagnosticWidth = -1, diagnosticHeight = -1;
    private NativePopupInputTrace inputTrace;
    private static final java.lang.reflect.Method INPUT_DISPLAY_ID = inputDisplayIdMethod();

    NativePopupSurface(Context context, Content content, Runnable unavailable) {
        super(context);
        this.content = content;
        this.unavailable = unavailable;
        getHolder().setFormat(PixelFormat.TRANSLUCENT);
        getHolder().addCallback(this);
        setClickable(true);
        setFocusable(true);
        setFocusableInTouchMode(true);
    }

    @Override public boolean dispatchKeyEvent(android.view.KeyEvent event) {
        if (content != null && content.key(event)) return true;
        if (content != null && content.handlesBack() && event.getKeyCode() == android.view.KeyEvent.KEYCODE_BACK) {
            if (event.getAction() == android.view.KeyEvent.ACTION_UP && !event.isCanceled()) content.back();
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    void traceInput(NativePopupInputTrace trace) {
        if (!BuildConfig.DIAGNOSTICS) return;
        inputTrace = trace;
        if (trace != null) {
            try { logInputTrace(trace.begin()); }
            catch (RuntimeException ignored) { /* Diagnostics never block attachment. */ }
        }
    }

    void requestFrame() {
        if (Looper.myLooper() != main.getLooper()) {
            main.post(this::requestFrame);
            return;
        }
        if (closed || !ready || framePending) return;
        framePending = true;
        main.post(frame);
    }

    @Override public void invalidate() {
        super.invalidate();
        // Existing bitmap-backed panel state changes can use their normal API.
        // Constructor callbacks can precede our field initializers.
        if (main != null) requestFrame();
    }

    @Override public void surfaceCreated(SurfaceHolder holder) {
        if (closed) return;
        ready = true;
        diagnosticStage = SurfaceStage.CREATED;
        Log.i("INAIRNativePopup", "Owned popup surface event: CREATED");
        requestFrame();
    }

    @Override public void surfaceChanged(SurfaceHolder holder, int format, int w, int h) {
        if (!closed && (diagnosticWidth != w || diagnosticHeight != h)) {
            diagnosticWidth = w; diagnosticHeight = h;
            diagnosticStage = SurfaceStage.CHANGED;
            Log.i("INAIRNativePopup", "Owned popup surface event: CHANGED");
        }
        requestFrame();
    }

    @Override public void surfaceDestroyed(SurfaceHolder holder) {
        ready = false;
        if (!closed) {
            diagnosticStage = SurfaceStage.DESTROYED;
            Log.i("INAIRNativePopup", "Owned popup surface event: DESTROYED");
        }
        main.removeCallbacks(frame);
        framePending = false;
        cancelContent(content);
    }

    private void paintFrame() {
        framePending = false;
        Content expected = content;
        if (closed || !ready || expected == null || getWidth() <= 0 || getHeight() <= 0
                || !getHolder().getSurface().isValid()) return;
        Canvas canvas = null;
        boolean failed = false;
        try {
            canvas = getHolder().lockCanvas();
            if (canvas == null) throw new IllegalStateException("Surface frame unavailable");
            // Drawing and input MUST use the same coordinate system.
            if (canvas.getWidth() != getWidth() || canvas.getHeight() != getHeight())
                throw new IllegalStateException("Surface geometry changed");
            canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR);
            expected.draw(canvas, canvas.getWidth(), canvas.getHeight());
        } catch (RuntimeException failure) {
            failed = true;
            Log.w("INAIRNativePopup", "Owned frame unavailable: "
                    + failure.getClass().getSimpleName());
        } finally {
            if (canvas != null) {
                try { getHolder().unlockCanvasAndPost(canvas); frameEverPosted = true; }
                catch (RuntimeException lost) { failed = true; }
            }
        }
        if (failed && !closed && unavailable != null) main.post(unavailable);
    }

    private boolean pointer(MotionEvent event) {
        if (closed || !ready || content == null) return true;
        observeDiagnosticPointer(event, NativePopupLocalEvidence.Origin.CARD);
        // Consume even an unhandled point; never click through a modal card.
        try { content.pointer(event); }
        catch (RuntimeException failure) {
            Log.w("INAIRNativePopup", "Owned input unavailable: "
                    + failure.getClass().getSimpleName());
            if (unavailable != null) main.post(unavailable);
        }
        requestFrame();
        return true;
    }

    @Override public boolean onTouchEvent(MotionEvent event) { return pointer(event); }
    @Override public boolean onHoverEvent(MotionEvent event) { return pointer(event); }
    @Override public boolean onGenericMotionEvent(MotionEvent event) { return pointer(event); }

    /** Fixed numeric metadata only. No coordinates, key values, names or per-hover logging. */
    void observeDiagnosticPointer(MotionEvent event, NativePopupLocalEvidence.Origin origin) {
        if (closed || event == null) return;
        try {
            NativePopupLocalEvidence.Kind kind = switch (event.getActionMasked()) {
                case MotionEvent.ACTION_HOVER_ENTER, MotionEvent.ACTION_HOVER_MOVE,
                        MotionEvent.ACTION_HOVER_EXIT -> NativePopupLocalEvidence.Kind.HOVER;
                case MotionEvent.ACTION_MOVE -> NativePopupLocalEvidence.Kind.MOVE;
                case MotionEvent.ACTION_DOWN -> NativePopupLocalEvidence.Kind.TOUCH_DOWN;
                case MotionEvent.ACTION_UP -> NativePopupLocalEvidence.Kind.TOUCH_UP;
                case MotionEvent.ACTION_BUTTON_PRESS -> NativePopupLocalEvidence.Kind.BUTTON_DOWN;
                case MotionEvent.ACTION_BUTTON_RELEASE -> NativePopupLocalEvidence.Kind.BUTTON_UP;
                case MotionEvent.ACTION_CANCEL -> NativePopupLocalEvidence.Kind.CANCEL;
                default -> NativePopupLocalEvidence.Kind.OTHER;
            };
            localEvidence.observe(kind, origin, SystemClock.uptimeMillis());
            if (inputTrace != null) {
                String line = inputTrace.observe(kind, origin, SystemClock.uptimeMillis());
                if (line != null) {
                    int tool = event.getPointerCount() > 0 ? event.getToolType(0) : -1;
                    logInputTrace(line + " action=" + event.getActionMasked()
                            + " eventDisplay=" + inputDisplayId(event)
                            + " device=" + event.getDeviceId() + " inputSource=" + event.getSource()
                            + " tool=" + tool + " ready=" + ready + " focused=" + hasWindowFocus()
                            + " framePosted=" + frameEverPosted);
                }
            }
        } catch (RuntimeException unavailable) {
            // Diagnostic failure never changes contact delivery or dismissal policy.
        }
    }

    private static java.lang.reflect.Method inputDisplayIdMethod() {
        if (!BuildConfig.DIAGNOSTICS) return null;
        try { return android.view.InputEvent.class.getMethod("getDisplayId"); }
        catch (ReflectiveOperationException | RuntimeException unavailable) { return null; }
    }

    private static int inputDisplayId(MotionEvent event) {
        if (INPUT_DISPLAY_ID == null) return -1;
        try {
            Object value = INPUT_DISPLAY_ID.invoke(event);
            return value instanceof Integer id ? id : -1;
        } catch (ReflectiveOperationException | RuntimeException unavailable) { return -1; }
    }

    private static void logInputTrace(String line) {
        if (BuildConfig.DIAGNOSTICS && line != null) Log.i("INAIRPopupInput", line);
    }

    /** View/surface facts are not proof that INAIR is compositing it in the viewport. */
    String diagnosticState() {
        try {
            String valid;
            try { valid = getHolder().getSurface().isValid() ? "YES" : "NO"; }
            catch (RuntimeException unavailable) { valid = "UNKNOWN"; }
            return "stage=" + diagnosticStage + " ready=" + ready + " valid=" + valid
                    + " attached=" + isAttachedToWindow() + " viewVisible=" + (getVisibility() == VISIBLE)
                    + " windowVisible=" + (getWindowVisibility() == VISIBLE)
                    + " windowFocus=" + hasWindowFocus() + " frameEverPosted=" + frameEverPosted
                    + " " + localEvidence.snapshot(SystemClock.uptimeMillis()).fixedText();
        } catch (RuntimeException unavailable) {
            return "STATE_UNAVAILABLE";
        }
    }

    /** Only a short visual recheck; this never grants an input/action target. */
    boolean recentFocusedHover(long now, long maxAgeMs) {
        try {
            return !closed && ready && isAttachedToWindow() && getVisibility() == VISIBLE
                    && getWindowVisibility() == VISIBLE && hasWindowFocus()
                    && localEvidence.recentOwnedHoverWithoutContact(now, maxAgeMs);
        } catch (RuntimeException unavailable) { return false; }
    }

    /** Cancel only our pressed/hovered content; do not reset vendor input or focus. */
    void cancelOwnedContact() {
        if (Looper.myLooper() != main.getLooper())
            throw new IllegalStateException("Contact ownership requires main thread");
        if (closed) return;
        cancelContent(content);
        requestFrame();
    }

    void closeSurface() {
        if (closed) return;
        closed = true;
        NativePopupInputTrace trace = inputTrace;
        inputTrace = null;
        if (trace != null) {
            try { logInputTrace(trace.close(SystemClock.uptimeMillis())); }
            catch (RuntimeException ignored) { /* Diagnostics never block teardown. */ }
        }
        diagnosticStage = SurfaceStage.CLOSED;
        localEvidence.clear();
        ready = false;
        main.removeCallbacksAndMessages(null);
        framePending = false;
        Content old = content;
        content = null;
        cancelContent(old);
        getHolder().removeCallback(this);
    }

    private void cancelContent(Content expected) {
        if (expected == null) return;
        try { expected.cancelContact(); }
        catch (RuntimeException failure) {
            Log.w("INAIRNativePopup", "Owned contact cancellation unavailable: "
                    + failure.getClass().getSimpleName());
        }
    }
}
