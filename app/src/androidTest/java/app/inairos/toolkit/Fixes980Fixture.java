package app.inairos.toolkit;

import android.app.Instrumentation;
import android.app.UiAutomation;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Point;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.Display;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Four offline regression checks.
 * <ul>
 *   <li>Root retry: libsu's stuck "start on its way" flags are cleared (the real libsu class, by reflection).</li>
 *   <li>Window Controls kept open while the cursor drifts onto another app: PopupFocusGrace's rules.</li>
 *   <li>The window list: card fits its rows, its X closes it, a tap outside it closes only it, the D-pad row and the
 *       popup's X stay live, tabs under it don't light up, smaller icons, the page dimmed, a navy card.</li>
 *   <li>Catch and re-send: Flutter detection, the re-sent click's fields, and a full run with overlay windows: a
 *       simulated INAIR click (touch-style, tool type mouse, no button) lands on the catching window, and the window
 *       under it gets one normal left click (mouse source, primary button) at the same spot instead.</li>
 * </ul>
 * Run by PopupPolishInstrumentation with "-e fixture fixes980" (needs the app's overlay permission for the last part;
 * the check script grants it). Pictures go to the app's external files folder, fixes980/.
 */
final class Fixes980Fixture {
    private int checks;

    private Fixes980Fixture() {}

    static String run(Instrumentation instrumentation) throws Exception {
        return new Fixes980Fixture().runAll(instrumentation);
    }

    private String runAll(Instrumentation instrumentation) throws Exception {
        Context context = instrumentation.getTargetContext();
        File folder = new File(context.getExternalFilesDir(null), "fixes980");
        if (!folder.isDirectory() && !folder.mkdirs()) throw new AssertionError("No picture folder");
        root(instrumentation);
        grace();
        int saved = picker(context, folder);
        flutter(context);
        clickEvents();
        catcher(instrumentation);
        return checks + " checks, " + saved + " pictures";
    }

    // ---- root -------------------------------------------------------------------------------------------------------
    private void root(Instrumentation instrumentation) throws Exception {
        AtomicReference<Throwable> failure = new AtomicReference<>();
        instrumentation.runOnMainSync(() -> {
            try {
                Class<?> type = Class.forName("com.topjohnwu.superuser.internal.RootServiceManager");
                Object manager = type.getMethod("getInstance").invoke(null);
                Field flags = type.getDeclaredField("flags");
                flags.setAccessible(true);
                int saved = flags.getInt(manager);
                try {
                    flags.setInt(manager, (saved & ~3) | 2);
                    check(PrivilegeBridge.forgetStuckRootStart(), "A stuck daemon start (DAEMON_EN_ROUTE) is cleared");
                    check((flags.getInt(manager) & 3) == 0, "Both start flags are clear afterwards");
                    check(!PrivilegeBridge.forgetStuckRootStart(), "Nothing to clear the second time");
                    flags.setInt(manager, (saved & ~3) | 1);
                    check(PrivilegeBridge.forgetStuckRootStart() && (flags.getInt(manager) & 3) == 0,
                            "A stuck remote start (REMOTE_EN_ROUTE) is cleared too");
                    flags.setInt(manager, (saved & ~3) | 4 | 2);
                    PrivilegeBridge.forgetStuckRootStart();
                    check((flags.getInt(manager) & 4) == 4, "Other libsu flags are kept (receiver registered)");
                } finally {
                    flags.setInt(manager, saved & ~3);
                }
            } catch (Throwable e) { failure.set(e); }
        });
        if (failure.get() != null) throw new AssertionError("Root flag check: " + failure.get(), failure.get());
    }

