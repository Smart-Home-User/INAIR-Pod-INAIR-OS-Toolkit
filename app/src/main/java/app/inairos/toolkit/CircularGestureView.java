package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.media.AudioManager;
import android.media.VolumeProvider;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import android.util.Log;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;

public final class CircularGestureView extends View {
    private static final String TAG = "INAIRTouch";
    private static final float POD_SIZE = GestureCoordinates.SIZE;
    private static final float MODE_SWITCH_RADIUS = 72f;
    public enum Mode {
        TRACKPAD("TRACKPAD", "Slide to move · Tap click · Hold, then lift right-click", true),
        SCROLL("SCROLL", "Drag vertically or horizontally · Hold at edge to continue", true),
        SWIPE("SWIPE", "Flick in any direction", true),
        DPAD("D-PAD", "Double-tap center: OK · Hold, release, hold again: Back", true),
        MEDIA("MEDIA", "Double-tap center: play/pause · Hold, release, hold again: Stop", false),
        VOLUME("VOLUME", "Swipe or hold up/down · Double-tap center: mute", false),
        READER("READER", "Swipe to turn pages or scroll · Hold center, then slide to zoom", true),
        // Appended last so saved ordinals stay valid; hidden until turned on (GestureModeSettings.OPT_IN).
        DRAW("DRAW", "Draw a shape to run its action · Hold two fingers for 2s to see your gestures", true),
        WINDOW_DISTANCE("WINDOW DISTANCE", "Spread to bring windows closer · Pinch to move them farther away", true);

        final String label;
        final String hint;
        final boolean privileged;

        Mode(String label, String hint, boolean privileged) {
            this.label = label;
            this.hint = hint;
            this.privileged = privileged;
        }
    }

    public interface Listener {
        void onNativeTrackpad();
        void onStopController();
        void onModeChanged(Mode mode);
        void onPrivilegeRequired(Mode mode);
        default void onHaptic(int type) {}
        default void onDpadSelectArmed() {}
        default void onCenterHint(String key, long duration) {}
    }

    public interface Input {
        // Helper-owned raw gestures only. No Binder entry point or legacy fallback.
        default boolean pinch(int action, float scale, long time) { return false; }
        default boolean windowDistancePinch(int action, float travel,long time) { return false; }
        default void liveSwipe(int action,float x,float y,long time) {}
        boolean isReady();
        void sendKey(int keyCode);
        default void setDpadContextPress(boolean start) {}
        void swipe(float startX, float startY, float endX, float endY, long durationMs);
        default void swipeTrace(float[] points) {
            if(!SwipeTrace.valid(points)) return;
            int end=points.length-3;
            swipe(points[0],points[1],points[end],points[end+1],(long)points[end+2]);
        }
        void scroll(float verticalAmount);
        default void scrollAxes(float horizontal, float vertical) { scroll(vertical); }
        // Helper-owned hosts override this. A legacy bridge has no zone authority;
        // its unzoned vertical request is intentionally rejected, never re-targeted.
        default void scrollZone(int zone,float vertical) { scrollAxes(0,vertical); }
        default boolean stopMediaIfSupported() { return false; }
        /** Reader: one tap at the center of the focused window. */
        default void tapPage() {}
        /** Reader's Scroll method: one page-sized drag in the focused window. */
        default void pageScroll(int page) {}
    }

    private static final long HOLD_MS = 420L;
    private static final long TWO_FINGER_HOLD_MS = 900L;
    private static final long MEDIA_REPEAT_DELAY_MS = 460L;
    private static final long MEDIA_REPEAT_INTERVAL_MS = 380L;
    private static final long VOLUME_REPEAT_DELAY_MS = 320L;
    private static final long VOLUME_REPEAT_INTERVAL_MS = 165L;
    private static final long DPAD_SELECT_CONFIRM_MS = CenterActionConfirmation.CONFIRM_MS;
    private static final long DPAD_SELECT_REARM_DELAY_MS = 300L;
    private static final float DPAD_SELECT_RADIUS = 78f;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF trackpadButton = new RectF();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Input input;
    private final AudioManager audio;
    private final MediaSession modeSwitchSession;
    private final Listener listener;
    private final boolean visual;
    private Mode mode;
    /** Which modes the cycle visits; Native Air Mouse is handled by the controller. */
    private GestureModeOrder modeOrder = GestureModeOrder.unconfigured();
    private float downX;
    private float downY;
    private float currentX;
    private float currentY;
    private float lastScrollY;
    private float lastScrollX;
    private int scrollAxis, scrollEdge, scrollDirection;
    private int scrollZone=-1;
    private boolean scrollContact;
    private java.util.function.BooleanSupplier rawContactCurrent = () -> true;
    void setRawContactCurrent(java.util.function.BooleanSupplier guard) {
        rawContactCurrent = guard == null ? () -> true : guard;
    }
    /**
     * Scroll settings, for Scroll mode and Reader's up/down scrolling (helper process wide, set by the app).
     * Natural (default, as before): the content follows the finger. Off: the other way, like a mouse wheel.
     */
    private static volatile float scrollSpeed = ScrollSettings.DEFAULT_SPEED;
    private static volatile boolean naturalScroll = ScrollSettings.DEFAULT_NATURAL;
    static void setScrollFeel(float speed, boolean natural) {
        scrollSpeed = ScrollSettings.normalizeSpeed(speed);
        naturalScroll = natural;
    }
    /** The multiplier for a scroll amount: speed, and minus for the mouse-wheel direction. */
    static float scrollFactor() { return naturalScroll ? scrollSpeed : -scrollSpeed; }

    private final Runnable scrollRepeat = new Runnable() {
        @Override public void run() {
            if (!scrollContact || scrollEdge == 0 || mode != Mode.SCROLL || multiTouch || modeSwitchHeld || modeSwitchTriggered
                    ||scrollAxis==2&&scrollZone<0) return;
            if (!rawContactCurrent.getAsBoolean()) { handler.postDelayed(this, 120L); return; }
            float step = scrollEdge * .7f * scrollFactor();
            if(scrollAxis==1)input.scrollAxes(step,0);
            else input.scrollZone(scrollZone,step);
            handler.postDelayed(this, 120L);
        }
    };
    private long downAt;
    private LiveSwipeContact liveSwipe;
    private LiveSwipeContact liveSwipe() {
        if(liveSwipe==null)liveSwipe=new LiveSwipeContact((a,x,y,t)->input.liveSwipe(a,x,y,t));
        return liveSwipe;
    }
    private boolean moved;
    private boolean held;
    private boolean guideVisible;
    private int pendingUiAction;
    private int repeatingVolumeDirection = AudioManager.ADJUST_SAME;
    private boolean multiTouch;
    private final TwoFingerTap contextTap = new TwoFingerTap();
    private boolean twoFingerTriggered;
    private float twoFingerStartX;
    private float twoFingerStartY;
    private boolean modeSwitchHeld;
    private boolean modeSwitchTriggered;
    private long lastTickHapticAt;
    private int repeatingKey = KeyEvent.KEYCODE_UNKNOWN;
    private long repeatingIntervalMs;
    private boolean gestureDispatchedDuringHold;
    private boolean dpadSelectArmed;
    private final CenterActionConfirmation centerConfirmation = new CenterActionConfirmation();
    private boolean centerHintShown;
    private final Runnable centerHintExpiry = this::cancelCenterActions;
    private final Runnable centerHoldReady = centerHintAction("hold");
    private final Runnable mismatchedCenterHold = centerHintAction("mismatch");
    private final Runnable unarmedCenterHelp = centerHintAction("help");

    private Runnable centerHintAction(String stage) {
        return new Runnable() {
            @Override public void run() {
                // Do not display a hold hint for a physical release still queued
                // behind this timer. Release/cancel removes this retry as usual.
                if (!rawContactCurrent.getAsBoolean()) { handler.postDelayed(this, 50L); return; }
                showCenterHint(stage, -2L);
            }
        };
    }

    private void showCenterHint(String stage, long duration) {
        centerHintShown = true;
        listener.onCenterHint("center_" + mode.name() + "_" + stage, duration);
    }

