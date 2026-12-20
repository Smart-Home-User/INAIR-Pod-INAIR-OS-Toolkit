package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.Display;
import android.view.View;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Window Controls' Target window bar: the window's own controls in the bar (AI 3D, shape, position, close), "App
 * windows ›" above it, the bar never lit, the X closing with one tap, the shorter card, INAIR Space's PC-stream menu
 * (Portrait and Landscape dimmed, Ultrawide) and the shape names; then every D-pad stop on the Display, Window and
 * Hidden tabs lights up where its control is, and nowhere else. Run by PopupPolishInstrumentation with
 * "-e fixture fixes993"; pictures go to the external files folder, fixes993/.
 */
final class Fixes993Fixture {
    private final List<DisplayModePanel.WindowTarget> live = Collections.synchronizedList(new ArrayList<>());
    private final Map<Integer, Integer> known = new ConcurrentHashMap<>();
    private final Map<String, Integer> ai3d = new ConcurrentHashMap<>();
    private final AtomicInteger closes = new AtomicInteger(), cancels = new AtomicInteger(), previews = new AtomicInteger();
    private volatile int threeD = 1;
    private int checks, pictures;
    private File folder;

    private Fixes993Fixture() {}

    static String run(Instrumentation instrumentation) throws Exception {
        return new Fixes993Fixture().runAll(instrumentation);
    }

    private interface Step { void run() throws Exception; }

    private static void main(Instrumentation instrumentation, String what, Step step) {
        AtomicReference<Throwable> failure = new AtomicReference<>();
        instrumentation.runOnMainSync(() -> {
            try { step.run(); } catch (Throwable e) { failure.set(e); }
        });
        if (failure.get() != null) throw new AssertionError(what + ": " + failure.get(), failure.get());
    }

    private static DisplayModePanel.WindowTarget window(int display, int task, String pkg, String component, String label,
            int width, int height, boolean changeable, boolean ultraWide) {
        return new DisplayModePanel.WindowTarget(display, task, pkg, component, label, width, height, changeable,
                ultraWide);
    }

    private String runAll(Instrumentation instrumentation) throws Exception {
        try {
            DisplayModePanel.class.getDeclaredMethod("windowBarRect", float.class, float.class, float.class, float.class);
        } catch (NoSuchMethodException missing) {
            throw new AssertionError("993: the Target window bar holds the window's own controls", missing);
        }
        Context context = instrumentation.getTargetContext();
        folder = new File(context.getExternalFilesDir(null), "fixes993");
        if (!folder.isDirectory() && !folder.mkdirs()) throw new AssertionError("No picture folder");
        live.add(window(25, 201, "synthetic.video", "synthetic.video/.Main", "Video player", 1920, 1080, true, false));
        live.add(window(26, 202, BuildConfig.APPLICATION_ID, BuildConfig.APPLICATION_ID + "/.Main", "INAIR OS Toolkit",
                1440, 1080, true, false));
        live.add(window(27, 203, "synthetic.longname", "synthetic.longname/.Main",
                "Example app with a much longer window title", 1440, 1080, true, false));
        live.add(window(28, 204, "synthetic.locked", "synthetic.locked/.Main", "Locked example", 1080, 1440, false, false));
        live.add(window(29, 205, "com.android.settings", "com.android.settings/.Settings", "Settings", 1920, 1080, true,
                false));
        live.add(window(30, 206, "synthetic.files", "synthetic.files/.Main", "Files", 1440, 1080, true, false));
        // INAIR Space while its PC stream runs: the one window that offers Ultrawide.
        live.add(window(31, 207, "com.duoping.light", "com.duoping.light/com.inair.space.game.Game", "INAIR Space", 3840,
                1080, false, true));
        known.put(203, WindowPositionRules.BOTTOM_CENTER);
        known.put(206, WindowPositionRules.CENTER);
        ai3d.put("synthetic.video", Ai3dReadPolicy.ON);
        ai3d.put("synthetic.longname", Ai3dReadPolicy.OFF);
        ai3d.put("synthetic.locked", Ai3dReadPolicy.OFF);
        ai3d.put("synthetic.files", Ai3dReadPolicy.OFF);
        names();

        DisplayModePanel[] holder = new DisplayModePanel[1];
        main(instrumentation, "Panel", () -> holder[0] = new DisplayModePanel(context, host(), backend()));
        DisplayModePanel panel = holder[0];
        float s = PopupSizing.controls(1920, 1080);
        float left = (1920f - 760f * s) / 2f, top = (1080f - PopupControlLayout.MAX_CARD_HEIGHT * s) / 2f;
        float cl = left + 32f * s, cr = left + (760f - 32f) * s;
        try {
            main(instrumentation, "Open", () -> {
                panel.setNativePointerView(new View(context));
                Display.Mode m90 = Window979Fixture.mode(2, 1920, 1080, 90f);
                Window979Fixture.set(panel, "capabilities", new DisplayModePanel.DisplayCapabilities(42,
                        "XREAL One Pro", m90, new Display.Mode[]{m90}, true, true));
                Window979Fixture.set(panel, "pendingCapabilities", null);
            });
            main(instrumentation, "Bar", () -> bar(panel, cl, cr, top, s));
            main(instrumentation, "Link", () -> link(panel, cl, cr, top, s));
            main(instrumentation, "Inert bar", () -> inertBar(panel, cl, cr, top, s));
            closeWithPointer(instrumentation, panel, cl, cr, top, s);
            closeWithDpad(instrumentation, panel);
            main(instrumentation, "Shorter card", () -> shorterCard(panel, cl, cr, top, s));
            main(instrumentation, "INAIR Space", () -> space(panel, cl, cr, top, s));
            main(instrumentation, "Divider", () -> divider(panel, s));
            main(instrumentation, "D-pad reach", () -> reach(panel));
            main(instrumentation, "D-pad audit", () -> audit(panel, s));
        } finally {
            instrumentation.runOnMainSync(panel::destroy);
        }
        return checks + " checks, " + pictures + " pictures";
    }

