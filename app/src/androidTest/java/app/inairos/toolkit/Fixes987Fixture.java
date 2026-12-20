package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.view.Display;
import android.view.MotionEvent;
import android.view.View;
import android.widget.EditText;
import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

/**
 * (1) INAIR's pinned window shows as a green "Now" Top center in the App windows list: the pin record reads
 * Toolkit's own pin lines and INAIR's Top button usage event, the log reader asks for that event, and the list shows
 * and refreshes it; (2) voice search: the mic at a search field's end (the clear once there is text), listening with
 * the words appearing as you speak, stopping, and the mic on real pages. Run by PopupPolishInstrumentation with
 * "-e fixture fixes987"; pictures go to the external files folder, fixes987/.
 */
final class Fixes987Fixture {
    private int checks;
    private final List<DisplayModePanel.WindowTarget> live = new ArrayList<>();
    private final Map<Integer, Integer> known = new HashMap<>();
    private final Set<Integer> pinned = new HashSet<>();

    private Fixes987Fixture() {}

    static String run(Instrumentation instrumentation) throws Exception {
        return new Fixes987Fixture().runAll(instrumentation);
    }

    private String runAll(Instrumentation instrumentation) throws Exception {
        Context context = instrumentation.getTargetContext();
        File folder = new File(context.getExternalFilesDir(null), "fixes987");
        if (!folder.isDirectory() && !folder.mkdirs()) throw new AssertionError("No picture folder");
        pinRecord();
        logReader();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        instrumentation.runOnMainSync(() -> {
            try { pinnedList(context, folder); } catch (Throwable thrown) { failure.set(thrown); }
        });
        rethrow(failure);
        voiceField(instrumentation, context);
        voicePages(instrumentation, context);
        return checks + " checks";
    }

    // ---- the pin record ----------------------------------------------------------------------------------------------
    private static String setup(int display, boolean pinned) {
        return "1795724456.623  2768  1523 I Unity   : onWindowSetup displayId = " + display + ",isSetup = "
                + (pinned ? "True" : "False");
    }

    /** INAIR's Top button usage event as its log writes it (the JSON's quotes escaped inside the "other" string). */
    private static String topButton(String packageName, boolean pinned) {
        return "1795724456.623  2768  1523 I DRServiceApp:     \"other\": \"{\\\"eventName\\\":\\\"toggle_pin_window\\\","
                + "\\\"distance\\\":0.0,\\\"scale\\\":0.0,\\\"isMaximized\\\":false,\\\"isPinned\\\":" + pinned
                + ",\\\"drmMode\\\":\\\"\\\",\\\"orientation\\\":\\\"\\\",\\\"packageName\\\":\\\"" + packageName
                + "\\\",\\\"timestamp\\\":1795724456614}\",";
    }

    private void pinRecord() {
        PinState pins = new PinState();
        check(!pins.heard() && !pins.pinned(69, "example.app"), "987: nothing is pinned before INAIR says so");
        check(pins.accept(setup(69, true)) && pins.heard() && pins.pinned(69, "example.app") && !pins.pinned(70, "example.app"),
                "987: Toolkit's own pin (onWindowSetup) pins that display's window");
        check(pins.accept(topButton("example.reader", true)) && pins.pinned(12, "example.reader") && !pins.pinned(69, "example.app"),
                "987: INAIR's Top button pins that app's window, and the earlier pin is gone (one pinned window)");
        check(pins.accept(topButton("example.reader", false)) && !pins.pinned(12, "example.reader"),
                "987: INAIR's Top button unpin clears it");
        pins.accept(setup(70, true));
        check(pins.accept(topButton("example.files", false)) && !pins.pinned(70, "example.files") && pins.pinned(70, "example.other"),
                "987: the Top button unpinning the app on a display Toolkit pinned clears that window");
        pins.accept(setup(71, true));
        check(pins.accept(setup(71, false)) && !pins.pinned(71, "example.app"), "987: Toolkit's unpin clears it");
        check(!pins.accept(setup(72, false)), "An unpin of a window that isn't pinned changes nothing");
        check(!PinState.relevant("I DRServiceApp:   \"eventID\": \"toggle_pin_window\",")
                        && !PinState.relevant("I DRServiceApp: {\\\"eventName\\\":\\\"resize_window\\\",\\\"isPinned\\\":true}")
                        && PinState.relevant(topButton("example.app", true)),
                "987: only the pin event's line with isPinned is read");
    }

