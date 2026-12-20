package app.inairos.toolkit;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import android.util.Log;
import android.view.MotionEvent;
import android.view.View;

import java.io.FileInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

/** Owns the Pod input streams in custom mode and releases them in native Air Mouse mode. */
final class RawPodInputController {
    private final TwoFingerTap dpadContextTap = new TwoFingerTap();
    private boolean dpadMultiContact;
    interface Listener {
        default boolean canActivateCustom() { return true; }
        default void onCustomActivationUnavailable() { }
        default void onScrollUnavailable() { }
        void onModeChanged(CircularGestureView.Mode mode);
        default void onPendingMode(CircularGestureView.Mode mode) {}
        default void onManualGestureSelected() {}
        default void onStopArmed() {}
        default void onReleaseHint(String action, int heldMask) {}
        default void onHoldProgress(int step) {}
        default void onHoldCancelled() {}
        void onNativeTrackpad();
        void onStopped();
        default void onStopRequested() {}
        default void onPhysicalTouchReleased() {}
        /** The first finger of a touch landed (any state, including Native Air Mouse, where INAIR gets it too). */
        default void onPhysicalTouchStarted() {}
        /**
         * A Trackpad tap's click. Returns true when the helper took it (an app built with Flutter has focus); it then
         * runs {@code send} itself once ready. False: the click goes the normal way.
         */
        default boolean catchTrackpadClick(int button, Runnable send) { return false; }
        default void onPhysicalPowerEdge() {}
        default void onSystemMenuInputReleased() {}
        default void onHomeInputReleased() {}
        void onHaptic(int type);
        default void onDpadSelectArmed() {}
        default void onCenterHint(String key, long duration) {}
        default void onLongHomeRequested() {}
        /** A Toolkit voice card is on a screen now (a tap on the Pod closes it). */
        default boolean voiceCardShown() { return false; }
        /**
         * A tap on the Pod (on the widgets, any touch) while a voice card showed: close it, or answer a question's
         * button. (x, y): where the touch began and (endX, endY) where it lifted (Pod coordinates);
         * {@code widgetTap}: a real tap (short, didn't move) that the Pod widgets owned from its start;
         * {@code question}: the question whose buttons showed when it began ({@link #voiceQuestionAtTouch}, -1 none).
         */
        default void onVoiceCardTapped(float x, float y, float endX, float endY, boolean widgetTap, int question) {}
        /** A touch began on the Pod widgets while a voice card showed: the question whose buttons it began on (-1). */
        default int voiceQuestionAtTouch() { return -1; }
        /** A Home press that goes to INAIR: close a voice card, and the Pod widgets so INAIR's clock page shows. */
        default void onHomePressed() {}
        /** A plain Volume press answered the voice question on screen: Volume + Yes, Volume − No. */
        default void onVoiceQuestionKey(boolean yes) {}
        default void onMappedShortcutRequested(int action, int source) {}
        /** A finished Draw mode stroke (Pod coordinates). tapFingers is 0 for a drawing, otherwise the
         *  finger count of a short still tap. Flags (DrawStrokeCapture.FLAG_HELD_AT_END). */
        default void onDrawStroke(float[] xy, int fingers, long durationMs, int tapFingers, int flags) {}
        /** The points added since {@code start} while drawing stroke {@code strokeId} (live preview; only sent
         *  while the app asked for it). */
        default void onDrawProgress(int strokeId, int start, float[] xy, int fingers) {}
        /** A finished stroke with each finger's own path (null for one finger or a tap). */
        default void onDrawStroke(float[] xy, int fingers, long durationMs, int tapFingers, int flags, float[][] fingerPaths) {
            onDrawStroke(xy, fingers, durationMs, tapFingers, flags);
        }
        /**
         * Live preview tracks (0 = midpoint, 1.. = each finger): {@code starts[t]} is the index the new points of
         * track t start at, {@code counts[t]} how many there are, all new points concatenated in {@code xy}.
         */
        default void onDrawProgressTracks(int strokeId, int[] starts, float[] xy, int[] counts, int fingers) {}
        /** A finished touch in Draw mode that was not reported, with a fixed reason word. */
        default void onDrawDropped(String reason) {}
        /** Helper-local drawing on the glasses; this capture never leaves the input owner. Null cancels it. */
        default long shortcutRevision() { return 0; }
        default Object drawFocus() { return null; }
        default void onLocalDrawPreview(DrawStrokeCapture capture) {}
        /** One finger held still in Draw mode (show the gesture sheet) and its release. */
        default void onDrawHold(boolean holding) {}
        void onDisplayModeMenuToggleRequested();
        void onDisplayModeMenuNavigate(int direction);
        void onDisplayModeMenuSelect();
        void onDisplayModeMenuHomeRequested(int linuxCode);
        default void onGesturePickerBack() {}
        void onPodWidgetDeckGesture(float startX, float startY, float endX, float endY,
                long durationMs);
        default void onPodWidgetDeckHold(float x, float y, long durationMs) {}
        default void onPodWidgetDeckPointer(int action, float x, float y) {}
        /** Every contact of a touch while two or more fingers are (or were) down; count 0 ends it. */
        default void onPodWidgetDeckContacts(int count, int[] ids, float[] xs, float[] ys) {}
        /** A page may own the original full contact before any legacy tap/swipe synthesis. */
        default boolean onPodWidgetDeckFrame(int generation,long sequence,long eventTime,
                boolean valid,int[] ids,float[] xs,float[] ys){return false;}
        default void onPodWidgetDeckInputCancelled() {}
        void onPodWidgetDeckInteraction();
        void onPodWidgetDeckPage(int direction);
        /** A held Volume button: jump to the first (true) or last page. False when the page cannot jump now. */
        default boolean onPodWidgetDeckJump(boolean first) { return false; }
        default void onPodWidgetScreenshotRequested() {}
        default void onPodWidgetScreenshotProgress(int step) {}
        default void onPodScreenScreenshotRequested() {}
        default boolean allowBottomRecenter() { return false; }
        default long bottomRecenterSourceRevision() { return 0L; }
        default long edgeHoldPolicyRevision() { return 0L; }
        default void onBottomRecenterProgress(int step) {}
        default void onBottomRecenterArmed() {}
        default void onBottomRecenterEnded(boolean commit, long sourceRevision,
                long policyRevision, boolean nativeMode) {}
        default boolean allowTopHold() { return false; }
        default void onTopHoldProgress(int step) {}
        default void onTopHoldArmed() {}
        default void onTopHoldEnded(boolean commit, long sourceRevision,
                long policyRevision, boolean nativeMode) {}
        default boolean allowSideHold(boolean right) { return false; }
        default void onSideHoldProgress(boolean right, int step) {}
        default void onSideHoldArmed(boolean right) {}
        default void onSideHoldEnded(boolean right, boolean commit, long sourceRevision,
                long policyRevision, boolean nativeMode) {}
        /** INAIR's Home launcher display is showing. */
        default boolean homeLauncherShowing() { return false; }
        /** An app window has focus and the Pod is awake and unlocked, so a custom mode is useful. */
        default boolean customReturnUseful() { return false; }
        /** The Pod screen is on and unlocked. */
        default boolean podAwake() { return false; }
        /** A Home press now would wake the Pod's own screen: no usable external display and that screen is off. */
        default boolean homeWakesPod() { return false; }
        /** INAIR Home opened during a Home visit from {@code mode} (explain it now). */
        default void onHomeVisitOpened(CircularGestureView.Mode mode) {}
    }

    interface KeyForwarder {
        void forward(int linuxCode, int linuxValue);
        /** Home with its real press timing, so INAIR's own long-press and multi-tap still work. */
        default void forwardTimed(int linuxCode, int linuxValue) {
            if (linuxValue == 1) forward(linuxCode, 1);
        }
    }

    static final int STATE_STOPPED = 0;
    static final int STATE_ACTIVE = 1;
    static final int STATE_NATIVE = 2;
    // Read-only status, never an activation request.
    static final int STATE_STARTING = 3;
    static final int MENU_UP = 1;
    static final int MENU_DOWN = 2;
    static final int MENU_LEFT = 3;
    static final int MENU_RIGHT = 4;

    private static final String TAG = "INAIRRawInput";
    private static final String TOUCH_DEVICE = "/dev/input/event4";
    private static final String KEY_UP_HOME_DEVICE = "/dev/input/event2";
    private static final String KEY_DOWN_POWER_DEVICE = "/dev/input/event0";
    private static final int EV_SYN = 0;
    private static final int EV_KEY = 1;
    private static final int EV_ABS = 3;
    private static final int SYN_REPORT = 0;
    private static final int ABS_MT_SLOT = 47;
    private static final int ABS_MT_POSITION_X = 53;
    private static final int ABS_MT_POSITION_Y = 54;
    private static final int ABS_MT_TRACKING_ID = 57;
    private static final int KEY_VOLUME_DOWN = 114;
    private static final int KEY_VOLUME_UP = 115;
    private static final int KEY_POWER = 116;
    private static final int KEY_HOME = 102;
    private static final int KEY_BACK = 158;
    private static final int KEY_VOICE_ASSIST = 582;
    private static final float POD_SIZE = 416f;
    private static final float RAW_MAX = 412f;
    private static final float CENTER_RADIUS = 96f;
    private static final float CENTER_EXIT_SLOP = 30f;
    private static final long CENTER_CHORD_GRACE_MS = 400L;
    private static final long HOLD_MS_FOR_CENTER_TAP = 450L;
    // Keep short mode steps distinct while making the deliberate service-stop hold
    // comfortable on the Pod's small physical controls.
    private static final long MODE_KEY_LONG_PRESS_MS = CenterChordPolicy.STOP_HOLD_MS;
    private static final long NATIVE_MODE_REARM_COOLDOWN_MS = 650L;
    private static final long MODE_KEY_DEBOUNCE_MS = 120L;
    private static final long DISPLAY_MENU_HOME_TAP_MAX_MS = 650L;
    // INAIR's framework launches its own assistant at 600 ms. Some Pod button cycles
    // end just before the former 480 ms boundary, so resolve a deliberate hold sooner
    // while keeping ordinary ~120-160 ms taps well outside the long-press range.
    private static final long HOME_LONG_PRESS_MS = 380L;
    private static final float DISPLAY_MENU_SWIPE_THRESHOLD = 44f;
    private static final float DISPLAY_MENU_SELECT_RADIUS = 88f;
    private static final long POD_WIDGET_ACTIVITY_INTERVAL_MS = 750L;
    private static final long POD_WIDGET_HOLD_MS = 600L;
    private static final long POD_WIDGET_HOLD_REPEAT_MS = 260L;
    private static final float POD_WIDGET_HOLD_SLOP = 30f;
    private static final long BOTTOM_RECENTER_HOLD_MS = 2000L;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final BottomRecenterHold bottomRecenter = new BottomRecenterHold();
    private final TopCenterHold topHold = new TopCenterHold();
    private final SideCenterHold[] sideHolds = {
            new SideCenterHold(false), new SideCenterHold(true)};
    private final long[] sideSourceRevisions = new long[2];
    private final long[] sidePolicyRevisions = new long[2];
    private final boolean[] sideNative = new boolean[2];
    private final boolean[] sideFeedbackActive = new boolean[2];
    private final int[] sideProgressStep = new int[2];
    private long bottomRecenterSourceRevision;
    private long topHoldSourceRevision;
    private long bottomHoldPolicyRevision;
    private long topHoldPolicyRevision;
    private boolean bottomRecenterNative;
    private boolean topHoldNative;
    private boolean bottomRecenterFeedbackActive;
    private boolean topHoldFeedbackActive;
    private int bottomRecenterProgressStep;
    private int topHoldProgressStep;
    private final Runnable armBottomRecenter = this::armBottomRecenterIfCurrent;
    private final Runnable advanceBottomRecenterProgress = new Runnable() {
        @Override public void run() {
            if (!bottomRecenterFeedbackActive || !bottomRecenter.holding()) return;
            if (!bottomRecenterEligible()) { cancelBottomRecenter(); return; }
            bottomRecenterProgressStep = Math.min(3, bottomRecenterProgressStep + 1);
            // A brief tap should not flash a countdown. The first visible frame
            // arrives at one second, halfway through the existing two-second hold.
            if (bottomRecenterProgressStep >= 2)
                listener.onBottomRecenterProgress(bottomRecenterProgressStep);
            if (bottomRecenterProgressStep < 3) main.postDelayed(this, 500L);
        }
    };
    private final Runnable armTopHold = this::armTopHoldIfCurrent;
    private final Runnable advanceTopHoldProgress = new Runnable() {
        @Override public void run() {
            if (!topHoldFeedbackActive || !topHold.holding()) return;
            if (!topHoldEligible()) { cancelTopHold(); return; }
            topHoldProgressStep = Math.min(3, topHoldProgressStep + 1);
            if (topHoldProgressStep >= 2) listener.onTopHoldProgress(topHoldProgressStep);
            if (topHoldProgressStep < 3) main.postDelayed(this, 500L);
        }
    };
    private final Runnable[] armSideHolds = {
            () -> armSideHoldIfCurrent(0), () -> armSideHoldIfCurrent(1)};
    private final Runnable[] advanceSideProgress = {
            () -> advanceSideHoldProgress(0), () -> advanceSideHoldProgress(1)};

    private void advanceSideHoldProgress(int side) {
        SideCenterHold hold = sideHolds[side];
        if (!sideFeedbackActive[side] || !hold.holding()) return;
        if (!sideHoldEligible(side)) { cancelSideHold(side); return; }
        sideProgressStep[side] = Math.min(3, sideProgressStep[side] + 1);
        if (sideProgressStep[side] >= 2)
            listener.onSideHoldProgress(side == 1, sideProgressStep[side]);
        if (sideProgressStep[side] < 3)
            main.postDelayed(advanceSideProgress[side], 500L);
    }

    private boolean sideHoldEligible(int side) {
        return (sideNative[side] ? isNativeInputReady() : isCustomInputReady())
                && rawPointerCount == 1 && rawContactCurrent()
                && pendingActive == null && pendingModeKeyCode < 0 && !modeChordUsed
                && !physicalVolumeDown[0] && !physicalVolumeDown[1]
                && !displayMenuActive && !displayMenuPointerMode && !podWidgetDeckActive
                && listener.allowSideHold(side == 1)
                && sideSourceRevisions[side] == listener.bottomRecenterSourceRevision()
                && sidePolicyRevisions[side] == listener.edgeHoldPolicyRevision();
    }

    private void armSideHoldIfCurrent(int side) {
        SideCenterHold hold = sideHolds[side];
        if (!hold.holding() || !sideHoldEligible(side)) { cancelSideHold(side); return; }
        if (hold.arm()) {
            main.removeCallbacks(advanceSideProgress[side]);
            claimDrawForEdgeHold();
            emitHaptic(HapticEngine.ACTIVATE);
            listener.onSideHoldArmed(side == 1);
        }
    }

    private void endSideHoldFeedback(int side, boolean commit) {
        main.removeCallbacks(advanceSideProgress[side]);
        if (!sideFeedbackActive[side]) return;
        sideFeedbackActive[side] = false;
        listener.onSideHoldEnded(side == 1, commit, sideSourceRevisions[side],
                sidePolicyRevisions[side], sideNative[side]);
    }

    private void cancelSideHold(int side) {
        main.removeCallbacks(armSideHolds[side]);
        endSideHoldFeedback(side, false);
        sideHolds[side].cancel();
    }

    void cancelSideHoldGestures() {
        if (Looper.myLooper() == main.getLooper()) {
            cancelSideHold(0);
            cancelSideHold(1);
        } else main.post(this::cancelSideHoldGestures);
    }

    private void clearSideHolds() {
        for (int side = 0; side < 2; side++) {
            sideHolds[side].clear();
            sideNative[side] = false;
        }
    }

    private boolean bottomRecenterEligible() {
        return (bottomRecenterNative ? isNativeInputReady() : isCustomInputReady())
                && rawPointerCount == 1 && rawContactCurrent()
                && pendingActive == null && pendingModeKeyCode < 0 && !modeChordUsed
                && !physicalVolumeDown[0] && !physicalVolumeDown[1]
                && !displayMenuActive && !displayMenuPointerMode && !podWidgetDeckActive
                && listener.allowBottomRecenter()
                && bottomRecenterSourceRevision == listener.bottomRecenterSourceRevision()
                && bottomHoldPolicyRevision == listener.edgeHoldPolicyRevision();
    }

    private boolean topHoldEligible() {
        return (topHoldNative ? isNativeInputReady() : isCustomInputReady())
                && rawPointerCount == 1 && rawContactCurrent()
                && pendingActive == null && pendingModeKeyCode < 0 && !modeChordUsed
                && !physicalVolumeDown[0] && !physicalVolumeDown[1]
                && !displayMenuActive && !displayMenuPointerMode && !podWidgetDeckActive
                && listener.allowTopHold()
                && topHoldSourceRevision == listener.bottomRecenterSourceRevision()
                && topHoldPolicyRevision == listener.edgeHoldPolicyRevision();
    }

    private void armTopHoldIfCurrent() {
        if (!topHold.holding() || !topHoldEligible()) { cancelTopHold(); return; }
        if (topHold.arm()) {
            main.removeCallbacks(advanceTopHoldProgress);
            claimDrawForEdgeHold();
            emitHaptic(HapticEngine.ACTIVATE);
            listener.onTopHoldArmed();
        }
    }

    private void endTopHoldFeedback(boolean commit) {
        main.removeCallbacks(advanceTopHoldProgress);
        if (!topHoldFeedbackActive) return;
        topHoldFeedbackActive = false;
        listener.onTopHoldEnded(commit, topHoldSourceRevision,
                topHoldPolicyRevision, topHoldNative);
    }

    private void cancelTopHold() {
        main.removeCallbacks(armTopHold);
        endTopHoldFeedback(false);
        topHold.cancel();
    }

    void cancelTopHoldGesture() {
        if (Looper.myLooper() == main.getLooper()) cancelTopHold();
        else main.post(this::cancelTopHold);
    }

    private void armBottomRecenterIfCurrent() {
        if (!bottomRecenter.holding() || !bottomRecenterEligible()) {
            cancelBottomRecenter();
            return;
        }
        if (bottomRecenter.arm()) {
            main.removeCallbacks(advanceBottomRecenterProgress);
            claimDrawForEdgeHold();
            emitHaptic(HapticEngine.ACTIVATE);
            listener.onBottomRecenterArmed();
        }
    }

    private void endBottomRecenterFeedback(boolean commit) {
        main.removeCallbacks(advanceBottomRecenterProgress);
        if (!bottomRecenterFeedbackActive) return;
        bottomRecenterFeedbackActive = false;
        listener.onBottomRecenterEnded(commit, bottomRecenterSourceRevision,
                bottomHoldPolicyRevision, bottomRecenterNative);
    }

    private void cancelBottomRecenter() {
        cancelTopHold();
        cancelSideHold(0);
        cancelSideHold(1);
        main.removeCallbacks(armBottomRecenter);
        endBottomRecenterFeedback(false);
        bottomRecenter.cancel();
    }

    void cancelBottomRecenterGesture() {
        if (Looper.myLooper() == main.getLooper()) cancelBottomRecenter();
        else main.post(this::cancelBottomRecenter);
    }

    boolean isCustomInputReady() {
        return running && active && touchExclusive && !systemMenuSuspended
                && !displayMenuActive && !displayMenuPointerMode && !podWidgetDeckActive
                && pendingActive == null;
    }

    boolean isNativeInputReady() {
        return running && !active && !touchExclusive && !systemMenuSuspended
                && !displayMenuActive && !displayMenuPointerMode && !podWidgetDeckActive
                && pendingActive == null;
    }

    /** Read-only proof for the currently held recenter feedback, not an action request. */
    boolean ownsBottomRecenterFeedback(String key) {
        return Looper.myLooper() == main.getLooper() && bottomRecenterFeedbackActive
                && bottomRecenterEligible()
                && BottomRecenterFeedbackPolicy.current(key,
                        bottomRecenter.holding(), bottomRecenter.armed());
    }

    boolean ownsEdgeHoldFeedback(String key) {
        for (int side = 0; side < 2; side++) {
            if (EdgeHoldFeedbackPolicy.isSide(key, side == 1)) {
                return Looper.myLooper() == main.getLooper() && sideFeedbackActive[side]
                        && sideHoldEligible(side)
                        && EdgeHoldFeedbackPolicy.current(key,
                                sideHolds[side].holding(), sideHolds[side].armed());
            }
        }
        if (EdgeHoldFeedbackPolicy.isTop(key)) {
            return Looper.myLooper() == main.getLooper() && topHoldFeedbackActive
                    && topHoldEligible()
                    && EdgeHoldFeedbackPolicy.current(key, topHold.holding(), topHold.armed());
        }
        if (EdgeHoldFeedbackPolicy.isBottom(key)) {
            return Looper.myLooper() == main.getLooper() && bottomRecenterFeedbackActive
                    && bottomRecenterEligible()
                    && EdgeHoldFeedbackPolicy.current(key,
                            bottomRecenter.holding(), bottomRecenter.armed());
        }
        return false;
    }
    private final NativeTrackpad trackpad = new NativeTrackpad(main, this::handleVirtualMouseFailure,
            this::pacedPointerEligible);
    private long nextTrackpadGuardLogAt;
    private int trackpadGuardLogsSuppressed;
    private final TrackpadMotion trackpadMotion = new TrackpadMotion(new TrackpadMotion.Output() {
        @Override public boolean liveSwipes() { return true; }
        @Override public void liveSwipe(int a,float x,float y,long t) { gestureInput.liveSwipe(a,x,y,t); }
        @Override public void tapResult(String result,long duration,float travel) {
            if(BuildConfig.DIAGNOSTICS) Log.i(TAG,"Trackpad tap result="+result+" durationMs="+duration+" travel="+travel);
        }
        @Override public void pointerGuardResult(String outcome,int rejected,float dx,float dy,
                long gapMs,int coherentSamples) {
            if(!BuildConfig.DIAGNOSTICS)return;
            long now=SystemClock.uptimeMillis();
            if(now<nextTrackpadGuardLogAt) {
                trackpadGuardLogsSuppressed=Math.min(9999,trackpadGuardLogsSuppressed+1); return;
            }
            nextTrackpadGuardLogAt=now+1000L;
            Log.i(TAG,"Trackpad pointer guard outcome="+outcome+" rejected="+rejected
                    +" firstDx="+dx+" firstDy="+dy+" firstGapMs="+gapMs
                    +" coherentSamples="+coherentSamples+" reportsSuppressed="+trackpadGuardLogsSuppressed
                    +"; contact summary, not rejection time or rendered movement");
            trackpadGuardLogsSuppressed=0;
        }
        @Override public void swipeResult(String result,int contacts,float distance) {
            Log.i(TAG,"Trackpad swipe result="+result+" peakContacts="+contacts+" distance="+distance);
        }
        @Override public void move(int x, int y) { if(pointerTrackpadActive())trackpad.move(x, y); }
        // Two fingers scroll like a mouse wheel at the cursor (Trackpad settings).
        @Override public void wheel(int horizontal, int vertical) { if(pointerTrackpadActive())trackpad.scroll(horizontal, vertical); }
        @Override public void movePointer(int x, int y) {
            if(pointerTrackpadActive())trackpad.movePointer(x,y); else trackpad.endPointer(false);
        }
        @Override public void endPointer(boolean complete) { trackpad.endPointer(complete); }
        @Override public void click(int button) {
            if(!pointerTrackpadActive())return;
            // Over a Flutter app the helper catches INAIR's click and sends it again as a normal one.
            if(listener.catchTrackpadClick(button,() -> { if(pointerTrackpadActive())trackpad.click(button); }))return;
            trackpad.click(button);
        }
        @Override public void swipe(float sx, float sy, float ex, float ey, long duration) {
            performTrackpadSwipe(sx, sy, ex, ey, duration);
        }
        @Override public void swipeTrace(float[] points) {
            if(running && active && trackpad.isReady() && gestureInput.isReady()) gestureInput.swipeTrace(points);
            else Log.w(TAG,"Trackpad swipe delivery not ready: running="+running+" active="+active+" mouse="+trackpad.isReady());
        }
        @Override public void setPressed(boolean pressed) {
            if(pressed&&!pointerTrackpadActive())return;
            trackpad.setPressed(pressed);
            if (pressed) emitHaptic(HapticEngine.HOLD);
            if (BuildConfig.DIAGNOSTICS) Log.i(TAG, "Trackpad mouse button=" + (pressed ? "DOWN" : "UP"));
        }
        // DEBUG only: a slide right after the hold tick moved the cursor instead of dragging.
        @Override public void holdGraceMove(long msSinceArmed) {
            if (BuildConfig.DIAGNOSTICS) Log.i(TAG, "Trackpad hold-grace cursor move afterArmMs=" + msSinceArmed);
        }
    });
    private final Runnable trackpadHold = this::performTrackpadHold;
    // Draw mode. Strokes go to the app for matching; a still hold shows the gesture sheet.
    private final DrawStrokeCapture drawCapture = new DrawStrokeCapture();
    private boolean drawStrokeRecorderOnly;
    private Object drawStartFocus;
    private long contactRevision, homeShortcutRevision;
    private volatile boolean drawProgressEnabled;
    private final DrawStrokeCapture.Sink drawSink = new DrawStrokeCapture.Sink() {
        @Override public void stroke(float[] xy, int fingers, long durationMs, int tapFingers, int flags) {
            stroke(xy, fingers, durationMs, tapFingers, flags, null);
        }
        // With each finger's own path.
        @Override public void stroke(float[] xy, int fingers, long durationMs, int tapFingers, int flags, float[][] fingerPaths) {
            flushDrawProgress(); // the last points reach the preview before the finished stroke
            if (drawStrokeRecorderOnly) flags |= DrawStrokeCapture.FLAG_RECORDER_ONLY;
            listener.onDrawStroke(xy, fingers, durationMs, tapFingers, flags, fingerPaths);
        }
        @Override public void dropped(String reason) {
            // A recorder that saw live points also needs to know when a discarded touch lifts.
            if (drawProgressEnabled && drawProgressStroke == drawCapture.strokeId() && drawProgressSent > 0) {
                listener.onDrawProgressTracks(drawProgressStroke, new int[]{0}, new float[0], new int[]{0},
                        drawCapture.fingers());
            }
            listener.onDrawDropped(reason);
        }
        // DEBUG only: when the fingers of a multi-finger drawing landed/lifted (no coordinates).
        @Override public void fingerTiming(int fingers, int headPoints, int tailPoints, long allDownAfterMs,
                long liftedBeforeEndMs, boolean trimmed) {
            if (BuildConfig.DIAGNOSTICS) Log.i(TAG, "Draw finger timing fingers=" + fingers + " allDownAfterMs=" + allDownAfterMs
                    + " liftedBeforeEndMs=" + liftedBeforeEndMs + " headPoints=" + headPoints + " tailPoints=" + tailPoints
                    + " kept=" + (trimmed ? "all-fingers-part" : "whole"));
        }
        // A drawing held still at its end vibrates once (When to run: hold at the end, then lift).
        @Override public void endHold(float[] xy, int fingers) {
            emitHaptic(HapticEngine.ACTIVATE);
            if (!drawStrokeRecorderOnly && !drawProgressEnabled) listener.onLocalDrawPreview(drawCapture);
        }
        @Override public void hold(boolean holding) {
            if (holding) emitHaptic(HapticEngine.ACTIVATE);
            listener.onDrawHold(holding);
        }
    };
    /** A hold timer can run without another input frame after focus or the output changes. */
    private boolean drawStillCurrent() {
        return active && gestureView.getMode() == CircularGestureView.Mode.DRAW
                && contactRevision == listener.shortcutRevision()
                && (drawStrokeRecorderOnly || drawStartFocus == listener.drawFocus());
    }

