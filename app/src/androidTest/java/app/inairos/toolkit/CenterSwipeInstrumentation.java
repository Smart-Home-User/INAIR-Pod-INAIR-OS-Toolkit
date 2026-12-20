package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;

/**
 * Actual headless gesture-view regression, with every output captured by a fake sink.
 * No activity, PrivilegeBridge, helper, settings write, or real input injection is used.
 * This tests view arbitration; raw Home/Volume routing needs separate controller tests.
 */
public final class CenterSwipeInstrumentation extends Instrumentation {
    @Override public void onCreate(Bundle args) { super.onCreate(args); start(); }

    @Override public void onStart() {
        Throwable[] failure = new Throwable[1];
        runOnMainSync(() -> {
            try {
                checkUncommittedCenterStillReserved(getTargetContext());
                checkLiveBeforeRelease(getTargetContext(), -60f);
                checkLiveBeforeRelease(getTargetContext(), 60f);
                checkSlop(getTargetContext());
                checkShortcutCancellation(getTargetContext(), false);
                checkShortcutCancellation(getTargetContext(), true);
                checkFrameworkCancellation(getTargetContext());
                checkOtherModeUnaffected(getTargetContext());
            } catch (Throwable problem) { failure[0] = problem; }
        });
        Bundle result = new Bundle();
        result.putString("result", failure[0] == null
                ? "PASS: actual centered Swipe streams before lift, preserves timing/slop, cancels without resurrection, and leaves Scroll center reservation unchanged; fake outputs only"
                : "FAIL: " + failure[0]);
        finish(failure[0] == null ? -1 : 0, result);
    }

    private static void checkUncommittedCenterStillReserved(Context context) {
        try (Fixture fixture = new Fixture(context, CircularGestureView.Mode.SWIPE)) {
            fixture.touch(MotionEvent.ACTION_DOWN, 208, 208, 0);
            fixture.touch(MotionEvent.ACTION_MOVE, 268, 208, 100);
            check(fixture.output.events.isEmpty(),
                    "Raw must explicitly commit ownership; center gate is not globally disabled");
            fixture.touch(MotionEvent.ACTION_CANCEL, 268, 208, 110);
            check(fixture.output.events.isEmpty(), "Uncommitted cancellation must not inject");
        }
    }

    private static void checkLiveBeforeRelease(Context context, float delta) {
        try (Fixture fixture = new Fixture(context, CircularGestureView.Mode.SWIPE)) {
            fixture.touch(MotionEvent.ACTION_DOWN, 208, 208, 0);
            fixture.commitRawSwipe();
            fixture.touch(MotionEvent.ACTION_MOVE, 208 + delta, 208, 100);
            checkActions(fixture.output, MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE);
            Event down = fixture.output.events.get(0), move = fixture.output.events.get(1);
            check(down.time == fixture.downAt && move.time == fixture.downAt + 100,
                    "Commit preserves original contact time, rather than replacing it with commit time");
            check(close(down.x, .5f) && close(down.y, .5f)
                            && close(move.x, (208 + delta) / 416f) && close(move.y, .5f),
                    "Centered Swipe retains normalized origin and direction");
            fixture.touch(MotionEvent.ACTION_UP, 208 + delta, 208, 150);
            checkActions(fixture.output, MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE,
                    MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP);
            check(fixture.output.events.get(3).time == fixture.downAt + 150,
                    "Exactly one UP retains actual release time");
            check(fixture.output.keys == 0 && fixture.output.scrolls == 0 && fixture.output.replays == 0,
                    "Live Swipe must not emit keys, wheel scrolls, or replay requests");
        }
    }

    private static void checkSlop(Context context) {
        try (Fixture fixture = new Fixture(context, CircularGestureView.Mode.SWIPE)) {
            fixture.touch(MotionEvent.ACTION_DOWN, 208, 208, 0);
            fixture.commitRawSwipe();
            fixture.touch(MotionEvent.ACTION_MOVE, 224, 208, 100);
            fixture.touch(MotionEvent.ACTION_UP, 224, 208, 150);
            check(fixture.output.events.isEmpty(), "Commit does not bypass the existing >16-unit intent threshold");
        }
    }

    private static void checkShortcutCancellation(Context context, boolean beforeIntent) {
        try (Fixture fixture = new Fixture(context, CircularGestureView.Mode.SWIPE)) {
            fixture.touch(MotionEvent.ACTION_DOWN, 208, 208, 0);
            fixture.commitRawSwipe();
            if (!beforeIntent) {
                fixture.touch(MotionEvent.ACTION_MOVE, 268, 208, 100);
                checkActions(fixture.output, MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE);
            }
            // This is the existing view cancellation called by raw Volume/chord arbitration.
            fixture.cancelForModeShortcut();
            if (beforeIntent) check(fixture.output.events.isEmpty(), "No CANCEL without an injected DOWN");
            else checkActions(fixture.output, MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE,
                    MotionEvent.ACTION_CANCEL);
            int count = fixture.output.events.size();
            fixture.commitRawSwipe();
            fixture.touch(MotionEvent.ACTION_MOVE, 298, 208, 120);
            fixture.touch(MotionEvent.ACTION_UP, 298, 208, 150);
            check(fixture.output.events.size() == count,
                    "Shortcut cancellation cannot be undone by commit, movement, or release of that contact");

            fixture.output.events.clear();
            fixture.touch(MotionEvent.ACTION_DOWN, 208, 208, 200);
            fixture.commitRawSwipe();
            fixture.touch(MotionEvent.ACTION_MOVE, 148, 208, 300);
            checkActions(fixture.output, MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE);
            fixture.touch(MotionEvent.ACTION_UP, 148, 208, 350);
            check(fixture.output.events.get(fixture.output.events.size() - 1).action == MotionEvent.ACTION_UP,
                    "A fresh contact recovers after canceled-contact release");
        }
    }