    private void logReader() throws Exception {
        Field events = StartupChooserMonitor.class.getDeclaredField("EVENTS");
        events.setAccessible(true);
        String pattern = (String) events.get(null);
        check(java.util.regex.Pattern.compile(pattern).matcher(topButton("example.app", true)).find()
                        && java.util.regex.Pattern.compile(pattern).matcher(setup(5, true)).find(),
                "987: the helper's log reader asks for INAIR's pin event and Toolkit's pin lines");
    }

    // ---- the App windows list ----------------------------------------------------------------------------------------
    private void pinnedList(Context context, File folder) throws Exception {
        live.add(new DisplayModePanel.WindowTarget(25, 201, "example.reader", "example.reader/.Main", "Reader", 1440, 1080, true, false));
        live.add(new DisplayModePanel.WindowTarget(26, 202, "example.files", "example.files/.Main", "Files", 1440, 1080, true, false));
        live.add(new DisplayModePanel.WindowTarget(27, 203, "example.notes", "example.notes/.Main", "Notes", 1440, 1080, true, false));
        known.put(202, WindowPositionRules.CENTER);
        pinned.add(201);
        DisplayModePanel panel = new DisplayModePanel(context, host(), backend());
        try {
            panel.setNativePointerView(new View(context));
            Display.Mode m90 = Window979Fixture.mode(2, 1920, 1080, 90f);
            Window979Fixture.set(panel, "capabilities", new DisplayModePanel.DisplayCapabilities(42,
                    "XREAL One Pro", m90, new Display.Mode[]{m90}, true, true));
            Window979Fixture.set(panel, "pendingCapabilities", null);
            Window979Fixture.reset(panel, 0);
            @SuppressWarnings("unchecked")
            List<DisplayModePanel.WindowTarget> windows = (List<DisplayModePanel.WindowTarget>) Window979Fixture.field(panel, "windows");
            windows.clear();
            windows.addAll(live);
            invoke(panel, "openTargetPicker", new Class[]{});
            Window979Fixture.set(panel, "pointerActive", true);
            float s = PopupSizing.controls(1920, 1080);
            float left = (1920f - 760f * s) / 2f, top = (1080f - PopupControlLayout.MAX_CARD_HEIGHT * s) / 2f;
            Bitmap first = Window979Fixture.draw(panel, 1920, 1080).copy(Bitmap.Config.ARGB_8888, false);
            check(green(first, panel, left, top, s, 0) > 20 && green(first, panel, left, top, s, 1) == 0
                            && green(first, panel, left, top, s, 2) == 0,
                    "987: the pinned window's position reads green (Now); the others don't");
            save(first, new File(folder, "pinned-1920.png"));
            first.recycle();
            // INAIR pins another window while the list is open: it redraws at once.
            pinned.clear();
            pinned.add(203);
            panel.pinsChanged();
            Bitmap second = Window979Fixture.draw(panel, 1920, 1080).copy(Bitmap.Config.ARGB_8888, false);
            check(green(second, panel, left, top, s, 2) > 20 && green(second, panel, left, top, s, 0) == 0,
                    "987: the open list follows a new pin at once");
            second.recycle();
        } finally {
            panel.destroy();
        }
    }

    /** Green (Now) pixels in a row's position value. */
    private static int green(Bitmap image, DisplayModePanel panel, float left, float top, float s, int row) throws Exception {
        RectF shade = (RectF) invoke(panel, "targetPickerShade", new Class[]{float.class, float.class, float.class, float.class},
                left, 760f * s, top, s);
        RectF item = (RectF) invoke(panel, "targetPickerRow", new Class[]{RectF.class, int.class, float.class}, shade, row, s);
        RectF pos = (RectF) invoke(panel, "listPositionRect", new Class[]{RectF.class, float.class}, item, s);
        float ox = left - 2f * s, oy = top - 2f * s;
        int count = 0;
        for (int y = Math.round(pos.top - oy); y < Math.round(pos.bottom - oy); y++) {
            for (int x = Math.round(pos.left - ox); x < Math.round(pos.right - ox) - Math.round(30f * s); x++) {
                if (x < 0 || y < 0 || x >= image.getWidth() || y >= image.getHeight()) continue;
                int c = image.getPixel(x, y);
                int r = Color.red(c), g = Color.green(c), b = Color.blue(c);
                if (g > 150 && g - r > 60 && g - b > 30) count++;
            }
        }
        return count;
    }