    private void interruptDraw() {
        if (!drawCapture.active()) return;
        cancelDrawTimers();
        if (drawProgressEnabled) drawSink.dropped("cancelled");
        drawCapture.cancel(drawSink);
        listener.onLocalDrawPreview(null);
    }

    private final Runnable drawHold = () -> {
        if (!drawStillCurrent()) { interruptDraw(); return; }
        if (!drawProgressEnabled && !drawStrokeRecorderOnly)
            drawCapture.checkHold(SystemClock.uptimeMillis(), drawSink);
    };
    /** Live preview sends only the new points, at most every DRAW_PROGRESS_MS, plus a trailing send so the end
     *  of the line never waits; only when the app asks. Every touch frame is sent
     *  straight away (0), with each finger's own new points. */
    static final long DRAW_PROGRESS_MS = 0L;
    private long drawProgressAt;
    private int drawProgressSent, drawProgressStroke;
    /** Points already sent per finger track. */
    private final int[] drawProgressFingerSent = new int[DrawStrokeCapture.MAX_FINGERS];
    private final Runnable drawProgressFlush = this::flushDrawProgress;
    private final Runnable drawEndHold = () -> {
        if (!drawStillCurrent()) { interruptDraw(); return; }
        drawCapture.checkEndHold(SystemClock.uptimeMillis(), drawSink);
    };
    private long drawEndHoldDue = -1L;

    void setDrawProgressEnabled(boolean enabled) { drawProgressEnabled = enabled; }

    private void sendDrawProgress(long now) {
        if (drawCapture.strokeId() != drawProgressStroke) {
            drawProgressStroke = drawCapture.strokeId();
            drawProgressSent = 0;
            java.util.Arrays.fill(drawProgressFingerSent, 0);
        }
        // The midpoint and each finger's new points in one message (only tracks with something new).
        int slots = drawCapture.fingerSlots();
        int tracks = 1 + slots;
        int[] starts = new int[tracks], counts = new int[tracks];
        float[][] parts = new float[tracks][];
        int total = 0;
        // Track zero is the display-bounded midpoint. The following tracks keep the raw contact coordinates.
        parts[0] = drawCapture.pointsFrom(drawProgressSent);
        if (parts[0] != null) {
            starts[0] = drawProgressSent;
            counts[0] = parts[0].length / 2;
            total += counts[0];
        }
        for (int s = 0; s < slots; s++) {
            int fingerCount = drawCapture.fingerPointCount(s);
            if (fingerCount <= drawProgressFingerSent[s]) { starts[s + 1] = drawProgressFingerSent[s]; continue; }
            parts[s + 1] = drawCapture.fingerPointsFrom(s, drawProgressFingerSent[s]);
            if (parts[s + 1] == null) continue;
            starts[s + 1] = drawProgressFingerSent[s];
            counts[s + 1] = parts[s + 1].length / 2;
            total += counts[s + 1];
        }
        if (total == 0) return;
        float[] xy = new float[total * 2];
        int at = 0;
        for (int t = 0; t < tracks; t++) {
            if (parts[t] == null || counts[t] == 0) continue;
            System.arraycopy(parts[t], 0, xy, at, parts[t].length);
            at += parts[t].length;
        }
        listener.onDrawProgressTracks(drawProgressStroke, starts, xy, counts, drawCapture.fingers());
        drawProgressSent += counts[0];
        for (int s = 0; s < slots; s++) drawProgressFingerSent[s] += counts[s + 1];
        drawProgressAt = now;
    }

    private void flushDrawProgress() {
        main.removeCallbacks(drawProgressFlush);
        if (drawProgressEnabled && drawCapture.active()) sendDrawProgress(SystemClock.uptimeMillis());
    }

    private void scheduleDrawEndHold() {
        long due = drawCapture.endHoldDueAt();
        if (due == drawEndHoldDue) return;
        main.removeCallbacks(drawEndHold);
        drawEndHoldDue = due;
        if (due > 0) main.postDelayed(drawEndHold, Math.max(0L, due - SystemClock.uptimeMillis()));
    }

    private void cancelDrawTimers() {
        main.removeCallbacks(drawHold);
        main.removeCallbacks(drawEndHold);
        main.removeCallbacks(drawProgressFlush);
        drawEndHoldDue = -1L;
    }
    /** An edge hold armed during this Draw touch; the rest of the touch is not a drawing. */
    private boolean drawEdgeClaim;
    /** In Draw mode an edge hold only watches the touch until it arms, so drawings that start in an edge zone
     *  keep their whole path; once armed (2 s still) it owns the touch and the drawing is cancelled. */
    private boolean drawWatchesEdges() {
        return active && gestureView.getMode() == CircularGestureView.Mode.DRAW;
    }
    private void claimDrawForEdgeHold() {
        if (!drawWatchesEdges()) return;
        drawEdgeClaim = true;
        cancelDrawTimers();
        drawCapture.cancel(drawSink);
        listener.onLocalDrawPreview(null);
    }
    private boolean edgeHoldPending() {
        return bottomRecenter.holding() || topHold.holding() || sideHolds[0].holding() || sideHolds[1].holding();
    }
    /** Debug only: why the center shortcut contact ended, reported if center + Home misses. */
    private String centerClearReason = "none";
    private final PinchGesture pinch = new PinchGesture(new PinchGesture.Output() {
        @Override public boolean begin(float scale, long time) {
            // Finish the competing mouse/swipe stream before submitting a two-pointer DOWN.
            main.removeCallbacks(trackpadHold);
            trackpadMotion.cancel();
            cancelDeliveredPointer();
            swipeContact.cancel();
            gestureView.cancelCenterActions();
            centerTouchSession = false;
            return gestureInput.pinch(MotionEvent.ACTION_DOWN, scale, time);
        }
        @Override public boolean move(float scale, long time) {
            return gestureInput.pinch(MotionEvent.ACTION_MOVE, scale, time);
        }
        @Override public void end(long time) { gestureInput.pinch(MotionEvent.ACTION_UP, 1f, time); }
        @Override public void cancel() { gestureInput.pinch(MotionEvent.ACTION_CANCEL, 1f, SystemClock.uptimeMillis()); }
    });
    private final PinchGesture windowDistancePinch = new PinchGesture(new PinchGesture.Output() {
        @Override public boolean begin(float travel, long time) {
            return gestureInput.windowDistancePinch(MotionEvent.ACTION_DOWN,travel,time);
        }
        @Override public boolean move(float travel, long time) {
            return gestureInput.windowDistancePinch(MotionEvent.ACTION_MOVE,travel,time);
        }
        @Override public void end(long time) { gestureInput.windowDistancePinch(MotionEvent.ACTION_UP,0f,time); }
        @Override public void cancel() { gestureInput.windowDistancePinch(MotionEvent.ACTION_CANCEL,0f,0L); }
    }, true);
    private boolean windowDistanceContact;

    java.util.function.BooleanSupplier windowDistanceHoldContact() {
        if (!pinchInputOwned() || !windowDistanceAvailable || !windowDistancePinch.active()
                || gestureView.getMode()!=CircularGestureView.Mode.WINDOW_DISTANCE) return null;
        TouchFrame frame=dispatchedTouchFrame;
        return frame!=null && frame.validTime && frame.ids.length==2 && distanceHoldContactCurrent(frame)
                ? ()->distanceHoldContactCurrent(frame) : null;
    }

    // Also checked on the preview worker, before the native call. A queued lift, replaced
    // contact, or changed spacing must supersede the repeat even before main dispatches it.
    private boolean distanceHoldContactCurrent(TouchFrame frame) {
        TouchFrame latest=latestTouchFrame;
        return latest!=null && streamSession.matches(frame.generation)
                && latest.generation==frame.generation && latest.pinchEpoch==frame.pinchEpoch
                && latest.validTime && latest.ids.length==2
                && distance(frame.xs[0],frame.ys[0],frame.xs[1],frame.ys[1])
                    ==distance(latest.xs[0],latest.ys[0],latest.xs[1],latest.ys[1]);
    }

    private void cancelWindowDistancePinch() {
        boolean activePinch=windowDistancePinch.active();
        windowDistancePinch.cancel();
        // The detector can already be in its lift tail while the helper has a queued preview.
        if(!activePinch)gestureInput.windowDistancePinch(MotionEvent.ACTION_CANCEL,0f,0L);
    }

    private boolean pinchInputOwned() {
        return running && active && touchExclusive && !systemMenuSuspended && !serviceOnlyHold
                && !stopAfterRelease && pendingActive == null && !touchTimingBlocked
                && !modeChordUsed && !ignoreUntilAllUp && pendingModeKeyCode < 0
                && !displayMenuHomeClaimed && !physicalVolumeDown[0] && !physicalVolumeDown[1]
                && !displayMenuActive && !displayMenuPointerMode && !podWidgetDeckActive
                && gestureInput.isReady();
    }
    private boolean pinchEnvironmentAllowed() {
        return pinchInputOwned() && (gestureView.getMode() == CircularGestureView.Mode.SWIPE
                    || gestureView.getMode() == CircularGestureView.Mode.READER
                    || gestureView.getMode() == CircularGestureView.Mode.TRACKPAD && trackpad.isReady());
    }
    /** Reader: the one-finger zoom after a hold uses the same pinch stream, bound to the
     *  same single contact for its whole life. */
    boolean canContinueReaderZoom() {
        TouchFrame latest = latestTouchFrame, dispatched = dispatchedTouchFrame;
        return Looper.myLooper() == main.getLooper() && pinchEnvironmentAllowed()
                && gestureView.getMode() == CircularGestureView.Mode.READER
                && rawPointerCount == 1 && latest != null && dispatched != null
                && streamSession.matches(latest.generation) && latest.generation == dispatched.generation
                && latest.validTime && latest.ids.length == 1 && dispatched.ids.length == 1
                // The pinch epoch changes on every one-finger frame; instead both frames must
                // still be the finger that started this contact (latched when it landed).
                && dpadContactIdentity >= 0 && latest.ids[0] == dpadContactIdentity
                && dispatched.ids[0] == dpadContactIdentity;
    }
    /** Two-finger pinch, or Reader's one-finger zoom. */
    boolean canContinueZoom() { return canContinuePinch() || canContinueReaderZoom(); }
    boolean canContinuePinch() {
        TouchFrame latest = latestTouchFrame, dispatched = dispatchedTouchFrame;
        return Looper.myLooper() == main.getLooper() && pinchEnvironmentAllowed()
                && rawPointerCount == 2 && latest != null && dispatched != null
                && streamSession.matches(latest.generation) && latest.generation == dispatched.generation
                && latest.validTime && latest.ids.length == 2 && dispatched.ids.length == 2
                && latest.pinchEpoch == dispatched.pinchEpoch;
    }
    private boolean handlePinch(TouchFrame frame) {
        boolean eligible = pinchEnvironmentAllowed() && !trackpadMotion.hasHeldButton()
                && (gestureView.getMode()!=CircularGestureView.Mode.TRACKPAD
                    || !trackpadMotion.pointerRecoveryActive());
        boolean consumed = pinch.frame(frame.ids, frame.xs, frame.ys, frame.eventTime, eligible);
        if (consumed) {
            main.removeCallbacks(trackpadHold);
            if (BuildConfig.DIAGNOSTICS && centerTouchSession) centerClearReason = "pinch";
            centerTouchSession = false;
            gestureView.cancelCenterActions();
            if (frame.ids.length == 0) {
                trackpadMotion.frame(frame.ids, frame.xs, frame.ys, frame.eventTime, true);
                swipeContact.reset();
                ignoreUntilAllUp = false;
                clearNativeModeReleaseLatchIfFullyReleased();
            }
            signalCenterShortcutArmed();
        }
        return consumed;
    }
    private final NativeScrollWheel nativeScrollWheel=new NativeScrollWheel();
    private final WindowScrollTarget windowScrollTarget=new WindowScrollTarget();
    private long nativeScrollEpisode;
    private boolean nativeScrollUnavailable;
    private boolean nativeScrollReported;
    private void performTrackpadHold() {
        if (!rawContactCurrent()) {
            if (running && active && rawPointerCount == 1) main.postDelayed(trackpadHold, 16L);
            return;
        }
        boolean centerReserved = centerTouchSession;
        TrackpadMotion.HoldResult result = trackpadMotion.hold(SystemClock.uptimeMillis(),
            running && active && trackpad.isReady() && !modeChordUsed
                    && !ignoreUntilAllUp && pendingActive == null && pendingModeKeyCode < 0
                    && !physicalVolumeDown[0] && !physicalVolumeDown[1]
                    && !displayMenuActive && !displayMenuPointerMode && !podWidgetDeckActive
                    && gestureView.getMode() == CircularGestureView.Mode.TRACKPAD,
            centerReserved);
        if (result == TrackpadMotion.HoldResult.EARLY) {
            // Movement restarts the stationary interval. Keep this timer tied to that
            // interval, including a center contact that has left the shortcut zone.
            long delay = trackpadMotion.holdDelayMs(SystemClock.uptimeMillis(), centerReserved);
            main.postDelayed(trackpadHold, Math.max(16L, delay + 10L));
        } else if (result == TrackpadMotion.HoldResult.ARMED) {
            // No mouse-down yet: lifting right-clicks, sliding starts the drag, and
            // center + Home/Volume can still claim the chord. Make the moment perceptible.
            emitHaptic(HapticEngine.ACTIVATE);
        }
        if (BuildConfig.DIAGNOSTICS) Log.i(TAG, "Trackpad hold decision=" + result.name());
    }

    /** Shown custom modes in cycle order. Native Air Mouse always stays position 0. */
    private GestureModeOrder configuredModeOrder = GestureModeOrder.unconfigured();
    private GestureModeOrder modeOrder = configuredModeOrder;
    private boolean windowDistanceAvailable;

    /**
     * Only the order changes here. A mode hidden while in use stays active until the next switch,
     * which skips it; switching now could land mid-chord, mid-key or during Window Controls.
     */
    void configureModeOrder(GestureModeOrder order) {
        main.post(() -> {
            configuredModeOrder = order == null ? GestureModeOrder.unconfigured() : order;
            refreshAvailableModes();
        });
    }

    /** Main thread, using the helper's observed INAIR window mode. The saved order stays intact. */
    void setWindowDistanceAvailable(boolean available) {
        if(windowDistanceAvailable==available)return;
        windowDistanceAvailable=available;
        refreshAvailableModes();
        if(available||gestureView.getMode()!=CircularGestureView.Mode.WINDOW_DISTANCE)return;
        cancelWindowDistancePinch();
        int old=CircularGestureView.Mode.WINDOW_DISTANCE.ordinal();
        int next=configuredModeOrder.isShown(old)?configuredModeOrder.step(old,1):modeOrder.first();
        if(next!=GestureModeOrder.NATIVE)gestureView.restoreMode(modeAt(next));
        if(running&&!displayMenuActive&&!displayMenuPointerMode&&!podWidgetDeckActive
                &&(active||Boolean.TRUE.equals(pendingActive)))setActiveInternal(next!=GestureModeOrder.NATIVE);
    }

    private void refreshAvailableModes() {
        modeOrder=windowDistanceAvailable?configuredModeOrder
                :configuredModeOrder.without(CircularGestureView.Mode.WINDOW_DISTANCE.ordinal());
        gestureView.setModeOrder(modeOrder);
    }

    private static CircularGestureView.Mode modeAt(int ordinal) {
        return CircularGestureView.Mode.values()[ordinal];
    }

    /** Reader: a two-finger contact, kept from page turns until every finger lifts. */
    private boolean readerMultiContact;
    /**
     * Reader: the center held still past ReaderGesture.ZOOM_HOLD_MS arms the zoom (with a
     * vibration); sliding up or down then hands the contact to the gesture view as a zoom. A
     * chord, a pending key, a second finger or moving away first leaves the center alone.
     */
    private boolean readerCenterZoomArmed;
    private float readerCenterZoomY;
    // Where the finger rested when the current hold started (a wobble restarts the hold).
    private float readerZoomAnchorX, readerZoomAnchorY;
    private boolean readerZoomReanchored;
    private final Runnable readerCenterZoom = new Runnable() {
        @Override public void run() {
            if (!running || !active || !centerTouchSession || rawPointerCount != 1 || modeChordUsed
                    || pendingModeKeyCode >= 0 || physicalVolumeDown[0] || physicalVolumeDown[1]
                    || ignoreUntilAllUp || displayMenuActive || displayMenuPointerMode
                    || podWidgetDeckActive || pendingActive != null
                    || gestureView.getMode() != CircularGestureView.Mode.READER) return;
            if (!rawContactCurrent()) { main.postDelayed(this, 16L); return; }
            float travel = (float) Math.hypot(rawX - readerZoomAnchorX, rawY - readerZoomAnchorY);
            if (readerZoomReanchored ? !ReaderGesture.zoomRearms(travel) : !ReaderGesture.zoomArms(travel)) {
                // The finger moved but is still a center contact: hold again from here, and
                // this time only a genuinely still finger arms (a slow scroll never does).
                readerZoomAnchorX = rawX;
                readerZoomAnchorY = rawY;
                readerZoomReanchored = true;
                main.postDelayed(this, ReaderGesture.ZOOM_HOLD_MS);
                return;
            }
            readerCenterZoomArmed = true;
            readerCenterZoomY = rawY;
            emitHaptic(HapticEngine.ACTIVATE);
            Log.i(TAG, "Reader zoom armed at the center");
        }
    };

    /** Reader: how page turns are sent (ReaderGesture.LEFT_RIGHT / PAGE_KEYS / SCROLL). */
    void configureReader(int method) {
        main.post(() -> gestureView.setReaderTurnMethod(method));
    }

    /** The Trackpad's extra acceleration and two-finger wheel (Scroll's speed and direction are process-wide). */
    void configureScrollFeel(float extra, boolean wheel) {
        main.post(() -> trackpadMotion.configureFeel(extra, wheel));
    }

    /** Reader: ReaderGesture.ZOOM_CONTINUOUS or ZOOM_ONE_STEP. */
    void configureReaderZoom(int style) {
        main.post(() -> gestureView.setReaderZoomStyle(style));
    }

    void configureTrackpad(float speed, boolean tap, boolean hold) {
        configureTrackpad(speed, tap, hold, TrackpadSlowDragAssist.STANDARD);
    }

    /** PC-style pointer for one-finger pointing (TrackpadPointerFeel). */
    void configureTrackpadFeel(boolean smooth) {
        main.post(() -> trackpadMotion.setSmoothPointer(smooth));
    }
    void configureTrackpadAccelerationCompensation(boolean enabled) {
        main.post(() -> trackpad.configureAccelerationCompensation(enabled));
    }
    void configureTrackpadPacing(int level) {
        main.post(() -> trackpad.configurePointerPacing(level));
    }

    void configureTrackpad(float speed, boolean tap, boolean hold, int assistLevel) {
        main.post(() -> {
            if (!trackpadMotion.configure(speed, tap, hold, assistLevel)) return;
            main.removeCallbacks(trackpadHold);
            if (rawPointerCount == 0) trackpadMotion.frame(0, 0, 0, 0, false);
        });
    }

    private boolean syncTrackpad() {
        pinch.cancel();
        cancelWindowDistancePinch();
        if (rawPointerCount == 0) {
            pinch.resetAfterLift();
            windowDistancePinch.resetAfterLift();
            windowDistanceContact=false;
        }
        main.removeCallbacks(trackpadHold);
        trackpadMotion.cancel();
        resetNativeScroll();
        nativeScrollEpisode++;
        nativeScrollUnavailable=false;
        if (running && !systemMenuSuspended && active && touchExclusive && !displayMenuActive
                && !displayMenuPointerMode && !podWidgetDeckActive
                && (gestureView.getMode() == CircularGestureView.Mode.TRACKPAD
                    ||gestureView.getMode() == CircularGestureView.Mode.SCROLL)) {
            if (!trackpad.open(gestureView.getMode()==CircularGestureView.Mode.TRACKPAD)) {
                if(gestureView.getMode()==CircularGestureView.Mode.SCROLL)markNativeScrollUnavailable();
                else { stop();return false; }
            }
            if (rawPointerCount == 0) trackpadMotion.frame(0, 0, 0, 0, false);
        } else trackpad.close();
        return true;
    }
    /** After a Pod shake, prime the trackpad mouse once more; only with no finger down and an idle pointer. */
    boolean primeTrackpadAfterShake() {
        if (rawPointerCount != 0 || !pacedPointerEligible() || !trackpad.isReady()) return false;
        return trackpad.primePointer();
    }
    // Native Scroll boundary: no input monitor, cursor coordinates or center fallback.
    private boolean pointerTrackpadActive() {
        return running&&active&&gestureView.getMode()==CircularGestureView.Mode.TRACKPAD;
    }
    /** Rechecked when a delayed report is actually sent, including a synchronous normal-lift flush. */
    private boolean pacedPointerEligible() {
        return pointerTrackpadActive() && touchExclusive && !systemMenuSuspended
                && !displayMenuActive && !displayMenuPointerMode && !podWidgetDeckActive
                && !serviceOnlyHold && !stopAfterRelease && pendingActive == null
                && !touchTimingBlocked && !modeChordUsed && !ignoreUntilAllUp
                && pendingModeKeyCode < 0 && !physicalVolumeDown[0] && !physicalVolumeDown[1];
    }
    private void handleVirtualMouseFailure() {
        if(running&&active&&gestureView.getMode()==CircularGestureView.Mode.SCROLL) {
            markNativeScrollUnavailable();return;
        }
        Log.e(TAG,"Virtual mouse unavailable; releasing all input");stop();
    }
    private void markNativeScrollUnavailable() {
        if(nativeScrollUnavailable)return;
        nativeScrollUnavailable=true;
        cancelDeliveredPointer();gestureView.cancelForModeShortcut();
        Log.w(TAG,"Native wheel Scroll unavailable; controller and mode shortcuts remain active");
        long failedEpisode=nativeScrollEpisode;
        main.post(()->{
            if(failedEpisode==nativeScrollEpisode&&running&&active&&nativeScrollUnavailable
                    &&gestureView.getMode()==CircularGestureView.Mode.SCROLL
                    &&pendingActive==null&&pendingModeKeyCode<0&&!modeChordUsed
                    &&!systemMenuSuspended&&!displayMenuActive&&!displayMenuPointerMode&&!podWidgetDeckActive)
                listener.onScrollUnavailable();
        });
    }
    private void resetNativeScroll() { nativeScrollWheel.reset();windowScrollTarget.reset();nativeScrollReported=false; }
    private boolean scrollContactAllowed() {
        return running&&!systemMenuSuspended&&active&&touchExclusive&&rawPointerCount==1
                &&rawContactCurrent()&&!touchTimingBlocked&&!modeChordUsed&&!ignoreUntilAllUp
                &&pendingActive==null&&pendingModeKeyCode<0&&!physicalVolumeDown[0]&&!physicalVolumeDown[1]
                &&!displayMenuActive&&!displayMenuPointerMode&&!podWidgetDeckActive
                &&(gestureView.getMode()==CircularGestureView.Mode.SCROLL
                    ||gestureView.getMode()==CircularGestureView.Mode.READER);
    }
    boolean canPrepareWindowScroll() {
        if(Looper.myLooper()!=main.getLooper())return false;
        if(!scrollContactAllowed()||nativeScrollUnavailable){windowScrollTarget.block();return false;}
        return !windowScrollTarget.blocked();
    }
    void windowScrollAccepted(int zone,boolean horizontal) {
        if(nativeScrollReported)return;
        nativeScrollReported=true;
        Log.i(TAG,"Focused-window scroll queued axis="+(horizontal?"horizontal":"vertical")
                +" zone="+(horizontal?1:zone)+"; app result not confirmed");
    }
    WindowScrollTarget.Packet prepareWindowScroll(int zone,int[] target,float horizontal,float vertical) {
        if(Looper.myLooper()!=main.getLooper())return null;
        if(!scrollContactAllowed()||nativeScrollUnavailable) {windowScrollTarget.block();return null;}
        if(horizontal!=0) {
            if(target==null||target.length!=3||vertical!=0) {windowScrollTarget.block();return null;}
            NativeScrollWheel.Packet wheel=nativeScrollWheel.step(target[0],target[1],target[2],horizontal,0,trackpad.isReady());
            // Pin cancellation context even before a complete horizontal detent is ready.
            WindowScrollTarget.Packet packet=windowScrollTarget.step(1,target,wheel==null?0:wheel.horizontal(),0);
            return wheel==null?null:packet;
        }
        return windowScrollTarget.step(zone,target,vertical);
    }
    void windowScrollRejected() {
        if(Looper.myLooper()!=main.getLooper()||nativeScrollUnavailable)return;
        nativeScrollUnavailable=true;
        long failedEpisode=nativeScrollEpisode;
        // Reject further output immediately, but cancel the view outside its callback.
        main.post(()->{
            if(failedEpisode==nativeScrollEpisode&&running&&active
                    &&gestureView.getMode()==CircularGestureView.Mode.SCROLL) {
                nativeScrollUnavailable=false;markNativeScrollUnavailable();
            }
        });
    }
    // End Native Scroll boundary.
    private Listener listener;
    private final KeyForwarder keyForwarder;
    private final CircularGestureView gestureView;
    private final CircularGestureView.Input gestureInput;
    private void performTrackpadSwipe(float sx, float sy, float ex, float ey, long duration) {
        if (!running || !active || !trackpad.isReady() || !gestureInput.isReady()) return;
        // Identical target/injection backend and normalized bounds to Swipe mode.
        gestureInput.swipe(Math.max(.12f, Math.min(.88f, sx / POD_SIZE)),
                Math.max(.12f, Math.min(.88f, sy / POD_SIZE)),
                Math.max(.08f, Math.min(.92f, ex / POD_SIZE)),
                Math.max(.08f, Math.min(.92f, ey / POD_SIZE)), duration);
    }
    private volatile boolean running;
    private volatile boolean active;
    private volatile boolean systemMenuSuspended;
    private int observedSystemKeys;
    private final PodPowerMenuInputTrace powerMenuInputTrace = new PodPowerMenuInputTrace();
    private volatile Boolean pendingActive;
    private boolean pendingManualSelection;
    private volatile int stateRequest;
    private volatile int appliedStateRequest;
    private int pendingCycleKey = -1;
    private final boolean[] physicalVolumeDown = new boolean[2];
    private final Runnable completeModeHandoff = () -> {
        if (!running || !handoffReady()) return;
        boolean next = pendingActive;
        boolean manual = pendingManualSelection;
        pendingManualSelection = false;
        pendingActive = null;
        pendingCycleKey = -1;
        ignoreUntilAllUp = false;
        centerTouchSession = false;
        centerChordGrace = false;
        modeChordUsed = false;
        Log.i(TAG, "Completing mode handoff after physical chord release");
        clearReleaseHint();
        setActiveInternal(next, manual);
        emitHaptic(HapticEngine.ACTIVATE);
    };