    // ---- names --------------------------------------------------------------------------------------------------------
    private void names() throws Exception {
        check("Ultrawide".equals(call(null, "layoutName", new Class[]{int.class}, DisplayModePanel.LAYOUT_ULTRAWIDE)),
                "993: the shape is called Ultrawide");
        DisplayModePanel.WindowTarget space = live.get(6);
        check("Widescreen".equals(call(null, "windowLayoutName",
                        new Class[]{DisplayModePanel.WindowTarget.class, int.class}, space, DisplayModePanel.LAYOUT_WIDE)),
                "993: INAIR Space's PC stream calls 1920 x 1080 Widescreen, as every window does");
        check("Ultrawide".equals(AppPreferences.WindowLayout.ULTRAWIDE.label)
                        && "Widescreen".equals(WindowLayoutAppsActivity.choiceLabel("com.duoping.light",
                        AppPreferences.WindowLayout.WIDE)),
                "993: Window layouts and Automations say Widescreen and Ultrawide too");
        for (String text : new String[]{"Tap center again to close Files",
                DisplayModePanel.STREAM_SHAPES_NOTICE, DisplayModePanel.APP_WINDOWS_LINK, "Not in the PC stream",
                "Needs Multi-window", "Window shape", "INAIR Space session layout", "Closed Files"}) {
            check(!text.contains(","), "993: no comma in \"" + text + "\" (the popup font draws it raised)");
        }
    }

    // ---- the bar ------------------------------------------------------------------------------------------------------
    private void open(DisplayModePanel panel, boolean single, boolean threeDMode, int selected) throws Exception {
        threeD = threeDMode ? 1 : 0;
        Window979Fixture.reset(panel, 0);
        DisplayModePanel.ModeState state = new DisplayModePanel.ModeState(3, true, single, "1920x1080x60", true);
        Window979Fixture.set(panel, "actual", state);
        Window979Fixture.set(panel, "draft", state.copy());
        if (single) {
            Window979Fixture.set(panel, "openingWindowDistance", Float.NaN);
            Window979Fixture.set(panel, "draftWindowDistance", Float.NaN);
        }
        List<DisplayModePanel.WindowTarget> windows = windows(panel);
        windows.clear();
        windows.addAll(live);
        Window979Fixture.set(panel, "selectedWindowIndex", selected);
        DisplayModePanel.WindowTarget target = live.get(selected);
        Window979Fixture.set(panel, "actualWindowLayout", target.layout());
        Window979Fixture.set(panel, "draftWindowLayout", target.layout());
        Window979Fixture.set(panel, "windowMenu", 0);
        Window979Fixture.set(panel, "positionMenuWindow", -1);
        call(panel, "loadListPositions", new Class[]{});
        @SuppressWarnings("unchecked")
        Map<Integer, Integer> states = (Map<Integer, Integer>) Window979Fixture.field(panel, "ai3dStates");
        states.clear();
        for (DisplayModePanel.WindowTarget w : live) {
            Integer value = ai3d.get(w.packageName);
            if (value != null) states.put(w.taskId, value);
        }
        Window979Fixture.set(panel, "threeDDisplay", threeD);
        Window979Fixture.set(panel, "pointerActive", true);
        Window979Fixture.set(panel, "statusMessage", null);
        Window979Fixture.set(panel, "closingWindow", false);
    }

    private RectF[] row(DisplayModePanel panel, float cl, float cr, float top, float s) throws Exception {
        return (RectF[]) call(panel, "windowRowRects", new Class[]{float.class, float.class, float.class, float.class},
                cl, cr, top, s);
    }

    private RectF barRect(float cl, float cr, float top, float s) throws Exception {
        return (RectF) call(null, "windowBarRect", new Class[]{float.class, float.class, float.class, float.class},
                cl, cr, top, s);
    }

    private void bar(DisplayModePanel panel, float cl, float cr, float top, float s) throws Exception {
        String[] names = {"multi-3d", "multi-2d", "single-3d", "single-2d"};
        boolean[][] modes = {{false, true}, {false, false}, {true, true}, {true, false}};
        for (int m = 0; m < modes.length; m++) {
            boolean single = modes[m][0], three = modes[m][1];
            open(panel, single, three, 5);
            RectF bar = barRect(cl, cr, top, s);
            RectF[] r = row(panel, cl, cr, top, s);
            check((r[0] != null) == three && r[1] != null && (r[2] != null) == !single && r[3] != null,
                    "993 " + names[m] + ": AI 3D in 3D display mode, shape, position in Multi-window, close");
            for (RectF c : r) if (c != null) check(bar.contains(c), "993 " + names[m] + ": every button is inside the bar");
            check(Math.abs(r[3].width() - 44f * s) < .5f && Math.abs(r[3].height() - 38f * s) < .5f,
                    "993: the bar's X is the list's (44 x 38)");
            if (r[0] != null) {
                check(Math.abs(r[0].width() - 44f * s) < .5f && r[0].right <= r[1].left - 5f * s,
                        "993: AI 3D is 44 wide, left of the shape button");
            }
            if (!single) {
                check(Math.abs(r[1].width() - 64f * s) < .5f && Math.abs(r[2].width() - 220f * s) < .5f
                                && r[1].right < r[2].left && r[2].right < r[3].left,
                        "993 Multi-window: the list's shape pill (64) and position box (220), then the X");
            } else {
                float widest = 0f;
                for (String n : new String[]{"Portrait", "Landscape", "Widescreen"})
                    widest = Math.max(widest, panel.measureTextWidth(n, 15.5f * s, true));
                check(r[1].width() >= widest + 70f * s && r[1].right < r[3].left,
                        "993 Single-window: the shape dropdown fits its longest name with icon and chevron ("
                                + r[1].width() / s + ")");
            }
            float nameRoom = ((r[0] != null ? r[0].left : r[1].left) - 12f * s - (bar.left + 60f * s)) / s;
            check(nameRoom >= 200f, "993 " + names[m] + ": the name keeps room (" + nameRoom + ")");
            save(panel, "bar-" + names[m]);
        }
        // Individual Toolkit X, available by pointer and D-pad. Close all keeps its separate exclusion.
        open(panel, false, true, 1);
        check(row(panel, cl, cr, top, s)[3] != null, "Toolkit Target bar has an individual X");
        int[] stops = (int[]) call(panel, "windowRowStops", new Class[]{});
        check(java.util.Arrays.stream(stops).anyMatch(stop -> stop == 11), "Toolkit X has a D-pad stop");
        save(panel, "bar-toolkit");
        // Without a window the bar says so and has no buttons.
        open(panel, false, true, 5);
        windows(panel).clear();
        Window979Fixture.set(panel, "selectedWindowIndex", -1);
        RectF[] none = row(panel, cl, cr, top, s);
        check(none[0] == null && none[1] == null && none[2] == null && none[3] == null, "993: no window, no buttons");
    }