    // ---- voice search on a field -------------------------------------------------------------------------------------
    private static final class FakeEngine implements VoiceSearch.Engine {
        boolean available = true, started, stopped, cancelled;
        VoiceSearch.Callback callback;
        public boolean available(Context context) { return available; }
        public void start(Context context, VoiceSearch.Callback callback) { started = true; this.callback = callback; }
        public void stop() { stopped = true; }
        public void cancel() { cancelled = true; }
    }

    private void voiceField(Instrumentation instrumentation, Context context) throws Exception {
        java.util.function.Supplier<VoiceSearch.Engine> engines = VoiceSearch.engines;
        java.util.function.Predicate<Context> permission = VoiceSearch.permission;
        FakeEngine engine = new FakeEngine();
        VoiceSearch.engines = () -> engine;
        VoiceSearch.permission = c -> true;
        try {
            EditText[] holder = new EditText[1];
            VoiceSearch[] voice = new VoiceSearch[1];
            instrumentation.runOnMainSync(() -> {
                EditText field = new EditText(context);
                field.setLayoutParams(new android.view.ViewGroup.LayoutParams(600, 120));
                field.setHint("Search apps");
                voice[0] = VoiceSearch.attach(field, true);
                field.measure(View.MeasureSpec.makeMeasureSpec(600, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(120, View.MeasureSpec.EXACTLY));
                field.layout(0, 0, 600, 120);
                holder[0] = field;
            });
            EditText field = holder[0];
            AtomicReference<String> problem = new AtomicReference<>();
            instrumentation.runOnMainSync(() -> {
                Drawable end = field.getCompoundDrawablesRelative()[2];
                if (voice[0].mode() != VoiceSearch.MIC || !(end instanceof VoiceSearch.Icon)) problem.set("an empty field shows the mic");
                else if (voice[0] != VoiceSearch.attach(field, true)) problem.set("attaching twice keeps one");
                else {
                    field.setText("chrome");
                    if (voice[0].mode() != VoiceSearch.CLEAR) problem.set("typed text turns the mic into the clear");
                    else {
                        tap(field, 590f);
                        if (field.length() != 0) problem.set("tapping the clear empties the field");
                        else if (voice[0].mode() != VoiceSearch.MIC) problem.set("the mic is back once the field is empty");
                    }
                }
                if (problem.get() == null) {
                    tap(field, 300f);
                    if (engine.started || voice[0].listening()) problem.set("a tap on the text doesn't start listening");
                }
                if (problem.get() == null) {
                    tap(field, 590f);
                    if (!engine.started || !voice[0].listening()) problem.set("tapping the mic starts listening");
                    else if (!VoiceSearch.LISTENING_HINT.equals(String.valueOf(field.getHint()))) problem.set("the field says Listening...");
                    else if (voice[0].mode() != VoiceSearch.MIC) problem.set("the mic stays while listening");
                }
            });
            check(problem.get() == null, "987: " + problem.get());
            engine.callback.partial("open sett");
            instrumentation.waitForIdleSync();
            instrumentation.runOnMainSync(() -> {
                if (!"open sett".contentEquals(field.getText())) problem.set("the words appear while you speak (" + field.getText() + ")");
                else if (!voice[0].listening() || voice[0].mode() != VoiceSearch.MIC) problem.set("it keeps listening with words in the field");
                else {
                    tap(field, 590f);
                    if (!engine.stopped) problem.set("tapping the mic again stops listening");
                }
            });
            check(problem.get() == null, "987: " + problem.get());
            engine.callback.done("open settings");
            instrumentation.waitForIdleSync();
            instrumentation.runOnMainSync(() -> {
                if (!"open settings".contentEquals(field.getText())) problem.set("the final words land in the field");
                else if (voice[0].listening()) problem.set("listening ends with the result");
                else if (!"Search apps".equals(String.valueOf(field.getHint()))) problem.set("the hint comes back");
                else if (voice[0].mode() != VoiceSearch.CLEAR) problem.set("with the words in the field the clear shows");
                else {
                    field.setText("");
                    engine.started = false;
                    tap(field, 590f);
                }
            });
            check(problem.get() == null, "987: " + problem.get());
            engine.callback.failed(true);
            instrumentation.waitForIdleSync();
            instrumentation.runOnMainSync(() -> {
                if (voice[0].listening()) problem.set("nothing heard ends listening");
                else if (!VoiceSearch.MISSED_HINT.equals(String.valueOf(field.getHint()))) problem.set("it says it didn't catch that");
                else if (field.length() != 0) problem.set("nothing heard leaves the field empty");
                else {
                    tap(field, 590f);
                    voice[0].cancel();
                    if (voice[0].listening() || !engine.cancelled) problem.set("leaving the page cancels listening");
                }
            });
            check(problem.get() == null, "987: " + problem.get());
            // A late result after a cancel is ignored.
            String before = field.getText().toString();
            engine.callback.done("too late");
            instrumentation.waitForIdleSync();
            check(before.contentEquals(field.getText()), "987: a result after a cancel is ignored");

            // No recognizer: no mic, only the clear; clear off (the main page has its own): nothing with text.
            FakeEngine none = new FakeEngine();
            none.available = false;
            VoiceSearch.engines = () -> none;
            instrumentation.runOnMainSync(() -> {
                EditText plain = new EditText(context);
                plain.setLayoutParams(new android.view.ViewGroup.LayoutParams(600, 120));
                VoiceSearch quiet = VoiceSearch.attach(plain, true);
                if (quiet.mode() != VoiceSearch.NONE || plain.getCompoundDrawablesRelative()[2] != null)
                    problem.set("without a recognizer an empty field shows nothing");
                plain.setText("x");
                if (problem.get() == null && quiet.mode() != VoiceSearch.CLEAR) problem.set("without a recognizer the clear still shows");
                VoiceSearch.engines = () -> engine;
                EditText main = new EditText(context);
                main.setLayoutParams(new android.view.ViewGroup.LayoutParams(600, 120));
                VoiceSearch own = VoiceSearch.attach(main, false);
                main.setText("x");
                if (problem.get() == null && (own.mode() != VoiceSearch.NONE || main.getCompoundDrawablesRelative()[2] != null))
                    problem.set("a field with its own clear shows no mic once it has text");
            });
            check(problem.get() == null, "987: " + problem.get());
        } finally {
            VoiceSearch.engines = engines;
            VoiceSearch.permission = permission;
        }
    }

    private static void tap(View view, float x) {
        long now = android.os.SystemClock.uptimeMillis();
        MotionEvent down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, 60f, 0);
        MotionEvent up = MotionEvent.obtain(now, now + 60, MotionEvent.ACTION_UP, x, 60f, 0);
        view.dispatchTouchEvent(down);
        view.dispatchTouchEvent(up);
        down.recycle();
        up.recycle();
    }