    private void scheduleModeHandoff() {
        reportReleaseHint();
        main.removeCallbacks(completeModeHandoff);
        if (handoffReady()) {
            // Let the native reader consume the final release frame before acquiring input.
            main.postDelayed(completeModeHandoff, 40L);
        }
    }

    private boolean handoffReady() {
        return ModeHandoffPolicy.ready(pendingActive, rawPointerCount,
                physicalVolumeDown[0], physicalVolumeDown[1]);
    }
    private volatile boolean customActivationAllowed = true;
    private volatile boolean touchExclusive;
    private volatile boolean keysExclusive;
    private volatile boolean homeOnlyKeysExclusive;
    private boolean centerChordGrace;
    private boolean centerTouchSession;
    private final CenterShortcutContact centerContactTracker = new CenterShortcutContact();
    private final SwipeContactOwnership swipeContact = new SwipeContactOwnership();
    private final DpadContactOwnership dpadContact = new DpadContactOwnership();
    private int dpadContactIdentity = -1;
    private boolean nativeCenterExited;
    private boolean modeChordUsed;
    // A deliberate center + long-Volume hold must remain consumed until the complete
    // physical chord is released while the service shuts down and restores native input.
    private boolean nativeModeReleaseLatch;
    private volatile boolean displayMenuActive;
    private boolean gesturePickerInput;
    private final boolean[] gesturePickerVolumeKeys = new boolean[2];
    private volatile boolean displayMenuPointerMode;
    private boolean resumeCustomAfterDisplayMenu;
    private volatile boolean podWidgetDeckActive;
    private boolean widgetScreenshotEnabled = true;
    private final WidgetScreenshotShortcut widgetScreenshot = new WidgetScreenshotShortcut();
    private int widgetScreenshotProgress = -1;
    private final Runnable widgetScreenshotPulse = this::updateWidgetScreenshotProgress;
    // Pod screen screenshots: with widgets closed and no external display, Native mode owns
    // both button devices so a two-volume hold never reaches Android's volume handling.
    static final long POD_CHORD_HOLD_BACK_MS = 150L;
    private boolean podScreenKeysWanted;   // helper: Pod used on its own, awake, option on
    private boolean podScreenIdleOwned;    // Native idle currently owns both devices for it
    private boolean homeWaitingForRelease;
    private boolean idleOwnershipPending;  // an ownership change waits until buttons are up
    private final WidgetScreenshotShortcut podScreenshot = new WidgetScreenshotShortcut();
    private int podHeldBack = -1;
    private boolean podChordClaimed;
    private final boolean[] podPassthrough = new boolean[2];
    private int podScreenshotProgress = -1;
    private int timedHomeCode = -1;
    private final Runnable podHoldBackExpired = this::flushPodHeldBack;
    private final Runnable podScreenshotPulse = this::updatePodScreenshotProgress;
    // Hold a Volume button on INAIR's own Pod screen to keep changing the volume (uses the same button ownership).
    private boolean podVolumeRepeatWanted;
    private long podHeldBackAt;
    private final PodVolumeHoldRepeat podVolumeRepeat = new PodVolumeHoldRepeat();
    private final Runnable podVolumeRepeatStep = this::podVolumeRepeatStep;
    // A voice question on screen: a plain Volume press answers it (VoiceQuestionKeys). Native idle takes both
    // button devices for it, as for Pod screen screenshots, and gives them back once every button is up.
    private boolean voiceKeysWanted;
    private boolean voiceIdleOwned;
    private long voiceKeysSince;
    private final boolean[] voiceKeyOwned = new boolean[2];
    private final long[] voiceKeyDownAt = new long[2];
    private boolean voiceKeysBoth;
    private final Runnable retryIdleOwnership = () -> {
        if (!idleOwnershipPending || observedSystemKeys != 0) return;
        if (!nativeIdle()) { idleOwnershipPending = false; return; }
        applyIdleKeyOwnership();
    };

    private void clearWidgetScreenshotProgress() {
        main.removeCallbacks(widgetScreenshotPulse);
        if (widgetScreenshotProgress >= 0) {
            widgetScreenshotProgress = -1;
            listener.onPodWidgetScreenshotProgress(-1);
        }
    }

    private void resetWidgetScreenshot(boolean upHeld, boolean downHeld) {
        widgetScreenshot.reset(upHeld, downHeld);
        clearWidgetScreenshotProgress();
        // A reset (widgets opened/closed, touch or input changes) also ends a pending held-button jump.
        widgetLongPress.reset(upHeld, downHeld);
        main.removeCallbacks(widgetLongPressCheck);
    }

    /** Volume Up held = first page, Volume Down held = last page (widgets only, one button). */
    private final WidgetVolumeLongPress widgetLongPress = new WidgetVolumeLongPress();
    private final Runnable widgetLongPressCheck = this::checkWidgetLongPress;

    private void checkWidgetLongPress() {
        if (!running || !podWidgetDeckActive || systemMenuSuspended) return;
        int jump = widgetLongPress.poll(SystemClock.uptimeMillis());
        if (jump == WidgetVolumeLongPress.NONE) return;
        boolean first = jump == WidgetVolumeLongPress.FIRST;
        if (!listener.onPodWidgetDeckJump(first)) {
            // Arrange, a menu or a single page: the release keeps its ordinary step.
            widgetLongPress.declined();
            return;
        }
        // The held button now belongs to the jump: no page step or screenshot hold until both are up.
        widgetScreenshot.reset(physicalVolumeDown[1], physicalVolumeDown[0]);
        clearWidgetScreenshotProgress();
        listener.onPodWidgetDeckInteraction();
        emitHaptic(HapticEngine.TICK);
        Log.i(TAG, first ? "Widget Deck Volume Up held: first page" : "Widget Deck Volume Down held: last page");
    }

    private void updateWidgetScreenshotProgress() {
        main.removeCallbacks(widgetScreenshotPulse);
        int step = running && podWidgetDeckActive && !systemMenuSuspended && widgetScreenshotEnabled
                ? widgetScreenshot.progress(SystemClock.uptimeMillis()) : -1;
        if (step != widgetScreenshotProgress) {
            int previous = widgetScreenshotProgress;
            widgetScreenshotProgress = step;
            listener.onPodWidgetScreenshotProgress(step);
            if (step == 100 && previous < 100) emitHaptic(HapticEngine.HOLD);
        }
        // Event-driven only: no idle polling and no animation loop once ready.
        if (step >= 0 && step < 100) main.postDelayed(widgetScreenshotPulse, 100L);
    }
    private boolean homeOverrideEnabled;
    private boolean centerHomeShortcutEnabled = true;
    private int centerVolumeAction = AppPreferences.ShortcutAction.GESTURE_CONTROLS.code;
    private boolean homeLongPressPending;
    private boolean homeLongPressTriggered;
    private int homeLongPressCode = -1;
    private boolean suppressTriggeredHomeUntilRelease;
    private boolean displayMenuTouchActive;
    private boolean displayMenuHomeClaimed;
    private int displayMenuHomeCode = -1;
    private long displayMenuHomePressedAt;
    private long lastPodWidgetActivityAt;
    private boolean podWidgetHoldEligible;
    private float displayMenuStartX;
    private float displayMenuStartY;
    private float displayMenuLastX;
    private float displayMenuLastY;
    private float displayMenuPeakDx;
    private float displayMenuPeakDy;
    private int displayMenuLockedDirection;
    /**
     * The popup's D-pad steps as soon as a swipe registers and keeps stepping while the finger is held
     * there, like D-pad mode (first repeat after DpadGesture.INITIAL_DELAY_MS, then every DpadGesture.REPEAT_MS); lifting
     * doesn't add another step. Main thread (touch frames arrive there).
     */
    private boolean displayMenuStepSent;
    private final Runnable displayMenuRepeat = this::displayMenuRepeatStep;

    private void displayMenuRepeatStep() {
        if (!displayMenuActive || !displayMenuTouchActive || displayMenuLockedDirection == 0 || ignoreUntilAllUp) return;
        if (!DpadGesture.stillPushed(displayMenuLockedDirection, displayMenuLastX - displayMenuStartX,
                displayMenuLastY - displayMenuStartY, DISPLAY_MENU_SWIPE_THRESHOLD)) {
            main.postDelayed(displayMenuRepeat, DpadGesture.REPEAT_MS);  // pulled back: wait; it resumes if pushed again
            return;
        }
        listener.onDisplayModeMenuNavigate(displayMenuLockedDirection);
        main.postDelayed(displayMenuRepeat, DpadGesture.REPEAT_MS);
    }
    private final boolean[] claimedVolumeKeys = new boolean[2];
    private final boolean[] displayMenuClaimedVolumeKeys = new boolean[2];
    private int pendingModeKeyCode = -1;
    private long pendingModeKeyAt;
    private boolean serviceHoldInvalidated;
    // Own only the service chord where no existing short mapping owns it.
    // Cancellation remains quarantined through full release; never replay widget input.
    private boolean serviceOnlyHold, serviceOnlyCancelled, serviceOnlyNativeTap;
    private int serviceOnlyKey = -1;
    private final ShortcutReleaseHint.State releaseHint = new ShortcutReleaseHint.State();
    private void reportReleaseHint() {
        reportReleaseHint(false);
    }
    private void reportReleaseHint(boolean force) {
        String action = stopAfterRelease ? "STOP" : pendingActive == null ? ""
                : pendingActive ? gestureView.getMode().name() : "NATIVE";
        int mask = ShortcutReleaseHint.mask(rawPointerCount > 0, physicalVolumeDown[0] || physicalVolumeDown[1]);
        boolean changed = releaseHint.update(action, mask);
        if (changed || force && releaseHint.active())
            listener.onReleaseHint(releaseHint.action(), releaseHint.mask());
    }
    /** Restore the current instruction after a cancelled countdown, without input changes. */
    boolean refreshReleaseHint() {
        if (!running || systemMenuSuspended) return false;
        reportReleaseHint(true);
        return releaseHint.active();
    }
    /** Read-only proof for a persistent instruction; never commits or refreshes input. */
    boolean ownsReleaseHint(String key) {
        Boolean pending=pendingActive;
        if(Looper.myLooper()!=main.getLooper()||!running||systemMenuSuspended||!releaseHint.active()
                ||pending==null||stopAfterRelease)return false;
        String action=pending?gestureView.getMode().name():"NATIVE";
        int mask=ShortcutReleaseHint.mask(rawPointerCount>0,physicalVolumeDown[0]||physicalVolumeDown[1]);
        return mask!=0&&mask==releaseHint.mask()&&action.equals(releaseHint.action())
                &&ShortcutReleaseHint.key(action,mask).equals(key);
    }
    private void clearReleaseHint() {
        releaseHint.update("", 0);
        // Completion/teardown must also clear a persistent countdown which may
        // have replaced the release hint while the tracked hint was inactive.
        listener.onReleaseHint("", 0);
    }
    private final Runnable holdProgress = new Runnable() {
        @Override public void run() {
            if (!serviceShortcutEnabled || !running || serviceHoldInvalidated || stopAfterRelease || pendingModeKeyCode < 0
                    || !ServiceShortcutPolicy.hold(rawPointerCount, rawCentroidX, rawCentroidY,
                    physicalVolumeDown[0], physicalVolumeDown[1], !touchTimingBlocked)) return;
            listener.onHoldProgress((int) Math.min(3, (SystemClock.uptimeMillis() - pendingModeKeyAt) / 500));
            main.postDelayed(this, 500);
        }
    };
    private void armModeHold(int code) {
        pendingModeKeyCode = code;
        pendingModeKeyAt = SystemClock.uptimeMillis();
        serviceHoldInvalidated = !ServiceShortcutPolicy.singleKey(physicalVolumeDown[0],physicalVolumeDown[1]);
        main.removeCallbacks(holdProgress);
        main.postDelayed(holdProgress, 500);
        // The service hold is independent of the configured short mapping.
        main.removeCallbacks(modeKeyLongPress);
        if (serviceShortcutEnabled) main.postDelayed(modeKeyLongPress, MODE_KEY_LONG_PRESS_MS);
    }
    private long modeKeyDebounceUntil;
    private long nativeModeRearmAt;
    private boolean ignoreUntilAllUp;
    private volatile int rawPointerCount;
    private float rawX;
    private float rawY;
    private float rawCentroidX;
    private float rawCentroidY;
    private float centerStartX;
    private float centerStartY;
    private long rawDownAt;
    private boolean deliveredPointer;
    private long deliveredDownAt;
    private boolean twoFingerArmed;
    private float twoFingerStartX;
    private float twoFingerStartY;
    private FileInputStream touchStream;
    private FileInputStream keyStream;
    private FileInputStream volumeDownStream;
    private final InputSessionEpoch streamSession = new InputSessionEpoch();
    private volatile TouchFrame latestTouchFrame;
    private TouchFrame dispatchedTouchFrame;
    private boolean touchTimingBlocked;

    private boolean rawContactCurrent() {
        TouchFrame latest = latestTouchFrame;
        TouchFrame dispatched = dispatchedTouchFrame;
        return latest != null && dispatched != null && !touchTimingBlocked
                && streamSession.matches(latest.generation)
                && latest.generation == dispatched.generation
                && RawInputTimestamp.currentContact(dispatched.contactState, latest.contactState,
                        latest.ids.length, latest.validTime);
    }

    private final Runnable podWidgetActivityPulse = new Runnable() {
        @Override public void run() {
            if (!running || !podWidgetDeckActive || rawPointerCount <= 0) return;
            listener.onPodWidgetDeckInteraction();
            main.postDelayed(this, 1000L);
        }
    };

    private final Runnable podWidgetHoldPulse = new Runnable() {
        @Override public void run() {
            if (!running || !podWidgetDeckActive || rawPointerCount != 1
                    || !displayMenuTouchActive || !podWidgetHoldEligible) return;
            if (!rawContactCurrent()) {
                main.postDelayed(this, POD_WIDGET_HOLD_REPEAT_MS);
                return;
            }
            long duration = Math.max(0L, SystemClock.uptimeMillis() - rawDownAt);
            listener.onPodWidgetDeckHold(rawX, rawY, duration);
            main.postDelayed(this, POD_WIDGET_HOLD_REPEAT_MS);
        }
    };

    private final Runnable releaseCenterChord = () -> {
        if (rawPointerCount > 0) return;
        if (claimedVolumeKeys[0] || claimedVolumeKeys[1]) return;
        centerChordGrace = false;
        if (!active) applyIdleKeyOwnership();
    };

    private final Runnable triggerLongHome = () -> {
        if (!running || !keysExclusive || !homeLongPressPending) return;
        homeLongPressPending = false;
        homeLongPressTriggered = true;
        // The configured action may open Window Controls while this physical Home
        // press is still down. Quarantine repeats until the activating press ends.
        suppressTriggeredHomeUntilRelease = true;
        if (homeShortcutRevision != listener.shortcutRevision()) return;
        listener.onLongHomeRequested();
        emitHaptic(HapticEngine.ACTIVATE);
        Log.i(TAG, "Long Home requested configured Toolkit action");
    };

    private boolean serviceShortcutEnabled;
    void setServiceShortcutEnabled(boolean enabled) {
        if (serviceShortcutEnabled == enabled) return;
        serviceShortcutEnabled = enabled;
        if (!enabled) {
            main.removeCallbacks(modeKeyLongPress);
            main.removeCallbacks(holdProgress);
            stopAfterRelease = false;
            if (serviceOnlyHold) cancelServiceOnlyHold();
            listener.onHoldCancelled();
        }
    }
    private boolean stopAfterRelease;
    private void finishHardwareStopIfReleased() {
        reportReleaseHint();
        if (!CenterChordPolicy.stopReleased(stopAfterRelease, rawPointerCount,
                physicalVolumeDown[0], physicalVolumeDown[1])) return;
        stopAfterRelease = false;
        clearReleaseHint();
        emitHaptic(HapticEngine.ACTION);
        listener.onStopRequested();
    }
    private final Runnable modeKeyLongPress = () -> {
        int code = pendingModeKeyCode;
        if (!serviceShortcutEnabled || !running || serviceHoldInvalidated || code < 0
                || SystemClock.uptimeMillis() - pendingModeKeyAt < MODE_KEY_LONG_PRESS_MS) return;
        int index = code == KEY_VOLUME_UP ? 1 : 0;
        if (!claimedVolumeKeys[index]) return;
        if (!ServiceShortcutPolicy.hold(rawPointerCount, rawCentroidX, rawCentroidY,
                physicalVolumeDown[0], physicalVolumeDown[1], !touchTimingBlocked)) {
            Log.i(TAG, "Service-stop hold cancelled: center contact or Volume released");
            return;
        }
        pendingModeKeyCode = -1;
        centerChordGrace = false;
        ignoreUntilAllUp = true;
        modeChordUsed = true;
        nativeModeReleaseLatch = true;
        nativeModeRearmAt = SystemClock.uptimeMillis() + NATIVE_MODE_REARM_COOLDOWN_MS;
        cancelDeliveredPointer();
        Log.i(TAG, code == KEY_VOLUME_UP
                ? "Raw center + long Volume Up armed service stop; release both"
                : "Raw center + long Volume Down armed service stop; release both");
        emitHaptic(HapticEngine.ACTIVATE);
        stopAfterRelease = true;
        listener.onStopArmed();
        reportReleaseHint();
    };

    private boolean beginServiceOnlyHold(int code, int value, boolean keyWasHeld) {
        boolean up = code == KEY_VOLUME_UP;
        if (value != 1 || keyWasHeld || !serviceShortcutEnabled || serviceOnlyHold
                || pendingActive != null || nativeModeReleaseLatch || ignoreUntilAllUp
                || displayMenuHomeClaimed || suppressTriggeredHomeUntilRelease
                || rawPointerCount != 1 || touchTimingBlocked
                || !centerContactTracker.recognize(centerTouchSession, SystemClock.uptimeMillis())
                || !ServiceShortcutPolicy.hold(rawPointerCount, rawCentroidX, rawCentroidY,
                        physicalVolumeDown[0], physicalVolumeDown[1], true)
                || !ServiceShortcutPolicy.serviceOnly(podWidgetDeckActive, displayMenuActive,
                        displayMenuPointerMode, active, customActivationAllowed,
                        centerVolumeAction == AppPreferences.ShortcutAction.NATIVE_DEFAULT.code,
                        centerVolumeAction == AppPreferences.ShortcutAction.GESTURE_CONTROLS.code, up)) return false;
        serviceOnlyHold = true;
        serviceOnlyCancelled = false;
        serviceOnlyKey = code;
        serviceOnlyNativeTap = !podWidgetDeckActive && !displayMenuActive && !displayMenuPointerMode;
        claimedVolumeKeys[up ? 1 : 0] = true;
        centerTouchSession = true;
        modeChordUsed = true;
        ignoreUntilAllUp = true;
        cancelDeliveredPointer();
        cancelTwoFinger();
        gestureView.cancelCenterActions();
        if (podWidgetDeckActive) {
            listener.onPodWidgetDeckPointer(MotionEvent.ACTION_CANCEL, rawX, rawY);
            listener.onPodWidgetDeckInteraction();
            resetWidgetScreenshot(physicalVolumeDown[1], physicalVolumeDown[0]);
            displayMenuTouchActive = false;
            podWidgetHoldEligible = false;
            main.removeCallbacks(podWidgetHoldPulse);
        }
        if (displayMenuActive) displayMenuTouchActive = false;
        armModeHold(code);
        main.removeCallbacks(modeKeyLongPress);
        main.postDelayed(modeKeyLongPress, MODE_KEY_LONG_PRESS_MS);
        Log.i(TAG, "Center + Volume owns service-only hold; release both after countdown");
        return true;
    }

    private void cancelServiceOnlyHold() {
        serviceOnlyCancelled = true;
        stopAfterRelease = false;
        pendingModeKeyCode = -1;
        main.removeCallbacks(modeKeyLongPress);
        main.removeCallbacks(holdProgress);
        listener.onHoldCancelled();
    }

    private void finishServiceOnlyContact() {
        if (rawPointerCount != 0 || physicalVolumeDown[0] || physicalVolumeDown[1]) return;
        serviceOnlyHold = serviceOnlyCancelled = serviceOnlyNativeTap = false;
        serviceOnlyKey = -1;
        pendingModeKeyCode = -1;
        main.removeCallbacks(modeKeyLongPress);
        main.removeCallbacks(holdProgress);
        Arrays.fill(claimedVolumeKeys, false);
        resetWidgetScreenshot(false, false);
        centerTouchSession = centerChordGrace = false;
        displayMenuTouchActive = podWidgetHoldEligible = false;
        ignoreUntilAllUp = false;
        clearNativeModeReleaseLatchIfFullyReleased();
        if (!active && !podWidgetDeckActive && !displayMenuActive)
            applyIdleKeyOwnership();
        if (pendingActive != null) scheduleModeHandoff();
    }

    private void clearServiceOnlyState() {
        serviceOnlyHold = serviceOnlyCancelled = serviceOnlyNativeTap = false;
        serviceOnlyKey = -1;
    }

    private void serviceOnlyKey(int code, int value) {
        if (podWidgetDeckActive && value != 0) listener.onPodWidgetDeckInteraction();
        claimedVolumeKeys[code == KEY_VOLUME_UP ? 1 : 0] = value != 0;
        if (value != 0 && code != serviceOnlyKey) cancelServiceOnlyHold();
        if (stopAfterRelease) finishHardwareStopIfReleased();
        else if (value == 0 && code == serviceOnlyKey) {
            boolean nativeTap = !serviceOnlyCancelled && serviceOnlyNativeTap
                    && ShortcutReleaseHint.shortTap(pendingModeKeyAt, SystemClock.uptimeMillis());
            cancelServiceOnlyHold();
            if (nativeTap) { keyForwarder.forward(code, 1); keyForwarder.forward(code, 0); }
        }
        finishServiceOnlyContact();
    }

    private void serviceOnlyTouch(int count, boolean valid) {
        if (!valid || count > 1 || count == 1
                && !CenterChordPolicy.inside(rawCentroidX, rawCentroidY, 126f)
                || count == 0 && !stopAfterRelease) cancelServiceOnlyHold();
        if (stopAfterRelease) finishHardwareStopIfReleased();
        if (count == 0) {
            main.removeCallbacks(podWidgetActivityPulse);
            main.removeCallbacks(podWidgetHoldPulse);
        }
        finishServiceOnlyContact();
    }

    private final Runnable nativeActivation = () -> {
        if (!running || !active || !twoFingerArmed || rawPointerCount < 2) return;
        if (distance(rawCentroidX, rawCentroidY, twoFingerStartX, twoFingerStartY) > 34f) {
            return;
        }
        twoFingerArmed = false;
        ignoreUntilAllUp = true;
        nativeModeRearmAt = SystemClock.uptimeMillis() + NATIVE_MODE_REARM_COOLDOWN_MS;
        cancelDeliveredPointer();
        emitHaptic(HapticEngine.ACTIVATE);
        setActiveInternal(false);
        Log.i(TAG, "Raw two-finger hold restored native Air Mouse");
    };

    RawPodInputController(Context context, Listener listener,
            CircularGestureView.Input input, KeyForwarder keyForwarder) {
        this.listener = listener;
        this.keyForwarder = keyForwarder;
        this.gestureInput = input;
        CircularGestureView.Listener viewListener = new CircularGestureView.Listener() {
            @Override public void onNativeTrackpad() { setActiveInternal(false); }
            @Override public void onStopController() { RawPodInputController.this.stop(); }
            @Override public void onModeChanged(CircularGestureView.Mode mode) {
                if (!listener.canActivateCustom()) {
                    setActiveInternal(false);
                    listener.onCustomActivationUnavailable();
                    return;
                }
                if (syncTrackpad()) listener.onModeChanged(mode);
            }
            @Override public void onPrivilegeRequired(CircularGestureView.Mode mode) {}
            @Override public void onHaptic(int type) { listener.onHaptic(type); }
            @Override public void onDpadSelectArmed() { listener.onDpadSelectArmed(); }
            @Override public void onCenterHint(String key, long duration) { listener.onCenterHint(key, duration); }
        };
        gestureView = new CircularGestureView(context, viewListener, input, false, false);
        gestureView.setRawContactCurrent(this::rawContactCurrent);
        int exact = View.MeasureSpec.makeMeasureSpec((int) POD_SIZE, View.MeasureSpec.EXACTLY);
        gestureView.measure(exact, exact);
        gestureView.layout(0, 0, (int) POD_SIZE, (int) POD_SIZE);
    }

    synchronized boolean setState(int state) {
        if (state == STATE_STOPPED) {
            stop();
            return true;
        }
        if (!settlePendingStop()) return false;
        if (state != STATE_ACTIVE && state != STATE_NATIVE) return false;
        if (systemMenuSuspended) return false;
        if (!running && !openStreams()) return false;
        boolean customActive = state == STATE_ACTIVE;
        int request = ++stateRequest;
        Runnable apply = streamSession.guard(streamSession.current(), () -> {
            if (!running || request != stateRequest) return;
            try {
                ignoreUntilAllUp = rawPointerCount > 0;
                cancelDeliveredPointer();
                setActiveInternal(customActive);
            } finally {
                if (request == stateRequest) appliedStateRequest = request;
            }
        });
        // Recovery already runs on this handler. Observe acquisition failure now,
        // rather than acknowledging a queued attempt as successful readiness.
        if (Looper.myLooper() == Looper.getMainLooper()) apply.run();
        else main.post(apply);
        return running;
    }

    boolean isRunning() {
        return running;
    }

    int readinessFor(int requestedState) {
        if (running && systemMenuSuspended) return RawInputReadiness.WAITING;
        return RawInputReadiness.evaluate(running,
                stateRequest != appliedStateRequest || pendingActive != null,
                displayMenuActive || displayMenuPointerMode || podWidgetDeckActive,
                active, touchExclusive, requestedState == STATE_ACTIVE);
    }