    private void link(DisplayModePanel panel, float cl, float cr, float top, float s) throws Exception {
        open(panel, false, true, 5);
        RectF link = (RectF) call(panel, "appWindowsLinkRect", new Class[]{float.class, float.class, float.class},
                cr, top, s);
        float baseline = top + PopupControlLayout.WINDOW_TARGET_LABEL * s;
        check(link.right <= cr + 6f * s && link.top < baseline && link.bottom > baseline - 4f * s
                        && link.bottom <= top + PopupControlLayout.WINDOW_SELECTOR_TOP * s,
                "993: App windows sits at the right end of the Target window line, clear of the bar");
        panel.handlePointer(link.centerX(), link.centerY(), false);
        check(intField(panel, "focus") == 1, "993: pointing at App windows lights it");
        save(panel, "link-hover");
        panel.handlePointer(link.centerX(), link.centerY(), true);
        check(boolField(panel, "targetPickerOpen"), "993: App windows opens the list");
        // One window: nothing to pick, so no link.
        open(panel, false, true, 5);
        List<DisplayModePanel.WindowTarget> windows = windows(panel);
        windows.clear();
        windows.add(live.get(5));
        Window979Fixture.set(panel, "selectedWindowIndex", 0);
        panel.handlePointer(link.centerX(), link.centerY(), true);
        check(!boolField(panel, "targetPickerOpen") && intField(panel, "focus") != 1,
                "993: with one window there's no App windows link");
        save(panel, "link-one-window");
        // Stacked Single-window apps use the same two-window threshold.
        open(panel, true, true, 5);
        panel.handlePointer(link.centerX(), link.centerY(), true);
        check(boolField(panel, "targetPickerOpen"), "Single-window opens App windows for a stack");
    }

    /** The bar itself (icon, name) does nothing: no hover, no light, no D-pad stop. */
    private void inertBar(DisplayModePanel panel, float cl, float cr, float top, float s) throws Exception {
        for (boolean single : new boolean[]{false, true}) {
            open(panel, single, true, 5);
            RectF bar = barRect(cl, cr, top, s);
            Bitmap before = copy(panel);
            panel.handlePointer(bar.left + 120f * s, bar.centerY(), false);
            check(intField(panel, "focus") == -1 && intField(panel, "pointerHoverToken") == -1,
                    "993: pointing at the bar's name lights nothing (" + (single ? "Single" : "Multi") + ")");
            panel.handlePointer(bar.left + 120f * s, bar.centerY(), true);
            check(!boolField(panel, "targetPickerOpen") && intField(panel, "windowMenu") == 0,
                    "993: a tap on the bar's name does nothing");
            Bitmap after = copy(panel);
            int[] box = diff(before, after);
            before.recycle();
            after.recycle();
            check(box == null, "993: the bar looks the same with the pointer on it (changed "
                    + (box == null ? "" : java.util.Arrays.toString(box)) + ")");
            Window979Fixture.set(panel, "pointerActive", false);
            Window979Fixture.set(panel, "focus", 1);
            panel.navigate(RawPodInputController.MENU_DOWN);
            check(intField(panel, "focus") == 2 || intField(panel, "focus") == 9 || intField(panel, "focus") == 3,
                    "993: the D-pad never stops on the bar itself");
        }
    }

    // ---- close --------------------------------------------------------------------------------------------------------
    private void closeWithPointer(Instrumentation instrumentation, DisplayModePanel panel, float cl, float cr, float top,
            float s) {
        int start = closes.get();
        main(instrumentation, "Close", () -> {
            open(panel, true, true, 5);
            RectF x = row(panel, cl, cr, top, s)[3];
            panel.handlePointer(x.centerX(), x.centerY(), false);
            check(intField(panel, "focus") == 11, "993: pointing at the X lights it");
            save(panel, "close-hover");
            // One tap closes, as the App windows list's X does.
            panel.handlePointer(x.centerX(), x.centerY(), true);
        });
        waitFor(instrumentation, () -> closes.get() == start + 1 && !boolField(panel, "closingWindow"), "the X's close");
        main(instrumentation, "Closed", () -> check("Closed Files".equals(Window979Fixture.field(panel, "statusMessage")),
                "993: one tap on the X closes the window and says so: " + Window979Fixture.field(panel, "statusMessage")));
    }
    private void closeWithDpad(Instrumentation instrumentation, DisplayModePanel panel) {
        int start = closes.get();
        main(instrumentation, "D-pad close", () -> {
            open(panel, false, true, 1);
            Window979Fixture.set(panel, "dpadNavigationEnabled", true);
            Window979Fixture.set(panel, "pointerActive", false);
            Window979Fixture.set(panel, "focus", 11);
            panel.select();
            check(closes.get() == start && "Tap center again to close INAIR OS Toolkit".equals(
                            Window979Fixture.field(panel, "statusMessage")),
                    "993: the D-pad's first tap on the X asks: " + Window979Fixture.field(panel, "statusMessage"));
            save(panel, "close-dpad-armed");
            // The picture took time; the second tap must come within the D-pad's 0.7 s, as a person's does.
            Window979Fixture.set(panel, "selectionArmedUntil", SystemClock.uptimeMillis() + 700L);
            panel.select();
        });
        waitFor(instrumentation, () -> closes.get() == start + 1, "the D-pad's close");
        main(instrumentation, "D-pad close done", () -> Window979Fixture.set(panel, "dpadNavigationEnabled", false));
    }