    // ---- voice search on real pages ----------------------------------------------------------------------------------
    private void voicePages(Instrumentation instrumentation, Context context) throws Exception {
        java.util.function.Supplier<VoiceSearch.Engine> engines = VoiceSearch.engines;
        VoiceSearch.engines = FakeEngine::new;
        try {
            for (Object[] page : new Object[][]{{AllSettingsActivity.class, "all-settings-search"},
                    {AppDrawerActivity.class, "app-drawer-search"}}) {
                Intent intent = new Intent(context, (Class<?>) page[0]).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                Activity activity = instrumentation.startActivitySync(intent);
                try {
                    instrumentation.waitForIdleSync();
                    AtomicReference<String> problem = new AtomicReference<>();
                    instrumentation.runOnMainSync(() -> {
                        View found = activity.getWindow().getDecorView().findViewWithTag(page[1]);
                        if (!(found instanceof EditText field)) { problem.set("no search field " + page[1]); return; }
                        if (VoiceSearch.of(field) == null) problem.set(page[1] + " has voice search");
                        else if (!(field.getCompoundDrawablesRelative()[2] instanceof VoiceSearch.Icon))
                            problem.set(page[1] + " shows the mic at its end");
                        else if (field.getCompoundDrawablesRelative()[0] == null && page[1].equals("all-settings-search"))
                            problem.set(page[1] + " keeps its magnifier");
                    });
                    check(problem.get() == null, "987: " + problem.get());
                    android.os.SystemClock.sleep(1500L);  // the page fills in its list after opening
                    instrumentation.waitForIdleSync();
                    Bitmap shot = instrumentation.getUiAutomation().takeScreenshot();
                    if (shot != null) {
                        File folder = new File(context.getExternalFilesDir(null), "fixes987");
                        save(shot, new File(folder, "search-" + page[1] + ".png"));
                        shot.recycle();
                    }
                } finally {
                    instrumentation.runOnMainSync(activity::finish);
                    instrumentation.waitForIdleSync();
                }
            }
        } finally {
            VoiceSearch.engines = engines;
        }
    }