    /** Display transitions do not replace the Pod's physical evdev devices.
     * Keep Home's grab and release quarantine intact through normal UI transitions. */
    synchronized boolean prepareNativeMonitor() {
        if (!settlePendingStop()) return false;
        if (systemMenuSuspended) return false;
        if (!running && !openStreams()) return false;
        displayMenuActive = false;
        displayMenuPointerMode = false;
        resumeCustomAfterDisplayMenu = false;
        podWidgetDeckActive = false;
        active = false;
        cancelDeliveredPointer();
        return setExclusiveInput(false);
    }

    /** Reopens evdev streams only for explicit reader recovery. */
    synchronized boolean rearmNativeMonitor() {
        if (!settlePendingStop()) return false;
        if (systemMenuSuspended) return false;
        if (running) {
            displayMenuActive = false;
            displayMenuPointerMode = false;
            resumeCustomAfterDisplayMenu = false;
            podWidgetDeckActive = false;
            setExclusiveInput(false);
            streamSession.advance();
            running = false;
            closeQuietly(touchStream);
            closeQuietly(keyStream);
            closeQuietly(volumeDownStream);
            touchStream = null;
            keyStream = null;
            volumeDownStream = null;
        }
        cancelTimers();
        cancelDisplayMenuHome();
        clearServiceOnlyState();
        cancelDeliveredPointer();
        active = false;
        pendingActive = null;
        clearReleaseHint();
        appliedStateRequest = ++stateRequest;
        displayMenuTouchActive = false;
        displayMenuPointerMode = false;
        resumeCustomAfterDisplayMenu = false;
        podWidgetDeckActive = false;
        centerTouchSession = false;
        modeChordUsed = false;
        pendingModeKeyCode = -1;
        Arrays.fill(claimedVolumeKeys, false);
        Arrays.fill(displayMenuClaimedVolumeKeys, false);
        suppressTriggeredHomeUntilRelease = false;
        nativeModeReleaseLatch = false;
        nativeModeRearmAt = 0L;
        rawPointerCount = 0;
        swipeContact.reset();
        dpadContact.reset();
        ignoreUntilAllUp = false;
        if (!openStreams()) return false;
        listener.onNativeTrackpad();
        Log.i(TAG, "Raw native Air Mouse monitor re-armed with fresh input streams");
        return true;
    }

    boolean setMode(String modeName) {
        if (systemMenuSuspended) return false;
        final CircularGestureView.Mode restored;
        try {
            restored = CircularGestureView.Mode.valueOf(modeName);
        } catch (IllegalArgumentException exception) {
            return false;
        }
        main.post(() -> {
            if (systemMenuSuspended) return;
            int available=modeOrder.fallback(restored.ordinal());
            if(available==GestureModeOrder.NATIVE){if(active)setActiveInternal(false);return;}
            gestureView.restoreMode(modeAt(available));
            if (active) setActiveInternal(true);
        });
        return true;
    }

    boolean setDisplayMenuActive(boolean value) {
        if (systemMenuSuspended) return false;
        if (!running) return false;
        if (value == displayMenuActive) return true;
        if (serviceOnlyHold) cancelServiceOnlyHold();
        if (value) {
            cancelWindowDistancePinch();
            suspendCustomForDisplayMenu();
            displayMenuPointerMode = false;
        }
        if (value && !setExclusiveInput(true)) {
            Log.e(TAG, "Could not reserve Pod input for Display Mode menu");
            return false;
        }
        displayMenuActive = value;
        displayMenuTouchActive = false;
        Arrays.fill(displayMenuClaimedVolumeKeys, false);
        cancelDeliveredPointer();
        ignoreUntilAllUp = rawPointerCount > 0;
        if (!value) {
            cancelDisplayMenuHome();
            if (!displayMenuPointerMode && !restoreCustomAfterDisplayMenu()) return false;
        }
        Log.i(TAG, value
                ? "Display Mode menu owns Pod touchscreen as a D-pad"
                : "Display Mode menu released modal Pod input");
        return true;
    }

    boolean readyForGesturePicker() {
        return running && !systemMenuSuspended && !displayMenuActive && !displayMenuPointerMode
                && !podWidgetDeckActive && !serviceOnlyHold && !stopAfterRelease
                && pendingActive == null && !suppressTriggeredHomeUntilRelease
                && timedHomeCode < 0 && !displayMenuHomeClaimed && chordHomeReleaseCode < 0
                && rawPointerCount == 0 && observedSystemKeys == 0
                && !physicalVolumeDown[0] && !physicalVolumeDown[1];
    }

    boolean openGesturePickerInput() {
        if (!readyForGesturePicker() || !setDisplayMenuActive(true)) return false;
        gesturePickerInput = true;
        return true;
    }

    boolean ownsGesturePickerInput() {
        return running && !systemMenuSuspended && gesturePickerInput
                && displayMenuActive && touchExclusive && keysExclusive && !homeOnlyKeysExclusive;
    }

    void closeGesturePickerInput() {
        if (!gesturePickerInput) return;
        gesturePickerInput = false;
        setDisplayMenuActive(false);
    }

    GestureModeOrder gesturePickerOrder() { return modeOrder; }

    boolean gesturePickerDistanceAvailable() { return windowDistanceAvailable; }

    // Main thread. A result from a pending picker tap must not replace a newer mode order.
    boolean applyGesturePickerVisibility(GesturePickerVisibility expected, GesturePickerVisibility saved) {
        if (!configuredModeOrder.equals(expected.shownOrder())) return false;
        configuredModeOrder = saved.shownOrder();
        refreshAvailableModes();
        return true;
    }

    boolean gesturePickerSelectionReady() {
        return ownsGesturePickerInput() && rawPointerCount == 0 && observedSystemKeys == 0
                && !gesturePickerVolumeKeys[0] && !gesturePickerVolumeKeys[1];
    }

    void applyGesturePickerMode(int mode) { applyGesturePickerMode(mode, false); }

    void applyGesturePickerMode(int mode, boolean manual) {
        if (!readyForGesturePicker()) return;
        if (mode == GestureModeOrder.NATIVE) {
            if (active) setActiveInternal(false);
        } else if (modeOrder.isShown(mode) && listener.canActivateCustom()) {
            gestureView.restoreMode(modeAt(mode));
            setActiveInternal(true, manual);
        }
    }

    /** Keeps the raw Home chord monitor alive while native Android owns the trackpad. */
    boolean setDisplayMenuPointerMode(boolean value) {
        if (systemMenuSuspended) return false;
        if (!running) return false;
        if (value == displayMenuPointerMode) return true;
        if (serviceOnlyHold) cancelServiceOnlyHold();
        if (value) {
            suspendCustomForDisplayMenu();
            displayMenuActive = false;
            displayMenuTouchActive = false;
            cancelDeliveredPointer();
            if (!setExclusiveInput(false)) {
                restoreCustomAfterDisplayMenu();
                return false;
            }
        } else {
            // End pointer mode first: restoring Trackpad re-opens its virtual mouse only
            // once the popup no longer owns the pointer.
            displayMenuPointerMode = false;
            if (!displayMenuActive && !restoreCustomAfterDisplayMenu()) return false;
        }
        displayMenuPointerMode = value;
        ignoreUntilAllUp = rawPointerCount > 0;
        if (!value) cancelDisplayMenuHome();
        Log.i(TAG, value
                ? "Display Mode menu uses native Air Mouse pointer input"
                : "Display Mode menu released native pointer input");
        return true;
    }

    private void suspendCustomForDisplayMenu() {
        if (displayMenuActive || displayMenuPointerMode) return;
        resumeCustomAfterDisplayMenu = active;
        // A Native center shortcut can still have a pending release of the button grab.
        centerChordGrace = false;
        main.removeCallbacks(releaseCenterChord);
        if (!active) return;
        active = false;
        trackpad.close();
        trackpadMotion.cancel();
        cancelTimers();
        cancelDeliveredPointer();
        Log.i(TAG, "Suspended Custom gesture mode while Window Controls owns input");
    }

    /** True while a custom gesture mode owns the Pod touchscreen, Trackpad with its mouse open. */
    boolean customActive() {
        return running && active && (gestureView.getMode() != CircularGestureView.Mode.TRACKPAD
                || trackpad.isReady());
    }

    /**
     * Window Controls is closing on INAIR Home with no app windows: the custom mode it paused stays off, so the
     * popup ends in Native Air Mouse. Returns that mode, or null when no custom mode was paused. Call before
     * the popup releases its input. Main thread.
     */
    CircularGestureView.Mode dropCustomAfterDisplayMenu() {
        if (Looper.myLooper() != main.getLooper()) return null;
        if (!resumeCustomAfterDisplayMenu || (!displayMenuActive && !displayMenuPointerMode)) return null;
        resumeCustomAfterDisplayMenu = false;
        return gestureView.getMode();
    }

    private boolean restoreCustomAfterDisplayMenu() {
        boolean restoreCustom = resumeCustomAfterDisplayMenu;
        resumeCustomAfterDisplayMenu = false;
        if (!restoreCustom) {
            active = false;
            return setExclusiveInput(false);
        }
        if (!setExclusiveInput(true)) {
            active = false;
            Log.e(TAG, "Could not restore Custom gesture mode after Window Controls");
            stop();
            return false;
        }
        active = true;
        if (!syncTrackpad()) return false;
        Log.i(TAG, "Restored previous Custom gesture mode after Window Controls");
        return true;
    }

    boolean setPodWidgetDeckActive(boolean value) {
        if (!running) return false;
        if (systemMenuSuspended) {
            if (!value) podWidgetDeckActive = false;
            return !value;
        }
        if (value == podWidgetDeckActive) return true;
        cancelBottomRecenter();
        if (serviceOnlyHold) cancelServiceOnlyHold();
        if (value && !setExclusiveInput(true)) {
            Log.e(TAG, "Could not reserve Pod input for Widget Deck");
            return false;
        }
        if (value) cancelPodScreenChord();
        podWidgetDeckActive = value;
        resetWidgetScreenshot(physicalVolumeDown[1], physicalVolumeDown[0]);
        if (!syncTrackpad()) return false;
        main.removeCallbacks(podWidgetActivityPulse);
        main.removeCallbacks(podWidgetHoldPulse);
        podWidgetHoldEligible = false;
        displayMenuTouchActive = false;
        cancelDeliveredPointer();
        ignoreUntilAllUp = rawPointerCount > 0;
        if (!value && !active && !displayMenuActive) setExclusiveInput(false);
        Log.i(TAG, value
                ? "Widget Deck owns Pod touchscreen"
                : "Widget Deck released Pod touchscreen");
        return true;
    }

    boolean ownsPodWidgetTouch() { return running && !systemMenuSuspended && podWidgetDeckActive && touchExclusive; }

    boolean isSystemMenuSuspended() { return systemMenuSuspended; }

    /** Keep button ownership/forwarding unchanged so the physical Power sequence stays balanced. */
    boolean suspendForSystemMenu() {
        if (!running) return false;
        systemMenuSuspended = true;
        cancelHomeReturn("native system menu");
        cancelBottomRecenter();
        if (BuildConfig.DIAGNOSTICS) Log.i("INAIRPowerMenu", powerMenuInputTrace.begin(SystemClock.uptimeMillis(), observedSystemKeys, rawPointerCount));
        pendingActive = null;
        pendingCycleKey = pendingModeKeyCode = -1;
        clearReleaseHint();
        cancelTimers();
        clearServiceOnlyState();
        main.removeCallbacks(completeModeHandoff);
        main.removeCallbacks(releaseCenterChord);
        main.removeCallbacks(podWidgetActivityPulse);
        main.removeCallbacks(podWidgetHoldPulse);
        cancelDisplayMenuHome();
        cancelDeliveredPointer();
        gestureView.cancelCenterActions();
        swipeContact.cancel();
        dpadContact.cancel();
        dpadContextTap.cancel();
        trackpad.close();
        if (displayMenuTouchActive) listener.onPodWidgetDeckPointer(MotionEvent.ACTION_CANCEL, rawX, rawY);
        displayMenuTouchActive = podWidgetHoldEligible = false;
        centerTouchSession = centerChordGrace = modeChordUsed = false;
        nativeModeReleaseLatch = suppressTriggeredHomeUntilRelease = nativeCenterExited = false;
        centerContactTracker.frame(0, 0, 0, 0L);
        stopAfterRelease = false;
        Arrays.fill(claimedVolumeKeys, false);
        Arrays.fill(displayMenuClaimedVolumeKeys, false);
        resetWidgetScreenshot(true, true);
        cancelPodScreenChord();
        ignoreUntilAllUp = true;
        boolean released = release(touchStream);
        if (released) touchExclusive = false;
        // Closing our failed descriptor is safer than covering a native Power menu.
        if (!released) { stop(); return false; }
        Log.i(TAG, "System Power menu owns Pod touch; gesture selection retained");
        return true;
    }

    boolean resumeAfterSystemMenu() {
        if (!running || !systemMenuSuspended) return !systemMenuSuspended;
        TouchFrame latest = latestTouchFrame;
        if (rawPointerCount != 0 || observedSystemKeys != 0
                || (latest != null && latest.ids.length != 0)) return false;
        systemMenuSuspended = false;
        ignoreUntilAllUp = false;
        resetWidgetScreenshot(false, false);
        boolean acquired = setExclusiveInput(podWidgetDeckActive || active || displayMenuActive);
        if (!acquired) { systemMenuSuspended = true; return false; }
        powerMenuInputTrace.reset();
        return syncTrackpad();
    }

    void setCustomActivationAllowed(boolean allowed) {
        main.post(() -> {
            customActivationAllowed = allowed;
            if (!allowed && active) setActiveInternal(false);
        });
    }