    // ---- popup grace ------------------------------------------------------------------------------------------------
    private void grace() {
        PopupFocusGrace grace = new PopupFocusGrace();
        check(!grace.active(), "No grace before focus moves");
        grace.touch();
        check(!grace.touched(), "A touch before any grace doesn't count");
        check(grace.keep(1000L) && grace.active(), "Focus moved by pointing: the popup stays open");
        check(grace.keep(1000L + PopupFocusGrace.GRACE_MS), "Still open at " + PopupFocusGrace.GRACE_MS + " ms");
        check(!grace.keep(1000L + PopupFocusGrace.GRACE_MS + 1), "Closes after " + PopupFocusGrace.GRACE_MS + " ms");
        grace.reset();
        check(!grace.active() && grace.keep(5000L), "Focus came back and left again: a new grace");
        grace.touch();
        check(grace.touched() && !grace.keep(5001L), "A Pod touch while another app has focus closes it");
        grace.reset();
        check(!grace.touched() && !grace.active(), "Reset clears the touch");
        check(PopupFocusGrace.GRACE_MS == 8000L, "Grace is 8 s");
    }

    // ---- window list ------------------------------------------------------------------------------------------------
    private int dismissals, dpadRequests;

    private int picker(Context context, File folder) throws Exception {
        DisplayModePanel panel = new DisplayModePanel(context, new DisplayModePanel.Host() {
            public int[] getTargetDisplayInfo() { return new int[]{25, 1920, 1080}; }
            public DisplayModePanel.DisplayCapabilities getDisplayCapabilities() { throw new AssertionError("Native read"); }
            public List<DisplayModePanel.WindowTarget> getAppWindows() { return List.of(); }
            public int getPreferredWindowLayout(DisplayModePanel.WindowTarget target) { return 0; }
            public boolean applyWindowLayout(DisplayModePanel.WindowTarget target, int layout) {
                throw new AssertionError("Apply layout");
            }
            public boolean relaunchWindow(DisplayModePanel.WindowTarget target) { throw new AssertionError("Relaunch"); }
            public boolean isDpadNavigationEnabled() { return false; }
            public void onDpadNavigationRequested(boolean enabled) { dpadRequests++; }
            public void onDismissRequested(DisplayModePanel.DismissReason reason) { dismissals++; }
            public void onHaptic(int type) {}
            public void onDpadSelectArmed() {}
            public void onResultReady(String title, String detail) { throw new AssertionError("Apply result"); }
        }, new DisplayModePanel.ModeBackend() {
            public DisplayModePanel.ModeState read() { throw new AssertionError("Native read"); }
            public void prepare(boolean reconnect) { throw new AssertionError("Native prepare"); }
            public boolean write(DisplayModePanel.ModeState state) { throw new AssertionError("Native write"); }
            public void transition(boolean reconnect) { throw new AssertionError("Display transition"); }
        });
        int saved = 0;
        try {
            panel.setNativePointerView(new View(context));
            Display.Mode m90 = Window979Fixture.mode(2, 1920, 1080, 90f);
            Window979Fixture.set(panel, "capabilities", new DisplayModePanel.DisplayCapabilities(42, "XREAL One Pro",
                    m90, new Display.Mode[]{m90}, true, true));
            Window979Fixture.set(panel, "pendingCapabilities", null);
            @SuppressWarnings("unchecked")
            List<DisplayModePanel.WindowTarget> windows =
                    (List<DisplayModePanel.WindowTarget>) Window979Fixture.field(panel, "windows");
            windows.clear();
            windows.add(new DisplayModePanel.WindowTarget(25, 201, "com.android.settings",
                    "com.android.settings/.Settings", "Settings", 1920, 1080, true, false));
            windows.add(new DisplayModePanel.WindowTarget(26, 202, BuildConfig.APPLICATION_ID,
                    BuildConfig.APPLICATION_ID + "/.MainActivity", "INAIR OS Toolkit", 1440, 1080, true, false));
            windows.add(new DisplayModePanel.WindowTarget(27, 203, "com.android.documentsui",
                    "com.android.documentsui/.files.FilesActivity", "Files", 1080, 1440, true, false));
            windows.add(new DisplayModePanel.WindowTarget(28, 204, "com.android.deskclock",
                    "com.android.deskclock/.DeskClock", "Clock", 1440, 1080, true, false));
            float s = PopupSizing.controls(1920, 1080);
            float left = (1920f - 760f * s) / 2f, top = (1080f - PopupControlLayout.MAX_CARD_HEIGHT * s) / 2f;
            Method shadeOf = DisplayModePanel.class.getDeclaredMethod("targetPickerShade", float.class, float.class,
                    float.class, float.class);
            shadeOf.setAccessible(true);
            Method rowOf = DisplayModePanel.class.getDeclaredMethod("targetPickerRow", RectF.class, int.class,
                    float.class);
            rowOf.setAccessible(true);
            Method xOf = DisplayModePanel.class.getDeclaredMethod("targetPickerCloseX", RectF.class, float.class);
            xOf.setAccessible(true);
            Method allOf = DisplayModePanel.class.getDeclaredMethod("targetPickerCloseAll", RectF.class, float.class);
            allOf.setAccessible(true);

            // The page under the list, for the dimming check: the Window tab without the list.
            Window979Fixture.reset(panel, 0);
            Bitmap plain = Window979Fixture.draw(panel, 1920, 1080).copy(Bitmap.Config.ARGB_8888, false);
            open(panel);
            RectF shade = (RectF) shadeOf.invoke(panel, left, 760f * s, top, s);
            RectF lastRow = (RectF) rowOf.invoke(panel, shade, 3, s);
            RectF all = (RectF) allOf.invoke(panel, shade, s);
            check(shade.bottom < top + (PopupControlLayout.WINDOW_CARD_HEIGHT - 40f) * s,
                    "The list card fits its rows (bottom " + (shade.bottom - top) / s + " of "
                            + (PopupControlLayout.WINDOW_CARD_HEIGHT - 32f) + ")");
            check(all.top >= lastRow.bottom + 10f * s && Math.abs(shade.bottom - all.bottom - 18f * s) < 1f,
                    "Close all sits just under the last row, 18 units above the card's bottom");
            Bitmap open = Window979Fixture.draw(panel, 1920, 1080).copy(Bitmap.Config.ARGB_8888, false);
            try {
                // Below the list card (the footer's Done button area): dimmed, darker than without the list.
                float pad = 2f * s;
                int fx = Math.round(pad + 560f * s), fy = Math.round(pad + (PopupControlLayout.WINDOW_FOOTER_TOP + 28f
                        - PopupControlLayout.WINDOW_SHIFT_WORDS) * s);  // the footer sits higher under the bar
                int before = Window979Fixture.area(plain, fx, fy), after = Window979Fixture.area(open, fx, fy);
                check(after + 15 < before, "The page under the list is dimmed (" + before + " -> " + after + ")");
                // A blank spot in the list card (right of the title): navy, not gray.
                int[] sheet = Window979Fixture.rgb(open, Math.round(pad + 420f * s),
                        Math.round(pad + (PopupControlLayout.DPAD_BOTTOM + 9f + 42f) * s));
                check(sheet[2] >= sheet[0] + 12, "The list card is navy (" + sheet[0] + "," + sheet[1] + "," + sheet[2] + ")");
            } finally {
                plain.recycle();
                open.recycle();
            }
            Window979Fixture.save(panel, new File(folder, "picker.png"), 1920, 1080);
            saved++;

            RectF xBox = (RectF) xOf.invoke(panel, shade, s);
            check(xBox.right <= shade.right && xBox.top >= shade.top && xBox.width() >= 48f * s - .5f,
                    "The list's X sits in its top right corner with a 48-unit tap area");
            panel.handlePointer(xBox.centerX(), xBox.centerY(), false);
            check(Window979Fixture.boolField(panel, "pointerHoverPickerX"), "Pointing at the list's X lights it");
            Window979Fixture.save(panel, new File(folder, "picker-x-hover.png"), 1920, 1080);
            saved++;
            int dismissed = dismissals;
            panel.handlePointer(xBox.centerX(), xBox.centerY(), true);
            check(!Window979Fixture.boolField(panel, "targetPickerOpen") && dismissals == dismissed,
                    "The list's X closes the list, not the popup");

            open(panel);
            panel.handlePointer(left + 380f * s, top + (PopupControlLayout.WINDOW_FOOTER_TOP + 28f) * s, true);
            check(!Window979Fixture.boolField(panel, "targetPickerOpen") && dismissals == dismissed,
                    "A tap on the dimmed page closes the list (not the popup, not the footer's buttons)");

            open(panel);
            panel.handlePointer(left + 400f * s, top + PopupControlLayout.STATUS_CENTER * s, true);
            check(!Window979Fixture.boolField(panel, "targetPickerOpen") && dismissals == dismissed,
                    "A tap on the title band closes the list");

            open(panel);
            int dpad = dpadRequests;
            panel.handlePointer(left + 380f * s, top + (PopupControlLayout.DPAD_TOP + PopupControlLayout.DPAD_BOTTOM) / 2f * s,
                    true);
            check(dpadRequests == dpad + 1 && Window979Fixture.boolField(panel, "targetPickerOpen"),
                    "The D-pad row stays live over the list (the list stays open)");

            open(panel);
            panel.handlePointer(left + 380f * s, top + (PopupControlLayout.TABS_TOP + PopupControlLayout.TABS_BOTTOM) / 2f * s,
                    false);
            check(Window979Fixture.intField(panel, "pointerHoverTab") == -1, "Tabs under the list don't light up");

            open(panel);
            RectF row2 = (RectF) rowOf.invoke(panel, shade, 2, s);
            panel.handlePointer(row2.left + 120f * s, row2.centerY(), true);
            check(!Window979Fixture.boolField(panel, "targetPickerOpen")
                    && Window979Fixture.intField(panel, "selectedWindowIndex") == 2, "A row still picks its window");

            open(panel);
            panel.handlePointer(left + 760f * s - 53f * s,
                    top + (PopupControlLayout.CLOSE_TOP + PopupControlLayout.CLOSE_BOTTOM) / 2f * s, true);
            check(dismissals == dismissed + 1, "The popup's X still closes the popup");
            check(DisplayModePanel.WINDOW_ICON_SIZE == 32f, "Window icons are 32 units (were 40)");
        } finally {
            panel.destroy();
        }
        return saved;
    }