    void beginCenterContact(long down) {
        handler.removeCallbacks(unarmedCenterHelp);
        if (mode != Mode.DPAD && mode != Mode.MEDIA && mode != Mode.VOLUME && mode != Mode.READER) return;
        if (!centerConfirmation.acceptsSecond(down)) {
            handler.postDelayed(unarmedCenterHelp, remainingDelay(down, 600L));
            return;
        }
        handler.removeCallbacks(centerHintExpiry);
        if (centerConfirmation.expectsHold(down)) {
            showCenterHint("holding", -2L);
            handler.postDelayed(centerHoldReady, remainingDelay(down, 600L));
        } else {
            showCenterHint("tap", -2L);
            handler.postDelayed(mismatchedCenterHold, remainingDelay(down, 600L));
        }
    }

    private void clearCenterHint() {
        handler.removeCallbacks(mismatchedCenterHold);
        handler.removeCallbacks(unarmedCenterHelp);
        handler.removeCallbacks(centerHintExpiry); handler.removeCallbacks(centerHoldReady);
        if (centerHintShown) { centerHintShown = false; listener.onCenterHint("", 0L); }
    }
    private long dpadSelectArmedUntil;
    private long dpadSelectBlockedUntil;

    private final Runnable holdAction;
    private final Runnable nativeTrackpadAction;
    private final DpadGesture dpadGesture = new DpadGesture();
    private boolean rawDpadCommitted;
    private boolean dpadContactCancelled;
    private final Runnable dpadRepeatAction = new Runnable() {
        @Override public void run() {
            if (mode != Mode.DPAD || modeSwitchHeld || modeSwitchTriggered || multiTouch) return;
            if (!rawContactCurrent.getAsBoolean()) {
                handler.postDelayed(this, DpadGesture.REPEAT_MS); return;
            }
            if (!input.isReady()) { dpadGesture.cancel(); return; }
            sendDpadDirection(dpadGesture.repeat(SystemClock.uptimeMillis()));
            scheduleDpadRepeat();
        }
    };
    private final Runnable repeatAction = new Runnable() {
        @Override public void run() {
            if (repeatingKey == KeyEvent.KEYCODE_UNKNOWN || modeSwitchHeld
                    || modeSwitchTriggered || multiTouch) return;
            if (!rawContactCurrent.getAsBoolean()) { handler.postDelayed(this, repeatingIntervalMs); return; }
            input.sendKey(repeatingKey);
            tickHaptic();
            handler.postDelayed(this, repeatingIntervalMs);
        }
    };
    private final Runnable volumeRepeatAction = new Runnable() {
        @Override public void run() {
            if (repeatingVolumeDirection == AudioManager.ADJUST_SAME
                    || mode != Mode.VOLUME || modeSwitchHeld
                    || modeSwitchTriggered || multiTouch) return;
            if (!rawContactCurrent.getAsBoolean()) { handler.postDelayed(this, VOLUME_REPEAT_INTERVAL_MS); return; }
            adjustVolumeStep(repeatingVolumeDirection);
            handler.postDelayed(this, VOLUME_REPEAT_INTERVAL_MS);
        }
    };
    /** Reader: Settings > Reader "Turn pages with"; sent by the app on every start. */
    private int readerMethod = ReaderGesture.DEFAULT_METHOD;
    private int readerRepeatPage = ReaderGesture.NONE;
    /** Per contact: pages (sideways) or scroll (up/down), decided on the first movement. */
    private int readerAxis = ReaderGesture.AXIS_NONE;
    private boolean readerZoomArmed, readerZooming;
    private float readerZoomY, readerZoomScale = 1f;
    // Continuous zoom: the latest finger position, the last tick and when the next
    // chained pinch may start or the current one last changed.
    private float readerZoomFingerY;
    private long readerZoomLastTick, readerZoomResumeAt, readerZoomLastChange;
    // Steps: quick pinches, one per slide and one per ZOOM_STEP_REPEAT_MS while held.
    private int readerZoomStyle = ReaderGesture.DEFAULT_ZOOM_STYLE;
    private long readerZoomLastStep;
    private final Runnable readerZoomTick = this::tickReaderZoom;
    private final Runnable readerRepeat = new Runnable() {
        @Override public void run() {
            if (mode != Mode.READER || readerRepeatPage == ReaderGesture.NONE || modeSwitchHeld
                    || modeSwitchTriggered || multiTouch) return;
            if (!rawContactCurrent.getAsBoolean()) {
                handler.postDelayed(this, ReaderGesture.REPEAT_INTERVAL_MS); return;
            }
            if (!input.isReady()) { stopGestureRepeat(); return; }
            turnPage(readerRepeatPage, true);
            handler.postDelayed(this, ReaderGesture.REPEAT_INTERVAL_MS);
        }
    };
    private final Runnable disarmDpadSelectAction = () -> {
        if (!dpadSelectArmed) return;
        dpadSelectArmed = false;
        dpadSelectArmedUntil = 0L;
        invalidate();
    };

    public CircularGestureView(Context context, Listener listener) {
        this(context, listener, bridgeInput(context), true);
    }

    public CircularGestureView(Context context, Listener listener, Input input) {
        this(context, listener, input, true);
    }

    public CircularGestureView(Context context, Listener listener, Input input, boolean visual) {
        this(context, listener, input, visual, true);
    }

    CircularGestureView(Context context, Listener listener, Input input, boolean visual,
            boolean mediaSessionEnabled) {
        super(context);
        this.listener = listener;
        this.input = input;
        this.visual = visual;
        audio = context.getSystemService(AudioManager.class);
        if (mediaSessionEnabled) {
            modeSwitchSession = new MediaSession(context, "INAIR OS Gesture Mode");
            modeSwitchSession.setPlaybackState(new PlaybackState.Builder()
                    .setState(PlaybackState.STATE_PLAYING, 0L, 0f)
                    .build());
            modeSwitchSession.setPlaybackToRemote(new VolumeProvider(
                    VolumeProvider.VOLUME_CONTROL_RELATIVE, 100, 50) {
                @Override
                public void onAdjustVolume(int direction) {
                    handler.post(() -> handleModeVolume(direction));
                }
            });
        } else {
            modeSwitchSession = null;
        }
        holdAction = () -> {
            // Center actions are confirmed on release, never while a mode shortcut is held.
        };
        nativeTrackpadAction = () -> {
            if (!multiTouch) return;
            twoFingerTriggered = true;
            Log.i(TAG, "Two-finger hold deactivated custom gestures");
            listener.onNativeTrackpad();
        };
        setBackgroundColor(visual ? PodUi.BG : Color.TRANSPARENT);
        setFocusable(false);
        if (Process.myUid() == context.getApplicationInfo().uid) {
            try {
                mode = Mode.valueOf(AppPreferences.getGestureMode(context));
            } catch (IllegalArgumentException exception) {
                mode = Mode.DPAD;
            }
        } else {
            // The owning app sends its persisted mode before activating this Shizuku/root
            // controller. Avoid touching app-private preferences from the helper process.
            mode = Mode.DPAD;
        }
    }

    private static Input bridgeInput(Context context) {
        PrivilegeBridge bridge = PrivilegeBridge.get(context);
        return new Input() {
            @Override public boolean isReady() { return bridge.isConnected(); }
            @Override public void sendKey(int keyCode) { bridge.sendKey(keyCode); }
            @Override public void setDpadContextPress(boolean start) { bridge.setDpadContextPress(start); }
            @Override public void swipe(float startX, float startY, float endX,
                    float endY, long durationMs) {
                bridge.swipe(startX, startY, endX, endY, durationMs);
            }
            @Override public void swipeTrace(float[] points) { bridge.swipeTrace(points); }
            @Override public void liveSwipe(int a,float x,float y,long t) { bridge.liveSwipe(a,x,y,t); }
            @Override public void scroll(float verticalAmount) {
                bridge.scroll(verticalAmount);
            }
            @Override public void scrollAxes(float horizontal, float vertical) {
                bridge.scrollAxes(horizontal, vertical);
            }
        };
    }

    public Mode getMode() {
        return mode;
    }

    void setReaderTurnMethod(int method) { readerMethod = ReaderGesture.method(method); }

    int readerTurnMethod() { return readerMethod; }