    // ---- shorter card -------------------------------------------------------------------------------------------------
    private void shorterCard(DisplayModePanel panel, float cl, float cr, float top, float s) throws Exception {
        open(panel, false, true, 5);
        float multi = (float) call(panel, "pageCardHeight", new Class[]{});
        check(Math.abs(multi - (PopupControlLayout.WINDOW_CARD_HEIGHT - PopupControlLayout.WINDOW_SHIFT_WORDS)) < .01f,
                "993: Multi-window's card ends sooner by the old row less the words line (" + multi + ")");
        // The slider and the footer follow: a tap where they are now works.
        float lower = top - PopupControlLayout.WINDOW_SHIFT_WORDS * s;
        int before = previews.get();
        panel.handlePointer((cl + cr) / 2f, lower + PopupControlLayout.WINDOW_SLIDER_Y * s, true);
        check(previews.get() == before + 1, "993: the moved-up slider takes a tap");
        RectF[] slots = DisplayModePanel.footerSlots(cl, cr, lower + PopupControlLayout.WINDOW_FOOTER_TOP * s,
                lower + PopupControlLayout.WINDOW_FOOTER_BOTTOM * s, s);
        int cancelled = cancels.get();
        open(panel, false, true, 5);
        panel.handlePointer(slots[1].centerX(), slots[1].centerY(), true);
        check(cancels.get() == cancelled + 1, "993: the moved-up Cancel takes a tap");
        save(panel, "card-multi");
        open(panel, true, true, 5);
        float single = (float) call(panel, "pageCardHeight", new Class[]{});
        check(Math.abs(single - (PopupControlLayout.WINDOW_CARD_HEIGHT - PopupControlLayout.WINDOW_DISTANCE_COLLAPSE
                - PopupControlLayout.WINDOW_SHIFT_BARE)) < .01f, "993: Single-window's card ends sooner by the row (" + single + ")");
        float singleLower = top - (PopupControlLayout.WINDOW_SHIFT_BARE + PopupControlLayout.WINDOW_DISTANCE_COLLAPSE) * s;
        RectF[] singleSlots = DisplayModePanel.footerSlots(cl, cr, singleLower + PopupControlLayout.WINDOW_FOOTER_TOP * s,
                singleLower + PopupControlLayout.WINDOW_FOOTER_BOTTOM * s, s);
        panel.handlePointer(singleSlots[1].centerX(), singleSlots[1].centerY(), true);
        check(cancels.get() == cancelled + 2, "993: Single-window's moved-up Cancel takes a tap");
        save(panel, "card-single");
    }

    // ---- INAIR Space --------------------------------------------------------------------------------------------------
    private void space(DisplayModePanel panel, float cl, float cr, float top, float s) throws Exception {
        DisplayModePanel.WindowTarget space = live.get(6), files = live.get(5);
        int[] spaceChoices = (int[]) call(null, "shapeChoices", new Class[]{DisplayModePanel.WindowTarget.class}, space);
        check(java.util.Arrays.equals(spaceChoices, new int[]{DisplayModePanel.LAYOUT_PORTRAIT,
                        DisplayModePanel.LAYOUT_LANDSCAPE, DisplayModePanel.LAYOUT_WIDE, DisplayModePanel.LAYOUT_ULTRAWIDE}),
                "993: INAIR Space's PC stream lists Portrait, Landscape, Widescreen and Ultrawide");
        int[] filesChoices = (int[]) call(null, "shapeChoices", new Class[]{DisplayModePanel.WindowTarget.class}, files);
        check(java.util.Arrays.equals(filesChoices, new int[]{DisplayModePanel.LAYOUT_PORTRAIT,
                DisplayModePanel.LAYOUT_LANDSCAPE, DisplayModePanel.LAYOUT_WIDE}), "993: no other window has Ultrawide");
        open(panel, false, true, 6);
        check("Not in the PC stream".equals(call(panel, "streamRowNote",
                        new Class[]{DisplayModePanel.WindowTarget.class, int.class}, space, DisplayModePanel.LAYOUT_PORTRAIT))
                        && call(panel, "streamRowNote", new Class[]{DisplayModePanel.WindowTarget.class, int.class},
                        space, DisplayModePanel.LAYOUT_ULTRAWIDE) == null
                        && call(panel, "streamRowNote", new Class[]{DisplayModePanel.WindowTarget.class, int.class},
                        files, DisplayModePanel.LAYOUT_PORTRAIT) == null,
                "993: only the stream's dimmed rows say why");
        RectF shape = row(panel, cl, cr, top, s)[1];
        panel.handlePointer(shape.centerX(), shape.centerY(), true);
        check(intField(panel, "windowMenu") == 11, "993: INAIR Space's shape button opens its menu");
        RectF anchor = (RectF) call(null, "windowShapeMenuAnchor", new Class[]{RectF.class, float.class}, shape, s);
        RectF menu = (RectF) call(panel, "shapeMenuRect", new Class[]{RectF.class, int.class, float.class, float.class,
                float.class}, anchor, 4, 250f, top, s);
        save(panel, "space-menu");
        RectF portrait = (RectF) call(panel, "shapeMenuItem", new Class[]{RectF.class, int.class, float.class}, menu, 0, s);
        panel.handlePointer(portrait.centerX(), portrait.centerY(), true);
        check(intField(panel, "draftWindowLayout") == DisplayModePanel.LAYOUT_ULTRAWIDE
                        && DisplayModePanel.STREAM_SHAPES_NOTICE.equals(Window979Fixture.field(panel, "statusMessage")),
                "993: a dimmed Portrait says the stream takes Widescreen or Ultrawide: "
                        + Window979Fixture.field(panel, "statusMessage"));
        panel.handlePointer(shape.centerX(), shape.centerY(), true);
        RectF wide = (RectF) call(panel, "shapeMenuItem", new Class[]{RectF.class, int.class, float.class}, menu, 2, s);
        panel.handlePointer(wide.centerX(), wide.centerY(), true);
        check(intField(panel, "draftWindowLayout") == DisplayModePanel.LAYOUT_WIDE, "993: Widescreen waits for Apply");
        save(panel, "space-pending");
        // The App windows list: the same menu for INAIR Space's row, and the same notice for its dimmed rows.
        call(panel, "chooseListShape", new Class[]{int.class, int.class}, 6, DisplayModePanel.LAYOUT_LANDSCAPE);
        check(DisplayModePanel.STREAM_SHAPES_NOTICE.equals(Window979Fixture.field(panel, "pickerNotice")),
                "993: in the list a dimmed Landscape gets the same notice");
        open(panel, false, true, 6);
        call(panel, "openTargetPicker", new Class[]{});
        Window979Fixture.set(panel, "pickerIndex", 6);
        Window979Fixture.set(panel, "shapeMenuWindow", 6);
        Window979Fixture.set(panel, "shapeMenuFocus", 3);
        save(panel, "space-list-menu");
    }

