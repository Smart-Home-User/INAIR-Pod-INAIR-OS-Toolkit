package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.function.BooleanSupplier;

/** Headless real-view checks with fake outputs; no helper, activities, or device input. */
public final class DpadOwnershipInstrumentation extends Instrumentation {
    @Override public void onCreate(Bundle args) { super.onCreate(args); start(); }

    @Override public void onStart() {
        Throwable[] failure = new Throwable[1];
        runOnMainSync(() -> {
            try {
                runChecks(getTargetContext());
            } catch (Throwable problem) { failure[0] = problem; }
        });
        Bundle result = new Bundle();
        result.putString("result", failure[0] == null
                ? "PASS: actual centered D-pad emits before lift at 24 units, preserves slop/center confirmation, cancels without resurrection, respects stale raw guard, and leaves other modes unchanged; fake outputs only"
                : "FAIL: " + failure[0]);
        finish(failure[0] == null ? -1 : 0, result);
    }

    /** Runs on the main thread, including when composed into another fake-output runner. */
    public static void runChecks(Context context) {
        checkUncommittedCenter(context);
        checkDirection(context, -24, 0, KeyEvent.KEYCODE_DPAD_LEFT);
        checkDirection(context, 24, 0, KeyEvent.KEYCODE_DPAD_RIGHT);
        checkDirection(context, 0, -24, KeyEvent.KEYCODE_DPAD_UP);
        checkDirection(context, 0, 60, KeyEvent.KEYCODE_DPAD_DOWN);
        checkSlop(context);
        checkShortcutCancellation(context, true);
        checkShortcutCancellation(context, false);
        checkFrameworkCancellation(context);
        checkStaleGuard(context);
        checkCenterConfirmation(context, false);
        checkCenterConfirmation(context, true);
        checkCommittedReturnToCenter(context, false);
        checkCommittedReturnToCenter(context, true);
        checkOtherMode(context);
    }

    private static void checkUncommittedCenter(Context context) {
        try (Fixture f = new Fixture(context, CircularGestureView.Mode.DPAD)) {
            f.touch(MotionEvent.ACTION_DOWN, 208, 208, 0);
            f.touch(MotionEvent.ACTION_MOVE, 208, 268, 100);
            keys(f);
            f.touch(MotionEvent.ACTION_CANCEL, 208, 268, 150);
            keys(f);
        }
    }

    private static void checkDirection(Context context, float dx, float dy, int key) {
        try (Fixture f = new Fixture(context, CircularGestureView.Mode.DPAD)) {
            f.touch(MotionEvent.ACTION_DOWN, 208, 208, 0);
            f.commit();
            f.touch(MotionEvent.ACTION_MOVE, 208 + dx, 208 + dy, 100);
            keys(f, key); // A directional key must exist while the finger remains down.
            f.touch(MotionEvent.ACTION_UP, 208 + dx, 208 + dy, 150);
            keys(f, key);
            f.touch(MotionEvent.ACTION_UP, 208 + dx, 208 + dy, 160);
            keys(f, key);
        }
    }

    private static void checkSlop(Context context) {
        try (Fixture f = new Fixture(context, CircularGestureView.Mode.DPAD)) {
            f.touch(MotionEvent.ACTION_DOWN, 208, 208, 0);
            f.commit();
            f.touch(MotionEvent.ACTION_MOVE, 231, 208, 100);
            keys(f);
            f.touch(MotionEvent.ACTION_MOVE, 232, 208, 120);
            keys(f, KeyEvent.KEYCODE_DPAD_RIGHT);
            f.touch(MotionEvent.ACTION_CANCEL, 232, 208, 150);
        }
    }