    void setReaderZoomStyle(int style) { readerZoomStyle = ReaderGesture.zoomStyle(style); }

    int readerZoomStyle() { return readerZoomStyle; }

    /**
     * Reader: raw input saw the center held still past ReaderGesture.ZOOM_HOLD_MS and then
     * slide up or down, and hands this contact over as a zoom (after delivering its DOWN). The
     * center confirmation (tap the page / Back) is cancelled, so this release counts as neither.
     */
    void startReaderZoom(float armY) {
        if (mode != Mode.READER || multiTouch) return;
        cancelCenterActions();
        disarmModeSwitch();
        stopGestureRepeat();
        handler.removeCallbacks(holdAction);
        readerZoomArmed = true;
        readerZooming = false;
        readerZoomY = armY;
        readerZoomFingerY = armY;
        readerZoomScale = 1f;
        readerZoomLastStep = 0L;
        readerZoomLastTick = readerZoomResumeAt = readerZoomLastChange = SystemClock.uptimeMillis();
        handler.removeCallbacks(readerZoomTick);
        handler.post(readerZoomTick);
        moved = true;
        gestureDispatchedDuringHold = true;
        Log.i(TAG, "Reader zoom from the center");
    }

    void setModeOrder(GestureModeOrder order) {
        modeOrder = order == null ? GestureModeOrder.unconfigured() : order;
        invalidate();
    }

    public void setMode(Mode value) {
        scrollZone=-1;scrollContact=false;
        liveSwipe().cancel();
        cancelReaderZoom();
        stopGestureRepeat();
        disarmDpadSelect();
        mode = value;
        if (value == Mode.DPAD) {
            dpadSelectBlockedUntil = SystemClock.uptimeMillis()
                    + DPAD_SELECT_REARM_DELAY_MS;
        }
        Log.i(TAG, "Gesture mode changed to " + value.label);
        // A Shizuku user service runs as shell and cannot write the application's private
        // preferences. The callback persists this mode in ControlOverlayService instead.
        if (Process.myUid() == getContext().getApplicationInfo().uid) {
            AppPreferences.setGestureMode(getContext(), value.name());
        }
        listener.onModeChanged(value);
        invalidate();
    }

    void restoreMode(Mode value) {
        scrollZone=-1;scrollContact=false;
        liveSwipe().cancel();
        cancelReaderZoom();
        contextTap.cancel(); input.setDpadContextPress(false);
        stopGestureRepeat();
        disarmDpadSelect();
        mode = value;
        if (value == Mode.DPAD) {
            dpadSelectBlockedUntil = SystemClock.uptimeMillis()
                    + DPAD_SELECT_REARM_DELAY_MS;
        }
        invalidate();
    }

    public void fallBackToMedia() {
        if (mode.privileged) setMode(Mode.MEDIA);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (!visual) return;
        float scaleX = getWidth() / POD_SIZE;
        float scaleY = getHeight() / POD_SIZE;
        canvas.save();
        canvas.scale(scaleX, scaleY);
        float w = POD_SIZE;
        float h = POD_SIZE;
        float cx = w / 2f;
        float cy = h / 2f;
        float outer = Math.min(w, h) / 2f - dp(11);

        paint.setStyle(Paint.Style.FILL);
        paint.setColor(PodUi.SURFACE);
        canvas.drawCircle(cx, cy, outer, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(2));
        paint.setColor(mode.privileged && !input.isReady() ? PodUi.WARNING : PodUi.CYAN);
        canvas.drawCircle(cx, cy, outer - dp(1), paint);

        drawModeDots(canvas, cx);
        paint.setColor(PodUi.CYAN);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(3));
        drawChevron(canvas, dp(33), cy, 270);
        drawChevron(canvas, w - dp(33), cy, 90);
        drawHelpIcon(canvas, w - dp(43), dp(42));
        drawCloseIcon(canvas, dp(43), dp(42));

        drawMode(canvas, cx, cy);