    // ---- divider ------------------------------------------------------------------------------------------------------
    /** Multi-window: the divider sits midway between the words line's letters and the section title's. */
    private void divider(DisplayModePanel panel, float s) throws Exception {
        open(panel, false, true, 5);
        Window979Fixture.set(panel, "pointerActive", true);
        Bitmap image = copy(panel);
        try {
            float pad = 2f * s;
            int expected = Math.round(pad + (PopupControlLayout.WINDOW_DIVIDER - PopupControlLayout.WINDOW_SHIFT_WORDS) * s);
            int x0 = Math.round(pad + 300f * s), x1 = Math.round(pad + 360f * s);
            int background = rowAverage(image, Math.round(expected + 6f * s), x0, x1);
            int line = -1;
            for (int y = expected - 6; y <= expected + 6 && line < 0; y++)
                if (difference(rowAverage(image, y, x0, x1), background) > 8) line = y;
            check(line > 0, "993: the divider is where it should be");
            int lineBottom = line;
            while (difference(rowAverage(image, lineBottom + 1, x0, x1), background) > 8) lineBottom++;
            // The words line's lowest ink (its descenders), anywhere along its first 300 units.
            int wordsBottom = -1;
            for (int y = line - 1; y > line - 40 * s && wordsBottom < 0; y--) {
                for (int x = Math.round(pad + 32f * s); x < Math.round(pad + 330f * s); x++) {
                    int c = image.getPixel(x, y);
                    if (Color.red(c) + Color.green(c) + Color.blue(c) > 300) { wordsBottom = y; break; }
                }
            }
            int titleTop = -1;
            int center = image.getWidth() / 2;
            for (int y = lineBottom + 1; y < lineBottom + 60 * s && titleTop < 0; y++) {
                for (int x = center - Math.round(90 * s); x < center + 90 * s; x++) {
                    if (Color.red(image.getPixel(x, y)) > 120) { titleTop = y; break; }
                }
            }
            check(wordsBottom > 0 && titleTop > 0, "993: the divider's neighbours are found");
            float above = (line - wordsBottom - 1) / s, below = (titleTop - lineBottom - 1) / s;
            android.util.Log.i("Fixes993", "Divider gaps above=" + above + " below=" + below);
            check(Math.abs(above - below) <= 2f, "993: the divider is centred: above " + above + ", below " + below);
        } finally {
            image.recycle();
        }
    }

    // ---- D-pad --------------------------------------------------------------------------------------------------------
    /** The D-pad reaches every stop on the Window tab, the bar's buttons along one stop. */
    private void reach(DisplayModePanel panel) throws Exception {
        open(panel, false, true, 5);
        Window979Fixture.set(panel, "pointerActive", false);
        Window979Fixture.set(panel, "focus", 0);
        Set<Integer> seen = new LinkedHashSet<>();
        for (int i = 0; i < 12; i++) {
            panel.navigate(RawPodInputController.MENU_DOWN);
            if (boolField(panel, "inputToggleFocused") || boolField(panel, "appsFocused")) break;
            seen.add(intField(panel, "focus"));
            if (intField(panel, "focus") == 5) break;
        }
        check(seen.toString().equals("[1, 2, 3, 8, 6, 7, 4, 5]"),
                "993: down goes App windows, the bar, slider, Reset, rule, timing, Cancel, Done: " + seen);
        Window979Fixture.set(panel, "focus", 2);
        panel.navigate(RawPodInputController.MENU_LEFT);
        int ai = intField(panel, "focus");
        panel.navigate(RawPodInputController.MENU_RIGHT);
        panel.navigate(RawPodInputController.MENU_RIGHT);
        int position = intField(panel, "focus");
        panel.navigate(RawPodInputController.MENU_RIGHT);
        int close = intField(panel, "focus");
        panel.navigate(RawPodInputController.MENU_RIGHT);
        check(ai == 9 && position == 10 && close == 11 && intField(panel, "focus") == 11,
                "993: left and right go AI 3D, shape, position, X along the bar");
        open(panel, true, true, 5);
        assertSingleFocus(panel, List.of(1, 2, 4, 5));
        List<DisplayModePanel.WindowTarget> stack = windows(panel);
        DisplayModePanel.WindowTarget remaining = stack.get(5);
        stack.clear();
        stack.add(remaining);
        Window979Fixture.set(panel, "selectedWindowIndex", 0);
        assertSingleFocus(panel, List.of(2, 4, 5));
    }