    private static void checkShortcutCancellation(Context context, boolean beforeIntent) {
        try (Fixture f = new Fixture(context, CircularGestureView.Mode.DPAD)) {
            f.touch(MotionEvent.ACTION_DOWN, 208, 208, 0);
            f.commit();
            if (!beforeIntent) f.touch(MotionEvent.ACTION_MOVE, 232, 208, 100);
            // Raw Volume/Home ownership uses this view cancellation plus its own contact latch.
            f.invoke("cancelForModeShortcut", new Class<?>[0]);
            int expected = f.output.keys.size();
            f.commit();
            f.touch(MotionEvent.ACTION_MOVE, 148, 208, 120);
            f.touch(MotionEvent.ACTION_UP, 148, 208, 150);
            check(f.output.keys.size() == expected, "A shortcut must not resurrect D-pad on MOVE or UP");
            f.touch(MotionEvent.ACTION_DOWN, 208, 208, 200);
            f.commit();
            f.touch(MotionEvent.ACTION_MOVE, 148, 208, 300);
            check(f.output.keys.size() == expected + 1
                    && f.output.keys.get(expected) == KeyEvent.KEYCODE_DPAD_LEFT,
                    "A fresh contact must recover after shortcut cancellation");
            f.touch(MotionEvent.ACTION_UP, 148, 208, 350);
        }
    }

    private static void checkFrameworkCancellation(Context context) {
        try (Fixture f = new Fixture(context, CircularGestureView.Mode.DPAD)) {
            f.touch(MotionEvent.ACTION_DOWN, 208, 208, 0);
            f.commit();
            f.touch(MotionEvent.ACTION_MOVE, 148, 208, 100);
            f.touch(MotionEvent.ACTION_CANCEL, 148, 208, 110);
            f.commit();
            f.touch(MotionEvent.ACTION_MOVE, 268, 208, 120);
            f.touch(MotionEvent.ACTION_UP, 268, 208, 150);
            keys(f, KeyEvent.KEYCODE_DPAD_LEFT);
        }
    }

    private static void checkStaleGuard(Context context) {
        try (Fixture f = new Fixture(context, CircularGestureView.Mode.DPAD)) {
            f.current = false;
            f.touch(MotionEvent.ACTION_DOWN, 208, 208, 0);
            f.commit();
            f.touch(MotionEvent.ACTION_MOVE, 232, 208, 100);
            keys(f);
            f.current = true;
            f.touch(MotionEvent.ACTION_MOVE, 232, 208, 120);
            keys(f, KeyEvent.KEYCODE_DPAD_RIGHT);
            f.current = false;
            f.touch(MotionEvent.ACTION_CANCEL, 232, 208, 130);
            f.touch(MotionEvent.ACTION_UP, 268, 208, 150);
            keys(f, KeyEvent.KEYCODE_DPAD_RIGHT);
        }
    }

    private static void checkCenterConfirmation(Context context, boolean hold) {
        try (Fixture f = new Fixture(context, CircularGestureView.Mode.DPAD)) {
            long duration = hold ? 600 : 50;
            f.touch(MotionEvent.ACTION_DOWN, 208, 208, 400);
            f.touch(MotionEvent.ACTION_UP, 208, 208, 400 + duration);
            keys(f);
            f.touch(MotionEvent.ACTION_DOWN, 208, 208, 1200);
            f.touch(MotionEvent.ACTION_UP, 208, 208, 1200 + duration);
            keys(f, hold ? KeyEvent.KEYCODE_BACK : KeyEvent.KEYCODE_DPAD_CENTER);
        }
    }

    private static void checkCommittedReturnToCenter(Context context, boolean hold) {
        try (Fixture f = new Fixture(context, CircularGestureView.Mode.DPAD)) {
            long duration = hold ? 600 : 50;
            f.touch(MotionEvent.ACTION_DOWN, 208, 208, 400);
            f.touch(MotionEvent.ACTION_UP, 208, 208, 400 + duration);
            keys(f);
            f.touch(MotionEvent.ACTION_DOWN, 208, 208, 1200);
            f.commit();
            f.touch(MotionEvent.ACTION_MOVE, 232, 208, 1220);
            f.touch(MotionEvent.ACTION_MOVE, 208, 208, 1230);
            f.touch(MotionEvent.ACTION_UP, 208, 208, 1200 + duration);
            keys(f, KeyEvent.KEYCODE_DPAD_RIGHT);
            f.touch(MotionEvent.ACTION_DOWN, 208, 208, 2200);
            f.touch(MotionEvent.ACTION_UP, 208, 208, 2200 + duration);
            keys(f, KeyEvent.KEYCODE_DPAD_RIGHT); // Committed navigation cleared the first arm.
        }
    }