        trackpadButton.set(cx - dp(82), h - dp(59), cx + dp(82), h - dp(19));
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(PodUi.BG);
        canvas.drawRoundRect(trackpadButton, dp(20), dp(20), paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1));
        paint.setColor(PodUi.CYAN);
        canvas.drawRoundRect(trackpadButton, dp(20), dp(20), paint);
        paint.setStyle(Paint.Style.FILL);
        canvas.drawCircle(cx, h - dp(39), dp(11), paint);
        canvas.drawCircle(cx, h - dp(39), dp(3), paint);
        canvas.drawLine(cx + dp(10), h - dp(30), cx + dp(19), h - dp(21), paint);
        drawChevron(canvas, cx + dp(19), h - dp(21), 135);

        if (mode.privileged && !input.isReady()) drawLocked(canvas, cx, cy);
        if (held) {
            paint.setColor(PodUi.VIOLET);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(4));
            canvas.drawArc(cx - dp(25), cy - dp(20), cx + dp(25), cy + dp(20),
                    35, 235, false, paint);
            drawChevron(canvas, cx - dp(22), cy - dp(12), 285);
        }
        if (guideVisible) drawGuide(canvas, cx, cy, outer);
        canvas.restore();
    }

    private void drawMode(Canvas canvas, float cx, float cy) {
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(dp(4));
        paint.setColor(PodUi.VIOLET);
        paint.setStyle(Paint.Style.STROKE);
        float r = dp(70);
        if (mode == Mode.DPAD) {
            drawChevron(canvas, cx, cy - r, 0);
            drawChevron(canvas, cx + r, cy, 90);
            drawChevron(canvas, cx, cy + r, 180);
            drawChevron(canvas, cx - r, cy, 270);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(PodUi.CYAN);
            canvas.drawCircle(cx, cy, dp(18), paint);
            if (dpadSelectArmed) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(dp(4));
                paint.setColor(PodUi.WARNING);
                canvas.drawCircle(cx, cy, dp(28), paint);
            }
        } else if (mode == Mode.SCROLL) {
            canvas.drawLine(cx, cy - r, cx, cy + r, paint);
            drawChevron(canvas, cx, cy - r, 0);
            drawChevron(canvas, cx, cy + r, 180);
        } else if (mode == Mode.SWIPE) {
            canvas.drawLine(cx - r * .65f, cy + r * .65f, cx + r * .65f, cy - r * .65f, paint);
            drawChevron(canvas, cx + r * .65f, cy - r * .65f, 45);
        } else if (mode == Mode.READER) {
            drawBook(canvas, cx, cy, dp(18));
            drawChevron(canvas, cx - r, cy, 270);
            drawChevron(canvas, cx + r, cy, 90);
        } else if (mode == Mode.WINDOW_DISTANCE) {
            GestureIconRenderer.draw(canvas,paint,path,GestureIconRenderer.Type.WINDOW_DISTANCE,cx,cy,PodUi.CYAN,dp(2.7f));
        } else if (mode == Mode.MEDIA) {
            paint.setStyle(Paint.Style.FILL);
            path.reset();
            path.moveTo(cx - dp(9), cy - dp(15));
            path.lineTo(cx + dp(17), cy);
            path.lineTo(cx - dp(9), cy + dp(15));
            path.close();
            canvas.drawPath(path, paint);
            drawSeek(canvas, cx - r, cy, -1);
            drawSeek(canvas, cx + r, cy, 1);
        } else {
            canvas.drawLine(cx, cy - r, cx, cy + r, paint);
            drawChevron(canvas, cx, cy - r, 0);
            drawChevron(canvas, cx, cy + r, 180);
            paint.setStyle(Paint.Style.FILL);
            canvas.drawCircle(cx, cy, dp(20), paint);
            paint.setColor(PodUi.BG);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(3));
            canvas.drawLine(cx - dp(10), cy - dp(6), cx - dp(4), cy - dp(6), paint);
            canvas.drawLine(cx - dp(4), cy - dp(6), cx + dp(4), cy - dp(13), paint);
            canvas.drawLine(cx + dp(4), cy - dp(13), cx + dp(4), cy + dp(13), paint);
            canvas.drawLine(cx + dp(4), cy + dp(13), cx - dp(4), cy + dp(6), paint);
            canvas.drawLine(cx - dp(4), cy + dp(6), cx - dp(10), cy + dp(6), paint);
        }
    }

    private void drawModeDots(Canvas canvas, float cx) {
        paint.setStyle(Paint.Style.FILL);
        int[] shown = modeOrder.shown();
        float spacing = dp(17);
        float start = cx - spacing * (shown.length - 1) / 2f;
        for (int index = 0; index < shown.length; index++) {
            boolean current = shown[index] == mode.ordinal();
            paint.setColor(current ? PodUi.ACTIVE : PodUi.SECONDARY);
            canvas.drawCircle(start + index * spacing, dp(38), dp(current ? 4 : 2), paint);
        }
    }

    private void drawHelpIcon(Canvas canvas, float x, float y) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(2));
        paint.setColor(PodUi.SECONDARY);
        canvas.drawCircle(x, y, dp(11), paint);
        canvas.drawArc(x - dp(4), y - dp(6), x + dp(4), y + dp(2),
                195, 230, false, paint);
        paint.setStyle(Paint.Style.FILL);
        canvas.drawCircle(x, y + dp(6), dp(1.5f), paint);
    }

    private void drawCloseIcon(Canvas canvas, float x, float y) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(2.5f));
        paint.setColor(PodUi.ERROR);
        canvas.drawCircle(x, y, dp(11), paint);
        canvas.drawLine(x - dp(4), y - dp(4), x + dp(4), y + dp(4), paint);
        canvas.drawLine(x + dp(4), y - dp(4), x - dp(4), y + dp(4), paint);
    }

    /** An open book: two pages meeting at the spine. */
    private void drawBook(Canvas canvas, float cx, float cy, float size) {
        paint.setStyle(Paint.Style.STROKE);
        for (int side = -1; side <= 1; side += 2) {
            path.reset();
            path.moveTo(cx, cy - size * .7f);
            path.quadTo(cx + side * size * .5f, cy - size, cx + side * size, cy - size * .8f);
            path.lineTo(cx + side * size, cy + size * .8f);
            path.quadTo(cx + side * size * .5f, cy + size * .6f, cx, cy + size);
            canvas.drawPath(path, paint);
        }
        canvas.drawLine(cx, cy - size * .7f, cx, cy + size, paint);
    }

    private void drawSeek(Canvas canvas, float x, float y, int direction) {
        paint.setStyle(Paint.Style.FILL);
        for (int index = -1; index <= 1; index += 2) {
            float offset = index * dp(6);
            path.reset();
            path.moveTo(x - direction * dp(7) + offset, y - dp(10));
            path.lineTo(x + direction * dp(7) + offset, y);
            path.lineTo(x - direction * dp(7) + offset, y + dp(10));
            path.close();
            canvas.drawPath(path, paint);
        }
    }

    private void drawChevron(Canvas canvas, float x, float y, float degrees) {
        canvas.save();
        canvas.rotate(degrees, x, y);
        path.reset();
        path.moveTo(x - dp(10), y + dp(7));
        path.lineTo(x, y - dp(7));
        path.lineTo(x + dp(10), y + dp(7));
        canvas.drawPath(path, paint);
        canvas.restore();
    }

    private void drawLocked(Canvas canvas, float cx, float cy) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xE605070A);
        canvas.drawCircle(cx, cy, dp(53), paint);
        paint.setColor(PodUi.WARNING);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(4));
        canvas.drawArc(cx - dp(16), cy - dp(24), cx + dp(16), cy + dp(8),
                180, -180, false, paint);
        canvas.drawRoundRect(cx - dp(24), cy - dp(4), cx + dp(24), cy + dp(30),
                dp(5), dp(5), paint);
        paint.setStyle(Paint.Style.FILL);
        canvas.drawCircle(cx, cy + dp(11), dp(3), paint);
    }

    private void drawGuide(Canvas canvas, float cx, float cy, float radius) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xF505070A);
        canvas.drawCircle(cx, cy, radius, paint);
        paint.setColor(PodUi.CYAN);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(3));
        canvas.drawLine(cx - dp(8), cy - dp(93), cx + dp(8), cy - dp(77), paint);
        canvas.drawLine(cx + dp(8), cy - dp(93), cx - dp(8), cy - dp(77), paint);
        paint.setColor(PodUi.VIOLET);
        if (mode == Mode.DPAD) {
            drawChevron(canvas, cx, cy - dp(45), 0);
            drawChevron(canvas, cx + dp(45), cy, 90);
            drawChevron(canvas, cx, cy + dp(45), 180);
            drawChevron(canvas, cx - dp(45), cy, 270);
            paint.setStyle(Paint.Style.FILL);
            canvas.drawCircle(cx, cy, dp(12), paint);
        } else if (mode == Mode.SCROLL) {
            canvas.drawLine(cx, cy - dp(58), cx, cy + dp(58), paint);
            drawChevron(canvas, cx, cy - dp(58), 0);
            drawChevron(canvas, cx, cy + dp(58), 180);
        } else if (mode == Mode.SWIPE) {
            canvas.drawLine(cx - dp(52), cy + dp(52), cx + dp(52), cy - dp(52), paint);
            drawChevron(canvas, cx + dp(52), cy - dp(52), 45);
        } else if (mode == Mode.READER) {
            drawBook(canvas, cx, cy, dp(14));
            drawChevron(canvas, cx - dp(53), cy, 270);
            drawChevron(canvas, cx + dp(53), cy, 90);
        } else if (mode == Mode.WINDOW_DISTANCE) {
            GestureIconRenderer.draw(canvas,paint,path,GestureIconRenderer.Type.WINDOW_DISTANCE,cx,cy,PodUi.CYAN,dp(2f));
        } else if (mode == Mode.MEDIA) {
            drawSeek(canvas, cx - dp(53), cy, -1);
            drawSeek(canvas, cx + dp(53), cy, 1);
            paint.setStyle(Paint.Style.FILL);
            canvas.drawCircle(cx, cy, dp(13), paint);
        } else {
            canvas.drawLine(cx, cy - dp(58), cx, cy + dp(58), paint);
            drawChevron(canvas, cx, cy - dp(58), 0);
            drawChevron(canvas, cx, cy + dp(58), 180);
            paint.setStyle(Paint.Style.FILL);
            canvas.drawCircle(cx, cy, dp(13), paint);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (mode == Mode.DPAD) {
            boolean context = updateContextTap(event);
            if (context) { performDpadContextTap(); multiTouch = false; return true; }
        }
        float x = GestureCoordinates.logical(event.getX(0), getWidth());
        float y = GestureCoordinates.logical(event.getY(0), getHeight());
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
            Log.i(TAG, "Custom gesture touch started x=" + Math.round(x)
                    + " y=" + Math.round(y));
            if (guideVisible) {
                guideVisible = false;
                invalidate();
                return true;
            }
            downX = currentX = x;
            lastScrollX = x; scrollAxis = 0; scrollDirection = 0;
            scrollZone=WindowScrollTarget.zoneFor(x,POD_SIZE);
            scrollContact=true;
            downY = currentY = lastScrollY = y;
            downAt = event.getEventTime();
            if(mode==Mode.SWIPE) liveSwipe().begin(x,y,event.getEventTime());
            if (distance(x, y, POD_SIZE / 2f, POD_SIZE / 2f) <= DPAD_SELECT_RADIUS)
                beginCenterContact(downAt);
            else cancelCenterActions();
            moved = false;
            rawDpadCommitted = false;
            dpadContactCancelled = false;
            held = false;
            multiTouch = false;
            twoFingerTriggered = false;
            modeSwitchTriggered = false;
            gestureDispatchedDuringHold = false;
            stopGestureRepeat();
            pendingUiAction = visual ? hitUi(x, y) : 0;
            armModeSwitch(x, y);
            if (pendingUiAction == 0 && !modeSwitchHeld) {
                handler.postDelayed(holdAction, HOLD_MS);
            }
            cancelReaderZoom();
            readerAxis = ReaderGesture.AXIS_NONE;
            return true;
        }
        if (event.getActionMasked() == MotionEvent.ACTION_POINTER_DOWN
                && event.getPointerCount() >= 2) {
            scrollZone=-1;scrollContact=false;
            liveSwipe().cancel();
            handler.removeCallbacks(holdAction);
            cancelReaderZoom();
            disarmDpadSelect();
            multiTouch = true;
            moved = true;
            held = false;
            pendingUiAction = 0;
            disarmModeSwitch();
            stopGestureRepeat();
            twoFingerStartX = logicalCentroidX(event);
            twoFingerStartY = logicalCentroidY(event);
            if (mode != Mode.DPAD && mode != Mode.WINDOW_DISTANCE) handler.postDelayed(nativeTrackpadAction,
                    remainingDelay(event.getEventTime(), TWO_FINGER_HOLD_MS));
            return true;
        }
        if (event.getActionMasked() == MotionEvent.ACTION_MOVE) {
            if (mode == Mode.DPAD && dpadContactCancelled) return true;
            if (multiTouch) {
                if (event.getPointerCount() < 2
                        || distance(twoFingerStartX, twoFingerStartY,
                        logicalCentroidX(event), logicalCentroidY(event)) > 30f) {
                    handler.removeCallbacks(nativeTrackpadAction);
                }
                return true;
            }
            currentX = x;
            currentY = y;
            if (modeSwitchHeld && distance(x, y, POD_SIZE / 2f, POD_SIZE / 2f)
                    > MODE_SWITCH_RADIUS + 20f) {
                disarmModeSwitch();
            }
            if (distance(downX, downY, x, y) > GestureCoordinates.MOVE_SLOP) {
                moved = true;
                disarmDpadSelect();
                handler.removeCallbacks(holdAction);
            }
            if (pendingUiAction == 0 && mode == Mode.SCROLL
                    && !modeSwitchHeld && !modeSwitchTriggered) {
                dispatchLiveScroll(x, y);
            }
            if(mode==Mode.SWIPE && pendingUiAction==0 && !modeSwitchHeld && !modeSwitchTriggered)
                liveSwipe().move(x,y,event.getEventTime());
            if (pendingUiAction == 0 && mode == Mode.VOLUME
                    && !modeSwitchHeld && !modeSwitchTriggered) updateVolumeRepeat(y);
            if (pendingUiAction == 0 && !modeSwitchHeld && !modeSwitchTriggered) {
                if (mode == Mode.DPAD) updateDpadRepeat(x, y);
                else if (mode == Mode.MEDIA) updateMediaRepeat(x, y);
                else if (mode == Mode.READER) updateReader(x, y, event.getEventTime());
            }
            invalidate();
            return true;
        }
        if (event.getActionMasked() == MotionEvent.ACTION_POINTER_UP) {
            scrollZone=-1;scrollContact=false;
            handler.removeCallbacks(nativeTrackpadAction);
            stopGestureRepeat();
            return true;
        }
        if (event.getActionMasked() == MotionEvent.ACTION_UP
                || event.getActionMasked() == MotionEvent.ACTION_CANCEL) {
            scrollZone=-1;scrollContact=false;
            if (mode == Mode.DPAD && event.getActionMasked() == MotionEvent.ACTION_CANCEL)
                dpadContactCancelled = true;
            handler.removeCallbacks(holdAction);
            handler.removeCallbacks(nativeTrackpadAction);
            handler.removeCallbacks(readerZoomTick);
            if (readerZooming) {
                // Lifting ends the zoom where it is; a cancel (chord, second finger) does too.
                boolean up = event.getActionMasked() == MotionEvent.ACTION_UP;
                input.pinch(up ? MotionEvent.ACTION_UP : MotionEvent.ACTION_CANCEL,
                        readerZoomScale, event.getEventTime());
            }
            readerZooming = readerZoomArmed = false;
            currentX = x;
            currentY = y;
            stopGestureRepeat();
            disarmModeSwitch();
            if(mode==Mode.SWIPE) {
                if(event.getActionMasked()==MotionEvent.ACTION_UP && !multiTouch && !modeSwitchTriggered
                        && pendingUiAction==0 && !held) liveSwipe().end(x,y,event.getEventTime());
                else liveSwipe().cancel();
            }
            if (event.getActionMasked() == MotionEvent.ACTION_UP
                    && !multiTouch && !modeSwitchTriggered
                    && (mode != Mode.DPAD || !dpadContactCancelled)) {
                if (pendingUiAction != 0) performUiAction(pendingUiAction);
                else if (!held && !gestureDispatchedDuringHold) dispatchGesture(event.getEventTime());
            } else if (event.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                disarmDpadSelect();
            }
            pendingUiAction = 0;
            held = false;
            multiTouch = false;
            invalidate();
            return true;
        }
        return true;
    }

    private int hitUi(float x, float y) {
        if (trackpadButton.contains(x, y)) return 1;
        if (x < dp(74) && y < dp(75)) return 5;
        if (x > POD_SIZE - dp(74) && y < dp(75)) return 4;
        if (x < dp(62) && Math.abs(y - POD_SIZE / 2f) < dp(72)) return 2;
        if (x > POD_SIZE - dp(62) && Math.abs(y - POD_SIZE / 2f) < dp(72)) return 3;
        return 0;
    }

    private void performUiAction(int action) {
        disarmDpadSelect();
        haptic(HapticEngine.ACTION, HapticFeedbackConstants.KEYBOARD_TAP);
        if (action == 1) listener.onNativeTrackpad();
        else if (action == 2) cycle(-1);
        else if (action == 3) cycle(1);
        else if (action == 4) {
            guideVisible = true;
            invalidate();
        } else listener.onStopController();
    }

    private void cycle(int direction) {
        // Only shown modes; this on-screen cycle never steps into Native Air Mouse.
        int[] shown = modeOrder.shown();
        if(shown.length==0){listener.onNativeTrackpad();return;}
        int at = Math.max(0, modeOrder.positionOf(mode.ordinal()) - 1);
        setMode(Mode.values()[shown[Math.floorMod(at + Integer.signum(direction), shown.length)]]);
    }

    private void armModeSwitch(float x, float y) {
        if (pendingUiAction != 0
                || distance(x, y, POD_SIZE / 2f, POD_SIZE / 2f) > MODE_SWITCH_RADIUS) return;
        modeSwitchHeld = true;
        stopGestureRepeat();
        if (modeSwitchSession != null) modeSwitchSession.setActive(true);
        Log.i(TAG, "Center hold armed for Volume Up/Down mode switching");
    }

    private void handleModeVolume(int direction) {
        if (!modeSwitchHeld || direction == 0) return;
        modeSwitchTriggered = true;
        moved = true;
        stopGestureRepeat();
        handler.removeCallbacks(holdAction);
        int cycleDirection = direction > 0 ? 1 : -1;
        Log.i(TAG, cycleDirection > 0
                ? "Center + Volume Up selected next gesture mode"
                : "Center + Volume Down selected previous gesture mode");
        cycle(cycleDirection);
        haptic(HapticEngine.MODE, HapticFeedbackConstants.KEYBOARD_TAP);
    }

    public void handleHardwareModeKey(int direction) {
        handleModeVolume(direction);
    }

    /** Raw input already validated the center + volume chord before calling this. */
    public void cycleRawHardwareMode(int direction) {
        if (direction == 0) return;
        modeSwitchTriggered = true;
        moved = true;
        stopGestureRepeat();
        handler.removeCallbacks(holdAction);
        cycle(direction > 0 ? 1 : -1);
        haptic(HapticEngine.MODE, HapticFeedbackConstants.KEYBOARD_TAP);
    }

    /** Preserves D-pad Back for a center-only hold after raw chord arbitration completes. */
    public void handleRawCenterHold() {
        cancelCenterActions();
    }

    void cancelCenterActions() { centerConfirmation.cancel(); disarmDpadSelect(); }

    /** Raw input has resolved this contact as a swipe, not a hardware mode chord. */
    void commitRawSwipe() {
        if (mode != Mode.SWIPE) return;
        disarmModeSwitch();
        handler.removeCallbacks(holdAction);
        cancelCenterActions();
        moved = true;
    }

    /** Raw input has assigned this contact to directional D-pad navigation. */
    void commitRawDpad() {
        if (mode != Mode.DPAD || dpadContactCancelled) return;
        disarmModeSwitch();
        handler.removeCallbacks(holdAction);
        cancelCenterActions();
        rawDpadCommitted = true;
        moved = true;
    }

    void cancelForModeShortcut() {
        scrollZone=-1;scrollContact=false;
        cancelReaderZoom();
        if (mode == Mode.DPAD) dpadContactCancelled = true;
        liveSwipe().cancel();
        contextTap.cancel(); input.setDpadContextPress(false);
        cancelCenterActions(); stopGestureRepeat();
    }

    void performDpadContextTap() {
        if (mode != Mode.DPAD || !input.isReady()) return;
        cancelCenterActions(); stopGestureRepeat();
        input.setDpadContextPress(true);
        listener.onHaptic(HapticEngine.ACTION);
    }

    boolean handleCenterRelease(long down, long up) {
        if (mode != Mode.MEDIA && mode != Mode.VOLUME && mode != Mode.DPAD && mode != Mode.READER)
            return false;
        clearCenterHint();
        if (mode == Mode.DPAD && up < dpadSelectBlockedUntil) { cancelCenterActions(); return true; }
        CenterActionConfirmation.Result result = centerConfirmation.release(down, up, mode != Mode.VOLUME);
        Log.i(TAG, "Center confirmation mode=" + mode + " heldMs=" + (up - down) + " result=" + result);
        if (result == CenterActionConfirmation.Result.ARMED || result == CenterActionConfirmation.Result.HOLD_ARMED) {
            long remaining = remainingDelay(up, CenterActionConfirmation.CONFIRM_MS);
            showCenterHint(result == CenterActionConfirmation.Result.HOLD_ARMED ? "again" : "tap",
                    remaining);
            handler.postDelayed(centerHintExpiry, remaining + 1L);
            haptic(HapticEngine.TICK, HapticFeedbackConstants.CLOCK_TICK);
            Log.i(TAG, mode + " center armed: " + result);
            return true;
        }
        if (result == CenterActionConfirmation.Result.NONE) return true;
        boolean hold = result == CenterActionConfirmation.Result.HOLD;
        if (mode == Mode.MEDIA) {
            if (hold) {
                if (!input.stopMediaIfSupported()) {
                    Log.i(TAG, "Media Stop unavailable for active session"); return true;
                }
            } else dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE);
        } else if (mode == Mode.READER) {
            // Double-tap taps the page (a reader's menu, or leaving its zoom view); the
            // hold-release-hold sequence goes Back, as in D-pad.
            if (!input.isReady()) { listener.onPrivilegeRequired(mode); return true; }
            if (hold) input.sendKey(KeyEvent.KEYCODE_BACK);
            else input.tapPage();
        } else if (mode == Mode.VOLUME) {
            int direction = audio.getStreamVolume(AudioManager.STREAM_MUSIC) == 0
                    ? AudioManager.ADJUST_UNMUTE : AudioManager.ADJUST_MUTE;
            audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, AudioManager.FLAG_SHOW_UI);
        } else {
            if (!input.isReady()) { listener.onPrivilegeRequired(mode); return true; }
            input.sendKey(hold ? KeyEvent.KEYCODE_BACK : KeyEvent.KEYCODE_DPAD_CENTER);
        }
        haptic(HapticEngine.ACTION, HapticFeedbackConstants.KEYBOARD_TAP);
        return true;
    }

    public void releaseResources() {
        cancelReaderZoom();
        stopGestureRepeat();
        disarmDpadSelect();
        disarmModeSwitch();
        if (modeSwitchSession != null) modeSwitchSession.release();
        handler.removeCallbacksAndMessages(null);
    }

    private void disarmModeSwitch() {
        modeSwitchHeld = false;
        if (modeSwitchSession != null) modeSwitchSession.setActive(false);
    }

    @Override
    protected void onDetachedFromWindow() {
        liveSwipe().cancel();
        releaseResources();
        super.onDetachedFromWindow();
    }

    private float logicalCentroidX(MotionEvent event) {
        float total = 0f;
        for (int index = 0; index < event.getPointerCount(); index++) {
            total += GestureCoordinates.logical(event.getX(index), getWidth());
        }
        return total / Math.max(1, event.getPointerCount());
    }

    private float logicalCentroidY(MotionEvent event) {
        float total = 0f;
        for (int index = 0; index < event.getPointerCount(); index++) {
            total += GestureCoordinates.logical(event.getY(index), getHeight());
        }
        return total / Math.max(1, event.getPointerCount());
    }

    private boolean updateContextTap(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_CANCEL)
            return contextTap.frame(new int[0], new float[0], new float[0], event.getEventTime(), true);
        // Preserve identity and every sampled excursion, including coordinates on
        // a lifted pointer's final event. MotionEvent pointer indexes can reorder.
        for (int history = 0; history < event.getHistorySize(); history++)
            contextTapSample(event, history, -1);
        contextTapSample(event, -1, -1);
        if (action == MotionEvent.ACTION_UP)
            return contextTap.frame(new int[0], new float[0], new float[0], event.getEventTime(), modeSwitchTriggered);
        if (action == MotionEvent.ACTION_POINTER_UP) contextTapSample(event, -1, event.getActionIndex());
        return false;
    }

    private void contextTapSample(MotionEvent event, int history, int excluded) {
        int count = event.getPointerCount() - (excluded < 0 ? 0 : 1);
        int[] ids = new int[count];
        float[] xs = new float[count], ys = new float[count];
        for (int source = 0, target = 0; source < event.getPointerCount(); source++) {
            if (source == excluded) continue;
            ids[target] = event.getPointerId(source);
            xs[target] = GestureCoordinates.logical(history < 0 ? event.getX(source)
                    : event.getHistoricalX(source, history), getWidth());
            ys[target] = GestureCoordinates.logical(history < 0 ? event.getY(source)
                    : event.getHistoricalY(source, history), getHeight());
            target++;
        }
        contextTap.frame(ids, xs, ys, history < 0 ? event.getEventTime()
                : event.getHistoricalEventTime(history), modeSwitchTriggered);
    }

    private void dispatchGesture(long eventTime) {
        if (!moved && distance(downX, downY, POD_SIZE / 2f, POD_SIZE / 2f) <= DPAD_SELECT_RADIUS
                && distance(currentX, currentY, POD_SIZE / 2f, POD_SIZE / 2f) <= DPAD_SELECT_RADIUS
                && handleCenterRelease(downAt, eventTime)) return;
        centerConfirmation.cancel();
        if (mode.privileged && !input.isReady()) {
            listener.onPrivilegeRequired(mode);
            return;
        }
        float dx = currentX - downX;
        float dy = currentY - downY;
        float distance = (float) Math.hypot(dx, dy);
        boolean actionPerformed = true;
        if (mode == Mode.DPAD) {
            if (distance < GestureCoordinates.DPAD_SLOP) {
                boolean centered = distance(downX, downY, POD_SIZE / 2f, POD_SIZE / 2f)
                        <= DPAD_SELECT_RADIUS
                        && distance(currentX, currentY, POD_SIZE / 2f, POD_SIZE / 2f)
                        <= DPAD_SELECT_RADIUS;
                if (centered && !rawDpadCommitted) handleDpadCenterTap(eventTime);
                actionPerformed = false;
            } else {
                disarmDpadSelect();
                if (Math.abs(dx) > Math.abs(dy)) input.sendKey(dx > 0
                        ? KeyEvent.KEYCODE_DPAD_RIGHT : KeyEvent.KEYCODE_DPAD_LEFT);
                else input.sendKey(dy > 0
                        ? KeyEvent.KEYCODE_DPAD_DOWN : KeyEvent.KEYCODE_DPAD_UP);
            }
        } else if (mode == Mode.SCROLL) {
            // Scroll is dispatched continuously from ACTION_MOVE as mouse-wheel input.
            actionPerformed = false;
        } else if (mode == Mode.SWIPE) {
            actionPerformed = distance > GestureCoordinates.SWIPE_SLOP; // Movement was streamed before release.
        } else if (mode == Mode.READER) {
            // Taps turn nothing. A sideways swipe that only crossed the slop with the lift
            // turns now; swipes and scrolls seen while moving were sent already.
            if (readerAxis != ReaderGesture.AXIS_SCROLL) turnPage(ReaderGesture.swipePage(dx, dy), false);
            actionPerformed = false;
        } else if (mode == Mode.MEDIA) {
            int key;
            if (distance < GestureCoordinates.MEDIA_SLOP) return;
            else if (Math.abs(dx) > Math.abs(dy)) key = dx > 0
                    ? KeyEvent.KEYCODE_MEDIA_FAST_FORWARD : KeyEvent.KEYCODE_MEDIA_REWIND;
            else key = dy > 0 ? KeyEvent.KEYCODE_MEDIA_NEXT : KeyEvent.KEYCODE_MEDIA_PREVIOUS;
            dispatchMediaKey(key);
        } else {
            actionPerformed = false;
        }
        if (actionPerformed) {
            haptic(HapticEngine.ACTION, HapticFeedbackConstants.KEYBOARD_TAP);
        }
    }

    private void updateDpadRepeat(float x, float y) {
        float dx = x - downX;
        float dy = y - downY;
        if (Math.hypot(dx, dy) >= GestureCoordinates.DPAD_SLOP) disarmDpadSelect();
        if (!rawContactCurrent.getAsBoolean()) return;
        if (!input.isReady()) { dpadGesture.cancel(); listener.onPrivilegeRequired(mode); return; }
        sendDpadDirection(dpadGesture.move(dx, dy, SystemClock.uptimeMillis()));
        scheduleDpadRepeat();
    }

    private void sendDpadDirection(int direction) {
        if (direction == 0) return;
        int key = direction == DpadGesture.LEFT ? KeyEvent.KEYCODE_DPAD_LEFT
                : direction == DpadGesture.RIGHT ? KeyEvent.KEYCODE_DPAD_RIGHT
                : direction == DpadGesture.UP ? KeyEvent.KEYCODE_DPAD_UP : KeyEvent.KEYCODE_DPAD_DOWN;
        gestureDispatchedDuringHold = true;
        input.sendKey(key);
        tickHaptic();
    }

    private void scheduleDpadRepeat() {
        handler.removeCallbacks(dpadRepeatAction);
        long delay = dpadGesture.delay(SystemClock.uptimeMillis());
        if (delay >= 0) handler.postDelayed(dpadRepeatAction, delay);
    }

    private void handleDpadCenterTap(long now) {
        if (now < dpadSelectBlockedUntil) {
            Log.d(TAG, "Ignored D-pad center tap during mode-change safety delay");
            return;
        }
        if (dpadSelectArmed && now <= dpadSelectArmedUntil) {
            disarmDpadSelect();
            input.sendKey(KeyEvent.KEYCODE_DPAD_CENTER);
            haptic(HapticEngine.ACTION, HapticFeedbackConstants.KEYBOARD_TAP);
            Log.i(TAG, "D-pad center confirmed by second tap");
            return;
        }
        disarmDpadSelect();
        dpadSelectArmed = true;
        dpadSelectArmedUntil = now + DPAD_SELECT_CONFIRM_MS;
        handler.postDelayed(disarmDpadSelectAction, remainingDelay(now, DPAD_SELECT_CONFIRM_MS));
        listener.onDpadSelectArmed();
        haptic(HapticEngine.TICK, HapticFeedbackConstants.CLOCK_TICK);
        Log.i(TAG, "D-pad center armed; waiting for confirmation tap");
        invalidate();
    }

    private void disarmDpadSelect() {
        clearCenterHint();
        centerConfirmation.cancel();
        handler.removeCallbacks(disarmDpadSelectAction);
        if (!dpadSelectArmed) return;
        dpadSelectArmed = false;
        dpadSelectArmedUntil = 0L;
        invalidate();
    }

    private void updateMediaRepeat(float x, float y) {
        float dx = x - downX;
        float dy = y - downY;
        if (Math.hypot(dx, dy) < GestureCoordinates.MEDIA_SLOP || Math.abs(dx) <= Math.abs(dy)) {
            stopGestureRepeat();
            return;
        }
        int key = dx > 0
                ? KeyEvent.KEYCODE_MEDIA_FAST_FORWARD : KeyEvent.KEYCODE_MEDIA_REWIND;
        startGestureRepeat(key, MEDIA_REPEAT_DELAY_MS, MEDIA_REPEAT_INTERVAL_MS);
    }

    /** Reader: sideways, a swipe turns as soon as it crosses the slop and holding keeps
     *  turning; up/down scrolls the page as the finger moves. */
    private void updateReader(float x, float y, long eventTime) {
        if (readerZoomArmed) { updateReaderZoom(y, eventTime); return; }
        if (readerAxis == ReaderGesture.AXIS_NONE) {
            readerAxis = ReaderGesture.axis(x - downX, y - downY);
            if (readerAxis == ReaderGesture.AXIS_SCROLL) lastScrollY = downY;
        }
        if (readerAxis == ReaderGesture.AXIS_SCROLL) { readerScroll(y); return; }
        if (readerAxis == ReaderGesture.AXIS_NONE) return;
        int page = ReaderGesture.swipePage(x - downX, y - downY);
        if (page == ReaderGesture.NONE) {
            if (readerRepeatPage != ReaderGesture.NONE) stopGestureRepeat();
            return;
        }
        if (page == readerRepeatPage || !rawContactCurrent.getAsBoolean()) return;
        stopGestureRepeat();
        readerRepeatPage = page;
        gestureDispatchedDuringHold = true;
        turnPage(page, false);
        handler.postDelayed(readerRepeat, ReaderGesture.REPEAT_DELAY_MS);
    }

    /** Wheel steps on the middle of the focused window, as Scroll mode does. */
    private void readerScroll(float y) {
        float delta = y - lastScrollY;
        if (Math.abs(delta) < GestureCoordinates.SCROLL_QUANTUM || !rawContactCurrent.getAsBoolean()) return;
        if (!input.isReady()) { listener.onPrivilegeRequired(mode); return; }
        input.scrollZone(ReaderGesture.SCROLL_ZONE, clamp(delta / GestureCoordinates.SCROLL_STEP, -4f, 4f) * scrollFactor());
        lastScrollY = y;
        moved = true;
        gestureDispatchedDuringHold = true;
        tickHaptic();
    }

    private void turnPage(int page, boolean repeat) {
        if (page == ReaderGesture.NONE) return;
        if (!input.isReady()) { listener.onPrivilegeRequired(mode); return; }
        int key = ReaderGesture.key(readerMethod, page);
        if (key != KeyEvent.KEYCODE_UNKNOWN) input.sendKey(key);
        else input.pageScroll(page);
        if (repeat) tickHaptic();
        else haptic(HapticEngine.ACTION, HapticFeedbackConstants.KEYBOARD_TAP);
    }

    /** After the hold the finger is a joystick; the zoom itself runs on {@link #tickReaderZoom}. */
    private void updateReaderZoom(float y, long eventTime) {
        readerZoomFingerY = y;
    }

    /**
     * Continuous zoom at the focused window's center while the finger is held: up zooms in, down
     * zooms out, faster further from the rest point. Each injected pinch zooms its share, then
     * lifts (so the app keeps it) and the next starts. Runs only while the zoom contact is held.
     */
    private void tickReaderZoom() {
        if (!readerZoomArmed || mode != Mode.READER) return;
        long now = SystemClock.uptimeMillis();
        long dt = now - readerZoomLastTick;
        readerZoomLastTick = now;
        float dy = readerZoomFingerY - readerZoomY;
        float rate = ReaderGesture.zoomRate(dy);
        if (readerZoomStyle == ReaderGesture.ZOOM_ONE_STEP) { tickReaderZoomSteps(now, dy, rate); return; }
        if (!readerZooming) {
            if (rate != 0f && now >= readerZoomResumeAt) {
                if (!input.isReady()) { readerZoomArmed = false; listener.onPrivilegeRequired(mode); return; }
                readerZooming = input.pinch(MotionEvent.ACTION_DOWN, 1f, now);
                if (!readerZooming) {
                    readerZoomArmed = false;
                    Log.i(TAG, "Reader zoom unavailable for the focused window");
                    return;
                }
                readerZoomScale = 1f;
                readerZoomLastChange = now;
            }
        } else if (rate != 0f) {
            readerZoomScale = ReaderGesture.stepScale(readerZoomScale, dy, dt);
            readerZoomLastChange = now;
            if (!input.pinch(MotionEvent.ACTION_MOVE, readerZoomScale, now)) {
                readerZooming = readerZoomArmed = false;
                return;
            }
            if (ReaderGesture.chainDue(readerZoomScale)) liftReaderZoomPinch(now, true);
        } else if (now - readerZoomLastChange >= ReaderGesture.ZOOM_REST_LIFT_MS) {
            liftReaderZoomPinch(now, false); // resting: keep what was zoomed
        }
        handler.postDelayed(readerZoomTick, ReaderGesture.ZOOM_TICK_MS);
    }

    private void liftReaderZoomPinch(long now, boolean chained) {
        input.pinch(MotionEvent.ACTION_UP, readerZoomScale, now);
        readerZooming = false;
        readerZoomScale = 1f;
        readerZoomResumeAt = now + ReaderGesture.ZOOM_CHAIN_GAP_MS;
        if (chained) tickHaptic();
    }

    /**
     * Sliding past the dead zone sends two pinch moves to 1.4x or 0.72x and then lifts.
     * Holding there repeats the pinch every 600 ms. Returning near the start lets the
     * next slide trigger another step.
     */
    private void tickReaderZoomSteps(long now, float dy, float rate) {
        if (rate == 0f) {
            readerZoomResumeAt = Math.min(readerZoomResumeAt,
                    readerZoomLastStep + ReaderGesture.ZOOM_STEP_MIN_GAP_MS);
        } else if (now >= readerZoomResumeAt) {
            if (!input.isReady()) { readerZoomArmed = false; listener.onPrivilegeRequired(mode); return; }
            float target = ReaderGesture.stepTarget(dy);
            if (!input.pinch(MotionEvent.ACTION_DOWN, 1f, now)) {
                readerZoomArmed = false;
                Log.i(TAG, "Reader zoom unavailable for the focused window");
                return;
            }
            readerZooming = true;
            readerZoomScale = (1f + target) / 2f;
            boolean moved = input.pinch(MotionEvent.ACTION_MOVE, readerZoomScale, now);
            readerZoomScale = target;
            moved = moved && input.pinch(MotionEvent.ACTION_MOVE, readerZoomScale, now);
            if (!moved) { cancelReaderZoom(); return; }
            input.pinch(MotionEvent.ACTION_UP, readerZoomScale, now);
            readerZooming = false;
            readerZoomScale = 1f;
            readerZoomLastStep = now;
            readerZoomResumeAt = now + ReaderGesture.ZOOM_STEP_REPEAT_MS;
            tickHaptic();
        }
        handler.postDelayed(readerZoomTick, ReaderGesture.ZOOM_TICK_MS);
    }

    private void cancelReaderZoom() {
        handler.removeCallbacks(readerZoomTick);
        if (readerZooming) input.pinch(MotionEvent.ACTION_CANCEL, 1f, SystemClock.uptimeMillis());
        readerZooming = readerZoomArmed = false;
        readerZoomScale = 1f;
    }

    private void startGestureRepeat(int keyCode, long initialDelayMs, long intervalMs) {
        if (repeatingKey == keyCode) return;
        stopGestureRepeat();
        if (mode.privileged && !input.isReady()) {
            listener.onPrivilegeRequired(mode);
            return;
        }
        repeatingKey = keyCode;
        repeatingIntervalMs = intervalMs;
        gestureDispatchedDuringHold = true;
        Log.i(TAG, "Continuous gesture started: mode=" + mode + " key=" + keyCode);
        input.sendKey(keyCode);
        haptic(HapticEngine.ACTION, HapticFeedbackConstants.KEYBOARD_TAP);
        handler.postDelayed(repeatAction, initialDelayMs);
    }

    private void stopGestureRepeat() {
        readerRepeatPage = ReaderGesture.NONE;
        handler.removeCallbacks(readerRepeat);
        dpadGesture.cancel();
        handler.removeCallbacks(dpadRepeatAction);
        scrollEdge = 0;
        handler.removeCallbacks(scrollRepeat);
        if (repeatingKey != KeyEvent.KEYCODE_UNKNOWN) {
            Log.i(TAG, "Continuous gesture stopped: mode=" + mode + " key=" + repeatingKey);
        }
        repeatingKey = KeyEvent.KEYCODE_UNKNOWN;
        handler.removeCallbacks(repeatAction);
        repeatingVolumeDirection = AudioManager.ADJUST_SAME;
        handler.removeCallbacks(volumeRepeatAction);
    }

    private void dispatchLiveScroll(float x, float y) {
        if(!scrollContact)return;
        if (scrollAxis == 0) scrollAxis = ScrollGesturePolicy.axis(x - downX, y - downY);
        if (scrollAxis == 0) return;
        if(scrollAxis==2&&scrollZone<0)return;
        float delta = scrollAxis == 1 ? x - lastScrollX : y - lastScrollY;
        if (Math.abs(delta) >= GestureCoordinates.SCROLL_QUANTUM) {
            float amount = clamp(delta / GestureCoordinates.SCROLL_STEP, -4f, 4f) * scrollFactor();
            if(scrollAxis==1)input.scrollAxes(amount,0);
            else input.scrollZone(scrollZone,amount);
            scrollDirection = delta > 0 ? 1 : -1;
            lastScrollX = x; lastScrollY = y; moved = true; tickHaptic();
        }
        int edge = GestureCoordinates.repeatEdge(ScrollGesturePolicy.edge(scrollAxis, x, y), scrollDirection);
        if (edge != scrollEdge) {
            scrollEdge = edge; handler.removeCallbacks(scrollRepeat);
            if (edge != 0) handler.postDelayed(scrollRepeat, 450L);
        }
    }

    private void dispatchMediaKey(int keyCode) {
        // This view also runs inside the Shizuku/root helper process. AudioManager's
        // MediaServiceManager is not initialized there, so dispatchMediaKeyEvent crashes
        // the helper and releases our exclusive Pod input grab. InputManager injection is
        // already used for D-pad keys and remains available in the privileged process.
        input.sendKey(keyCode);
    }

    private void updateVolumeRepeat(float y) {
        float dy = y - downY;
        if (Math.abs(dy) < GestureCoordinates.VOLUME_SLOP) {
            if (repeatingVolumeDirection != AudioManager.ADJUST_SAME) {
                repeatingVolumeDirection = AudioManager.ADJUST_SAME;
                handler.removeCallbacks(volumeRepeatAction);
                Log.i(TAG, "Continuous volume gesture stopped");
            }
            return;
        }
        int direction = dy < 0 ? AudioManager.ADJUST_RAISE : AudioManager.ADJUST_LOWER;
        if (repeatingVolumeDirection == direction) return;
        stopGestureRepeat();
        repeatingVolumeDirection = direction;
        gestureDispatchedDuringHold = true;
        Log.i(TAG, direction == AudioManager.ADJUST_RAISE
                ? "Continuous volume up started" : "Continuous volume down started");
        adjustVolumeStep(direction);
        handler.postDelayed(volumeRepeatAction, VOLUME_REPEAT_DELAY_MS);
    }

    private void adjustVolumeStep(int direction) {
        audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction,
                AudioManager.FLAG_SHOW_UI);
        moved = true;
        tickHaptic();
    }

    private void tickHaptic() {
        long now = SystemClock.uptimeMillis();
        if (now - lastTickHapticAt < 75L) return;
        lastTickHapticAt = now;
        haptic(HapticEngine.TICK, HapticFeedbackConstants.CLOCK_TICK);
    }

    private void haptic(int type, int visualFeedback) {
        if (visual) performHapticFeedback(visualFeedback);
        else listener.onHaptic(type);
    }

    private float distance(float x1, float y1, float x2, float y2) {
        return (float) Math.hypot(x2 - x1, y2 - y1);
    }

    private float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }

    private long remainingDelay(long eventTime, long duration) {
        return Math.max(0L, duration - Math.max(0L, SystemClock.uptimeMillis() - eventTime));
    }

    private float dp(float value) {
        return PodUi.dp(getContext(), value);
    }
}