    private static void open(DisplayModePanel panel) throws Exception {
        Window979Fixture.reset(panel, 0);
        Window979Fixture.set(panel, "targetPickerOpen", true);
        Window979Fixture.set(panel, "pointerActive", true);
        Window979Fixture.set(panel, "pointerHoverPickerX", false);
    }

    // ---- Flutter detection and the re-sent click ---------------------------------------------------------------------
    private void flutter(Context context) {
        check(FlutterApps.shipsFlutter(List.of("classes.dex", "lib/arm64-v8a/libapp.so", "lib/arm64-v8a/libflutter.so")),
                "An APK with lib/<abi>/libflutter.so is a Flutter app");
        check(!FlutterApps.shipsFlutter(List.of("lib/arm64-v8a/libapp.so", "assets/lib/x/libflutter.so")),
                "Only Flutter's engine under lib/ counts");
        check(!FlutterApps.isFlutter(context, BuildConfig.APPLICATION_ID), "Toolkit isn't a Flutter app");
        check(!FlutterApps.isFlutter(context, "com.android.settings"), "Android Settings isn't a Flutter app");
        check(!FlutterApps.isFlutter(context, "no.such.package") && !FlutterApps.isFlutter(context, null),
                "An unknown app isn't treated as Flutter");
    }

    private void clickEvents() {
        MotionEvent down = TrackpadClickCatcher.mouseEvent(MotionEvent.ACTION_DOWN, 10, 10, 300, 400,
                MotionEvent.BUTTON_PRIMARY, 0);
        MotionEvent press = TrackpadClickCatcher.mouseEvent(MotionEvent.ACTION_BUTTON_PRESS, 10, 10, 300, 400,
                MotionEvent.BUTTON_PRIMARY, MotionEvent.BUTTON_PRIMARY);
        MotionEvent up = TrackpadClickCatcher.mouseEvent(MotionEvent.ACTION_UP, 10, 50, 300, 400, 0, 0);
        try {
            check(down.getSource() == InputDevice.SOURCE_MOUSE && down.getToolType(0) == MotionEvent.TOOL_TYPE_MOUSE
                    && down.getButtonState() == MotionEvent.BUTTON_PRIMARY, "The re-sent DOWN is a mouse press of the"
                    + " primary button");
            check(press.getActionButton() == MotionEvent.BUTTON_PRIMARY, "BUTTON_PRESS names the primary button");
            check(up.getButtonState() == 0 && up.getX() == 300f && up.getY() == 400f, "UP releases at the same spot");
        } finally {
            down.recycle();
            press.recycle();
            up.recycle();
        }
    }