    // ---- helpers -----------------------------------------------------------------------------------------------------
    private static void save(Bitmap image, File file) throws Exception {
        try (java.io.FileOutputStream out = new java.io.FileOutputStream(file)) {
            if (!image.compress(Bitmap.CompressFormat.PNG, 100, out)) throw new AssertionError("PNG " + file);
        }
    }

    private static Object invoke(Object target, String name, Class<?>[] types, Object... args) throws Exception {
        Method method = DisplayModePanel.class.getDeclaredMethod(name, types);
        method.setAccessible(true);
        return method.invoke(target, args);
    }

    private static void rethrow(AtomicReference<Throwable> failure) {
        if (failure.get() instanceof AssertionError) throw (AssertionError) failure.get();
        if (failure.get() != null) throw new AssertionError(failure.get());
    }

    private void check(boolean ok, String what) {
        checks++;
        if (!ok) throw new AssertionError(what);
    }

    private DisplayModePanel.Host host() {
        return new DisplayModePanel.Host() {
            public int[] getTargetDisplayInfo() { return new int[]{25, 1920, 1080}; }
            public DisplayModePanel.DisplayCapabilities getDisplayCapabilities() { throw new AssertionError("Native read"); }
            public List<DisplayModePanel.WindowTarget> getAppWindows() { return new ArrayList<>(live); }
            public int getPreferredWindowLayout(DisplayModePanel.WindowTarget target) { return -1; }
            public boolean applyWindowLayout(DisplayModePanel.WindowTarget target, int layout) { return true; }
            public boolean relaunchWindow(DisplayModePanel.WindowTarget target) { return true; }
            public boolean closeWindow(DisplayModePanel.WindowTarget target) { return true; }
            public boolean moveWindow(DisplayModePanel.WindowTarget target, int rule) { return true; }
            public int lastKnownPosition(DisplayModePanel.WindowTarget target) {
                Integer rule = known.get(target.taskId);
                return rule == null ? WindowPositionRules.DEFAULT : rule;
            }
            public boolean pinnedNow(DisplayModePanel.WindowTarget target) { return pinned.contains(target.taskId); }
            public boolean isDpadNavigationEnabled() { return false; }
            public void onDpadNavigationRequested(boolean enabled) {}
            public void onDismissRequested(DisplayModePanel.DismissReason reason) {}
            public void onHaptic(int type) {}
            public void onDpadSelectArmed() {}
            public void onResultReady(String title, String detail) {}
        };
    }

    private static DisplayModePanel.ModeBackend backend() {
        return new DisplayModePanel.ModeBackend() {
            public DisplayModePanel.ModeState read() { throw new AssertionError("Native read"); }
            public void prepare(boolean reconnect) { throw new AssertionError("Native prepare"); }
            public boolean write(DisplayModePanel.ModeState state) { throw new AssertionError("Native write"); }
            public void transition(boolean reconnect) { throw new AssertionError("Display transition"); }
        };
    }
}