    void setWidgetScreenshotEnabled(boolean enabled) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post(() -> setWidgetScreenshotEnabled(enabled));
            return;
        }
        widgetScreenshotEnabled = enabled;
        resetWidgetScreenshot(physicalVolumeDown[1], physicalVolumeDown[0]);
    }

    /** Hold-to-repeat volume on INAIR's own Pod screen (the helper also routes the buttons here for it). */
    void setPodVolumeRepeat(boolean wanted) {
        main.post(() -> {
            podVolumeRepeatWanted = wanted;
            if (!wanted) stopPodVolumeRepeat();
        });
    }

    boolean isCustomActivationAllowed() {
        return customActivationAllowed;
    }

    void setHomeRouting(boolean overrideEnabled, boolean centerHomeEnabled,
            int configuredCenterVolumeAction) {
        main.post(() -> {
            boolean changed = homeOverrideEnabled != overrideEnabled
                    || centerHomeShortcutEnabled != centerHomeEnabled
                    || centerVolumeAction != configuredCenterVolumeAction;
            if (changed && serviceOnlyHold) cancelServiceOnlyHold();
            homeOverrideEnabled = overrideEnabled;
            centerHomeShortcutEnabled = centerHomeEnabled;
            centerVolumeAction = configuredCenterVolumeAction;
            if (changed && !suppressTriggeredHomeUntilRelease) cancelLongHome();
            if (running && !active && !serviceOnlyHold && !displayMenuActive && !podWidgetDeckActive
                    && rawPointerCount == 0) {
                applyIdleKeyOwnership();
            }
            Log.i(TAG, "Home routing override=" + overrideEnabled
                    + " centerShortcut=" + centerHomeEnabled
                    + " centerVolumeAction=" + centerVolumeAction);
        });
    }

    /** A stop asked for off the main thread, until its cleanup has run there. */
    private static final class PendingStop {
        final Runnable cleanup;
        boolean done, closed;
        PendingStop(Runnable cleanup) { this.cleanup = cleanup; }
    }
    private static final long STOP_WAIT_MS = 1_200L;
    /** Guarded by this. No new session starts while there is one, so its cleanup always runs. */
    private PendingStop pendingStop;

    synchronized void stop() {
        PendingStop earlier = pendingStop;
        if (earlier != null) {  // the same stop, asked for twice
            if (Looper.myLooper() == Looper.getMainLooper()) finishStop(earlier);
            else if (!earlier.closed) awaitStop(earlier);
            return;
        }
        if (!running && touchStream == null && keyStream == null) return;
        running = false;
        streamSession.advance();
        appliedStateRequest = ++stateRequest;
        Runnable cleanup = stopCleanup();
        if (Looper.myLooper() == Looper.getMainLooper()) {
            cleanup.run();
            closeStoppedStreams(true);
            return;
        }
        PendingStop stop = new PendingStop(cleanup);
        pendingStop = stop;
        main.post(() -> finishStop(stop));
        awaitStop(stop);
    }

    /**
     * Finishes a stop that is still waiting for its cleanup, so the next state starts from released input; false when
     * the main thread stays busy. Another stop may begin while this waits, so it looks again. Holds this.
     */
    private boolean settlePendingStop() {
        while (pendingStop != null) {
            PendingStop stop = pendingStop;
            if (Looper.myLooper() == Looper.getMainLooper()) {
                finishStop(stop);
                if (pendingStop == stop) return false;  // asked for from inside that cleanup
            } else if (!awaitStop(stop)) return false;
        }
        return true;
    }

    /** Main thread: the cleanup first, then the streams. Only the first call does anything. */
    private synchronized void finishStop(PendingStop stop) {
        if (stop.done) return;
        stop.done = true;
        try {
            stop.cleanup.run();
        } finally {
            if (!stop.closed) {
                stop.closed = true;
                closeStoppedStreams(false);
            }
            if (pendingStop == stop) pendingStop = null;
            notifyAll();
        }
    }

    /**
     * Waits for {@link #finishStop} without keeping the lock: the main thread may be asking for the same stop and
     * would otherwise wait for this thread while this one waits for it. Holds this before and after. When the wait
     * runs out the input is released anyway, the cleanup stays due, and the answer is false.
     */
    private synchronized boolean awaitStop(PendingStop stop) {
        long deadline = SystemClock.uptimeMillis() + STOP_WAIT_MS;
        while (!stop.done || pendingStop == stop) {
            long left = deadline - SystemClock.uptimeMillis();
            if (left <= 0L) {
                Log.w(TAG, "Timed out waiting for serialized raw-input cleanup");
                break;
            }
            try {
                wait(left);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        if (stop.done) return true;
        if (!stop.closed) {
            stop.closed = true;
            closeStoppedStreams(false);
        }
        return false;
    }

    private void closeStoppedStreams(boolean inline) {
        closeQuietly(touchStream);
        closeQuietly(keyStream);
        closeQuietly(volumeDownStream);
        touchStream = null;
        keyStream = null;
        volumeDownStream = null;
        touchExclusive = false;
        keysExclusive = false;
        homeOnlyKeysExclusive = false;
        int stoppedGeneration = streamSession.current();
        Runnable reportStopped = () -> {
            if (!running && streamSession.matches(stoppedGeneration)) listener.onStopped();
        };
        if (inline) reportStopped.run();
        else main.post(reportStopped);
        Log.i(TAG, "Raw Pod input monitor stopped");
    }

    /** Main thread. Nothing once a newer session has started. */
    private Runnable stopCleanup() {
        return streamSession.guard(streamSession.current(), () -> {
            cancelBottomRecenter();
            bottomRecenter.clear();
            bottomRecenterNative = false;
            topHold.clear();
            topHoldNative = false;
            clearSideHolds();
            systemMenuSuspended = false;
            observedSystemKeys = 0;
            homeWaitingForRelease = false;
            // A voice card tap or a widgets Home press from before the stop does nothing afterwards.
            voiceCardTap.cancel();
            main.removeCallbacks(voiceCardTapped);
            widgetHomeCode = -1;
            widgetHomeOnLift = false;
            main.removeCallbacks(widgetHomeAfterLift);
            homeDownWakes = false;
            widgetHomeWakes = false;
            powerMenuInputTrace.reset();
            trackpad.close();
            trackpadMotion.cancel();
            pendingActive = null;
            pendingCycleKey = -1;
            cancelHomeReturn("controller stopped");
            stopAfterRelease = false;
            clearReleaseHint();
            main.removeCallbacks(holdProgress);
            main.removeCallbacks(completeModeHandoff);
            Arrays.fill(physicalVolumeDown, false);
            resetWidgetScreenshot(false, false);
            main.removeCallbacks(podHoldBackExpired);
            main.removeCallbacks(retryIdleOwnership);
            podHeldBack = -1;
            podChordClaimed = false;
            Arrays.fill(podPassthrough, false);
            stopPodVolumeRepeat();
            podScreenshot.reset(false, false);
            main.removeCallbacks(podScreenshotPulse);
            podScreenshotProgress = -1;
            podScreenIdleOwned = idleOwnershipPending = false;
            voiceIdleOwned = voiceKeysBoth = false;
            Arrays.fill(voiceKeyOwned, false);
            if (timedHomeCode >= 0) { keyForwarder.forwardTimed(timedHomeCode, 0); timedHomeCode = -1; }
            displayMenuActive = false;
            gesturePickerInput = false;
            Arrays.fill(gesturePickerVolumeKeys, false);
            displayMenuPointerMode = false;
            resumeCustomAfterDisplayMenu = false;
            podWidgetDeckActive = false;
            setExclusiveInput(false);
            cancelTimers();
            clearServiceOnlyState();
            cancelDeliveredPointer();
            active = false;
            // A release from the previous reader epoch is deliberately discarded.
            // It must not leave a phantom held contact blocking the next session.
            rawPointerCount = 0;
            swipeContact.reset();
            dpadContact.reset();
            rawX = rawY = rawCentroidX = rawCentroidY = POD_SIZE / 2f;
            rawDownAt = 0L;
            dispatchedTouchFrame = null;
            touchTimingBlocked = false;
            centerTouchSession = false;
            centerChordGrace = false;
            nativeCenterExited = false;
            modeChordUsed = false;
            pendingModeKeyCode = -1;
            ignoreUntilAllUp = false;
            twoFingerArmed = false;
            dpadMultiContact = false;
            centerContactTracker.frame(0, 0, 0, 0);
            dpadContextTap.frame(0, 0, 0, 0, true);
            displayMenuTouchActive = false;
            suppressTriggeredHomeUntilRelease = false;
            nativeModeReleaseLatch = false;
            nativeModeRearmAt = 0L;
            Arrays.fill(claimedVolumeKeys, false);
            Arrays.fill(displayMenuClaimedVolumeKeys, false);
            cancelDisplayMenuHome();
        });
    }

    private boolean openStreams() {
        // A new session number first, so a report from the stop before this isn't given twice when opening fails.
        int generation = streamSession.advance();
        try {
            touchStream = new FileInputStream(TOUCH_DEVICE);
            keyStream = new FileInputStream(KEY_UP_HOME_DEVICE);
            volumeDownStream = new FileInputStream(KEY_DOWN_POWER_DEVICE);
            running = true;
            startReader("inair-raw-touch", touchStream, true, generation);
            startReader("inair-raw-up-home", keyStream, false, generation);
            startReader("inair-raw-down-power", volumeDownStream, false, generation);
            Log.i(TAG, "Reading " + TOUCH_DEVICE + ", " + KEY_UP_HOME_DEVICE
                    + " and " + KEY_DOWN_POWER_DEVICE
                    + " as uid=" + Process.myUid());
            return true;
        } catch (IOException | SecurityException exception) {
            running = false;
            closeQuietly(touchStream);
            closeQuietly(keyStream);
            closeQuietly(volumeDownStream);
            touchStream = null;
            keyStream = null;
            volumeDownStream = null;
            Log.e(TAG, "Raw Pod input requires Shizuku input access or root", exception);
            main.post(streamSession.guard(generation, () -> {
                if (!running) listener.onStopped();
            }));
            return false;
        }
    }

    private void startReader(String name, FileInputStream stream, boolean touch, int generation) {
        Thread thread = new Thread(() -> readEvents(name, stream, touch, generation), name);
        thread.setDaemon(true);
        thread.start();
    }

    private void readEvents(String name, FileInputStream stream, boolean touch, int generation) {
        int eventSize = Process.is64Bit() ? 24 : 16;
        int fields = eventSize - 8;
        byte[] event = new byte[eventSize];
        TouchDecoder decoder = touch ? new TouchDecoder(generation) : null;
        RawInputTimestamp clock = new RawInputTimestamp();
        boolean invalidTimeReported = false;
        IOException failure = null;
        boolean reachedEnd = false;
        try {
            while (running && streamSession.matches(generation) && readFully(stream, event)) {
                ByteBuffer values = ByteBuffer.wrap(event).order(ByteOrder.nativeOrder());
                int type = values.getShort(fields) & 0xffff;
                int code = values.getShort(fields + 2) & 0xffff;
                int value = values.getInt(fields + 4);
                if (touch) {
                    if (type == EV_SYN && code == 3) throw new IOException("Touch stream lost synchronization");
                    // FileInputStream opens its own evdev client. No EVIOCSCLOCKID is used:
                    // timeval is CLOCK_REALTIME, not Android uptime or elapsedRealtime.
                    long seconds = eventSize == 24 ? values.getLong(0)
                            : Integer.toUnsignedLong(values.getInt(0));
                    long micros = eventSize == 24 ? values.getLong(8)
                            : Integer.toUnsignedLong(values.getInt(4));
                    long readUptime = SystemClock.uptimeMillis();
                    RawInputTimestamp.Sample time = clock.map(seconds, micros,
                            System.currentTimeMillis(), readUptime);
                    if (!time.valid() && !invalidTimeReported) {
                        invalidTimeReported = true;
                        Log.w(TAG, "Unexpected evdev realtime timestamp; gesture timing quarantined until release");
                    }
                    decoder.accept(type, code, value, time, BuildConfig.DIAGNOSTICS ? readUptime : -1L);
                }
                else if (type == EV_KEY) {
                    int bit = code == KEY_POWER ? 1 : code == KEY_HOME ? 2 : code == KEY_VOICE_ASSIST ? 16
                            : code == KEY_VOLUME_UP ? 4 : code == KEY_VOLUME_DOWN ? 8 : 0;
                    // Never replay an edge read before we owned this hardware device.
                    // The center-contact callback may acquire it before this queued task
                    // executes; Android already received that earlier native edge.
                    boolean ownedAtRead = CenterChordPolicy.ownedKey(
                            keysExclusive, homeOnlyKeysExclusive, code);
                    if (bit != 0) main.post(streamSession.guard(generation, () -> {
                        if (value == 0) observedSystemKeys &= ~bit;
                        else observedSystemKeys |= bit;
                        if (value == 1 && (code == KEY_HOME || code == KEY_VOICE_ASSIST)) {
                            // Runs before this edge's own handling (posted next), so that sees this press.
                            homeDownWakes = listener.homeWakesPod();
                            noteUserHomeDuringVisit();
                        }
                        if (value == 1) voiceCardKey();
                        // A Home press INAIR handles itself (not routed through Toolkit) still closes a voice card.
                        if (value == 1 && !ownedAtRead && (code == KEY_HOME || code == KEY_VOICE_ASSIST))
                            listener.onHomePressed();
                        // A Home press that began on the widgets, released after Toolkit stopped holding the buttons.
                        if (value == 0 && !ownedAtRead && code == widgetHomeCode) widgetHomeReleased();
                        if (BuildConfig.DIAGNOSTICS && code == KEY_POWER) powerMenuInputTrace.notePower(value, SystemClock.uptimeMillis());
                        if (BuildConfig.DIAGNOSTICS && systemMenuSuspended) {
                            String trace = powerMenuInputTrace.key(code, value, SystemClock.uptimeMillis());
                            if (trace != null) Log.i("INAIRPowerMenu", trace);
                        }
                        if (code == KEY_POWER && value != 2) listener.onPhysicalPowerEdge();
                        if (systemMenuSuspended && value == 0) listener.onSystemMenuInputReleased();
                        if (value == 0 && observedSystemKeys == 0) notifyHomeInputRelease();
                        // Runs after this edge's own handling, which is posted next.
                        if (value == 0 && observedSystemKeys == 0 && idleOwnershipPending)
                            main.post(retryIdleOwnership);
                    }));
                    if (ownedAtRead) main.post(streamSession.guard(generation,
                            () -> handleHardwareKey(code, value)));
                }
            }
        } catch (IOException exception) {
            failure = exception;
        } finally {
            if (running && streamSession.matches(generation)) {
                reachedEnd = failure == null;
                IOException finalFailure = failure;
                boolean finalReachedEnd = reachedEnd;
                main.post(streamSession.guard(generation,
                        () -> handleReaderFailure(name, finalFailure, finalReachedEnd)));
            }
        }
    }

    private void handleReaderFailure(String name, IOException failure, boolean reachedEnd) {
        if (!running) return;
        if (failure != null) Log.e(TAG, name + " stopped unexpectedly", failure);
        else if (reachedEnd) Log.e(TAG, name + " reached end-of-stream unexpectedly");
        // One failed input source makes the combined gesture state unsafe. Release every
        // grab together; the privileged helper owns the recovery even when the app UI is
        // no longer running.
        stop();
    }

    /** A Pod touch that began while a voice card showed (see VoiceCardTap). Main thread. */
    private final VoiceCardTap voiceCardTap = new VoiceCardTap();
    /** Whether the latest Home press went down with the Pod's own screen off and no usable external display (that press
     *  wakes the Pod). A widgets Home released after a finger lifts answers for its own press. Main thread. */
    private boolean homeDownWakes, widgetHomeWakes;
    private int releasingWidgetHome = -1;
    boolean homePressWakesPod() { return releasingWidgetHome >= 0 ? releasingWidgetHome == 1 : homeDownWakes; }
    /** A Home press that began on the widgets (-1 none): it closes them when it's released. */
    private int widgetHomeCode = -1;
    /** That Home was released while a finger was still down: the widgets close when it lifts. */
    private boolean widgetHomeOnLift;
    private final Runnable widgetHomeAfterLift = () -> { if (running && widgetHomeOnLift) finishWidgetHome(); };

    /**
     * A Home press that began on the widgets was released (handled here or, if Toolkit no longer held the buttons,
     * seen by the key reader). With a finger still down (a Sketchpad stroke), the widgets wait for it to lift so the
     * stroke is kept.
     */
    private void widgetHomeReleased() {
        if (widgetHomeCode < 0) return;
        if (rawPointerCount > 0 && podWidgetDeckActive) { widgetHomeOnLift = true; return; }
        finishWidgetHome();
    }

    private void finishWidgetHome() {
        int code = widgetHomeCode;
        widgetHomeCode = -1;
        widgetHomeOnLift = false;
        if (code < 0) return;
        // Released after a finger lifted, maybe after a newer Home went down: this press answers for itself.
        releasingWidgetHome = widgetHomeWakes ? 1 : 0;
        try { listener.onHomePressed(); } finally { releasingWidgetHome = -1; }
        keyForwarder.forward(code, 1);
        Log.i(TAG, "Home on the widgets: closed them for INAIR's clock page");
    }

    /**
     * Where the touch that closes (or answers) the card began and lifted, and whether it was a real tap the widgets
     * owned. Main thread. A tap closes the card only after the center shortcut's grace: a button pressed meanwhile
     * (center touch + Volume right after the lift, pressing again to start listening over) keeps it.
     */
    private float voiceCardTapX, voiceCardTapY, voiceCardTapEndX, voiceCardTapEndY;
    private boolean voiceCardWidgetTap;
    /**
     * The question whose buttons showed when the current touch began, and the one the queued tap carries (-1 none):
     * a second touch during the grace can't change what the first tap answers.
     */
    private int voiceCardTouchQuestion = -1, voiceCardTapQuestion = -1;
    private final Runnable voiceCardTapped = () -> {
        if (running) listener.onVoiceCardTapped(voiceCardTapX, voiceCardTapY, voiceCardTapEndX, voiceCardTapEndY,
                voiceCardWidgetTap, voiceCardTapQuestion);
    };

    /** Any Pod button went down: a touch + button shortcut, not a tap on the card (also within the grace). */
    private void voiceCardKey() {
        voiceCardTap.key();
        main.removeCallbacks(voiceCardTapped);
    }

    /**
     * Follows a touch for the voice card (its timing from the touch events themselves; a touch with unreliable timing
     * is never a tap); true while this touch belongs to the card, until it lifts even if the widgets close meanwhile.
     */
    private boolean voiceCardFrame(int previousCount, int count, float x, float y, long eventTime, boolean timed) {
        if (previousCount == 0 && count > 0) {
            boolean shown = listener.voiceCardShown();
            voiceCardTap.begin(shown, eventTime, x, y, podWidgetDeckActive);
            voiceCardTouchQuestion = shown && podWidgetDeckActive ? listener.voiceQuestionAtTouch() : -1;
        }
        if (!timed) voiceCardTap.untimed();
        boolean ownsTouch = voiceCardTap.ownsWidgets();
        if (count > 0) voiceCardTap.move(count, x, y);
        else if (previousCount > 0 && voiceCardTap.end(eventTime)) {
            voiceCardTapX = voiceCardTap.x();
            voiceCardTapY = voiceCardTap.y();
            voiceCardTapEndX = voiceCardTap.endX();
            voiceCardTapEndY = voiceCardTap.endY();
            voiceCardWidgetTap = voiceCardTap.wasWidgetTap();
            voiceCardTapQuestion = voiceCardTouchQuestion;
            main.removeCallbacks(voiceCardTapped);
            main.postDelayed(voiceCardTapped, CENTER_CHORD_GRACE_MS);
        }
        return ownsTouch;
    }

    private void handleFrame(TouchFrame frame) {
        if (!running) return;
        dispatchedTouchFrame = frame;
        int count = frame.ids.length;
        float x = frame.x, y = frame.y;
        float centroidX = frame.centroidX, centroidY = frame.centroidY;
        long eventTime = frame.eventTime;
        boolean invalidContactTime = touchTimingBlocked || !frame.validTime;
        touchTimingBlocked = count > 0 && invalidContactTime;
        int previousCount = rawPointerCount;
        if (previousCount == 0 && count > 0) contactRevision = listener.shortcutRevision();
        if(previousCount==0||count!=1)resetNativeScroll();
        if (count == 0) dpadContactIdentity = -1;
        else if (previousCount == 0) dpadContactIdentity = count == 1 ? frame.ids[0] : -1;
        if (!systemMenuSuspended) trackpad.noteFrame(previousCount, count, active ? gestureView.getMode().name() : "NATIVE");
        if (!systemMenuSuspended && previousCount > 0 && count == 0) listener.onPhysicalTouchReleased();
        if (!systemMenuSuspended && previousCount == 0 && count > 0) listener.onPhysicalTouchStarted();
        // A touch while a voice card shows: a tap closes the card; on the widgets the touch is the card's.
        boolean voiceCardOwnsTouch = !systemMenuSuspended
                && voiceCardFrame(previousCount, count, x, y, eventTime, !invalidContactTime);
        if (previousCount > 0 && count == 0 && idleOwnershipPending) main.post(retryIdleOwnership);
        // Home was released during a stroke on the widgets: they close once this lift was handled (the stroke kept).
        if (previousCount > 0 && count == 0 && widgetHomeOnLift) main.post(widgetHomeAfterLift);
        rawPointerCount = count;
        if (previousCount > 0 && count == 0) notifyHomeInputRelease();
        if (!pinchEnvironmentAllowed() || invalidContactTime) {
            pinch.cancel();
            if (count == 0) pinch.resetAfterLift();
        }
        boolean distanceEligible = windowDistanceAvailable && !invalidContactTime && pinchInputOwned()
                && gestureView.getMode()==CircularGestureView.Mode.WINDOW_DISTANCE;
        if (!distanceEligible) windowDistancePinch.cancel();
        if (systemMenuSuspended) {
            if (BuildConfig.DIAGNOSTICS) {
                String trace = powerMenuInputTrace.touch(count, SystemClock.uptimeMillis());
                if (trace != null) Log.i("INAIRPowerMenu", trace);
            }
            if (count == 0) {
                bottomRecenter.clear();
                bottomRecenterNative = false;
                topHold.clear();
                topHoldNative = false;
                clearSideHolds();
                listener.onSystemMenuInputReleased();
            }
            return;
        }
        if (podWidgetDeckActive) {
            widgetScreenshot.touch(count > 0);
            if (count > 0) updateWidgetScreenshotProgress();
        }
        if (podChordClaimed) {
            podScreenshot.touch(count > 0);
            if (count > 0) updatePodScreenshotProgress();
        }
        rawX = x;
        rawY = y;
        rawCentroidX = centroidX;
        rawCentroidY = centroidY;
        centerContactTracker.frame(count, x, y, SystemClock.uptimeMillis());
        if (serviceOnlyHold) { serviceOnlyTouch(count, !invalidContactTime); return; }
        if (active && count > 0 && (count != 1 || !CenterChordPolicy.inside(x, y, 96f)))
            gestureView.cancelCenterActions();
        if (stopAfterRelease) { finishHardwareStopIfReleased(); return; }
        // A stop must be one continuous center hold, including while a mode is pending.
        // Keep selection arbitration intact; only cancel the destructive hold timer.
        if (pendingModeKeyCode >= 0 && (count != 1
                || invalidContactTime || !CenterChordPolicy.inside(centroidX, centroidY, 126f))) {
            serviceHoldInvalidated = true;
            main.removeCallbacks(modeKeyLongPress);
            main.removeCallbacks(holdProgress);
        }
        if (pendingActive != null) {
            cancelBottomRecenter();
            if (count == 0) {
                bottomRecenter.clear();
                bottomRecenterNative = false;
                topHold.clear();
                topHoldNative = false;
                clearSideHolds();
            }
            scheduleModeHandoff();
            return;
        }
        if (invalidContactTime && (active || podWidgetDeckActive)
                && !displayMenuActive && !displayMenuPointerMode) {
            // (Not for the voice card's touch: the widgets never saw it.)
            if(podWidgetDeckActive&&!voiceCardOwnsTouch)listener.onPodWidgetDeckFrame(frame.generation,frame.sequence,
                    frame.eventTime,false,frame.ids,frame.xs,frame.ys);
            if (podWidgetDeckActive && !voiceCardOwnsTouch)
                listener.onPodWidgetDeckContacts(0, new int[0], new float[0], new float[0]);
            cancelBottomRecenter();
            if (count == 0) bottomRecenter.clear();
            if (count == 0) topHold.clear();
            if (count == 0) clearSideHolds();
            // Preserve physical release/ownership state, but never recognize a gesture
            // from an unknown clock or a discontinuity partway through its contact.
            cancelDeliveredPointer();
            dpadContextTap.cancel();
            if (active && gestureView.getMode() == CircularGestureView.Mode.SWIPE)
                swipeContact.cancel();
            if (active && gestureView.getMode() == CircularGestureView.Mode.DPAD)
                dpadContact.cancel();
            gestureView.cancelCenterActions();
            podWidgetHoldEligible = false;
            displayMenuTouchActive = false;
            main.removeCallbacks(podWidgetHoldPulse);
            if (count == 0) {
                trackpadMotion.frame(0, x, y, eventTime, false);
                dpadContextTap.frame(new int[0], new float[0], new float[0], eventTime, true);
                dpadMultiContact = false;
                centerTouchSession = false;
                ignoreUntilAllUp = false;
                swipeContact.reset();
                dpadContact.reset();
                clearNativeModeReleaseLatchIfFullyReleased();
            }
            return;
        }
        // An armed Center + Home completes when every finger lifts first (here, before any mode
        // returns early, so the claim never reaches the next contact).
        if (previousCount > 0 && count == 0 && displayMenuHomeClaimed) completeCenterHomeOnLift();
        if (previousCount == 0 && count > 0) {
            swipeContact.reset();
            dpadContact.reset();
            // A pinch can consume the final lift, so a new contact also clears Reader's quarantine.
            readerMultiContact = false;
            main.removeCallbacks(releaseCenterChord);
            centerChordGrace = false;
            nativeCenterExited = false;
            rawDownAt = eventTime;
            if (active && count == 1 && CenterChordPolicy.inside(x, y, CENTER_RADIUS))
                gestureView.beginCenterContact(rawDownAt);
            centerTouchSession = count == 1
                    && distance(x, y, POD_SIZE / 2f, POD_SIZE / 2f) <= CENTER_RADIUS;
            modeChordUsed = false;
            centerStartX = x;
            centerStartY = y;
            readerCenterZoomArmed = false;
            readerZoomAnchorX = x;
            readerZoomAnchorY = y;
            readerZoomReanchored = false;
            main.removeCallbacks(readerCenterZoom);
            if (active && centerTouchSession && gestureView.getMode() == CircularGestureView.Mode.READER)
                main.postDelayed(readerCenterZoom, RawInputTimestamp.holdDelay(rawDownAt,
                        SystemClock.uptimeMillis(), ReaderGesture.ZOOM_HOLD_MS));
        }
        if (previousCount == 0 && count == 1 && running
                && (active ? touchExclusive : !touchExclusive)
                && !ignoreUntilAllUp && !modeChordUsed && pendingModeKeyCode < 0
                && !physicalVolumeDown[0] && !physicalVolumeDown[1]
                && !displayMenuActive && !displayMenuPointerMode && !podWidgetDeckActive
                && listener.allowBottomRecenter() && bottomRecenter.begin(x, y)) {
            bottomRecenterNative = !active;
            bottomRecenterSourceRevision = listener.bottomRecenterSourceRevision();
            bottomHoldPolicyRevision = listener.edgeHoldPolicyRevision();
            bottomRecenterFeedbackActive = true;
            bottomRecenterProgressStep = 0;
            main.removeCallbacks(advanceBottomRecenterProgress);
            main.postDelayed(advanceBottomRecenterProgress, 500L);
            main.removeCallbacks(trackpadHold);
            main.postDelayed(armBottomRecenter,
                    RawInputTimestamp.holdDelay(rawDownAt, SystemClock.uptimeMillis(),
                            BOTTOM_RECENTER_HOLD_MS));
        }
        if (previousCount == 0 && count == 1 && running
                && (active ? touchExclusive : !touchExclusive)
                && !ignoreUntilAllUp && !modeChordUsed && pendingModeKeyCode < 0
                && !physicalVolumeDown[0] && !physicalVolumeDown[1]
                && !displayMenuActive && !displayMenuPointerMode && !podWidgetDeckActive
                && listener.allowTopHold() && topHold.begin(x, y)) {
            topHoldNative = !active;
            topHoldSourceRevision = listener.bottomRecenterSourceRevision();
            topHoldPolicyRevision = listener.edgeHoldPolicyRevision();
            topHoldFeedbackActive = true;
            topHoldProgressStep = 0;
            main.removeCallbacks(advanceTopHoldProgress);
            main.postDelayed(advanceTopHoldProgress, 500L);
            main.removeCallbacks(trackpadHold);
            main.postDelayed(armTopHold,
                    RawInputTimestamp.holdDelay(rawDownAt, SystemClock.uptimeMillis(),
                            BOTTOM_RECENTER_HOLD_MS));
        }
        for (int side = 0; side < 2; side++) {
            SideCenterHold hold = sideHolds[side];
            if (previousCount != 0 || count != 1 || !running
                    || !(active ? touchExclusive : !touchExclusive)
                    || ignoreUntilAllUp || modeChordUsed || pendingModeKeyCode >= 0
                    || physicalVolumeDown[0] || physicalVolumeDown[1]
                    || displayMenuActive || displayMenuPointerMode || podWidgetDeckActive
                    || !listener.allowSideHold(side == 1) || !hold.begin(x, y)) continue;
            sideNative[side] = !active;
            sideSourceRevisions[side] = listener.bottomRecenterSourceRevision();
            sidePolicyRevisions[side] = listener.edgeHoldPolicyRevision();
            sideFeedbackActive[side] = true;
            sideProgressStep[side] = 0;
            main.removeCallbacks(advanceSideProgress[side]);
            main.postDelayed(advanceSideProgress[side], 500L);
            main.removeCallbacks(trackpadHold);
            main.postDelayed(armSideHolds[side],
                    RawInputTimestamp.holdDelay(rawDownAt, SystemClock.uptimeMillis(),
                            BOTTOM_RECENTER_HOLD_MS));
        }
        if (bottomRecenter.active()) {
            if (bottomRecenterSourceRevision != listener.bottomRecenterSourceRevision())
                cancelBottomRecenter();
            boolean eligible = bottomRecenter.holding() || bottomRecenter.armed();
            BottomRecenterHold.Result result = bottomRecenter.frame(count, x, y);
            if (eligible && !bottomRecenter.holding() && !bottomRecenter.armed() || count == 0) {
                main.removeCallbacks(armBottomRecenter);
                endBottomRecenterFeedback(result == BottomRecenterHold.Result.COMMIT);
            }
            if (count == 0) {
                centerTouchSession = false;
                ignoreUntilAllUp = false;
                clearNativeModeReleaseLatchIfFullyReleased();
            }
            // Custom owns and consumes its raw touch; Native only observes the
            // contact so ordinary vendor touch and mouse behavior stay intact.
            if (bottomRecenterNative) {
                if (count == 0) bottomRecenterNative = false;
            } else if (!drawWatchesEdges() || bottomRecenter.armed()) return;
        }
        if (topHold.active()) {
            if (topHoldSourceRevision != listener.bottomRecenterSourceRevision())
                cancelTopHold();
            boolean eligible = topHold.holding() || topHold.armed();
            TopCenterHold.Result result = topHold.frame(count, x, y);
            if ((eligible && !topHold.holding() && !topHold.armed()) || count == 0) {
                main.removeCallbacks(armTopHold);
                endTopHoldFeedback(result == TopCenterHold.Result.COMMIT);
            }
            if (count == 0) {
                centerTouchSession = false;
                ignoreUntilAllUp = false;
                clearNativeModeReleaseLatchIfFullyReleased();
            }
            if (topHoldNative) {
                if (count == 0) topHoldNative = false;
            } else if (!drawWatchesEdges() || topHold.armed()) return;
        }
        for (int side = 0; side < 2; side++) {
            SideCenterHold hold = sideHolds[side];
            if (!hold.active()) continue;
            if (sideSourceRevisions[side] != listener.bottomRecenterSourceRevision())
                cancelSideHold(side);
            boolean eligible = hold.holding() || hold.armed();
            SideCenterHold.Result result = hold.frame(count, x, y);
            if ((eligible && !hold.holding() && !hold.armed()) || count == 0) {
                main.removeCallbacks(armSideHolds[side]);
                endSideHoldFeedback(side, result == SideCenterHold.Result.COMMIT);
            }
            if (count == 0) {
                centerTouchSession = false;
                ignoreUntilAllUp = false;
                clearNativeModeReleaseLatchIfFullyReleased();
            }
            if (sideNative[side]) {
                if (count == 0) sideNative[side] = false;
            } else if (!drawWatchesEdges() || hold.armed()) return;
        }
        if (voiceCardOwnsTouch) {
            // A touch that began on the widgets while a voice card showed closes the card when it lifts; nothing else
            // acts on it, also if the widgets closed meanwhile (Home pressed during it).
            gestureView.cancelCenterActions();
            displayMenuTouchActive = false;
            podWidgetHoldEligible = false;
            main.removeCallbacks(podWidgetHoldPulse);
            if (count == 0) { ignoreUntilAllUp = false; centerTouchSession = false; }
            return;
        }
        if (displayMenuActive) {
            handleDisplayMenuFrame(previousCount, count, x, y);
            return;
        }
        if (displayMenuPointerMode) {
            handleDisplayMenuPointerFrame(count);
            return;
        }
        if (podWidgetDeckActive) {
            if(listener.onPodWidgetDeckFrame(frame.generation,frame.sequence,frame.eventTime,
                    frame.validTime&&(count==0||(!ignoreUntilAllUp&&!modeChordUsed)),
                    frame.ids,frame.xs,frame.ys)) {
                // A pad stroke never also arms a widget hold or becomes a page swipe on release.
                gestureView.cancelCenterActions();
                displayMenuTouchActive=false;podWidgetHoldEligible=false;
                main.removeCallbacks(podWidgetHoldPulse);
                if(count==0){main.removeCallbacks(podWidgetActivityPulse);ignoreUntilAllUp=false;centerTouchSession=false;}
                else if(SystemClock.uptimeMillis()-lastPodWidgetActivityAt>=POD_WIDGET_ACTIVITY_INTERVAL_MS){
                    lastPodWidgetActivityAt=SystemClock.uptimeMillis();listener.onPodWidgetDeckInteraction();
                }
                return;
            }
            handlePodWidgetDeckFrame(previousCount, count, x, y, eventTime);
            // Two-finger touches go to the page as a whole (the camera's pinch zoom), after the
            // one-finger contact they replace has been cancelled.
            if (count >= 2 || previousCount >= 2)
                listener.onPodWidgetDeckContacts(count, frame.ids, frame.xs, frame.ys);
            return;
        }
        if (active && gestureView.getMode()==CircularGestureView.Mode.WINDOW_DISTANCE) {
            if (count>=2) windowDistanceContact=true;
            windowDistancePinch.frame(frame.ids,frame.xs,frame.ys,eventTime,distanceEligible);
            if(windowDistanceContact) {
                cancelTwoFinger();
                gestureView.cancelCenterActions();
                centerTouchSession=false;
                if(count==0) {
                    windowDistanceContact=false;
                    ignoreUntilAllUp=false;
                    clearNativeModeReleaseLatchIfFullyReleased();
                }
                signalCenterShortcutArmed();
                return;
            }
        } else if(count==0) {
            windowDistancePinch.resetAfterLift();
            windowDistanceContact=false;
        }
        if (active && (gestureView.getMode() == CircularGestureView.Mode.TRACKPAD
                || gestureView.getMode() == CircularGestureView.Mode.SWIPE
                || gestureView.getMode() == CircularGestureView.Mode.READER) && handlePinch(frame)) return;
        if (active && gestureView.getMode() == CircularGestureView.Mode.TRACKPAD) {
            if (previousCount == 0 && count > 0) trackpad.noteTouch();
            if (previousCount == 0 && count == 1) main.postDelayed(trackpadHold,
                    RawInputTimestamp.holdDelay(rawDownAt, SystemClock.uptimeMillis(),
                            TrackpadMotion.holdThresholdMs(centerTouchSession) + 10L));
            if (count != 1) main.removeCallbacks(trackpadHold);
            boolean suppress = ignoreUntilAllUp || modeChordUsed || pendingModeKeyCode >= 0
                    || physicalVolumeDown[0] || physicalVolumeDown[1] || !trackpad.isReady();
            trackpadMotion.frame(frame.ids, frame.xs, frame.ys, eventTime, suppress);
            if (count == 0) {
                centerTouchSession = false;
                ignoreUntilAllUp = false;
                clearNativeModeReleaseLatchIfFullyReleased();
            } else if (count != 1 || !CenterChordPolicy.retain(x, y, centerStartX, centerStartY)) {
                if (BuildConfig.DIAGNOSTICS && centerTouchSession) centerClearReason = "trackpad count=" + count
                        + " drift=" + Math.round(Math.hypot(x - centerStartX, y - centerStartY))
                        + " fromCenter=" + Math.round(Math.hypot(x - POD_SIZE / 2f, y - POD_SIZE / 2f));
                centerTouchSession = false;
            }
            signalCenterShortcutArmed();
            return;
        }
        // Draw mode owns the whole multi-touch frame, like Trackpad, before the two-finger ignore path.
        if (drawCapture.active() && !drawStillCurrent()) interruptDraw();
        if (!drawWatchesEdges()) drawEdgeClaim = false;
        if (active && gestureView.getMode() == CircularGestureView.Mode.DRAW) {
            if (previousCount == 0 && count > 0) {
                interruptDraw();
                drawEdgeClaim = false;
                drawStartFocus = listener.drawFocus();
                drawStrokeRecorderOnly = drawProgressEnabled;
            } else drawStrokeRecorderOnly |= drawProgressEnabled;
            // If another surface took this stroke, its remaining contacts cannot start a second one.
            boolean suppress = (previousCount > 0 && !drawCapture.active()) || ignoreUntilAllUp || modeChordUsed || pendingModeKeyCode >= 0
                    || physicalVolumeDown[0] || physicalVolumeDown[1] || drawEdgeClaim;
            // A pending edge action keeps priority over the two-finger list shortcut.
            boolean edgePending = edgeHoldPending();
            if (edgePending) main.removeCallbacks(drawHold);
            if (drawCapture.frame(count, frame.ids, frame.xs, frame.ys, eventTime, suppress, drawSink) && !edgePending) {
                main.removeCallbacks(drawHold);
                main.postDelayed(drawHold, RawInputTimestamp.holdDelay(eventTime, SystemClock.uptimeMillis(),
                        DrawStrokeCapture.HOLD_MS));
            }
            if (count > 0) scheduleDrawEndHold();
            if (count > 0 && drawCapture.active()) listener.onLocalDrawPreview(suppress || drawStrokeRecorderOnly ? null : drawCapture);
            if (drawProgressEnabled && count > 0 && drawCapture.active()) {
                long now = SystemClock.uptimeMillis();
                if (now - drawProgressAt >= DRAW_PROGRESS_MS) sendDrawProgress(now);
                else {
                    main.removeCallbacks(drawProgressFlush);
                    main.postDelayed(drawProgressFlush, DRAW_PROGRESS_MS - (now - drawProgressAt));
                }
            }
            if (count == 0) {
                cancelDrawTimers();
                drawEdgeClaim = false;
                centerTouchSession = false;
                ignoreUntilAllUp = false;
                clearNativeModeReleaseLatchIfFullyReleased();
            } else if (count != 1 || !CenterChordPolicy.retain(x, y, centerStartX, centerStartY)) {
                centerTouchSession = false;
            }
            signalCenterShortcutArmed();
            return;
        }
        if (active && gestureView.getMode() == CircularGestureView.Mode.DPAD) {
            boolean suppressed = ignoreUntilAllUp || modeChordUsed || pendingModeKeyCode >= 0
                    || physicalVolumeDown[0] || physicalVolumeDown[1];
            boolean tap = dpadContextTap.frame(frame.ids, frame.xs, frame.ys, eventTime, suppressed);
            if (count >= 2) {
                dpadMultiContact = true;
                dpadContact.cancel();
            }
            if (dpadMultiContact) {
                centerTouchSession = false;
                cancelDeliveredPointer();
                if (count == 0) {
                    dpadMultiContact = false;
                    dpadContact.reset();
                    ignoreUntilAllUp = false;
                    clearNativeModeReleaseLatchIfFullyReleased();
                    if (tap) gestureView.performDpadContextTap();
                }
                return;
            }
        } else {
            dpadContextTap.frame(new int[0], new float[0], new float[0], eventTime, true);
            dpadMultiContact = false;
        }
        if (count == 0) {
            boolean endedCenterSession = centerTouchSession;
            boolean chordPending = pendingModeKeyCode >= 0
                    || claimedVolumeKeys[0] || claimedVolumeKeys[1];
            boolean directionalCancelled = active && (
                    gestureView.getMode() == CircularGestureView.Mode.SWIPE && swipeContact.cancelled()
                    || gestureView.getMode() == CircularGestureView.Mode.DPAD && dpadContact.cancelled());
            if (keysExclusive && endedCenterSession) {
                centerChordGrace = true;
                main.removeCallbacks(releaseCenterChord);
                main.postDelayed(releaseCenterChord, CENTER_CHORD_GRACE_MS);
                Log.i(TAG, "Center contact ended; keeping mode chord briefly available");
            } else {
                centerChordGrace = false;
                main.removeCallbacks(releaseCenterChord);
            }
            if (displayMenuHomeClaimed) completeCenterHomeOnLift();
            // Touch release ends touch recognition, not a separately held Home key.
            // Keep its pending deadline and eventual short-press forwarding intact.
            cancelTwoFinger();
            if (deliveredPointer) {
                if (modeChordUsed || chordPending || directionalCancelled) cancelDeliveredPointer();
                else deliverTouch(MotionEvent.ACTION_UP, rawX, rawY, eventTime);
            } else if (active && endedCenterSession && !modeChordUsed && !chordPending && !directionalCancelled) {
                // Center is reserved while held so a mode chord can never also trigger the
                // current gesture. Center-only tap and D-pad Back remain available afterward.
                if (gestureView.handleCenterRelease(rawDownAt, eventTime)) {
                    // Custom center actions wait until the physical chord is neutral.
                } else if (eventTime - rawDownAt < HOLD_MS_FOR_CENTER_TAP) {
                    deliverTouch(MotionEvent.ACTION_DOWN, centerStartX, centerStartY, rawDownAt);
                    deliverTouch(MotionEvent.ACTION_UP, rawX, rawY, eventTime);
                } else {
                    gestureView.handleRawCenterHold();
                }
            }
            centerTouchSession = false;
            ignoreUntilAllUp = false;
            readerMultiContact = false;
            readerCenterZoomArmed = false;
            main.removeCallbacks(readerCenterZoom);
            swipeContact.reset();
            dpadContact.reset();
            clearNativeModeReleaseLatchIfFullyReleased();
            return;
        }
        if (ignoreUntilAllUp) return;

        if (!active) {
            cancelTwoFinger();
            // Native touch remains untouched. Sliding into the center may arm a
            // hardware shortcut; it must not require lifting and touching down again.
            if (count == 1 && !centerTouchSession && !modeChordUsed
                    && (!nativeCenterExited || centerContactTracker.ready(SystemClock.uptimeMillis()))
                    && CenterChordPolicy.inside(x, y, CENTER_RADIUS)) {
                centerTouchSession = true;
                centerStartX = x;
                centerStartY = y;
                Log.d(TAG, "Native contact entered center shortcut zone");
            }
            if (count == 1 && centerTouchSession) {
                boolean leftCenter = !CenterChordPolicy.inside(x, y,
                        CENTER_RADIUS + CENTER_EXIT_SLOP);
                if (!leftCenter) {
                    if ((!keysExclusive || homeOnlyKeysExclusive)
                            && !setKeysExclusive(true)) {
                        centerTouchSession = false;
                        Log.e(TAG, "Could not reserve hardware buttons for Native-mode chord");
                    }
                    signalCenterShortcutArmed();
                    return;
                }
                centerTouchSession = false;
                nativeCenterExited = true;
            }
            if (count != 1) nativeCenterExited = true;
            centerChordGrace = false;
            main.removeCallbacks(releaseCenterChord);
            applyIdleKeyOwnership();
            // A center hold by itself must never activate Custom mode. Native-to-Custom
            // activation is intentionally limited to a center + Volume Up/Down chord.
            return;
        }

        if (gestureView.getMode() == CircularGestureView.Mode.SWIPE) {
            // Resolve intent while held, using the same slop as the live injector.
            // A pending Home/Volume shortcut always wins; a cancelled contact stays
            // quarantined until all fingers lift instead of restarting mid-stroke.
            if (count >= 2 || modeChordUsed || pendingModeKeyCode >= 0
                    || displayMenuHomeClaimed || physicalVolumeDown[0] || physicalVolumeDown[1]) {
                swipeContact.cancel();
                cancelDeliveredPointer();
                if (count >= 2) centerTouchSession = false;
                return;
            }
            if (swipeContact.cancelled()) return;
            boolean wasCommitted = swipeContact.committed();
            if (swipeContact.claim(centerStartX, centerStartY, x, y)) {
                centerTouchSession = false;
                centerChordGrace = false;
                main.removeCallbacks(releaseCenterChord);
                if (!deliveredPointer)
                    deliverTouch(MotionEvent.ACTION_DOWN, centerStartX, centerStartY, rawDownAt);
                if (!wasCommitted) gestureView.commitRawSwipe();
                deliverTouch(MotionEvent.ACTION_MOVE, x, y, eventTime);
                return;
            }
            if (swipeContact.cancelled()) return;
        }

        if (gestureView.getMode() == CircularGestureView.Mode.DPAD) {
            // A directional stroke owns its entire contact once the D-pad threshold
            // is crossed. Keep the larger center drift tolerance for actual shortcuts.
            if (modeChordUsed || pendingModeKeyCode >= 0 || displayMenuHomeClaimed
                    || physicalVolumeDown[0] || physicalVolumeDown[1]) {
                dpadContact.cancel();
                cancelDeliveredPointer();
                return;
            }
            if (dpadContact.cancelled()) return;
            boolean wasCommitted = dpadContact.committed();
            if (dpadContact.claim(centerStartX, centerStartY, x, y)) {
                centerTouchSession = false;
                centerChordGrace = false;
                main.removeCallbacks(releaseCenterChord);
                if (!deliveredPointer)
                    deliverTouch(MotionEvent.ACTION_DOWN, centerStartX, centerStartY, rawDownAt);
                if (!wasCommitted) {
                    dpadContextTap.cancel();
                    gestureView.commitRawDpad();
                }
                deliverTouch(MotionEvent.ACTION_MOVE, x, y, eventTime);
                return;
            }
            if (dpadContact.cancelled()) return;
        }

        if (gestureView.getMode() == CircularGestureView.Mode.READER) {
            // A finger replaced without a lift (another tracking id) would jump: it must not
            // scroll, turn a page or zoom from the old finger's state.
            if (count >= 2 || count == 1 && frame.ids.length == 1 && dpadContactIdentity >= 0
                    && frame.ids[0] != dpadContactIdentity) readerMultiContact = true;
            if (readerMultiContact) {
                // Two fingers belong to the pinch recognizer above, which may still be pending:
                // end the one-finger stream without ignoreUntilAllUp (that would stop the pinch),
                // and keep this contact away from page turns until every finger lifts.
                if (BuildConfig.DIAGNOSTICS && centerTouchSession) centerClearReason = "reader count=" + count
                        + (count == 1 ? " new finger id" : "");
                centerTouchSession = false;
                centerChordGrace = false;
                main.removeCallbacks(releaseCenterChord);
                gestureView.cancelCenterActions();
                cancelDeliveredPointer();
                cancelTwoFinger();
                return;
            }
        }
        if (count >= 2) {
            if (BuildConfig.DIAGNOSTICS && centerTouchSession) centerClearReason = "count=" + count;
            centerTouchSession = false;
            centerChordGrace = false;
            main.removeCallbacks(releaseCenterChord);
            ignoreUntilAllUp = true;
            gestureView.cancelCenterActions();
            cancelDeliveredPointer();
            cancelTwoFinger();
            return;
        }
        cancelTwoFinger();
        centerChordGrace = false;
        main.removeCallbacks(releaseCenterChord);
        if (centerTouchSession) {
            if (readerCenterZoomArmed && count == 1 && !modeChordUsed && pendingModeKeyCode < 0
                    && !physicalVolumeDown[0] && !physicalVolumeDown[1]
                    && gestureView.getMode() == CircularGestureView.Mode.READER
                    && ReaderGesture.zoomStarts(y - readerCenterZoomY)) {
                // The held center slides up or down: this contact zooms, so it is neither a
                // center action nor a mode chord any more.
                readerCenterZoomArmed = false;
                centerTouchSession = false;
                deliverTouch(MotionEvent.ACTION_DOWN, centerStartX, centerStartY, rawDownAt);
                gestureView.startReaderZoom(readerCenterZoomY);
                deliverTouch(MotionEvent.ACTION_MOVE, x, y, eventTime);
                return;
            }
            boolean leftCenter = !CenterChordPolicy.retain(x, y, centerStartX, centerStartY);
            if (!leftCenter) { signalCenterShortcutArmed(); return; }
            if (BuildConfig.DIAGNOSTICS) centerClearReason = "left center drift="
                    + Math.round(Math.hypot(x - centerStartX, y - centerStartY));
            centerTouchSession = false;
            if (!modeChordUsed && pendingModeKeyCode < 0) {
                deliverTouch(MotionEvent.ACTION_DOWN, centerStartX, centerStartY, rawDownAt);
            } else {
                return;
            }
        }
        deliverTouch(deliveredPointer ? MotionEvent.ACTION_MOVE : MotionEvent.ACTION_DOWN, x, y, eventTime);
    }

    private void signalCenterShortcutArmed() {
        if (!running || !customActivationAllowed || displayMenuActive || displayMenuPointerMode
                || podWidgetDeckActive || pendingActive != null || ignoreUntilAllUp || modeChordUsed
                || centerVolumeAction != AppPreferences.ShortcutAction.GESTURE_CONTROLS.code) return;
        if (centerContactTracker.signalOnce(centerTouchSession, SystemClock.uptimeMillis())) {
            emitHaptic(HapticEngine.TICK);
            Log.i(TAG, "Center shortcut armed; tap Volume to select a mode");
        }
    }

    private void handleHardwareKey(int code, int value) {
        if (!running || !keysExclusive) return;
        if(value==1&&gestureView.getMode()==CircularGestureView.Mode.WINDOW_DISTANCE
                &&(code==KEY_VOLUME_UP||code==KEY_VOLUME_DOWN||code==KEY_HOME||code==KEY_VOICE_ASSIST||code==KEY_POWER))
            cancelWindowDistancePinch();
        if (code == timedHomeCode && value != 1) {
            // The rest of a Home press that already went out with its real timing.
            if (value == 0) { timedHomeCode = -1; keyForwarder.forwardTimed(code, 0); }
            return;
        }
        if (value != 0 && (bottomRecenter.active() || topHold.active()
                || sideHolds[0].active() || sideHolds[1].active())) cancelBottomRecenter();
        if (systemMenuSuspended) {
            int volumeIndex = code == KEY_VOLUME_UP ? 1 : code == KEY_VOLUME_DOWN ? 0 : -1;
            if (volumeIndex >= 0 && voiceKeyOwned[volumeIndex]) {
                // A voice question's press when INAIR's menu opened: it ends here, answering nothing, and its
                // release never reaches Android without its press.
                physicalVolumeDown[volumeIndex] = value != 0;
                if (value == 0) {
                    voiceKeyOwned[volumeIndex] = false;
                    if (!voiceKeyOwned[1 - volumeIndex]) voiceKeysBoth = false;
                    notifyHomeInputRelease();
                }
                return;
            }
            if (code == KEY_VOLUME_UP || code == KEY_VOLUME_DOWN) {
                physicalVolumeDown[code == KEY_VOLUME_UP ? 1 : 0] = value != 0;
                if (value == 0) notifyHomeInputRelease();
            }
            // Existing vendor Home forwarding deliberately emits one complete press.
            if ((code == KEY_HOME || code == KEY_VOICE_ASSIST) && value != 1) return;
            if (!homeOnlyKeysExclusive || (code != KEY_VOLUME_DOWN && code != KEY_POWER))
                keyForwarder.forward(code, value);
            return;
        }
        if (handleVoiceQuestionKey(code, value)) return;
        if (handleGesturePickerKey(code, value)) return;
        boolean recoveredDpadCenter = false;
        if (code == KEY_VOLUME_UP || code == KEY_VOLUME_DOWN) {
            boolean keyWasHeld = physicalVolumeDown[code == KEY_VOLUME_UP ? 1 : 0];
            if (value == 1) recoveredDpadCenter = recoverDpadCenterShortcut();
            if (value != 0) dpadContextTap.cancel();
            if (active && value != 0) gestureView.cancelForModeShortcut();
            if (value != 0 && active && rawPointerCount > 0
                    && (gestureView.getMode() == CircularGestureView.Mode.SWIPE
                    || gestureView.getMode() == CircularGestureView.Mode.DPAD)) {
                if (gestureView.getMode() == CircularGestureView.Mode.SWIPE) swipeContact.cancel();
                else dpadContact.cancel();
                cancelDeliveredPointer();
            }
            // A queued release must not outrun a due countdown callback.
            if (serviceOnlyHold && !serviceOnlyCancelled && !stopAfterRelease
                    && code == serviceOnlyKey && value == 0) modeKeyLongPress.run();
            physicalVolumeDown[code == KEY_VOLUME_UP ? 1 : 0] = value != 0;
            if (value == 0) notifyHomeInputRelease();
            if (serviceOnlyHold) { serviceOnlyKey(code, value); return; }
            if (beginServiceOnlyHold(code, value, keyWasHeld)) return;
            if (!stopAfterRelease && pendingModeKeyCode >= 0 && physicalVolumeDown[0] && physicalVolumeDown[1]) {
                serviceHoldInvalidated = true;
                main.removeCallbacks(modeKeyLongPress);
                main.removeCallbacks(holdProgress);
                listener.onHoldCancelled();
            }
            if (stopAfterRelease) { finishHardwareStopIfReleased(); return; }
            if (pendingActive != null) {
                if (value == 1 && pendingCycleKey < 0) {
                    pendingCycleKey = code;
                    armModeHold(code);
                    claimedVolumeKeys[code == KEY_VOLUME_UP ? 1 : 0] = true;
                    main.removeCallbacks(modeKeyLongPress);
                    main.postDelayed(modeKeyLongPress, MODE_KEY_LONG_PRESS_MS);
                } else if (value == 0) {
                    claimedVolumeKeys[code == KEY_VOLUME_UP ? 1 : 0] = false;
                    if (pendingCycleKey == code && pendingModeKeyCode == code
                            && ShortcutReleaseHint.shortTap(pendingModeKeyAt, SystemClock.uptimeMillis())) {
                        int from = pendingActive ? gestureView.getMode().ordinal() : GestureModeOrder.NATIVE;
                        int direction = code == KEY_VOLUME_UP ? -1 : 1;
                        int next = modeOrder.step(from, direction);
                        pendingActive = next != GestureModeOrder.NATIVE;
                        pendingManualSelection = true;
                        int position = modeOrder.positionOf(next);
                        if (pendingActive) gestureView.restoreMode(modeAt(next));
                        listener.onPendingMode(position == 0 ? null : gestureView.getMode());
                        emitHaptic(HapticEngine.MODE);
                        Log.i(TAG, "Pending mode selection=" + position
                                + " direction=" + (direction > 0 ? "next" : "previous")
                                + "; release finger to apply");
                    }
                    if (pendingCycleKey == code) pendingCycleKey = -1;
                    if (pendingModeKeyCode == code) pendingModeKeyCode = -1;
                    main.removeCallbacks(modeKeyLongPress);
                    reportReleaseHint(true);
                }
                scheduleModeHandoff();
                return;
            }
        }
        if (serviceOnlyHold) {
            // An unrelated key cancels a destructive hold, but remains native.
            cancelServiceOnlyHold();
            keyForwarder.forward(code, value);
            return;
        }
        if (homeOnlyKeysExclusive
                && (code == KEY_VOLUME_DOWN || code == KEY_POWER)) return;
        if (code == KEY_HOME || code == KEY_VOICE_ASSIST) {
            handleHomeKey(code, value);
            return;
        }
        if (displayMenuPointerMode) {
            keyForwarder.forward(code, value);
            return;
        }
        if (displayMenuActive) {
            if (code != KEY_VOLUME_UP && code != KEY_VOLUME_DOWN) {
                keyForwarder.forward(code, value);
                return;
            }
            int index = code == KEY_VOLUME_UP ? 1 : 0;
            if (displayMenuClaimedVolumeKeys[index]) {
                if (value == 0) displayMenuClaimedVolumeKeys[index] = false;
                return;
            }
            boolean centerContact = rawPointerCount == 1 && centerTouchSession;
            if (value == 1 && centerContact) {
                displayMenuClaimedVolumeKeys[index] = true;
                modeChordUsed = true;
                ignoreUntilAllUp = true;
                displayMenuTouchActive = false;
                cancelDeliveredPointer();
                Log.i(TAG, "Consumed center + Volume while Window Controls owns input");
                return;
            }
            // Ordinary volume remains native. A modal can never activate or cycle
            // Custom modes through the center + Volume shortcut.
            keyForwarder.forward(code, value);
            return;
        }
        if (code != KEY_VOLUME_UP && code != KEY_VOLUME_DOWN) {
            keyForwarder.forward(code, value);
            return;
        }
        if (podWidgetDeckActive) {
            // Refresh genuine key-down/repeat activity without changing screenshot,
            // page/Arrange arbitration. Long-held Volume must not wait for release.
            if(value==1||value==2)listener.onPodWidgetDeckInteraction();
            // Holding one button jumps to the first (Up) or last (Down) page; checked LONG_MS after the press.
            if (widgetLongPress.key(code == KEY_VOLUME_UP, value, SystemClock.uptimeMillis())) {
                main.removeCallbacks(widgetLongPressCheck);
                main.postDelayed(widgetLongPressCheck, WidgetVolumeLongPress.LONG_MS);
            } else if (value == 0 && !physicalVolumeDown[0] && !physicalVolumeDown[1]) {
                main.removeCallbacks(widgetLongPressCheck);
            }
            int result = widgetScreenshotEnabled
                    ? widgetScreenshot.key(code == KEY_VOLUME_UP, value,
                            SystemClock.uptimeMillis(), rawPointerCount == 0)
                    : value == 1 ? (code == KEY_VOLUME_UP ? 1 : -1) : 0;
            updateWidgetScreenshotProgress();
            if (result != WidgetScreenshotShortcut.NONE && widgetLongPress.fired() && value == 0) {
                Log.i(TAG, "Widget Deck Volume released after a held jump; page step dropped");
                result = WidgetScreenshotShortcut.NONE;
            }
            if (result == WidgetScreenshotShortcut.SCREENSHOT) {
                listener.onPodWidgetDeckInteraction();
                listener.onPodWidgetScreenshotRequested();
            } else if (result != WidgetScreenshotShortcut.NONE) {
                listener.onPodWidgetDeckInteraction();
                int direction = result;
                listener.onPodWidgetDeckPage(direction);
                emitHaptic(HapticEngine.TICK);
                Log.i(TAG, direction > 0
                        ? "Widget Deck Volume Up requested page or Arrange action"
                        : "Widget Deck Volume Down requested page or Arrange action");
            }
            return;
        }
        int index = code == KEY_VOLUME_UP ? 1 : 0;
        if (nativeModeReleaseLatch) {
            // Consume every Volume edge while the native-mode chord is settling. This
            // includes the opposite key and Linux key-repeat values, which previously
            // made Custom mode appear to override a successful Native activation.
            if (value == 0) claimedVolumeKeys[index] = false;
            else claimedVolumeKeys[index] = true;
            clearNativeModeReleaseLatchIfFullyReleased();
            return;
        }
        if (claimedVolumeKeys[index]) {
            if (value == 0) {
                claimedVolumeKeys[index] = false;
                if (pendingModeKeyCode == code) {
                    main.removeCallbacks(modeKeyLongPress);
                    pendingModeKeyCode = -1;
                    if (contactRevision != listener.shortcutRevision()
                            || !ShortcutReleaseHint.shortTap(pendingModeKeyAt, SystemClock.uptimeMillis())) {
                        Log.i(TAG, "Medium Volume hold released: mode unchanged");
                        listener.onHoldCancelled();
                    } else if (centerVolumeAction
                            == AppPreferences.ShortcutAction.GESTURE_CONTROLS.code) {
                        int direction = code == KEY_VOLUME_UP ? -1 : 1;
                        if (!active) {
                            int next=direction>0?modeOrder.first():modeOrder.last();
                            if(next!=GestureModeOrder.NATIVE){
                                gestureView.restoreMode(modeAt(next));
                                setActiveInternal(true, true);
                            }
                        } else stepRawHardwareMode(direction);
                        Log.i(TAG, (direction > 0
                                ? "Raw center + quick Volume Down selected next mode"
                                : "Raw center + quick Volume Up selected previous mode")
                                + " selection=" + (Boolean.FALSE.equals(pendingActive)
                                    ? "NATIVE" : gestureView.getMode().name()));
                    } else if (code == KEY_VOLUME_UP
                            && centerVolumeAction
                            != AppPreferences.ShortcutAction.NATIVE_DEFAULT.code) {
                        listener.onMappedShortcutRequested(centerVolumeAction, 2);
                        emitHaptic(HapticEngine.ACTIVATE);
                        Log.i(TAG, "Raw center + quick Volume Up requested mapped action "
                                + centerVolumeAction);
                    } else {
                        keyForwarder.forward(code, 1);
                        keyForwarder.forward(code, 0);
                        Log.i(TAG, "Raw center + quick Volume Down kept native volume action");
                    }
                    modeKeyDebounceUntil = SystemClock.uptimeMillis() + MODE_KEY_DEBOUNCE_MS;
                }
                if (centerChordGrace
                        && !claimedVolumeKeys[0] && !claimedVolumeKeys[1]) {
                    centerChordGrace = false;
                    if (!active) applyIdleKeyOwnership();
                }
            }
            return;
        }
        if (!active && podScreenIdleOwned && handlePodScreenVolume(code, value, index)) return;
        boolean directionOwnsContact = active && !recoveredDpadCenter && (
                gestureView.getMode() == CircularGestureView.Mode.SWIPE && swipeContact.committed()
                || gestureView.getMode() == CircularGestureView.Mode.DPAD && dpadContact.committed());
        if (value == 1 && !directionOwnsContact && !(active && ignoreUntilAllUp)
                && centerContactTracker.recognize(centerTouchSession, SystemClock.uptimeMillis())) {
            if (!centerTouchSession) Log.i(TAG, "Recovered center shortcut from current stationary contact");
            centerTouchSession = true;
            centerStartX = rawX; centerStartY = rawY;
            signalCenterShortcutArmed();
        }
        boolean centerContact = !directionOwnsContact && !(active && ignoreUntilAllUp) && rawPointerCount == 1
                && centerContactTracker.recognize(centerTouchSession, SystemClock.uptimeMillis());
        boolean centerCombo = value == 1
                && (centerContact || centerChordGrace);
        if (!active) {
            if (centerCombo) {
                if (SystemClock.uptimeMillis() < nativeModeRearmAt) {
                    claimedVolumeKeys[index] = true;
                    modeChordUsed = true;
                    ignoreUntilAllUp = true;
                    cancelDeliveredPointer();
                    Log.i(TAG, "Ignored center + Volume during Native-mode re-arm cooldown");
                    return;
                }
                if (centerVolumeAction
                        != AppPreferences.ShortcutAction.GESTURE_CONTROLS.code) {
                    if (code == KEY_VOLUME_UP && centerVolumeAction
                            != AppPreferences.ShortcutAction.NATIVE_DEFAULT.code) {
                        claimedVolumeKeys[index] = true;
                        armModeHold(code);
                        modeChordUsed = true;
                        ignoreUntilAllUp = true;
                        cancelDeliveredPointer();
                        Log.i(TAG, "Raw Native center + Volume Up armed mapped action "
                                + centerVolumeAction);
                        return;
                    }
                    keyForwarder.forward(code, value);
                    return;
                }
                if (!customActivationAllowed) {
                    if (value == 1) Log.i(TAG, "Native volume passthrough: gesture activation disabled");
                    keyForwarder.forward(code, value);
                    return;
                }
                claimedVolumeKeys[index] = true;
                modeChordUsed = true;
                ignoreUntilAllUp = true;
                cancelDeliveredPointer();
                armModeHold(code);
                main.removeCallbacks(modeKeyLongPress);
                main.postDelayed(modeKeyLongPress, MODE_KEY_LONG_PRESS_MS);
                Log.i(TAG, "Native center + Volume armed: short release selects gestures; 2s hold arms stop");
                return;
            }
            if (value == 1) Log.i(TAG, "Native volume passthrough: center="
                    + centerTouchSession + " contacts=" + rawPointerCount + " grace=" + centerChordGrace);
            keyForwarder.forward(code, value);
            return;
        }
        if (centerCombo) {
            claimedVolumeKeys[index] = true;
            modeChordUsed = true;
            cancelDeliveredPointer();
            if (SystemClock.uptimeMillis() < modeKeyDebounceUntil) {
                Log.d(TAG, "Ignored bouncing center + Volume key edge");
                return;
            }
            if (pendingModeKeyCode < 0) {
                armModeHold(code);
                main.removeCallbacks(modeKeyLongPress);
                main.postDelayed(modeKeyLongPress, MODE_KEY_LONG_PRESS_MS);
                if (centerVolumeAction
                        == AppPreferences.ShortcutAction.GESTURE_CONTROLS.code) {
                    Log.i(TAG, code == KEY_VOLUME_UP
                            ? "Raw center + Volume Up armed; release for previous, hold to stop service"
                            : "Raw center + Volume Down armed; release for next, hold to stop service");
                } else {
                    Log.i(TAG, code == KEY_VOLUME_UP
                            ? "Raw center + Volume Up armed mapped action; hold to stop service"
                            : "Raw center + Volume Down reserved for service-stop safety hold");
                }
            }
            return;
        }
        // Custom mode owns the button device to eliminate the grab race, but ordinary volume
        // presses remain ordinary volume presses whenever the center chord is not active.
        if (value == 1) Log.i(TAG, "Native volume passthrough: center="
                + centerTouchSession + " contacts=" + rawPointerCount
                + " grace=" + centerChordGrace);
        keyForwarder.forward(code, value);
    }

    /**
     * Volume while a voice question is on screen (VoiceQuestionKeys): a plain press is the question's from its
     * press to its release, which answers it (Volume + Yes, Volume − No). False for anything that keeps its usual
     * meaning: a finger on the Pod (center touch + Volume mappings, the Stop-service hold), a button already held.
     */
    private boolean handleVoiceQuestionKey(int code, int value) {
        if (code != KEY_VOLUME_UP && code != KEY_VOLUME_DOWN) return false;
        int index = code == KEY_VOLUME_UP ? 1 : 0;
        if (voiceKeyOwned[index]) {
            physicalVolumeDown[index] = value != 0;
            if (value != 0) return true;  // Key repeats while it's held
            voiceKeyOwned[index] = false;
            boolean yes = index == 1;
            if (VoiceQuestionKeys.answers(voiceKeysWanted, voiceKeysSince, voiceKeyDownAt[index],
                    SystemClock.uptimeMillis(), voiceKeysBoth)) {
                emitHaptic(HapticEngine.TICK);
                Log.i(TAG, yes ? "Volume Up answered the voice question: Yes" : "Volume Down answered the voice question: No");
                listener.onVoiceQuestionKey(yes);
            } else {
                Log.i(TAG, "Volume press during the voice question answered nothing");
            }
            if (!voiceKeyOwned[1 - index]) voiceKeysBoth = false;
            notifyHomeInputRelease();
            return true;
        }
        if (value != 1) return false;
        boolean owned = running && !systemMenuSuspended && keysExclusive && !homeOnlyKeysExclusive;
        boolean chord = centerTouchSession || centerChordGrace || serviceOnlyHold || stopAfterRelease
                || pendingActive != null || nativeModeReleaseLatch || claimedVolumeKeys[index];
        boolean otherBefore = physicalVolumeDown[1 - index] && !voiceKeyOwned[1 - index];
        if (!VoiceQuestionKeys.takes(voiceKeysWanted, owned, rawPointerCount, chord, otherBefore)) return false;
        voiceKeyOwned[index] = true;
        voiceKeyDownAt[index] = SystemClock.uptimeMillis();
        physicalVolumeDown[index] = true;
        if (voiceKeyOwned[1 - index]) voiceKeysBoth = true;  // Both together: neither answers
        if (podWidgetDeckActive) listener.onPodWidgetDeckInteraction();
        return true;
    }

    private boolean handleGesturePickerKey(int code, int value) {
        if (code == KEY_VOLUME_UP || code == KEY_VOLUME_DOWN) {
            int index = code == KEY_VOLUME_UP ? 1 : 0;
            if (!gesturePickerInput && !gesturePickerVolumeKeys[index]) return false;
            if (value == 0) {
                gesturePickerVolumeKeys[index] = false;
                physicalVolumeDown[index] = false;
            } else if (value == 1 && gesturePickerInput && !gesturePickerVolumeKeys[index]) {
                gesturePickerVolumeKeys[index] = true;
                listener.onDisplayModeMenuNavigate(code == KEY_VOLUME_UP ? MENU_UP : MENU_DOWN);
            }
            return true;
        }
        if (!gesturePickerInput || (code != KEY_BACK && code != KEY_HOME && code != KEY_VOICE_ASSIST))
            return false;
        if (value == 0) listener.onGesturePickerBack();
        return true;
    }

    private void stepRawHardwareMode(int direction) {
        if (direction == 0) return;
        CircularGestureView.Mode mode = gestureView.getMode();
        int next = modeOrder.step(mode.ordinal(), direction);
        if (next == GestureModeOrder.NATIVE) {
            setActiveInternal(false);
            Log.i(TAG, "Gesture mode ring selected Native Air Mouse");
            return;
        }
        gestureView.restoreMode(modeAt(next));
        setActiveInternal(true, true);
        emitHaptic(HapticEngine.MODE);
    }

    /** A deliberate hardware edge may take over after normal thumb drift settles. */
    private boolean recoverDpadCenterShortcut() {
        if (!active || gestureView.getMode() != CircularGestureView.Mode.DPAD
                || ignoreUntilAllUp || dpadMultiContact || modeChordUsed || pendingActive != null
                || pendingModeKeyCode >= 0 || physicalVolumeDown[0] || physicalVolumeDown[1]
                || displayMenuHomeClaimed || stopAfterRelease || suppressTriggeredHomeUntilRelease
                || displayMenuActive || displayMenuPointerMode || podWidgetDeckActive
                || rawPointerCount != 1 || !rawContactCurrent()
                || dpadContactIdentity < 0 || dispatchedTouchFrame.ids[0] != dpadContactIdentity
                || !dpadContact.canRecoverShortcut(centerContactTracker.ready(SystemClock.uptimeMillis()),
                        centerStartX, centerStartY, rawX, rawY)) return false;
        dpadContact.cancel();
        dpadContextTap.cancel();
        cancelDeliveredPointer();
        gestureView.cancelForModeShortcut();
        centerTouchSession = true;
        centerChordGrace = false;
        main.removeCallbacks(releaseCenterChord);
        Log.i(TAG, "Hardware shortcut reclaimed settled D-pad center contact");
        return true;
    }

    private void handleHomeKey(int code, int value) {
        if (value == 1 && active && rawPointerCount > 0
                && gestureView.getMode() == CircularGestureView.Mode.TRACKPAD)
            cancelDeliveredPointer();
        if (value == 1 && centerHomeShortcutEnabled) recoverDpadCenterShortcut();
        if (value != 0 && active && gestureView.getMode() == CircularGestureView.Mode.DPAD) {
            dpadContextTap.cancel();
            gestureView.cancelForModeShortcut();
        }
        if (value != 0 && active && rawPointerCount > 0
                && (gestureView.getMode() == CircularGestureView.Mode.SWIPE
                || gestureView.getMode() == CircularGestureView.Mode.DPAD)) {
            if (gestureView.getMode() == CircularGestureView.Mode.SWIPE) swipeContact.cancel();
            else dpadContact.cancel();
            cancelDeliveredPointer();
        }
        if (suppressTriggeredHomeUntilRelease) {
            if (value == 0) {
                suppressTriggeredHomeUntilRelease = false;
                cancelLongHome();
                Log.i(TAG, "Released activating Long Home without closing Toolkit surface");
            }
            return;
        }
        // The Home release of a chord already completed on the lift goes nowhere.
        if (code == chordHomeReleaseCode) {
            if (value != 1) {
                if (value == 0) chordHomeReleaseCode = -1;
                return;
            }
            chordHomeReleaseCode = -1;
        }
        boolean centerContact = rawPointerCount == 1 && centerTouchSession;
        if (displayMenuHomeClaimed && code == displayMenuHomeCode) {
            if (value == 0) {
                long heldFor = SystemClock.uptimeMillis() - displayMenuHomePressedAt;
                // The press armed the chord with the center finger held, and a full lift would
                // already have completed it, so only the hold time decides. The center hold itself can
                // end in between (Reader quarantines a new finger id or a brief second touch).
                boolean tappedWithCenter = rawPointerCount > 0
                        && heldFor <= DISPLAY_MENU_HOME_TAP_MAX_MS;
                if (BuildConfig.DIAGNOSTICS && tappedWithCenter && !centerContact)
                    Log.i(TAG, "Center + Home kept after the center hold ended: " + centerClearReason);
                cancelDisplayMenuHome();
                if (tappedWithCenter) {
                    modeChordUsed = true;
                    ignoreUntilAllUp = true;
                    cancelDeliveredPointer();
                    if (contactRevision != listener.shortcutRevision()) return;
                    boolean wasOpen = displayMenuActive;
                    listener.onDisplayModeMenuToggleRequested();
                    emitHaptic(HapticEngine.ACTIVATE);
                    Log.i(TAG, wasOpen
                            ? "Center + Home tap requested Toolkit surface close"
                            : "Center + Home tap requested Toolkit surface open");
                } else if (active) {
                    // In a custom mode a plain Home tap only brings INAIR's cursor back; use the Home
                    // visit when it can start (no finger down), otherwise leave Home alone.
                    if (startHomeNativeHandoff(code)) Log.i(TAG, "Center + held Home opened INAIR Home");
                    else Log.i(TAG, "Center + held Home ignored in a custom mode");
                    if (BuildConfig.DIAGNOSTICS) Log.i(TAG, "Center + Home not a tap: heldMs=" + heldFor
                            + " contacts=" + rawPointerCount + " centerSession=" + centerTouchSession
                            + " mode=" + gestureView.getMode() + " cleared=" + centerClearReason);
                } else {
                    keyForwarder.forward(code, 1);
                    Log.i(TAG, "Center + held Home released to native Home action");
                    if (BuildConfig.DIAGNOSTICS) Log.i(TAG, "Center + Home not a tap: heldMs=" + heldFor
                            + " contacts=" + rawPointerCount + " centerSession=" + centerTouchSession
                            + " mode=" + gestureView.getMode() + " cleared=" + centerClearReason);
                }
            }
            return;
        }
        if (value == 1 && centerContact && centerHomeShortcutEnabled) {
            centerClearReason = "none";
            displayMenuHomeClaimed = true;
            displayMenuHomeCode = code;
            displayMenuHomePressedAt = SystemClock.uptimeMillis();
            modeChordUsed = true;
            cancelDeliveredPointer();
            Log.i(TAG, "Center + Home tap armed for Toolkit surface");
            return;
        }
        if (displayMenuActive && value == 1) {
            listener.onDisplayModeMenuHomeRequested(code);
            return;
        }
        if (displayMenuActive) return;
        if (homeOverrideEnabled) {
            if (value == 1) {
                cancelLongHome();
                homeShortcutRevision = listener.shortcutRevision();
                homeLongPressPending = true;
                homeLongPressTriggered = false;
                homeLongPressCode = code;
                if (homeDownWakes) {
                    // The press that wakes the Pod has no long action, so its release always reaches Android.
                    Log.i(TAG, "Home press while the Pod sleeps: wakes it on release");
                } else {
                    main.postDelayed(triggerLongHome, HOME_LONG_PRESS_MS);
                    Log.i(TAG, "Home press armed for configured long action");
                }
            } else if (value == 0 && homeLongPressCode == code) {
                boolean shortPress = homeLongPressPending && !homeLongPressTriggered;
                cancelLongHome();
                if (shortPress) {
                    boolean wasWidgets = podWidgetDeckActive;
                    // Closes a voice card, and the Pod widgets so INAIR's clock page shows (INAIR's own Home
                    // action brings it back from its cast page); Home then goes to INAIR.
                    listener.onHomePressed();
                    if (!wasWidgets && startHomeNativeHandoff(code)) return;
                    keyForwarder.forward(code, 1);
                    Log.i(TAG, "Short Home forwarded after long-press arbitration");
                }
            }
            return;
        }
        // Home on the widgets: when it's released, the widgets (and a voice card) close and one complete Home press goes
        // to INAIR, so its clock page shows. Toolkit's hold on the buttons changes only after that release.
        if (value == 1) { widgetHomeCode = podWidgetDeckActive ? code : -1; widgetHomeWakes = homeDownWakes; }
        if (code == widgetHomeCode) {
            if (value == 0) widgetHomeReleased();
            return;
        }
        if (value == 1) listener.onHomePressed();  // Closes a voice card
        if (value == 1 && podScreenIdleOwned && !active && !podWidgetDeckActive && timedHomeCode < 0) {
            timedHomeCode = code;
            keyForwarder.forwardTimed(code, 1);
            return;
        }
        if (value == 1 && startHomeNativeHandoff(code)) { homeHandoffSwallowCode = code; return; }
        if (value == 0 && homeHandoffSwallowCode == code) { homeHandoffSwallowCode = -1; return; }
        keyForwarder.forward(code, value);
    }

    // Home in a custom mode: INAIR opens Home only while its own cursor shows, and its
    // Home screen is built for the Air Mouse. Switch to Native first, then send Home, and
    // bring the saved mode back once INAIR reports Home closed.
    private final HomeNativeReturn<CircularGestureView.Mode> homeReturn = new HomeNativeReturn<>();
    private boolean homeReturnOwnsTransition;
    private boolean restoringFromHome;

    /** True only while the custom mode is coming back after INAIR Home closed. */
    boolean isRestoringFromHome() { return restoringFromHome; }
    private int homeHandoffSwallowCode = -1;
    private final Runnable homeReturnTick = this::advanceHomeReturn;

    /** The custom mode a Home visit will restore, or null. Main thread. */
    CircularGestureView.Mode pendingHomeReturnMode() {
        return homeReturn.pending() ? homeReturn.mode() : null;
    }

    private boolean startHomeNativeHandoff(int code) {
        if (!running || !active || systemMenuSuspended || displayMenuActive || displayMenuPointerMode
                || podWidgetDeckActive || pendingActive != null || rawPointerCount > 0
                || physicalVolumeDown[0] || physicalVolumeDown[1] || stopAfterRelease) return false;
        CircularGestureView.Mode mode = gestureView.getMode();
        homeReturn.begin(mode, code, SystemClock.uptimeMillis());
        homeReturnOwnsTransition = true;
        try { setActiveInternal(false); } finally { homeReturnOwnsTransition = false; }
        if (active) { homeReturn.clear(); return false; }
        Log.i(TAG, "Home in " + mode + ": Native Air Mouse for INAIR Home, mode returns when Home closes");
        scheduleHomeReturnTick();
        return true;
    }

    /**
     * The last app window closed and INAIR Home came to the front while a custom mode was on: switch to
     * Native Air Mouse (the helper's usual switch shows the red tap card). It stays Native; the closed
     * apps' mode doesn't come back for the next app (a Home press's short visit still returns). Main thread; false
     * when the switch can't happen now (touch, held key, a Toolkit surface, a Home press's visit already running).
     */
    boolean startHomeArrival() {
        if (Looper.myLooper() != main.getLooper()) return false;
        if (!running || !active || systemMenuSuspended || displayMenuActive || displayMenuPointerMode
                || podWidgetDeckActive || pendingActive != null || stopAfterRelease || homeReturn.pending()) return false;
        if (rawPointerCount > 0 || observedSystemKeys != 0 || physicalVolumeDown[0] || physicalVolumeDown[1]) {
            homeWaitingForRelease = true;
            return false;
        }
        homeWaitingForRelease = false;
        CircularGestureView.Mode mode = gestureView.getMode();
        setActiveInternal(false);
        if (active) return false;
        Log.i(TAG, "INAIR Home in front in " + mode + ": Native Air Mouse (stays Native)");
        return true;
    }

    private void notifyHomeInputRelease() {
        if (homeWaitingForRelease && rawPointerCount == 0 && observedSystemKeys == 0
                && !physicalVolumeDown[0] && !physicalVolumeDown[1]) {
            homeWaitingForRelease = false;
            listener.onHomeInputReleased();
        }
    }

    /** Runs before the edge's own handling; the tap that starts a visit is still in a custom mode. */
    private void noteUserHomeDuringVisit() {
        if (!homeReturn.pending() || active) return;
        homeReturn.userHome(SystemClock.uptimeMillis());
        Log.i(TAG, "Home pressed during the INAIR Home visit; no automatic Home key follows");
        scheduleHomeReturnTick();
    }

    /** INAIR's launcher display changed (helper display listener). */
    void onHomeLauncherChanged(boolean showing) {
        if (Looper.myLooper() != main.getLooper()) { main.post(() -> onHomeLauncherChanged(showing)); return; }
        if (!homeReturn.pending()) return;
        homeReturn.launcher(showing, SystemClock.uptimeMillis());
        announceHomeOpened();
        scheduleHomeReturnTick();
    }

    private void announceHomeOpened() {
        if (!homeReturn.takeOpened()) return;
        Log.i(TAG, "INAIR Home opened; " + homeReturn.mode() + " returns when Home closes");
        listener.onHomeVisitOpened(homeReturn.mode());
    }

    void cancelHomeReturn(String reason) {
        if (Looper.myLooper() != main.getLooper()) { main.post(() -> cancelHomeReturn(reason)); return; }
        main.removeCallbacks(homeReturnTick);
        if (!homeReturn.pending()) return;
        homeReturn.clear();
        Log.i(TAG, "Home return to custom mode cancelled: " + reason);
    }

    private void scheduleHomeReturnTick() {
        main.removeCallbacks(homeReturnTick);
        long wait = homeReturn.nextCheckIn(SystemClock.uptimeMillis());
        if (wait >= 0L) main.postDelayed(homeReturnTick, wait);
    }

    private void advanceHomeReturn() {
        if (!homeReturn.pending()) return;
        if (!running || active) {
            cancelHomeReturn(active ? "custom mode already active" : "controller stopped");
            return;
        }
        if (displayMenuActive || displayMenuPointerMode || podWidgetDeckActive || systemMenuSuspended) {
            cancelHomeReturn("a Toolkit surface took over input");
            return;
        }
        if (!listener.podAwake()) { cancelHomeReturn("Pod asleep or locked"); return; }
        long now = SystemClock.uptimeMillis();
        HomeNativeReturn.Step step = homeReturn.next(now, listener.homeLauncherShowing());
        announceHomeOpened();
        switch (step) {
            case FORWARD, RETRY -> {
                homeReturn.forwarded(now);
                keyForwarder.forward(homeReturn.keyCode(), 1);
                Log.i(TAG, step == HomeNativeReturn.Step.FORWARD
                        ? "Home forwarded after Native Air Mouse handoff"
                        : "INAIR Home did not open; Home forwarded once more");
            }
            case RESTORE -> {
                long hidden = homeReturn.hiddenFor(now);
                boolean busy = rawPointerCount > 0 || physicalVolumeDown[0] || physicalVolumeDown[1]
                        || observedSystemKeys != 0;
                boolean useful = !busy && listener.customReturnUseful();
                // Finish the touch or key press first; give an app window time to take focus,
                // so a long Home redraw is not taken as leaving Home.
                if ((busy || !useful) && hidden >= 0L && hidden < HomeNativeReturn.FOCUS_WAIT_MS) {
                    main.postDelayed(homeReturnTick, 200L);
                    return;
                }
                restoreAfterHome(useful);
                return;
            }
            case NONE -> { }
        }
        scheduleHomeReturnTick();
    }

    private void restoreAfterHome(boolean useful) {
        CircularGestureView.Mode mode = homeReturn.mode();
        boolean homeOpened = homeReturn.homeSeen();
        homeReturn.clear();
        main.removeCallbacks(homeReturnTick);
        if (!useful || mode == null || gestureView.getMode() != mode || displayMenuActive || displayMenuPointerMode
                || podWidgetDeckActive || systemMenuSuspended || rawPointerCount > 0 || observedSystemKeys != 0
                || physicalVolumeDown[0] || physicalVolumeDown[1]) {
            Log.i(TAG, "INAIR Home " + (homeOpened ? "closed" : "did not open")
                    + "; staying in Native Air Mouse");
            return;
        }
        Log.i(TAG, "INAIR Home " + (homeOpened ? "closed" : "did not open") + "; restoring " + mode);
        homeReturnOwnsTransition = true;
        restoringFromHome = true;
        try { setActiveInternal(true); } finally { homeReturnOwnsTransition = false; restoringFromHome = false; }
    }

    private void handleDisplayMenuFrame(int previousCount, int count, float x, float y) {
        if (count == 0) main.removeCallbacks(displayMenuRepeat);  // Lifting ends the repeat
        if (count == 0) {
            if (displayMenuHomeClaimed) {
                cancelDisplayMenuHome();
                displayMenuTouchActive = false;
                centerTouchSession = false;
                modeChordUsed = true;
                listener.onDisplayModeMenuToggleRequested();
                emitHaptic(HapticEngine.ACTIVATE);
                Log.i(TAG, "Center + Home shortcut closed Window Controls after touch released first");
                return;
            }
            if (ignoreUntilAllUp) {
                ignoreUntilAllUp = false;
                displayMenuTouchActive = false;
                displayMenuLockedDirection = 0;
                centerTouchSession = false;
                return;
            }
            if (displayMenuTouchActive) {
                float endpointDx = displayMenuLastX - displayMenuStartX;
                float endpointDy = displayMenuLastY - displayMenuStartY;
                float dx = Math.abs(displayMenuPeakDx) > Math.abs(endpointDx)
                        ? displayMenuPeakDx : endpointDx;
                float dy = Math.abs(displayMenuPeakDy) > Math.abs(endpointDy)
                        ? displayMenuPeakDy : endpointDy;
                displayMenuTouchActive = false;
                if (Math.max(Math.abs(dx), Math.abs(dy)) < DISPLAY_MENU_SWIPE_THRESHOLD) {
                    boolean centered = distance(displayMenuStartX, displayMenuStartY,
                            POD_SIZE / 2f, POD_SIZE / 2f) <= DISPLAY_MENU_SELECT_RADIUS
                            && distance(displayMenuLastX, displayMenuLastY,
                            POD_SIZE / 2f, POD_SIZE / 2f)
                            <= DISPLAY_MENU_SELECT_RADIUS;
                    if (centered) {
                        listener.onDisplayModeMenuSelect();
                    } else {
                        Log.d(TAG, "Ignored Display Mode tap outside center select zone");
                    }
                } else if (displayMenuLockedDirection != 0) {
                    int direction = displayMenuLockedDirection;
                    displayMenuLockedDirection = 0;
                    // The step went out when the swipe registered; lifting adds none.
                    if (!displayMenuStepSent) listener.onDisplayModeMenuNavigate(direction);
                    displayMenuStepSent = false;
                    Log.i(TAG, "Display Mode D-pad locked swipe direction=" + direction
                            + " peak=" + Math.round(dx) + "," + Math.round(dy));
                } else if (Math.abs(dx) > Math.abs(dy)) {
                    listener.onDisplayModeMenuNavigate(dx > 0f ? MENU_RIGHT : MENU_LEFT);
                    Log.i(TAG, "Display Mode D-pad swipe "
                            + (dx > 0f ? "RIGHT" : "LEFT") + " peak="
                            + Math.round(dx) + "," + Math.round(dy));
                } else {
                    listener.onDisplayModeMenuNavigate(dy > 0f ? MENU_DOWN : MENU_UP);
                    Log.i(TAG, "Display Mode D-pad swipe "
                            + (dy > 0f ? "DOWN" : "UP") + " peak="
                            + Math.round(dx) + "," + Math.round(dy));
                }
            }
            centerTouchSession = false;
            return;
        }
        if (ignoreUntilAllUp || count != 1) {
            displayMenuTouchActive = false;
            displayMenuLockedDirection = 0;
            displayMenuStepSent = false;
            main.removeCallbacks(displayMenuRepeat);
            return;
        }
        if (previousCount == 0) {
            displayMenuTouchActive = true;
            displayMenuStartX = x;
            displayMenuStartY = y;
            displayMenuLastX = x;
            displayMenuLastY = y;
            displayMenuPeakDx = 0f;
            displayMenuPeakDy = 0f;
            displayMenuLockedDirection = 0;
            displayMenuStepSent = false;
            main.removeCallbacks(displayMenuRepeat);
        } else if (displayMenuTouchActive) {
            displayMenuLastX = x;
            displayMenuLastY = y;
            float dx = x - displayMenuStartX;
            float dy = y - displayMenuStartY;
            if (Math.abs(dx) > Math.abs(displayMenuPeakDx)) displayMenuPeakDx = dx;
            if (Math.abs(dy) > Math.abs(displayMenuPeakDy)) displayMenuPeakDy = dy;
            if (displayMenuLockedDirection == 0
                    && Math.max(Math.abs(dx), Math.abs(dy))
                    >= DISPLAY_MENU_SWIPE_THRESHOLD) {
                displayMenuLockedDirection = Math.abs(dx) > Math.abs(dy)
                        ? (dx > 0f ? MENU_RIGHT : MENU_LEFT)
                        : (dy > 0f ? MENU_DOWN : MENU_UP);
                // Keep the entire picker page-change or cancel stroke, including the lift.
                if (gesturePickerInput && (displayMenuLockedDirection == MENU_LEFT
                        || displayMenuLockedDirection == MENU_RIGHT)) return;
                // Step now and keep stepping while held, like D-pad mode.
                displayMenuStepSent = true;
                listener.onDisplayModeMenuNavigate(displayMenuLockedDirection);
                Log.i(TAG, "Display Mode D-pad swipe registered direction=" + displayMenuLockedDirection + " (hold repeats)");
                main.removeCallbacks(displayMenuRepeat);
                main.postDelayed(displayMenuRepeat, DpadGesture.INITIAL_DELAY_MS);
            }
        }
    }

    private void handleDisplayMenuPointerFrame(int count) {
        if (count == 0) {
            if (displayMenuHomeClaimed) {
                cancelDisplayMenuHome();
                modeChordUsed = true;
                listener.onDisplayModeMenuToggleRequested();
                emitHaptic(HapticEngine.ACTIVATE);
                Log.i(TAG, "Center + Home shortcut closed native-pointer Window Controls");
            }
            centerTouchSession = false;
            ignoreUntilAllUp = false;
            applyIdleKeyOwnership();
            return;
        }
        if (count != 1 || !centerTouchSession) {
            centerTouchSession = false;
            applyIdleKeyOwnership();
            return;
        }
        if ((!keysExclusive || homeOnlyKeysExclusive) && !setKeysExclusive(true)) {
            centerTouchSession = false;
            Log.e(TAG, "Could not reserve Home key for native popup chord");
        }
    }

    private void handlePodWidgetDeckFrame(int previousCount, int count, float x, float y, long eventTime) {
        if (previousCount == 0 && count == 1) {
            listener.onPodWidgetDeckPointer(MotionEvent.ACTION_DOWN, x, y);
        } else if (previousCount == 1 && count == 1) {
            listener.onPodWidgetDeckPointer(MotionEvent.ACTION_MOVE, x, y);
        } else if (previousCount == 1 && count == 0) {
            listener.onPodWidgetDeckPointer(MotionEvent.ACTION_UP, x, y);
        } else if (previousCount == 1 && count != 1) {
            listener.onPodWidgetDeckPointer(MotionEvent.ACTION_CANCEL, x, y);
        }
        if (count > 0) {
            long now = SystemClock.uptimeMillis();
            if (now - lastPodWidgetActivityAt >= POD_WIDGET_ACTIVITY_INTERVAL_MS) {
                lastPodWidgetActivityAt = now;
                listener.onPodWidgetDeckInteraction();
            }
            if (previousCount == 0) {
                main.removeCallbacks(podWidgetActivityPulse);
                main.postDelayed(podWidgetActivityPulse, 1000L);
            }
        }
        if (count == 0) {
            main.removeCallbacks(podWidgetActivityPulse);
            main.removeCallbacks(podWidgetHoldPulse);
            if (ignoreUntilAllUp) {
                ignoreUntilAllUp = false;
                displayMenuTouchActive = false;
                centerTouchSession = false;
                return;
            }
            if (displayMenuTouchActive) {
                displayMenuTouchActive = false;
                Log.i(TAG, "Widget Deck raw gesture "
                        + Math.round(displayMenuStartX) + "," + Math.round(displayMenuStartY)
                        + " -> " + Math.round(x) + "," + Math.round(y));
                listener.onPodWidgetDeckGesture(
                        displayMenuStartX, displayMenuStartY, x, y,
                        Math.max(0L, eventTime - rawDownAt));
            }
            podWidgetHoldEligible = false;
            centerTouchSession = false;
            return;
        }
        if (ignoreUntilAllUp || count != 1) {
            displayMenuTouchActive = false;
            podWidgetHoldEligible = false;
            main.removeCallbacks(podWidgetHoldPulse);
            return;
        }
        if (previousCount == 0) {
            displayMenuTouchActive = true;
            displayMenuStartX = x;
            displayMenuStartY = y;
            podWidgetHoldEligible = true;
            main.removeCallbacks(podWidgetHoldPulse);
            main.postDelayed(podWidgetHoldPulse,
                    RawInputTimestamp.holdDelay(rawDownAt, SystemClock.uptimeMillis(), POD_WIDGET_HOLD_MS));
        } else if (podWidgetHoldEligible
                && distance(x, y, displayMenuStartX, displayMenuStartY)
                > POD_WIDGET_HOLD_SLOP) {
            podWidgetHoldEligible = false;
            main.removeCallbacks(podWidgetHoldPulse);
        }
    }

    /** Home's own release after a chord completed on the lift; it belongs to the chord. */
    private int chordHomeReleaseCode = -1;

    private void completeCenterHomeOnLift() {
        chordHomeReleaseCode = displayMenuHomeCode;
        cancelDisplayMenuHome();
        modeChordUsed = true;
        ignoreUntilAllUp = true;
        if (contactRevision != listener.shortcutRevision()) return;
        listener.onDisplayModeMenuToggleRequested();
        emitHaptic(HapticEngine.ACTIVATE);
        Log.i(TAG, "Center + Home shortcut completed after touch released first");
    }

    private void cancelDisplayMenuHome() {
        displayMenuHomeClaimed = false;
        displayMenuHomeCode = -1;
        displayMenuHomePressedAt = 0L;
    }

    private void deliverTouch(int action, float x, float y) {
        deliverTouch(action, x, y, SystemClock.uptimeMillis());
    }

    private void deliverTouch(int action, float x, float y, long eventTime) {
        if (action == MotionEvent.ACTION_DOWN) {
            deliveredDownAt = eventTime;
            deliveredPointer = true;
        }
        MotionEvent event = MotionEvent.obtain(deliveredDownAt,
                Math.max(deliveredDownAt, eventTime), action, x, y, 0);
        gestureView.onTouchEvent(event);
        event.recycle();
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            deliveredPointer = false;
        }
    }

    private void cancelDeliveredPointer() {
        interruptDraw();
        listener.onPodWidgetDeckInputCancelled();
        resetNativeScroll();
        main.removeCallbacks(trackpadHold);
        trackpadMotion.cancel();
        if (deliveredPointer) deliverTouch(MotionEvent.ACTION_CANCEL, rawX, rawY);
    }

    private void armTwoFinger(float x, float y) {
        if (twoFingerArmed) {
            if (distance(x, y, twoFingerStartX, twoFingerStartY) > 34f) {
                cancelTwoFinger();
            }
            return;
        }
        twoFingerArmed = true;
        twoFingerStartX = x;
        twoFingerStartY = y;
        main.postDelayed(nativeActivation, 900L);
        Log.i(TAG, "Raw two-finger hold started");
    }

    private void cancelTwoFinger() {
        twoFingerArmed = false;
        main.removeCallbacks(nativeActivation);
    }

    private void cancelTimers() {
        pinch.cancel();
        cancelWindowDistancePinch();
        cancelBottomRecenter();
        cancelTwoFinger();
        cancelLongHome();
        main.removeCallbacks(modeKeyLongPress);
        main.removeCallbacks(holdProgress);
        if (serviceOnlyHold) cancelServiceOnlyHold();
    }

    private void cancelLongHome() {
        main.removeCallbacks(triggerLongHome);
        homeLongPressPending = false;
        homeLongPressTriggered = false;
        homeLongPressCode = -1;
    }

    private boolean keepHomeKeys() {
        // Native Home must reach INAIR through the physical input device. Reinjecting
        // key 231 does not reproduce the vendor assistant path. Center shortcuts grab
        // the button device only while the center contact is held, so they remain
        // available without permanently taking ownership of ordinary Home presses.
        return running && homeOverrideEnabled;
    }

    /** Called by the helper; true only with no external display, an awake Pod and the option on. */
    void setPodScreenKeys(boolean wanted) {
        main.post(() -> {
            if (podScreenKeysWanted == wanted) return;
            podScreenKeysWanted = wanted;
            if (!wanted) cancelPodScreenChord();
            if (nativeIdle()) applyIdleKeyOwnership();
            else if (running) idleOwnershipPending = true; // applied once input is idle
            Log.i(TAG, wanted ? "Pod screen screenshots: Native mode routes the Pod buttons"
                    : "Pod screen screenshots: Pod buttons back to Native ownership");
        });
    }

    boolean ownsPodScreenKeys() { return running && podScreenIdleOwned && podScreenKeysWanted; }

    /**
     * Called by the helper: a voice question is on screen (true) or gone. While it's up a plain Volume press answers
     * it; Native mode takes both button devices for that once every button is up, and gives them back afterwards.
     */
    void setVoiceQuestionKeys(boolean wanted) {
        main.post(() -> {
            if (voiceKeysWanted == wanted) return;
            voiceKeysWanted = wanted;
            if (wanted) voiceKeysSince = SystemClock.uptimeMillis();
            if (nativeIdle()) applyIdleKeyOwnership();
            else if (running) idleOwnershipPending = true; // applied once input is idle
            Log.i(TAG, wanted ? "Voice question: a plain Volume press answers it"
                    : "Voice question over: Volume back to its usual use");
        });
    }

    /** The Volume buttons answer the voice question on screen now (tests and the helper's log). */
    boolean ownsVoiceQuestionKeys() {
        return running && voiceKeysWanted && !systemMenuSuspended && keysExclusive && !homeOnlyKeysExclusive;
    }

    private boolean nativeIdle() {
        return running && !systemMenuSuspended && !active && !serviceOnlyHold && !displayMenuActive
                && !podWidgetDeckActive && rawPointerCount == 0 && !centerChordGrace
                && !nativeModeReleaseLatch;
    }

    /**
     * Native-mode button ownership. Pod screen screenshots own both devices; otherwise only
     * a configured Long Home keeps the Home device. A change while any button is down would
     * strand a press on one side of the grab, so it waits until every button is released.
     */
    private void applyIdleKeyOwnership() {
        if (!running) return;
        if (podScreenKeysWanted || voiceKeysWanted) {
            // Pod screen screenshots stopping while a button is down wait for its release, as below.
            if (podScreenIdleOwned && !podScreenKeysWanted && observedSystemKeys != 0) {
                idleOwnershipPending = true;
                return;
            }
            if (!keysExclusive || homeOnlyKeysExclusive) {
                if (observedSystemKeys != 0) { idleOwnershipPending = true; return; }
                if (!setKeysExclusive(true)) {
                    Log.e(TAG, podScreenKeysWanted ? "Could not reserve Pod buttons for Pod screen screenshots"
                            : "Could not reserve Pod buttons for the voice question");
                    return;
                }
            }
            podScreenIdleOwned = podScreenKeysWanted;
            voiceIdleOwned = voiceKeysWanted;
            idleOwnershipPending = false;
            return;
        }
        if ((podScreenIdleOwned || voiceIdleOwned) && observedSystemKeys != 0) { idleOwnershipPending = true; return; }
        podScreenIdleOwned = false;
        voiceIdleOwned = false;
        idleOwnershipPending = false;
        setHomeOnlyExclusive(keepHomeKeys());
    }

    /**
     * Native-mode Volume while Pod screen screenshots own the buttons. A first press waits
     * POD_CHORD_HOLD_BACK_MS for the other key; alone it then behaves as a normal press.
     * Returns false when the press is left to the existing Native handling.
     */
    private boolean handlePodScreenVolume(int code, int value, int index) {
        long now = SystemClock.uptimeMillis();
        boolean volumeUp = code == KEY_VOLUME_UP;
        // A hold-to-repeat owns this physical press: its first step already went through, the timer makes the
        // rest (Linux key repeats are not extra steps); release ends it. The other key stops it and acts normally.
        if (podVolumeRepeat.holding(code)) {
            if (value == 0) stopPodVolumeRepeat();
            return true;
        }
        if (podVolumeRepeat.active() && value == 1) stopPodVolumeRepeat();
        if (podPassthrough[index] && value == 1) podPassthrough[index] = false; // stale flag
        if (podPassthrough[index]) {
            keyForwarder.forward(code, value);
            if (value == 0) podPassthrough[index] = false;
            return true;
        }
        if (podChordClaimed) {
            int result = podScreenshot.key(volumeUp, value, now, rawPointerCount == 0);
            updatePodScreenshotProgress();
            if (!physicalVolumeDown[0] && !physicalVolumeDown[1]) {
                podChordClaimed = false;
                if (result == WidgetScreenshotShortcut.SCREENSHOT) {
                    listener.onPodScreenScreenshotRequested();
                    Log.i(TAG, "Pod screen screenshot requested after both Volume releases");
                } else Log.i(TAG, "Pod screen screenshot hold ended without capture");
            }
            return true;
        }
        if (podHeldBack >= 0) {
            if (code == podHeldBack) {
                if (value == 0) {
                    // A quick tap inside the hold-back is still one ordinary volume step.
                    main.removeCallbacks(podHoldBackExpired);
                    podHeldBack = -1;
                    podScreenshot.reset(false, false);
                    keyForwarder.forward(code, 1);
                    keyForwarder.forward(code, 0);
                }
                return true; // Key repeats during the short hold-back are not volume steps.
            }
            if (value == 1) {
                main.removeCallbacks(podHoldBackExpired);
                podHeldBack = -1;
                podChordClaimed = true;
                podScreenshot.key(volumeUp, 1, now, rawPointerCount == 0);
                updatePodScreenshotProgress();
                Log.i(TAG, "Pod screen screenshot hold started");
            }
            return true;
        }
        if (value != 1 || !podScreenKeysWanted || rawPointerCount != 0
                || centerTouchSession || centerChordGrace || physicalVolumeDown[1 - index]) return false;
        if (!widgetScreenshotEnabled) {
            // No two-button screenshot hold to wait for: the press is one step at once, holding repeats it.
            if (!podVolumeRepeatWanted) return false;
            keyForwarder.forward(code, 1);
            keyForwarder.forward(code, 0);
            startPodVolumeRepeat(code, now, now);
            return true;
        }
        podHeldBack = code;
        podHeldBackAt = now;
        podScreenshot.reset(false, false);
        podScreenshot.key(volumeUp, 1, now, true);
        main.postDelayed(podHoldBackExpired, POD_CHORD_HOLD_BACK_MS);
        return true;
    }

    private void flushPodHeldBack() {
        int code = podHeldBack;
        if (code < 0) return;
        main.removeCallbacks(podHoldBackExpired);
        podHeldBack = -1;
        podScreenshot.reset(false, false);
        if (!running || !keysExclusive) return;
        int index = code == KEY_VOLUME_UP ? 1 : 0;
        if (podVolumeRepeatWanted && podScreenKeysWanted && physicalVolumeDown[index]) {
            // Still held after the screenshot wait: one step now, then repeat while the button stays down.
            keyForwarder.forward(code, 1);
            keyForwarder.forward(code, 0);
            startPodVolumeRepeat(code, podHeldBackAt, SystemClock.uptimeMillis());
            return;
        }
        podPassthrough[index] = true;
        keyForwarder.forward(code, 1);
    }

    /** The press already sent one step; repeats start after the hold time while the button stays down. */
    private void startPodVolumeRepeat(int code, long pressedAt, long now) {
        main.removeCallbacks(podVolumeRepeatStep);
        long delay = podVolumeRepeat.start(code, pressedAt, now);
        main.postDelayed(podVolumeRepeatStep, delay);
    }

    private void podVolumeRepeatStep() {
        int code = podVolumeRepeat.code();
        int index = code == KEY_VOLUME_UP ? 1 : 0;
        if (code < 0 || !running || active || !podScreenIdleOwned || !podVolumeRepeatWanted || systemMenuSuspended
                || podWidgetDeckActive || !keysExclusive || !physicalVolumeDown[index]) {
            stopPodVolumeRepeat();
            return;
        }
        if (!podVolumeRepeat.step()) { stopPodVolumeRepeat(); return; }
        keyForwarder.forward(code, 1);
        keyForwarder.forward(code, 0);
        main.postDelayed(podVolumeRepeatStep, PodVolumeHoldRepeat.REPEAT_MS);
    }

    private void stopPodVolumeRepeat() {
        main.removeCallbacks(podVolumeRepeatStep);
        podVolumeRepeat.stop();
    }

    private void updatePodScreenshotProgress() {
        main.removeCallbacks(podScreenshotPulse);
        int step = running && podChordClaimed && widgetScreenshotEnabled && !systemMenuSuspended
                ? podScreenshot.progress(SystemClock.uptimeMillis()) : -1;
        if (step != podScreenshotProgress) {
            int previous = podScreenshotProgress;
            podScreenshotProgress = step;
            listener.onPodWidgetScreenshotProgress(step);
            if (step == 100 && previous < 100) emitHaptic(HapticEngine.HOLD);
        }
        if (step >= 0 && step < 100) main.postDelayed(podScreenshotPulse, 100L);
    }

    /** Ends any Pod screen hold. A held-back press still reaches Android once. */
    private void cancelPodScreenChord() {
        if (podHeldBack >= 0) flushPodHeldBack();
        if (podChordClaimed) {
            podChordClaimed = false;
            // Keep the rest of this physical hold consumed by the existing claimed-key path.
            for (int i = 0; i < 2; i++) if (physicalVolumeDown[i]) claimedVolumeKeys[i] = true;
        }
        podScreenshot.reset(false, false);
        main.removeCallbacks(podScreenshotPulse);
        if (podScreenshotProgress >= 0) {
            podScreenshotProgress = -1;
            listener.onPodWidgetScreenshotProgress(-1);
        }
    }

    private void emitHaptic(int type) {
        listener.onHaptic(type);
    }

    private void clearNativeModeReleaseLatchIfFullyReleased() {
        if (!nativeModeReleaseLatch || rawPointerCount != 0
                || claimedVolumeKeys[0] || claimedVolumeKeys[1]) return;
        nativeModeReleaseLatch = false;
        centerChordGrace = false;
        main.removeCallbacks(releaseCenterChord);
        if (!active) applyIdleKeyOwnership();
        Log.i(TAG, "Native Air Mouse release latch cleared after full chord release");
    }

    private void setActiveInternal(boolean value) { setActiveInternal(value, false); }

    private void setActiveInternal(boolean value, boolean manual) {
        if (systemMenuSuspended) return;
        if(value&&modeOrder.first()==GestureModeOrder.NATIVE)value=false;
        if(value&&!windowDistanceAvailable&&gestureView.getMode()==CircularGestureView.Mode.WINDOW_DISTANCE)
            gestureView.restoreMode(modeAt(modeOrder.first()));
        if (!homeReturnOwnsTransition) cancelHomeReturn("mode change");
        cancelBottomRecenter();
        if (running && (rawPointerCount > 0
                || physicalVolumeDown[0] || physicalVolumeDown[1])) {
            pendingActive = value;
            pendingManualSelection = manual;
            reportReleaseHint();
            listener.onPendingMode(value ? gestureView.getMode() : null);
            cancelDeliveredPointer();
            cancelTimers();
            main.removeCallbacks(releaseCenterChord);
            Log.i(TAG, "Mode handoff queued until finger and Volume release: active=" + value);
            return;
        }
        if (value && !listener.canActivateCustom()) {
            pendingActive = null;
            pendingCycleKey = -1;
            // Never acquire touch, create a virtual mouse or hide the cursor first.
            if (active || touchExclusive) setActiveInternal(false);
            listener.onCustomActivationUnavailable();
            return;
        }
        cancelDeliveredPointer();
        boolean keepNativeCenterChord = !value && running
                && rawPointerCount == 1 && centerTouchSession;
        if (value && !setExclusiveInput(true)) {
            active = false;
            Log.e(TAG, "Could not activate Custom gestures without exclusive input ownership");
            // Fail open and make acquisition failure visible to helper recovery.
            stop();
            return;
        } else if (!value) {
            if (!setExclusiveInput(false)) {
                Log.e(TAG, "Native handoff release failed; closing input monitor");
                stop();
                return;
            }
        }
        Arrays.fill(claimedVolumeKeys, false);
        pendingModeKeyCode = -1;
        active = value;
        if (!value && !keepNativeCenterChord) {
            centerTouchSession = false;
            modeChordUsed = false;
        }
        if (keepNativeCenterChord && !setKeysExclusive(true)) {
            centerTouchSession = false;
            Log.e(TAG, "Could not keep Native-mode center chord available");
        }
        if (!syncTrackpad()) return;
        if (value && manual) listener.onManualGestureSelected();
        if (value) listener.onModeChanged(gestureView.getMode());
        else listener.onNativeTrackpad();
    }

    private boolean setExclusiveInput(boolean value) {
        if (!value) { pinch.cancel(); cancelWindowDistancePinch(); }
        if (systemMenuSuspended) return !value && !touchExclusive;
        if (!value) {
            trackpad.close(); trackpadMotion.cancel();
            if (serviceOnlyHold) cancelServiceOnlyHold();
        }
        if (touchExclusive == value) {
            if (!value && !serviceOnlyHold && !displayMenuActive && !podWidgetDeckActive) {
                applyIdleKeyOwnership();
            }
            return true;
        }
        if (!value) {
            centerChordGrace = false;
            main.removeCallbacks(releaseCenterChord);
            if (!serviceOnlyHold && !displayMenuActive && !podWidgetDeckActive) {
                applyIdleKeyOwnership();
            }
            boolean touchReleased = release(touchStream);
            if (touchReleased) touchExclusive = false;
            Log.i(TAG, "Pod touchscreen release confirmed=" + touchReleased);
            return touchReleased;
        }
        if (touchStream == null) return false;
        try {
            boolean touchGrabbed = NativeInputGrab.setExclusive(touchStream.getFD(), true);
            if (!touchGrabbed) return false;
            touchExclusive = true;
            if (!setKeysExclusive(true)) {
                release(touchStream);
                touchExclusive = false;
                return false;
            }
            Log.i(TAG, "Exclusive custom mode owns Pod touchscreen and routes hardware buttons");
            return true;
        } catch (IOException exception) {
            Log.e(TAG, "Could not access Pod input descriptors", exception);
            return false;
        }
    }

    private boolean setKeysExclusive(boolean value) {
        if (systemMenuSuspended) return value == keysExclusive;
        if (value && keysExclusive && !homeOnlyKeysExclusive) return true;
        if (!value && !keysExclusive) return true;
        if (keyStream == null || volumeDownStream == null) return !value;
        try {
            // Home-only routing already owns keyStream. EVIOCGRAB is not re-entrant:
            // asking Linux to grab that same device again returns EBUSY and used to make
            // every other Home-to-menu transition fail. Only acquire the device whose
            // ownership is actually changing.
            boolean primaryChanged = value && keysExclusive && homeOnlyKeysExclusive
                    || NativeInputGrab.setExclusive(keyStream.getFD(), value);
            boolean downChanged = NativeInputGrab.setExclusive(volumeDownStream.getFD(), value);
            if (!primaryChanged || !downChanged) {
                if (value) {
                    if (!(keysExclusive && homeOnlyKeysExclusive)) release(keyStream);
                    release(volumeDownStream);
                }
                return false;
            }
            keysExclusive = value;
            homeOnlyKeysExclusive = false;
            if (!value) {
                pendingModeKeyCode = -1;
                main.removeCallbacks(modeKeyLongPress);
                claimedVolumeKeys[0] = false;
                claimedVolumeKeys[1] = false;
                cancelLongHome();
            }
            Log.i(TAG, value
                    ? "Custom mode owns hardware buttons; non-chord presses are forwarded"
                    : "Released hardware buttons to native Android");
            return true;
        } catch (IOException exception) {
            Log.e(TAG, "Could not change center-combo button ownership", exception);
            return false;
        }
    }

    private boolean setHomeOnlyExclusive(boolean value) {
        if (systemMenuSuspended) return value == (keysExclusive && homeOnlyKeysExclusive);
        if (!value) return setKeysExclusive(false);
        if (keysExclusive && homeOnlyKeysExclusive) return true;
        if (keyStream == null) return false;
        try {
            // When moving from full ownership to Home-only, keyStream is already grabbed.
            // Preserve it and release only the Volume-Down/Power device.
            boolean primaryChanged = keysExclusive
                    || NativeInputGrab.setExclusive(keyStream.getFD(), true);
            boolean secondaryReleased = release(volumeDownStream);
            if (!primaryChanged || !secondaryReleased) {
                if (!keysExclusive) release(keyStream);
                keysExclusive = false;
                homeOnlyKeysExclusive = false;
                return false;
            }
            keysExclusive = true;
            homeOnlyKeysExclusive = true;
            pendingModeKeyCode = -1;
            main.removeCallbacks(modeKeyLongPress);
            claimedVolumeKeys[0] = false;
            claimedVolumeKeys[1] = false;
            Log.i(TAG, "Long-Home routing owns only the Home/Volume-Up device");
            return true;
        } catch (IOException exception) {
            Log.e(TAG, "Could not reserve Home button device", exception);
            return false;
        }
    }

    private static boolean release(FileInputStream stream) {
        if (stream == null) return true;
        try {
            return NativeInputGrab.setExclusive(stream.getFD(), false);
        } catch (IOException exception) {
            return false;
        }
    }

    private static boolean readFully(FileInputStream stream, byte[] target) throws IOException {
        int offset = 0;
        while (offset < target.length) {
            int read = stream.read(target, offset, target.length - offset);
            if (read < 0) return false;
            offset += read;
        }
        return true;
    }

    private static void closeQuietly(FileInputStream stream) {
        if (stream == null) return;
        try { stream.close(); } catch (IOException ignored) {}
    }

    private static float distance(float x1, float y1, float x2, float y2) {
        return (float) Math.hypot(x2 - x1, y2 - y1);
    }

    private record TouchFrame(int generation, long sequence, long contactState, int[] ids, float[] xs, float[] ys,
            float x, float y, float centroidX, float centroidY, long eventTime, boolean validTime,
            long pinchEpoch, long receivedAtMs) {
        // Preserve both reflective fixture signatures; synthetic receipt time is unknown.
        private TouchFrame(int generation,long sequence,long contactState,int[] ids,float[] xs,float[] ys,
                float x,float y,float centroidX,float centroidY,long eventTime,boolean validTime,long pinchEpoch) {
            this(generation,sequence,contactState,ids,xs,ys,x,y,centroidX,centroidY,eventTime,validTime,pinchEpoch,-1L);
        }
        // Existing synthetic fixtures retain their original constructor. Real reader frames
        // always supply the separate contact-lifetime epoch below.
        private TouchFrame(int generation,long sequence,long contactState,int[] ids,float[] xs,float[] ys,
                float x,float y,float centroidX,float centroidY,long eventTime,boolean validTime) {
            this(generation,sequence,contactState,ids,xs,ys,x,y,centroidX,centroidY,eventTime,validTime,contactState);
        }
    }

    private final class TouchDecoder {
        private final PinchContactEpoch pinchContactEpoch = new PinchContactEpoch();
        private final int generation;
        private final int[] tracking = new int[5];
        private final int[] x = new int[5];
        private final int[] y = new int[5];
        private int slot;
        private float lastX = POD_SIZE / 2f;
        private float lastY = POD_SIZE / 2f;
        private long sequence;
        private final RawInputTimestamp.ContactState contactState = new RawInputTimestamp.ContactState();
        private boolean validTime = true;

        TouchDecoder(int generation) {
            this.generation = generation;
            Arrays.fill(tracking, -1);
        }

        void accept(int type, int code, int value, RawInputTimestamp.Sample time) {
            accept(type, code, value, time, -1L);
        }

        void accept(int type, int code, int value, RawInputTimestamp.Sample time, long receivedAtMs) {
            validTime &= time.valid();
            if (type == EV_ABS) {
                if (code == ABS_MT_SLOT) slot = Math.max(0, Math.min(4, value));
                else if (code == ABS_MT_TRACKING_ID) tracking[slot] = value;
                else if (code == ABS_MT_POSITION_X) x[slot] = value;
                else if (code == ABS_MT_POSITION_Y) y[slot] = value;
            } else if (type == EV_SYN && code == SYN_REPORT) {
                int count = 0;
                float firstX = lastX;
                float firstY = lastY;
                float totalX = 0f;
                float totalY = 0f;
                int[] ids = new int[tracking.length];
                float[] xs = new float[tracking.length];
                float[] ys = new float[tracking.length];
                for (int index = 0; index < tracking.length; index++) {
                    if (tracking[index] < 0) continue;
                    float scaledX = x[index] * POD_SIZE / RAW_MAX;
                    float scaledY = y[index] * POD_SIZE / RAW_MAX;
                    if (count == 0) {
                        firstX = scaledX;
                        firstY = scaledY;
                    }
                    totalX += scaledX;
                    totalY += scaledY;
                    ids[count] = tracking[index];
                    xs[count] = scaledX;
                    ys[count] = scaledY;
                    count++;
                }
                float centroidX = count == 0 ? firstX : totalX / count;
                float centroidY = count == 0 ? firstY : totalY / count;
                if (count > 0) {
                    lastX = firstX;
                    lastY = firstY;
                }
                long state = contactState.update(count, count == 1 ? ids[0] : -1,
                        firstX, firstY, validTime);
                TouchFrame frame = new TouchFrame(generation, ++sequence, state,
                        Arrays.copyOf(ids, count), Arrays.copyOf(xs, count), Arrays.copyOf(ys, count),
                        firstX, firstY, centroidX, centroidY, time.uptimeMillis(), validTime,
                        pinchContactEpoch.update(ids, count, validTime), receivedAtMs);
                validTime = true;
                // An old read can complete after stop/reopen. Publication shares
                // the epoch's advance monitor, so it cannot replace a newer stream.
                if (!RawInputTimestamp.publishCurrent(streamSession, generation,
                        () -> latestTouchFrame = frame)) return;
                main.post(streamSession.guard(generation,
                        () -> handleFrame(frame)));
            }
        }
    }
}