    // ---- catch and re-send, end to end ------------------------------------------------------------------------------
    private void catcher(Instrumentation instrumentation) throws Exception {
        Context context = instrumentation.getTargetContext();
        check(Settings.canDrawOverlays(context), "The check needs the app's overlay permission (granted by the script)");
        UiAutomation automation = instrumentation.getUiAutomation();
        Handler main = new Handler(Looper.getMainLooper());
        List<String> received = Collections.synchronizedList(new ArrayList<>());
        AtomicReference<View> recorder = new AtomicReference<>();
        AtomicReference<WindowManager> windows = new AtomicReference<>();
        Display screen = context.getSystemService(android.hardware.display.DisplayManager.class)
                .getDisplay(Display.DEFAULT_DISPLAY);
        Point size = new Point();
        screen.getRealSize(size);
        instrumentation.runOnMainSync(() -> {
            Context wc = context.createDisplayContext(screen)
                    .createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null);
            WindowManager manager = wc.getSystemService(WindowManager.class);
            View view = new View(wc) {
                @Override public boolean onTouchEvent(MotionEvent e) { received.add(describe(e)); return true; }
                @Override public boolean onGenericMotionEvent(MotionEvent e) {
                    if (e.getActionMasked() == MotionEvent.ACTION_BUTTON_PRESS
                            || e.getActionMasked() == MotionEvent.ACTION_BUTTON_RELEASE) received.add(describe(e));
                    return true;
                }
            };
            view.setBackgroundColor(0x02000000);
            WindowManager.LayoutParams params = new WindowManager.LayoutParams(size.x, size.y,
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                            | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS, PixelFormat.TRANSLUCENT);
            params.gravity = Gravity.TOP | Gravity.START;
            params.setTitle("Toolkit 980 check: app under the catcher");
            manager.addView(view, params);
            recorder.set(view);
            windows.set(manager);
        });
        SystemClock.sleep(700);
        try {
            AtomicBoolean flutter = new AtomicBoolean(true);
            TrackpadClickCatcher catcher = new TrackpadClickCatcher(context, main, new TrackpadClickCatcher.Host() {
                @Override public boolean enabled() { return true; }
                @Override public int[] target() { return new int[]{Display.DEFAULT_DISPLAY, size.x, size.y}; }
                @Override public String packageOn(int display) { return "test.flutter.app"; }
                @Override public boolean inject(MotionEvent event, int display) {
                    try { return automation.injectInputEvent(event, false); } finally { event.recycle(); }
                }
                @Override public boolean isFlutter(Context c, String packageName) { return flutter.get(); }
                @Override public int windowType() { return WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY; }
            });
            // Not Flutter, or not the left button: the click goes as it always did.
            AtomicBoolean took = new AtomicBoolean();
            flutter.set(false);
            instrumentation.runOnMainSync(() -> took.set(catcher.take(1, () -> {})));
            check(!took.get(), "A tap over a non-Flutter app isn't caught");
            flutter.set(true);
            instrumentation.runOnMainSync(() -> took.set(catcher.take(2, () -> {})));
            check(!took.get(), "A right click isn't caught");

            // Full run: the "INAIR" click (touch-style, tool type mouse, no button) must land on the catcher.
            AtomicBoolean sent = new AtomicBoolean();
            float x = size.x * .4f, y = size.y * .45f;
            Runnable inairClick = () -> new Thread(() -> {
                long down = SystemClock.uptimeMillis();
                automation.injectInputEvent(touchStyle(MotionEvent.ACTION_DOWN, down, down, x, y), false);
                SystemClock.sleep(64);
                automation.injectInputEvent(touchStyle(MotionEvent.ACTION_UP, down, SystemClock.uptimeMillis(), x, y),
                        false);
            }).start();
            instrumentation.runOnMainSync(() -> took.set(catcher.take(1, () -> { sent.set(true); inairClick.run(); })));
            check(took.get(), "A tap over a Flutter app is caught");
            long deadline = SystemClock.uptimeMillis() + 3000;
            while (SystemClock.uptimeMillis() < deadline && !(sent.get() && containsUp(received) && !busy(instrumentation, catcher)))
                SystemClock.sleep(50);
            check(sent.get(), "The click went out once the catching window was ready");
            check(!busy(instrumentation, catcher), "The catching window is gone afterwards");
            String joined = String.join(" | ", received);
            check(!joined.contains("src=4098"), "INAIR's touch-style click never reached the app window: " + joined);
            check(joined.contains("DOWN src=8194 tool=3 buttons=1"), "The app window got a mouse DOWN with the primary"
                    + " button: " + joined);
            check(joined.contains("UP src=8194 tool=3 buttons=0"), "…and the matching UP: " + joined);
            String first = received.isEmpty() ? "" : received.get(0);
            check(first.contains(" at " + Math.round(x) + "," + Math.round(y)), "At the same spot (" + Math.round(x)
                    + "," + Math.round(y) + "): " + first);

            // No click arrives (it went to another window): the catcher removes its window and sends nothing.
            received.clear();
            AtomicBoolean quietSent = new AtomicBoolean();
            instrumentation.runOnMainSync(() -> took.set(catcher.take(1, () -> quietSent.set(true))));
            check(took.get(), "Caught again");
            SystemClock.sleep(TrackpadClickCatcher.READY_TIMEOUT_MS + TrackpadClickCatcher.CATCH_TIMEOUT_MS + 400);
            check(quietSent.get() && !busy(instrumentation, catcher) && received.isEmpty(),
                    "No click arrived: window removed, nothing sent (" + received + ")");
            instrumentation.runOnMainSync(catcher::cancel);
        } finally {
            instrumentation.runOnMainSync(() -> {
                try { windows.get().removeViewImmediate(recorder.get()); } catch (RuntimeException ignored) {}
            });
        }
    }

    private static boolean busy(Instrumentation instrumentation, TrackpadClickCatcher catcher) {
        AtomicBoolean busy = new AtomicBoolean();
        instrumentation.runOnMainSync(() -> busy.set(catcher.busy()));
        return busy.get();
    }

    private static boolean containsUp(List<String> received) {
        synchronized (received) {
            for (String line : received) if (line.startsWith("UP ")) return true;
        }
        return false;
    }

    /** INAIR's left click as Flutter gets it: touchscreen source, tool type mouse, no button pressed. */
    private static MotionEvent touchStyle(int action, long downTime, long eventTime, float x, float y) {
        MotionEvent.PointerProperties properties = new MotionEvent.PointerProperties();
        properties.id = 0;
        properties.toolType = MotionEvent.TOOL_TYPE_MOUSE;
        MotionEvent.PointerCoords coords = new MotionEvent.PointerCoords();
        coords.x = x;
        coords.y = y;
        coords.pressure = 1f;
        coords.size = 1f;
        return MotionEvent.obtain(downTime, eventTime, action, 1, new MotionEvent.PointerProperties[]{properties},
                new MotionEvent.PointerCoords[]{coords}, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0);
    }

    private static String describe(MotionEvent e) {
        String action;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: action = "DOWN"; break;
            case MotionEvent.ACTION_UP: action = "UP"; break;
            case MotionEvent.ACTION_BUTTON_PRESS: action = "PRESS"; break;
            case MotionEvent.ACTION_BUTTON_RELEASE: action = "RELEASE"; break;
            default: action = "A" + e.getActionMasked();
        }
        return action + " src=" + e.getSource() + " tool=" + e.getToolType(0) + " buttons=" + e.getButtonState()
                + " at " + Math.round(e.getRawX()) + "," + Math.round(e.getRawY());
    }

    private void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
        checks++;
    }
}