    private static void checkFrameworkCancellation(Context context) {
        try (Fixture fixture = new Fixture(context, CircularGestureView.Mode.SWIPE)) {
            fixture.touch(MotionEvent.ACTION_DOWN, 208, 208, 0);
            fixture.commitRawSwipe();
            fixture.touch(MotionEvent.ACTION_MOVE, 148, 208, 100);
            fixture.touch(MotionEvent.ACTION_CANCEL, 148, 208, 110);
            fixture.touch(MotionEvent.ACTION_UP, 148, 208, 150);
            checkActions(fixture.output, MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE,
                    MotionEvent.ACTION_CANCEL);
        }
    }

    private static void checkOtherModeUnaffected(Context context) {
        try (Fixture fixture = new Fixture(context, CircularGestureView.Mode.SCROLL)) {
            fixture.touch(MotionEvent.ACTION_DOWN, 208, 208, 0);
            fixture.commitRawSwipe();
            fixture.touch(MotionEvent.ACTION_MOVE, 208, 268, 100);
            check(fixture.output.scrolls == 0 && fixture.output.keys == 0
                            && fixture.output.events.isEmpty(),
                    "Swipe commit must not disarm another mode's center reservation");
            fixture.touch(MotionEvent.ACTION_CANCEL, 208, 268, 150);
        }
    }

    private static final class Fixture implements AutoCloseable {
        final Output output = new Output();
        final CircularGestureView view;
        long downAt;
        final long base = SystemClock.uptimeMillis();

        Fixture(Context context, CircularGestureView.Mode mode) {
            CircularGestureView.Listener listener = new CircularGestureView.Listener() {
                public void onNativeTrackpad() { throw new AssertionError("Unexpected Native transition"); }
                public void onStopController() { throw new AssertionError("Unexpected controller stop"); }
                public void onModeChanged(CircularGestureView.Mode value) { throw new AssertionError("Unexpected mode change"); }
                public void onPrivilegeRequired(CircularGestureView.Mode value) { throw new AssertionError("Fake input is ready"); }
            };
            // --no-restart instrumentation has a separate class loader: sharing the
            // package name does not grant package-private access to the live app.
            try {
                Constructor<CircularGestureView> constructor = CircularGestureView.class
                        .getDeclaredConstructor(Context.class, CircularGestureView.Listener.class,
                                CircularGestureView.Input.class, boolean.class, boolean.class);
                constructor.setAccessible(true);
                view = constructor.newInstance(context, listener, output, false, false);
            } catch (ReflectiveOperationException failure) {
                throw reflectionFailure("headless constructor", failure);
            }
            invoke("restoreMode", new Class<?>[] {CircularGestureView.Mode.class}, mode);
            int exact = View.MeasureSpec.makeMeasureSpec(416, View.MeasureSpec.EXACTLY);
            view.measure(exact, exact);
            view.layout(0, 0, 416, 416);
        }
        void commitRawSwipe() { invoke("commitRawSwipe", new Class<?>[0]); }
        void cancelForModeShortcut() { invoke("cancelForModeShortcut", new Class<?>[0]); }
        private void invoke(String name, Class<?>[] types, Object... args) {
            try {
                Method method = CircularGestureView.class.getDeclaredMethod(name, types);
                method.setAccessible(true);
                method.invoke(view, args);
            } catch (ReflectiveOperationException failure) {
                throw reflectionFailure(name, failure);
            }
        }
        void touch(int action, float x, float y, long offset) {
            if (action == MotionEvent.ACTION_DOWN) downAt = base + offset;
            MotionEvent event = MotionEvent.obtain(downAt, base + offset, action, x, y, 0);
            try { view.onTouchEvent(event); }
            finally { event.recycle(); }
        }
        @Override public void close() { view.releaseResources(); }
    }

    private static AssertionError reflectionFailure(String operation, ReflectiveOperationException failure) {
        Throwable cause = failure instanceof InvocationTargetException
                ? ((InvocationTargetException) failure).getCause() : failure;
        return new AssertionError("Gesture fixture " + operation + " failed: " + cause, cause);
    }

    private static final class Output implements CircularGestureView.Input {
        final ArrayList<Event> events = new ArrayList<>();
        int keys, scrolls, replays;
        public boolean isReady() { return true; }
        public void sendKey(int keyCode) { keys++; }
        public void swipe(float sx, float sy, float ex, float ey, long duration) { replays++; }
        public void swipeTrace(float[] points) { replays++; }
        public void scroll(float amount) { scrolls++; }
        public void liveSwipe(int action, float x, float y, long time) {
            events.add(new Event(action, x, y, time));
        }
    }
    private static final class Event {
        final int action;
        final float x, y;
        final long time;
        Event(int action, float x, float y, long time) {
            this.action = action; this.x = x; this.y = y; this.time = time;
        }
    }
    private static void checkActions(Output output, int... actions) {
        check(output.events.size() == actions.length,
                "Expected " + actions.length + " events but got " + output.events.size());
        for (int i = 0; i < actions.length; i++)
            check(output.events.get(i).action == actions[i], "Unexpected event at index " + i);
    }
    private static boolean close(float a, float b) { return Math.abs(a - b) < .0001f; }
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