    private void assertSingleFocus(DisplayModePanel panel, List<Integer> expected) throws Exception {
        Window979Fixture.set(panel, "pointerActive", false);
        Window979Fixture.set(panel, "focus", 0);
        List<Integer> actual = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            panel.navigate(RawPodInputController.MENU_DOWN);
            actual.add(intField(panel, "focus"));
            if (intField(panel, "focus") == 5) break;
        }
        check(actual.equals(expected), "Single-window D-pad order: expected " + expected + ", saw " + actual);
    }

    /** A stop: how to focus it, and where its light may show. */
    private static final class Stop {
        final String name;
        final Step focus;
        final RectF where;
        Stop(String name, Step focus, RectF where) { this.name = name; this.focus = focus; this.where = where; }
    }

    private void audit(DisplayModePanel panel, float s) throws Exception {
        float pad = 2f * s;
        // Card-local rectangles (the card's left and top at 0), shifted by the drawing's padding.
        float cl = 32f * s, cr = 728f * s, card = 760f * s;
        List<String> problems = new ArrayList<>();
        // ---- Display tab
        Step display = () -> {
            Window979Fixture.reset(panel, 1);
            DisplayModePanel.ModeState state = new DisplayModePanel.ModeState(3, false, false, "1920x1080x60", true);
            Window979Fixture.set(panel, "actual", state);
            Window979Fixture.set(panel, "draft", state.copy());
        };
        List<Stop> stops = new ArrayList<>();
        stops.add(new Stop("toolkit-link", () -> Window979Fixture.set(panel, "openToolkitFocused", true),
                (RectF) call(panel, "toolkitLinkTarget", new Class[]{float.class, float.class, float.class, float.class},
                        cl, cr, 0f, s)));
        stops.add(new Stop("close-x", () -> Window979Fixture.set(panel, "closeFocused", true),
                new RectF(card - 78f * s, PopupControlLayout.CLOSE_TOP * s, card - 28f * s, PopupControlLayout.CLOSE_BOTTOM * s)));
        stops.add(new Stop("dpad-switch", () -> Window979Fixture.set(panel, "inputToggleFocused", true),
                new RectF(32f * s, PopupControlLayout.DPAD_TOP * s, card - 32f * s, PopupControlLayout.DPAD_BOTTOM * s)));
        stops.add(new Stop("tabs", () -> Window979Fixture.set(panel, "focus", 0),
                new RectF(cl, PopupControlLayout.TABS_TOP * s, cr, PopupControlLayout.TABS_BOTTOM * s)));
        for (int r = 1; r <= 3; r++) {
            int rowFocus = r;
            float rowTop = PopupControlLayout.systemRowTop(r - 1);
            stops.add(new Stop("row-" + r, () -> Window979Fixture.set(panel, "focus", rowFocus),
                    new RectF(cl, (rowTop + PopupControlLayout.ROW_TRACK_TOP) * s, cr,
                            (rowTop + PopupControlLayout.SYSTEM_TRACK_BOTTOM) * s)));
        }
        RectF[] footer = DisplayModePanel.footerSlots(cl, cr, PopupControlLayout.SYSTEM_FOOTER_TOP * s,
                PopupControlLayout.SYSTEM_FOOTER_BOTTOM * s, s);
        addFooter(panel, stops, footer, 4, 5, PopupControlLayout.SYSTEM_STATUS * s, s);
        auditPage(panel, "display", display, stops, pad, problems);

        // ---- Window tab, Multi-window and 3D
        Step multi = () -> open(panel, false, true, 5);
        multi.run();
        stops = windowStops(panel, s, false);
        auditPage(panel, "window-multi", multi, stops, pad, problems);
        // ---- Window tab, Single-window
        Step single = () -> open(panel, true, true, 5);
        single.run();
        stops = windowStops(panel, s, true);
        auditPage(panel, "window-single", single, stops, pad, problems);

        // ---- Hidden tab
        Step hidden = () -> {
            Window979Fixture.reset(panel, 2);
            DisplayModePanel.ModeState state = new DisplayModePanel.ModeState(3, false, false, "1920x1080x60", true);
            Window979Fixture.set(panel, "actual", state);
            Window979Fixture.set(panel, "draft", state.copy());
        };
        hidden.run();
        stops = new ArrayList<>();
        for (int r = 1; r <= 2; r++) {
            if (!(boolean) call(panel, "secretRowAvailable", new Class[]{int.class}, r)) continue;
            int rowFocus = r;
            float rowTop = PopupControlLayout.secretRowTop(r - 1);
            stops.add(new Stop("row-" + r, () -> Window979Fixture.set(panel, "focus", rowFocus),
                    new RectF(cl, (rowTop + PopupControlLayout.ROW_TRACK_TOP) * s, cr,
                            (rowTop + PopupControlLayout.HIDDEN_TRACK_BOTTOM) * s)));
        }
        check(!stops.isEmpty(), "993: the Hidden tab has its rows for these glasses");
        stops.add(new Stop("tabs", () -> Window979Fixture.set(panel, "focus", 0),
                new RectF(cl, PopupControlLayout.TABS_TOP * s, cr, PopupControlLayout.TABS_BOTTOM * s)));
        footer = DisplayModePanel.footerSlots(cl, cr, PopupControlLayout.HIDDEN_FOOTER_TOP * s,
                PopupControlLayout.HIDDEN_FOOTER_BOTTOM * s, s);
        addFooter(panel, stops, footer, 3, 4, PopupControlLayout.HIDDEN_STATUS * s, s);
        auditPage(panel, "hidden", hidden, stops, pad, problems);
        check(problems.isEmpty(), "993: D-pad stops that don't light up where they are: " + problems);
    }

    /** Cancel, Done and Apps; Apps also says what it does on the status line (by design), so that line may change. */
    private void addFooter(DisplayModePanel panel, List<Stop> stops, RectF[] footer, int cancel, int apply, float statusY,
            float s) {
        RectF apps = new RectF(footer[0]);
        apps.union(new RectF(32f * s, statusY - 22f * s, 728f * s, statusY + 12f * s));
        stops.add(new Stop("apps", () -> Window979Fixture.set(panel, "appsFocused", true), apps));
        stops.add(new Stop("cancel", () -> Window979Fixture.set(panel, "focus", cancel), footer[1]));
        stops.add(new Stop("done", () -> Window979Fixture.set(panel, "focus", apply), footer[2]));
    }

    private List<Stop> windowStops(DisplayModePanel panel, float s, boolean single) throws Exception {
        float cl = 32f * s, cr = 728f * s;
        List<Stop> stops = new ArrayList<>();
        stops.add(new Stop("tabs", () -> Window979Fixture.set(panel, "focus", 0),
                new RectF(cl, PopupControlLayout.TABS_TOP * s, cr, PopupControlLayout.TABS_BOTTOM * s)));
        stops.add(new Stop("app-windows", () -> Window979Fixture.set(panel, "focus", 1),
                (RectF) call(panel, "appWindowsLinkRect", new Class[]{float.class, float.class, float.class}, cr, 0f, s)));
        RectF[] r = row(panel, cl, cr, 0f, s);
        int[] focusOf = {9, 2, 10, 11};
        String[] names = {"ai3d", "shape", "position", "close"};
        for (int i = 0; i < 4; i++) {
            if (r[i] == null) continue;
            int f = focusOf[i];
            stops.add(new Stop("bar-" + names[i], () -> Window979Fixture.set(panel, "focus", f), r[i]));
        }
        float shift = (float) call(panel, "windowShift", new Class[]{});
        float lower = -shift * s;
        if (!single) {
            stops.add(new Stop("slider", () -> Window979Fixture.set(panel, "focus", 3),
                    new RectF(cl - 6f * s, lower + (PopupControlLayout.WINDOW_SLIDER_Y - 20f) * s, cr + 6f * s,
                            lower + (PopupControlLayout.WINDOW_DISTANCE_LABELS + 8f) * s)));
            stops.add(new Stop("reset", () -> Window979Fixture.set(panel, "focus", 8),
                    (RectF) call(panel, "resetBounds", new Class[]{float.class, float.class, float.class, float.class},
                            cl, cr, lower, s)));
            stops.add(new Stop("rule", () -> Window979Fixture.set(panel, "focus", 6),
                    (RectF) call(null, "ruleDropdownBounds", new Class[]{int.class, float.class, float.class,
                            float.class, float.class}, 6, cl, cr, lower, s)));
            stops.add(new Stop("timing", () -> Window979Fixture.set(panel, "focus", 7),
                    (RectF) call(null, "ruleDropdownBounds", new Class[]{int.class, float.class, float.class,
                            float.class, float.class}, 7, cl, cr, lower, s)));
        }
        float footerTop = lower - (single ? PopupControlLayout.WINDOW_DISTANCE_COLLAPSE * s : 0f);
        RectF[] footer = DisplayModePanel.footerSlots(cl, cr, footerTop + PopupControlLayout.WINDOW_FOOTER_TOP * s,
                footerTop + PopupControlLayout.WINDOW_FOOTER_BOTTOM * s, s);
        addFooter(panel, stops, footer, 4, 5, footerTop + PopupControlLayout.WINDOW_STATUS * s, s);
        return stops;
    }

    /** Each stop against the page with nothing focused: something lights up, inside the stop's place (with room for a ring). */
    private void auditPage(DisplayModePanel panel, String page, Step setup, List<Stop> stops, float pad,
            List<String> problems) throws Exception {
        float s = PopupSizing.controls(1920, 1080);
        setup.run();
        quiet(panel);
        Bitmap base = copy(panel);
        try {
            for (Stop stop : stops) {
                setup.run();
                quiet(panel);
                stop.focus.run();
                Bitmap lit = copy(panel);
                try {
                    int[] box = diff(base, lit);
                    RectF allowed = new RectF(stop.where);
                    allowed.offset(pad, pad);
                    allowed.inset(-14f * s, -14f * s);
                    if (box == null) {
                        problems.add(page + "/" + stop.name + ": nothing lights up");
                    } else if (!allowed.contains(box[0], box[1], box[2], box[3])) {
                        problems.add(page + "/" + stop.name + ": lights up outside its place " + java.util.Arrays.toString(box)
                                + " (allowed " + allowed.toShortString() + ")");
                    } else {
                        checks++;
                    }
                    write(lit, "dpad-" + page + "-" + stop.name);
                } finally {
                    lit.recycle();
                }
            }
        } finally {
            base.recycle();
        }
    }

    /** The D-pad's own look (no pointer), nothing focused, one status line for every picture. */
    private static void quiet(DisplayModePanel panel) throws Exception {
        Window979Fixture.set(panel, "pointerActive", false);
        Window979Fixture.set(panel, "dpadNavigationEnabled", true);
        Window979Fixture.set(panel, "focus", -1);
        Window979Fixture.set(panel, "closeFocused", false);
        Window979Fixture.set(panel, "inputToggleFocused", false);
        Window979Fixture.set(panel, "openToolkitFocused", false);
        Window979Fixture.set(panel, "appsFocused", false);
        Window979Fixture.set(panel, "pointerHoverToken", -1);
        Window979Fixture.set(panel, "pointerHoverTab", -1);
        Window979Fixture.set(panel, "statusMessage", "Status");
        Window979Fixture.set(panel, "selectionArmed", false);
    }

    // ---- helpers ------------------------------------------------------------------------------------------------------
    private static Bitmap copy(DisplayModePanel panel) throws Exception {
        return Window979Fixture.draw(panel, 1920, 1080).copy(Bitmap.Config.ARGB_8888, false);
    }

    /** {left, top, right, bottom} of the pixels that differ visibly, or null. */
    private static int[] diff(Bitmap a, Bitmap b) {
        int w = Math.min(a.getWidth(), b.getWidth()), h = Math.min(a.getHeight(), b.getHeight());
        int[] pa = new int[w], pb = new int[w];
        int left = Integer.MAX_VALUE, top = Integer.MAX_VALUE, right = -1, bottom = -1, count = 0;
        for (int y = 0; y < h; y++) {
            a.getPixels(pa, 0, w, 0, y, w, 1);
            b.getPixels(pb, 0, w, 0, y, w, 1);
            for (int x = 0; x < w; x++) {
                if (difference(pa[x], pb[x]) <= 30) continue;
                count++;
                left = Math.min(left, x);
                right = Math.max(right, x);
                top = Math.min(top, y);
                bottom = Math.max(bottom, y);
            }
        }
        return count < 20 ? null : new int[]{left, top, right, bottom};
    }

    private void save(DisplayModePanel panel, String name) throws Exception {
        Bitmap image = copy(panel);
        try {
            write(image, name);
        } finally {
            image.recycle();
        }
    }

    private void write(Bitmap image, String name) throws Exception {
        try (FileOutputStream out = new FileOutputStream(new File(folder, name + ".png"))) {
            if (!image.compress(Bitmap.CompressFormat.PNG, 100, out)) throw new AssertionError("PNG " + name);
        }
        pictures++;
    }

    private static int rowAverage(Bitmap image, int y, int x0, int x1) {
        int r = 0, g = 0, b = 0, n = 0;
        for (int x = x0; x <= x1; x++) {
            int c = image.getPixel(x, y);
            r += Color.red(c);
            g += Color.green(c);
            b += Color.blue(c);
            n++;
        }
        return Color.rgb(r / n, g / n, b / n);
    }

    private static int difference(int a, int b) {
        return Math.abs(Color.red(a) - Color.red(b)) + Math.abs(Color.green(a) - Color.green(b))
                + Math.abs(Color.blue(a) - Color.blue(b));
    }

    @SuppressWarnings("unchecked")
    private static List<DisplayModePanel.WindowTarget> windows(DisplayModePanel panel) throws Exception {
        return (List<DisplayModePanel.WindowTarget>) Window979Fixture.field(panel, "windows");
    }

    private static int intField(DisplayModePanel panel, String name) throws Exception {
        return Window979Fixture.intField(panel, name);
    }

    private static boolean boolField(DisplayModePanel panel, String name) throws Exception {
        return Window979Fixture.boolField(panel, name);
    }

    private static Object call(Object target, String name, Class<?>[] types, Object... args) throws Exception {
        Method method = DisplayModePanel.class.getDeclaredMethod(name, types);
        method.setAccessible(true);
        return method.invoke(target, args);
    }

    private interface Condition { boolean met() throws Exception; }

    private static void waitFor(Instrumentation instrumentation, Condition condition, String what) {
        long end = SystemClock.uptimeMillis() + 8000L;
        while (true) {
            instrumentation.waitForIdleSync();
            boolean[] met = {false};
            main(instrumentation, what, () -> met[0] = condition.met());
            if (met[0]) return;
            if (SystemClock.uptimeMillis() > end) throw new AssertionError("Timed out: " + what);
            SystemClock.sleep(50L);
        }
    }

    private void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
        checks++;
    }

    private DisplayModePanel.Host host() {
        return new DisplayModePanel.Host() {
            public int[] getTargetDisplayInfo() { return new int[]{25, 1920, 1080}; }
            public DisplayModePanel.DisplayCapabilities getDisplayCapabilities() { throw new AssertionError("Native read"); }
            public List<DisplayModePanel.WindowTarget> getAppWindows() {
                synchronized (live) { return new ArrayList<>(live); }
            }
            public int getPreferredWindowLayout(DisplayModePanel.WindowTarget target) { return -1; }
            public boolean applyWindowLayout(DisplayModePanel.WindowTarget target, int layout) { return false; }
            public boolean relaunchWindow(DisplayModePanel.WindowTarget target) { return false; }
            public boolean closeWindow(DisplayModePanel.WindowTarget target) {
                closes.incrementAndGet();
                return true;
            }
            public boolean moveWindow(DisplayModePanel.WindowTarget target, int rule) { return false; }
            public int lastKnownPosition(DisplayModePanel.WindowTarget target) {
                Integer rule = known.get(target.taskId);
                return rule == null ? WindowPositionRules.DEFAULT : rule;
            }
            public boolean pinnedNow(DisplayModePanel.WindowTarget target) { return false; }
            public int readThreeDDisplay() { return threeD; }
            public int readAi3d(DisplayModePanel.WindowTarget target) {
                Integer state = ai3d.get(target.packageName);
                return state == null ? Ai3dReadPolicy.DENIED : state;
            }
            public int setAi3d(DisplayModePanel.WindowTarget target, boolean on) { return Ai3dReadPolicy.DENIED; }
            public boolean previewWindowDistance(float value) {
                previews.incrementAndGet();
                return true;
            }
            public boolean isDpadNavigationEnabled() { return false; }
            public void onDpadNavigationRequested(boolean enabled) {}
            public void onDismissRequested(DisplayModePanel.DismissReason reason) {
                if (reason == DisplayModePanel.DismissReason.CANCEL) cancels.incrementAndGet();
            }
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