    private static void checkOtherMode(Context context) {
        try (Fixture f = new Fixture(context, CircularGestureView.Mode.SCROLL)) {
            f.touch(MotionEvent.ACTION_DOWN, 208, 208, 0);
            f.commit();
            f.touch(MotionEvent.ACTION_MOVE, 208, 268, 100);
            check(f.output.scrolls == 0 && f.output.keys.isEmpty(),
                    "D-pad ownership must not change another mode's center reservation");
            f.touch(MotionEvent.ACTION_CANCEL, 208, 268, 150);
        }
    }

    private static final class Fixture implements AutoCloseable {
        final Output output = new Output();
        final CircularGestureView view;
        final long base;
        long downAt;
        boolean current = true;

        Fixture(Context context, CircularGestureView.Mode mode) {
            CircularGestureView.Listener listener = new CircularGestureView.Listener() {
                public void onNativeTrackpad() { throw new AssertionError("Unexpected Native transition"); }
                public void onStopController() { throw new AssertionError("Unexpected controller stop"); }
                public void onModeChanged(CircularGestureView.Mode value) { throw new AssertionError("Unexpected mode change"); }
                public void onPrivilegeRequired(CircularGestureView.Mode value) { throw new AssertionError("Fake input is ready"); }
            };
            // --no-restart uses a separate class loader; package-private access needs reflection.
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
            invoke("setRawContactCurrent", new Class<?>[] {BooleanSupplier.class}, (BooleanSupplier) () -> current);
            int exact = View.MeasureSpec.makeMeasureSpec(416, View.MeasureSpec.EXACTLY);
            view.measure(exact, exact);
            view.layout(0, 0, 416, 416);
            base = SystemClock.uptimeMillis();
        }
        void commit() { invoke("commitRawDpad", new Class<?>[0]); }
        void invoke(String name, Class<?>[] types, Object... args) {
            try {
                Method method = CircularGestureView.class.getDeclaredMethod(name, types);
                method.setAccessible(true);
                method.invoke(view, args);
            } catch (ReflectiveOperationException failure) { throw reflectionFailure(name, failure); }
        }
        void touch(int action, float x, float y, long offset) {
            if (action == MotionEvent.ACTION_DOWN) downAt = base + offset;
            MotionEvent event = MotionEvent.obtain(downAt, base + offset, action, x, y, 0);
            try { view.onTouchEvent(event); }
            finally { event.recycle(); }
        }
        @Override public void close() { view.releaseResources(); }
    }

    private static final class Output implements CircularGestureView.Input {
        final ArrayList<Integer> keys = new ArrayList<>();
        int scrolls;
        public boolean isReady() { return true; }
        public void sendKey(int keyCode) { keys.add(keyCode); }
        public void setDpadContextPress(boolean start) { check(!start, "Unexpected D-pad context press"); }
        public void swipe(float sx, float sy, float ex, float ey, long duration) { throw new AssertionError("Unexpected swipe"); }
        public void scroll(float amount) { scrolls++; }
    }
    private static AssertionError reflectionFailure(String operation, ReflectiveOperationException failure) {
        Throwable cause = failure instanceof InvocationTargetException
                ? ((InvocationTargetException) failure).getCause() : failure;
        return new AssertionError("D-pad fixture " + operation + " failed: " + cause, cause);
    }
    private static void keys(Fixture f, int... expected) {
        check(f.output.keys.size() == expected.length, "Expected " + expected.length + " keys, got " + f.output.keys);
        for (int i = 0; i < expected.length; i++)
            check(f.output.keys.get(i) == expected[i], "Unexpected key at " + i + ": " + f.output.keys);
    }
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
