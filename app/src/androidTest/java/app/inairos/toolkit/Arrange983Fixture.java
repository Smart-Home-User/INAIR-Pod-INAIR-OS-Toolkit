package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.Display;
import android.view.View;
import java.io.File;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;

/**
 * The App windows list in Window Controls ("Change ›" beside Target window), one list for picking the
 * Target window and for setting each window's shape and position. Checked with the real panel and a stand-in host:
 * six rows and the Close all / Apply bar fit the card, every row part is hit where it's drawn, shapes are picked (blue)
 * and applied together, a locked window says so, INAIR Space's row has its two shapes, the Position menu lists Top
 * center, Bottom center, Center & recenter view and moves the window at once, the last known position shows, a name
 * still picks the Target window, and the D-pad goes along rows and through the buttons. Run by
 * PopupPolishInstrumentation with "-e fixture arrange983"; pictures go to the app's external files folder, arrange983/.
 * Apply shows only while a shape waits (Close all is as wide as the rows otherwise), the hint says why
 * shapes wait, a lone window's card has no empty bar, and the shape buttons use the App Drawer's window icons.
 */
final class Arrange983Fixture {
    private int checks;
    private final List<DisplayModePanel.WindowTarget> live = Collections.synchronizedList(new ArrayList<>());
    private final List<String> applied = Collections.synchronizedList(new ArrayList<>());
    private final List<String> moved = Collections.synchronizedList(new ArrayList<>());
    private final Map<Integer, Integer> known = new ConcurrentHashMap<>();
    private volatile boolean refuseApply;

    private Arrange983Fixture() {}

    static String run(Instrumentation instrumentation) throws Exception {
        return new Arrange983Fixture().runAll(instrumentation);
    }

    private interface Step { void run() throws Exception; }

    private void main(Instrumentation instrumentation, String what, Step step) {
        AtomicReference<Throwable> failure = new AtomicReference<>();
        instrumentation.runOnMainSync(() -> {
            try { step.run(); } catch (Throwable e) { failure.set(e); }
        });
        Throwable e = failure.get();
        if (e instanceof AssertionError) throw (AssertionError) e;
        if (e != null) throw new AssertionError(what + ": " + e, e);
    }

    private static void waitFor(String what, java.util.function.BooleanSupplier done, long timeoutMs) {
        long end = SystemClock.uptimeMillis() + timeoutMs;
        while (!done.getAsBoolean()) {
            if (SystemClock.uptimeMillis() > end) throw new AssertionError("Timed out: " + what);
            SystemClock.sleep(40L);
        }
    }

    private static DisplayModePanel.WindowTarget window(int display, int task, String pkg, String label, int width,
            int height, boolean changeable, boolean ultraWide) {
        return new DisplayModePanel.WindowTarget(display, task, pkg, pkg + "/.Main", label, width, height,
                changeable, ultraWide);
    }

    private static int[] size(int layout) {
        return layout == DisplayModePanel.LAYOUT_PORTRAIT ? new int[]{810, 1080}
                : layout == DisplayModePanel.LAYOUT_LANDSCAPE ? new int[]{1440, 1080}
                : layout == DisplayModePanel.LAYOUT_WIDE ? new int[]{1920, 1080} : new int[]{3840, 1080};
    }

    private String runAll(Instrumentation instrumentation) throws Exception {
        Context context = instrumentation.getTargetContext();
        File folder = new File(context.getExternalFilesDir(null), "arrange983");
        if (!folder.isDirectory() && !folder.mkdirs()) throw new AssertionError("No picture folder");
        try {
            DisplayModePanel.class.getDeclaredField("pendingShapes");
        } catch (NoSuchFieldException missing) {
            throw new AssertionError("983: the App windows list keeps picked shapes", missing);
        }
        try {
            DisplayModePanel.class.getDeclaredMethod("applyShown");
        } catch (NoSuchMethodException missing) {
            throw new AssertionError("984: Apply shows only while a shape waits", missing);
        }
        live.add(window(25, 201, "com.android.settings", "Settings", 1920, 1080, true, false));
        live.add(window(26, 202, BuildConfig.APPLICATION_ID, "INAIR OS Toolkit", 1440, 1080, true, false));
        live.add(window(27, 203, "synthetic.longname", "Example app with a much longer window title", 1440, 1080,
                true, false));
        live.add(window(28, 204, "synthetic.locked", "Locked example", 1080, 1440, false, false));
        live.add(window(29, 205, "synthetic.space", "Space session", 1920, 1080, false, true));
        live.add(window(30, 206, "synthetic.files", "Files", 1440, 1080, true, false));
        known.put(203, WindowPositionRules.BOTTOM_CENTER);

        DisplayModePanel[] holder = new DisplayModePanel[1];
        main(instrumentation, "Panel", () -> holder[0] = new DisplayModePanel(context, host(), backend()));
        DisplayModePanel panel = holder[0];
        int saved = 0;
        float s = PopupSizing.controls(1920, 1080);
        float left = (1920f - 760f * s) / 2f, top = (1080f - PopupControlLayout.MAX_CARD_HEIGHT * s) / 2f;
        try {
            main(instrumentation, "Open", () -> {
                panel.setNativePointerView(new View(context));
                Display.Mode m90 = Window979Fixture.mode(2, 1920, 1080, 90f);
                Window979Fixture.set(panel, "capabilities", new DisplayModePanel.DisplayCapabilities(42,
                        "XREAL One Pro", m90, new Display.Mode[]{m90}, true, true));
                Window979Fixture.set(panel, "pendingCapabilities", null);
                open(panel, true);
                layout(panel, left, top, s);
                pointer(panel, left, top, s);
                oneWindow(panel, left, top, s);
                shapes(panel, left, top, s);
            });
            main(instrumentation, "Picture", () -> Window979Fixture.save(panel, new File(folder, "pending-1920.png"),
                    1920, 1080));
            saved++;
            apply(instrumentation, panel, left, top, s);
            positions(instrumentation, panel, folder, left, top, s);
            saved += 2;
            dpad(instrumentation, panel, folder);
            saved++;
            main(instrumentation, "Pictures", () -> {
                for (int[] screen : new int[][]{{1920, 1080}, {1440, 1080}, {810, 1080}}) {
                    open(panel, true);
                    Window979Fixture.save(panel, new File(folder, "list-" + screen[0] + ".png"), screen[0], screen[1]);
                }
            });
            saved += 3;
        } finally {
            instrumentation.runOnMainSync(panel::destroy);
        }
        return checks + " checks, " + saved + " pictures";
    }

    private void open(DisplayModePanel panel, boolean pointer) throws Exception {
        Window979Fixture.reset(panel, 0);
        @SuppressWarnings("unchecked")
        List<DisplayModePanel.WindowTarget> windows =
                (List<DisplayModePanel.WindowTarget>) Window979Fixture.field(panel, "windows");
        windows.clear();
        windows.addAll(live);
        invoke(panel, "openTargetPicker", new Class[]{});
        Window979Fixture.set(panel, "pointerActive", pointer);
        Window979Fixture.set(panel, "statusMessage", null);
    }

    // ---- layout -----------------------------------------------------------------------------------------------------
    private void layout(DisplayModePanel panel, float left, float top, float s) throws Exception {
        RectF shade = shade(panel, left, top, s);
        check(shade.bottom <= top + (PopupControlLayout.WINDOW_CARD_HEIGHT - 32f) * s + .5f,
                "Six rows and the button bar fit the card (bottom " + (shade.bottom - top) / s + ")");
        RectF last = row(panel, shade, 5, s);
        RectF all = (RectF) invoke(panel, "targetPickerCloseAll", new Class[]{RectF.class, float.class}, shade, s);
        check((boolean) invoke(panel, "closeAllShown", new Class[]{}), "Close all shows with five windows to close");
        check(!(boolean) invoke(panel, "applyShown", new Class[]{}), "984: no Apply button while no shape waits");
        check(all.top >= last.bottom + 16f * s - .5f && Math.abs(all.left - (shade.left + 18f * s)) < .5f
                        && Math.abs(all.right - (shade.right - 18f * s)) < .5f && Math.abs(all.left - last.left) < .5f
                        && Math.abs(all.right - last.right) < .5f && all.height() >= 48f * s - .5f
                        && shade.bottom - all.bottom >= 16f * s - .5f,
                "984: Close all is as wide as the rows while no shape waits");
        RectF first = row(panel, shade, 0, s);
        check(first.top - shade.top >= 108f * s, "The rows start under the hint and the colour key");
        for (int r = 0; r < 6; r++) {
            RectF item = row(panel, shade, r, s);
            check(Math.abs(item.height() - PopupControlLayout.PICKER_ROW_COMPACT * s) < .5f, "Row " + r + " is 52 tall");
            RectF close = (RectF) invoke(panel, "targetPickerClose", new Class[]{RectF.class, float.class}, item, s);
            RectF pos = position(panel, item, s);
            RectF b = pill(panel, item, s);
            // 991: one shape dropdown; the name keeps at least the 184 units it had beside the three buttons.
            check(b.left - 12f * s - (item.left + 58f * s) >= 184f * s - .5f && b.top >= item.top
                    && b.bottom <= item.bottom && b.height() >= 38f * s - .5f && b.width() >= 60f * s,
                    "Row " + r + ": the shape dropdown fits after the name");
            check(pos.left > b.right && pos.right < close.left && close.right <= item.right
                    && close.height() >= 38f * s - .5f && close.width() >= 44f * s - .5f,
                    "Row " + r + ": shape dropdown, position and close X in order");
        }
        RectF pos = position(panel, first, s);
        check(panel.measureTextWidth(WindowPositionRules.label(WindowPositionRules.CENTER), DisplayModePanel.POSITION_TEXT * s, true) <= pos.width() - 46f * s,
                "The longest position fits its value without being cut");
        check(panel.measureTextWidth("Tap a name to pick it for the Window tab. Or set each window here", 16f * s,
                false) <= shade.width() - 44f * s, "The pointer hint fits the list");
        float legend = 0f;
        for (String key : new String[]{"Now", "To apply", "Last known position"})
            legend += 36f * s + panel.measureTextWidth(key, 14f * s, false);
        check(legend < shade.width() - 44f * s, "The colour key fits on one line");
        check(WindowPositionRules.ORDER[0] == WindowPositionRules.TOP_CENTER
                        && WindowPositionRules.ORDER[1] == WindowPositionRules.BOTTOM_CENTER
                        && WindowPositionRules.ORDER[2] == WindowPositionRules.CENTER,
                "Expected position order: Top center, Bottom center, Center & recenter view");
        for (int rule : WindowPositionRules.ORDER) {
            check(!WindowPositionRules.menuLine(WindowPositionRules.THIS_WINDOW, rule, false).contains(","), "No comma in "
                    + WindowPositionRules.label(rule) + "'s line (the popup font draws it raised)");
        }
        check(!WindowPositionRules.MENU_WARNING_BOTTOM.contains(","), "No comma in Bottom center's amber line");
    }

    // ---- pointer ----------------------------------------------------------------------------------------------------
    private void pointer(DisplayModePanel panel, float left, float top, float s) throws Exception {
        RectF shade = shade(panel, left, top, s);
        RectF item = row(panel, shade, 0, s);
        DisplayModePanel.WindowTarget target = live.get(0);
        panel.handlePointer(item.left + 120f * s, item.centerY(), false);
        check(Window979Fixture.intField(panel, "pointerHoverPickerIndex") == 0, "Pointing at a name lights it");
        RectF b = pill(panel, item, s);
        panel.handlePointer(b.centerX(), b.centerY(), false);
        check(Window979Fixture.intField(panel, "pointerHoverPickerShape") == 0
                && Window979Fixture.intField(panel, "pointerHoverPickerIndex") == -1, "Pointing at a shape dropdown lights it");
        RectF pos = position(panel, item, s);
        panel.handlePointer(pos.centerX(), pos.centerY(), false);
        check(Window979Fixture.intField(panel, "pointerHoverPickerPosition") == 0, "Pointing at a position lights it");
        RectF close = (RectF) invoke(panel, "targetPickerClose", new Class[]{RectF.class, float.class}, item, s);
        panel.handlePointer(close.centerX(), close.centerY(), false);
        check(Window979Fixture.intField(panel, "pointerHoverPickerClose") == 0, "Pointing at a close X lights it");
        // With no shape waiting, the spot where Apply sits later is Close all.
        RectF apply = (RectF) invoke(panel, "targetPickerApply", new Class[]{RectF.class, float.class}, shade, s);
        panel.handlePointer(apply.centerX(), apply.centerY(), false);
        check(Window979Fixture.boolField(panel, "pointerHoverCloseAll")
                && !Window979Fixture.boolField(panel, "pointerHoverApply"), "984: no hidden Apply under the pointer");
        RectF all = (RectF) invoke(panel, "targetPickerCloseAll", new Class[]{RectF.class, float.class}, shade, s);
        panel.handlePointer(all.centerX(), all.centerY(), false);
        check(Window979Fixture.boolField(panel, "pointerHoverCloseAll")
                && !Window979Fixture.boolField(panel, "pointerHoverApply"), "Pointing at Close all lights it");
        panel.clearPointerHover();
        check(Window979Fixture.intField(panel, "pointerHoverPickerShape") == -1
                && !Window979Fixture.boolField(panel, "pointerHoverCloseAll"), "Leaving the popup clears the list's hover");
    }

    // ---- shapes -----------------------------------------------------------------------------------------------------
    private void shapes(DisplayModePanel panel, float left, float top, float s) throws Exception {
        RectF shade = shade(panel, left, top, s);
        click(panel, pill(panel, row(panel, shade, 0, s), s));
        check(Window979Fixture.intField(panel, "shapeMenuWindow") == 0
                && Window979Fixture.intField(panel, "shapeMenuFocus") == 2,
                "991: the shape dropdown opens its menu on the window's shape now (Settings: Widescreen)");
        RectF anchor = (RectF) invoke(panel, "shapeAnchor", new Class[]{RectF.class, float.class}, shade, s);
        RectF menu = shapeMenu(panel, anchor, 3, top, s);
        check(menu.top - anchor.bottom <= 10f * s && menu.top >= anchor.bottom && Math.abs(menu.right - anchor.right) < .5f,
                "991: the shape menu hangs just under its dropdown, right edges lined up");
        panel.handlePointer(shade.left + 30f * s, shade.top + 96f * s, true);
        check(Window979Fixture.intField(panel, "shapeMenuWindow") == -1
                && Window979Fixture.boolField(panel, "targetPickerOpen"), "991: a tap outside the menu closes only the menu");
        pickShape(panel, shade, top, s, 0, DisplayModePanel.LAYOUT_LANDSCAPE);
        check(pendingCount(panel) == 1 && Window979Fixture.intField(panel, "shapeMenuWindow") == -1,
                "A shape from the menu waits for Apply (Settings: Landscape) and the menu closes");
        pickShape(panel, shade, top, s, 0, DisplayModePanel.LAYOUT_WIDE);
        check(pendingCount(panel) == 0, "Choosing the shape it has now clears the pick");
        click(panel, pill(panel, row(panel, shade, 3, s), s));
        String notice = (String) Window979Fixture.field(panel, "pickerNotice");
        check(pendingCount(panel) == 0 && notice != null && notice.contains("can't be changed")
                        && Window979Fixture.intField(panel, "shapeMenuWindow") == -1,
                "A locked window says its shape can't be changed (no menu): " + notice);
        pickShape(panel, shade, top, s, 4, DisplayModePanel.LAYOUT_ULTRAWIDE);
        check(pendingCount(panel) == 1 && pending(panel, 205) == DisplayModePanel.LAYOUT_ULTRAWIDE,
                "INAIR Space's menu offers Ultra-wide");
        check(Window979Fixture.field(panel, "pickerNotice") == null, "A picked shape clears the notice");
        pickShape(panel, shade, top, s, 1, DisplayModePanel.LAYOUT_PORTRAIT);
        check(pendingCount(panel) == 2 && pending(panel, 202) == DisplayModePanel.LAYOUT_PORTRAIT,
                "Shapes for two windows wait for Apply");
        // Apply comes in beside Close all, and the hint says why shapes wait.
        check((boolean) invoke(panel, "applyShown", new Class[]{}), "984: Apply shows once a shape waits");
        RectF apply = (RectF) invoke(panel, "targetPickerApply", new Class[]{RectF.class, float.class}, shade, s);
        RectF all = (RectF) invoke(panel, "targetPickerCloseAll", new Class[]{RectF.class, float.class}, shade, s);
        check(Math.abs(apply.top - all.top) < .5f && all.right < apply.left && apply.height() >= 48f * s - .5f
                        && shade.bottom - apply.bottom >= 16f * s - .5f,
                "Close all and Apply share the bar while shapes wait");
        panel.handlePointer(apply.centerX(), apply.centerY(), false);
        check(Window979Fixture.boolField(panel, "pointerHoverApply"), "Pointing at Apply lights it");
        panel.handlePointer(all.centerX(), all.centerY(), false);
        check(Window979Fixture.boolField(panel, "pointerHoverCloseAll")
                && !Window979Fixture.boolField(panel, "pointerHoverApply"), "Pointing at Close all beside Apply lights it");
        panel.clearPointerHover();
        check(DisplayModePanel.PICKER_SHAPES_HINT.equals(invoke(panel, "pickerHint", new Class[]{int.class}, 5)),
                "993: while changes wait, the hint says they wait for Apply");
        check(panel.measureTextWidth(DisplayModePanel.PICKER_SHAPES_HINT, 16f * s, false) <= shade.width() - 44f * s
                && !DisplayModePanel.PICKER_SHAPES_HINT.contains(","), "That hint fits the list, with no comma");
        // The shape buttons draw the App Drawer's window icons; INAIR Space's Ultra-wide has its own.
        Object[] icons = new Object[4];
        int[] layouts = {DisplayModePanel.LAYOUT_PORTRAIT, DisplayModePanel.LAYOUT_LANDSCAPE,
                DisplayModePanel.LAYOUT_WIDE, DisplayModePanel.LAYOUT_ULTRAWIDE};
        for (int i = 0; i < layouts.length; i++) {
            icons[i] = invoke(panel, "shapeIcon", new Class[]{int.class}, layouts[i]);
            check(icons[i] != null, "984: the shape icon for layout " + layouts[i] + " loads");
        }
        check(icons[0] != icons[1] && icons[1] != icons[2] && icons[2] != icons[3], "984: each shape has its own icon");
    }

    // ---- One window --------------------------------------------------------------------------------------------
    private void oneWindow(DisplayModePanel panel, float left, float top, float s) throws Exception {
        open(panel, true);
        @SuppressWarnings("unchecked")
        List<DisplayModePanel.WindowTarget> windows =
                (List<DisplayModePanel.WindowTarget>) Window979Fixture.field(panel, "windows");
        windows.clear();
        windows.add(live.get(0));
        check(!(boolean) invoke(panel, "closeAllShown", new Class[]{})
                && !(boolean) invoke(panel, "pickerBarShown", new Class[]{}),
                "984: one window and no shape waiting: no button bar");
        RectF shade = shade(panel, left, top, s);
        RectF only = row(panel, shade, 0, s);
        check(Math.abs(shade.bottom - only.bottom - DisplayModePanel.LIST_BOTTOM_GAP * s) < .5f,
                "984: the card ends just under its only row (" + (shade.bottom - only.bottom) / s + ")");
        Window979Fixture.set(panel, "pickerIndex", 0);
        panel.navigate(RawPodInputController.MENU_DOWN);
        check(!Window979Fixture.boolField(panel, "closeAllFocused") && !Window979Fixture.boolField(panel, "applyShapesFocused")
                && Window979Fixture.intField(panel, "pickerIndex") == 0, "984: down from the row goes nowhere without buttons");
        pickShape(panel, shade, top, s, 0, DisplayModePanel.LAYOUT_LANDSCAPE);
        RectF grown = shade(panel, left, top, s);
        RectF apply = (RectF) invoke(panel, "targetPickerApply", new Class[]{RectF.class, float.class}, grown, s);
        check((boolean) invoke(panel, "applyShown", new Class[]{}) && Math.abs(apply.left - only.left) < .5f
                        && Math.abs(apply.right - only.right) < .5f && apply.top >= only.bottom + 16f * s - .5f
                        && grown.bottom - apply.bottom >= 16f * s - .5f,
                "984: a picked shape brings Apply in under the row, as wide as it");
        check(Math.abs(grown.top - shade.top) < .5f && grown.bottom > shade.bottom,
                "984: the card grows downward; the row stays put");
        panel.navigate(RawPodInputController.MENU_DOWN);
        check(Window979Fixture.boolField(panel, "applyShapesFocused"), "984: down from the row reaches Apply");
        pickShape(panel, grown, top, s, 0, DisplayModePanel.LAYOUT_WIDE);  // its shape now clears the pick
        invoke(panel, "keepPickerBarFocusValid", new Class[]{});
        check(pendingCount(panel) == 0 && !Window979Fixture.boolField(panel, "applyShapesFocused")
                && !(boolean) invoke(panel, "pickerBarShown", new Class[]{}),
                "984: clearing the shape takes Apply and its focus away");
        open(panel, true);
    }

    private void apply(Instrumentation instrumentation, DisplayModePanel panel, float left, float top, float s) {
        main(instrumentation, "Apply", () -> {
            RectF apply = (RectF) invoke(panel, "targetPickerApply", new Class[]{RectF.class, float.class},
                    shade(panel, left, top, s), s);
            click(panel, apply);
            check(Window979Fixture.boolField(panel, "applyingShapes")
                            && "Applying 2 shapes".equals(Window979Fixture.field(panel, "statusMessage")),
                    "Apply starts both: " + Window979Fixture.field(panel, "statusMessage"));
        });
        waitFor("both shapes sent", () -> applied.size() == 2, 6000L);
        check(applied.contains("202:" + DisplayModePanel.LAYOUT_PORTRAIT)
                && applied.contains("205:" + DisplayModePanel.LAYOUT_ULTRAWIDE), "Each window got its shape: " + applied);
        waitDone(instrumentation, panel, "applyingShapes");
        main(instrumentation, "After apply", () -> {
            Object status = Window979Fixture.field(panel, "statusMessage");
            check("2 shapes applied".equals(status) && pendingCount(panel) == 0
                    && Window979Fixture.boolField(panel, "targetPickerOpen"), "Both applied; the list stays open: " + status);
            @SuppressWarnings("unchecked")
            List<DisplayModePanel.WindowTarget> windows =
                    (List<DisplayModePanel.WindowTarget>) Window979Fixture.field(panel, "windows");
            check(windows.get(1).layout() == DisplayModePanel.LAYOUT_PORTRAIT
                    && windows.get(4).layout() == DisplayModePanel.LAYOUT_ULTRAWIDE, "The list shows their new shapes");
            refuseApply = true;
            RectF shade = shade(panel, left, top, s);
            pickShape(panel, shade, top, s, 0, DisplayModePanel.LAYOUT_PORTRAIT);
            click(panel, (RectF) invoke(panel, "targetPickerApply", new Class[]{RectF.class, float.class}, shade, s));
        });
        waitFor("the refused shape sent", () -> applied.size() == 3, 6000L);
        waitDone(instrumentation, panel, "applyingShapes");
        main(instrumentation, "Refused", () -> {
            Object notice = Window979Fixture.field(panel, "pickerNotice");
            check("INAIR rejected the window shape".equals(notice), "A refused shape says so: " + notice);
            refuseApply = false;
        });
    }

    // ---- positions --------------------------------------------------------------------------------------------------
    private void positions(Instrumentation instrumentation, DisplayModePanel panel, File folder, float left, float top,
            float s) {
        main(instrumentation, "Positions", () -> {
            open(panel, true);
            @SuppressWarnings("unchecked")
            List<DisplayModePanel.WindowTarget> windows =
                    (List<DisplayModePanel.WindowTarget>) Window979Fixture.field(panel, "windows");
            check(listPosition(panel, windows.get(2)) == WindowPositionRules.BOTTOM_CENTER
                    && listPosition(panel, windows.get(0)) == WindowPositionRules.DEFAULT,
                    "Each row shows its last known position (none known: Set position)");
            RectF shade = shade(panel, left, top, s);
            RectF lastRow = row(panel, shade, 5, s);
            click(panel, position(panel, lastRow, s));
            check(Window979Fixture.intField(panel, "positionMenuWindow") == 5
                    && Window979Fixture.intField(panel, "positionMenuFocus") == 0, "A position click opens its menu");
            RectF anchor = position(panel, lastRow, s);
            RectF menu = (RectF) invoke(panel, "positionMenuRect",
                    new Class[]{RectF.class, RectF.class, float.class, float.class}, shade, anchor, top, s);
            check(menu.top >= top + 16f * s - .5f && menu.bottom <= anchor.top
                    && menu.bottom <= top + (PopupControlLayout.WINDOW_CARD_HEIGHT - 16f) * s + .5f,
                    "The menu sits above its row inside the card");
            // 990: a dropdown attached to its Position box (no room below the last row, so just above it).
            check(anchor.top - menu.bottom <= 10f * s && Math.abs(menu.right - anchor.right) <= .5f
                            && menu.width() >= anchor.width(),
                    "990: the Position dropdown is attached to its box, right edges lined up");
            float previous = menu.top;
            for (int i = 0; i < 3; i++) {
                RectF item = (RectF) invoke(panel, "positionMenuItem", new Class[]{RectF.class, int.class, float.class},
                        menu, i, s);
                check(item.top >= previous - .5f && item.bottom <= menu.bottom && item.height() >= 48f * s
                                && item.height() <= 80f * s,
                        "990: dropdown row " + i + " is one compact row (name and one short line)");
                previous = item.bottom;
            }
            Window979Fixture.save(panel, new File(folder, "menu-1920.png"), 1920, 1080);
            panel.handlePointer(shade.left + 30f * s, shade.top + 96f * s, true);
            check(Window979Fixture.intField(panel, "positionMenuWindow") == -1
                    && Window979Fixture.boolField(panel, "targetPickerOpen"),
                    "A tap outside the menu closes only the menu");
            RectF third = row(panel, shade, 2, s);
            click(panel, position(panel, third, s));
            check(Window979Fixture.intField(panel, "positionMenuFocus") == 1,
                    "The menu opens on the last known position (Bottom center)");
            menu = (RectF) invoke(panel, "positionMenuRect",
                    new Class[]{RectF.class, RectF.class, float.class, float.class}, shade, position(panel, third, s),
                    top, s);
            RectF topItem = (RectF) invoke(panel, "positionMenuItem", new Class[]{RectF.class, int.class, float.class},
                    menu, 0, s);
            click(panel, topItem);
            @SuppressWarnings("unchecked")
            java.util.Map<Integer, Integer> waiting =
                    (java.util.Map<Integer, Integer>) Window979Fixture.field(panel, "pendingPositions");
            check(!Window979Fixture.boolField(panel, "movingWindow") && moved.isEmpty()
                            && Window979Fixture.intField(panel, "positionMenuWindow") == -1
                            && Integer.valueOf(WindowPositionRules.TOP_CENTER).equals(waiting.get(203)),
                    "993: a choice waits for Apply instead of moving the window: " + moved);
            check((boolean) invoke(panel, "applyShown", new Class[]{}), "993: Apply shows for a waiting position");
            click(panel, (RectF) invoke(panel, "targetPickerApply", new Class[]{RectF.class, float.class}, shade, s));
        });
        waitFor("the move", () -> moved.size() == 1, 6000L);
        waitDone(instrumentation, panel, "applyingShapes");
        main(instrumentation, "Moved", () -> {
            @SuppressWarnings("unchecked")
            List<DisplayModePanel.WindowTarget> windows =
                    (List<DisplayModePanel.WindowTarget>) Window979Fixture.field(panel, "windows");
            Object status = Window979Fixture.field(panel, "statusMessage");
            check(moved.get(0).equals("203:" + WindowPositionRules.TOP_CENTER), "Top center went to that window: " + moved);
            check(listPosition(panel, windows.get(2)) == WindowPositionRules.TOP_CENTER
                    && String.valueOf(status).endsWith("pinned at the top center"),
                    "Its row now shows Top center: " + status);
            Window979Fixture.save(panel, new File(folder, "moved-1920.png"), 1920, 1080);
            RectF shade = shade(panel, left, top, s);
            RectF lastRow = row(panel, shade, 5, s);
            panel.handlePointer(lastRow.left + 120f * s, lastRow.centerY(), true);
            check(!Window979Fixture.boolField(panel, "targetPickerOpen")
                    && Window979Fixture.intField(panel, "selectedWindowIndex") == 5,
                    "A name still picks the Target window and closes the list");
        });
    }

    // ---- D-pad ------------------------------------------------------------------------------------------------------
    private void dpad(Instrumentation instrumentation, DisplayModePanel panel, File folder) {
        main(instrumentation, "D-pad", () -> {
            open(panel, false);
            Window979Fixture.set(panel, "pickerIndex", 0);
            // 991 (2D display mode, Multi-window): name, shape dropdown, position, close.
            int[] expected = {2, 4};
            for (int column : expected) {
                panel.navigate(RawPodInputController.MENU_RIGHT);
                check(Window979Fixture.intField(panel, "pickerColumn") == column
                        && !Window979Fixture.boolField(panel, "pickerCloseFocused"), "Right goes along the row: " + column);
            }
            panel.navigate(RawPodInputController.MENU_RIGHT);
            check(Window979Fixture.boolField(panel, "pickerCloseFocused"), "Right from the position reaches the close X");
            panel.navigate(RawPodInputController.MENU_LEFT);
            check(!Window979Fixture.boolField(panel, "pickerCloseFocused")
                    && Window979Fixture.intField(panel, "pickerColumn") == 4, "Left comes back to the position");
            panel.navigate(RawPodInputController.MENU_LEFT);
            check(Window979Fixture.intField(panel, "pickerColumn") == 2, "Left goes back to the shape dropdown");
            Window979Fixture.set(panel, "pickerIndex", 3);
            panel.navigate(RawPodInputController.MENU_DOWN);
            check(Window979Fixture.intField(panel, "pickerIndex") == 4
                    && Window979Fixture.intField(panel, "pickerColumn") == 2, "Down keeps to the shape dropdown");
            panel.navigate(RawPodInputController.MENU_RIGHT);
            check(Window979Fixture.intField(panel, "pickerColumn") == 4, "Its position is next after the shape dropdown");
            Window979Fixture.set(panel, "pickerIndex", 5);
            panel.navigate(RawPodInputController.MENU_DOWN);
            check(Window979Fixture.boolField(panel, "closeAllFocused"), "Down from the last row reaches Close all");
            panel.navigate(RawPodInputController.MENU_RIGHT);
            check(Window979Fixture.boolField(panel, "closeAllFocused")
                    && !Window979Fixture.boolField(panel, "applyShapesFocused"),
                    "984: right from Close all goes nowhere while no shape waits");
            invoke(panel, "chooseListShape", new Class[]{int.class, int.class}, 0, DisplayModePanel.LAYOUT_PORTRAIT);
            check(pendingCount(panel) == 1, "A shape waits (Settings: Portrait)");
            panel.navigate(RawPodInputController.MENU_RIGHT);
            check(Window979Fixture.boolField(panel, "applyShapesFocused")
                    && !Window979Fixture.boolField(panel, "closeAllFocused"), "Right from Close all reaches Apply");
            panel.navigate(RawPodInputController.MENU_LEFT);
            check(Window979Fixture.boolField(panel, "closeAllFocused"), "Left from Apply goes back to Close all");
            panel.navigate(RawPodInputController.MENU_RIGHT);
            invoke(panel, "chooseListShape", new Class[]{int.class, int.class}, 0, DisplayModePanel.LAYOUT_WIDE);  // clears it
            invoke(panel, "keepPickerBarFocusValid", new Class[]{});
            check(!Window979Fixture.boolField(panel, "applyShapesFocused")
                    && Window979Fixture.boolField(panel, "closeAllFocused"), "984: when Apply goes, its focus moves to Close all");
            panel.navigate(RawPodInputController.MENU_DOWN);
            check(Window979Fixture.intField(panel, "pickerIndex") == 0
                    && !Window979Fixture.boolField(panel, "closeAllFocused"), "Down from the buttons wraps to the first row");
            panel.navigate(RawPodInputController.MENU_UP);
            check(Window979Fixture.boolField(panel, "closeAllFocused"), "Up from the first row reaches the buttons");
            panel.navigate(RawPodInputController.MENU_LEFT);
            check(!Window979Fixture.boolField(panel, "targetPickerOpen"), "Left from Close all leaves the list");

            // 990: the list opens with the D-pad on its first row, even when the Target window is further down (on
            // the Pod it's often Toolkit's own window, second, and the first window got skipped).
            Window979Fixture.reset(panel, 0);
            @SuppressWarnings("unchecked")
            List<DisplayModePanel.WindowTarget> listed =
                    (List<DisplayModePanel.WindowTarget>) Window979Fixture.field(panel, "windows");
            listed.clear();
            listed.addAll(live);
            Window979Fixture.set(panel, "selectedWindowIndex", 1);
            invoke(panel, "openTargetPicker", new Class[]{});
            check(Window979Fixture.intField(panel, "pickerIndex") == 0,
                    "990: the App windows list opens with the D-pad on its first row (Target window second)");
            Window979Fixture.set(panel, "selectedWindowIndex", 0);

            // Center taps (the D-pad's double-tap is checked elsewhere; here select() runs straight away).
            open(panel, false);
            Window979Fixture.set(panel, "pickerIndex", 0);
            Window979Fixture.set(panel, "pickerColumn", 2);
            panel.select();
            check(Window979Fixture.intField(panel, "shapeMenuWindow") == 0, "991: center on the shape dropdown opens its menu");
            panel.navigate(RawPodInputController.MENU_DOWN);
            check(Window979Fixture.intField(panel, "shapeMenuFocus") == 0, "991: down wraps in the shape menu");
            panel.select();
            check(pendingCount(panel) == 1 && pending(panel, 201) == DisplayModePanel.LAYOUT_PORTRAIT
                    && Window979Fixture.intField(panel, "shapeMenuWindow") == -1, "Center in the menu picks the shape");
            Window979Fixture.set(panel, "pickerColumn", 4);
            panel.select();
            check(Window979Fixture.intField(panel, "positionMenuWindow") == 0, "Center on a position opens its menu");
            panel.navigate(RawPodInputController.MENU_DOWN);
            check(Window979Fixture.intField(panel, "positionMenuFocus") == 1, "Down moves in the menu");
            Window979Fixture.set(panel, "dpadNavigationEnabled", true);
            Window979Fixture.save(panel, new File(folder, "dpad-menu-1920.png"), 1920, 1080);
            Window979Fixture.set(panel, "dpadNavigationEnabled", false);
            panel.navigate(RawPodInputController.MENU_LEFT);
            check(Window979Fixture.intField(panel, "positionMenuWindow") == -1
                    && Window979Fixture.boolField(panel, "targetPickerOpen"), "Left closes only the menu");
            Window979Fixture.set(panel, "pickerColumn", 4);
            panel.select();
            Window979Fixture.set(panel, "positionMenuFocus", 2);
            panel.select();
            @SuppressWarnings("unchecked")
            java.util.Map<Integer, Integer> waiting =
                    (java.util.Map<Integer, Integer>) Window979Fixture.field(panel, "pendingPositions");
            check(moved.size() == 1 && Integer.valueOf(WindowPositionRules.CENTER).equals(waiting.get(201)),
                    "993: center in the menu picks the position for Apply: " + moved);
            Window979Fixture.set(panel, "applyShapesFocused", true);
            panel.select();
        });
        waitFor("the D-pad move", () -> moved.size() == 2, 6000L);
        check(moved.get(1).equals("201:" + WindowPositionRules.CENTER), "Center & recenter view from the D-pad: " + moved);
        waitDone(instrumentation, panel, "applyingShapes");
    }

    // ---- helpers ----------------------------------------------------------------------------------------------------
    private void waitDone(Instrumentation instrumentation, DisplayModePanel panel, String flag) {
        long end = SystemClock.uptimeMillis() + 6000L;
        while (true) {
            instrumentation.waitForIdleSync();
            boolean[] busy = {true};
            main(instrumentation, flag, () -> busy[0] = Window979Fixture.boolField(panel, flag));
            if (!busy[0]) return;
            if (SystemClock.uptimeMillis() > end) throw new AssertionError("Still " + flag);
            SystemClock.sleep(100L);
        }
    }

    private static void click(DisplayModePanel panel, RectF rect) {
        panel.handlePointer(rect.centerX(), rect.centerY(), true);
    }

    private static RectF shade(DisplayModePanel panel, float left, float top, float s) throws Exception {
        return (RectF) invoke(panel, "targetPickerShade", new Class[]{float.class, float.class, float.class, float.class},
                left, 760f * s, top, s);
    }

    private static RectF row(DisplayModePanel panel, RectF shade, int row, float s) throws Exception {
        return (RectF) invoke(panel, "targetPickerRow", new Class[]{RectF.class, int.class, float.class}, shade, row, s);
    }

    private static RectF position(DisplayModePanel panel, RectF item, float s) throws Exception {
        return (RectF) invoke(panel, "listPositionRect", new Class[]{RectF.class, float.class}, item, s);
    }

    private static RectF pill(DisplayModePanel panel, RectF item, float s) throws Exception {
        return (RectF) invoke(panel, "listShapeRect", new Class[]{RectF.class, float.class}, item, s);
    }

    private static RectF shapeMenu(DisplayModePanel panel, RectF anchor, int count, float top, float s) throws Exception {
        return (RectF) invoke(panel, "shapeMenuRect",
                new Class[]{RectF.class, int.class, float.class, float.class, float.class}, anchor, count, 250f, top, s);
    }

    /** Opens a row's shape dropdown and picks a shape from its menu. */
    @SuppressWarnings("unchecked")
    private static void pickShape(DisplayModePanel panel, RectF shade, float top, float s, int row, int layout)
            throws Exception {
        click(panel, pill(panel, row(panel, shade, row, s), s));
        List<DisplayModePanel.WindowTarget> windows =
                (List<DisplayModePanel.WindowTarget>) Window979Fixture.field(panel, "windows");
        int[] choices = (int[]) invoke(panel, "shapeChoices", new Class[]{DisplayModePanel.WindowTarget.class},
                windows.get(row));
        int index = -1;
        for (int i = 0; i < choices.length; i++) if (choices[i] == layout) index = i;
        if (index < 0) throw new AssertionError("Layout " + layout + " isn't in row " + row + "'s menu");
        RectF anchor = (RectF) invoke(panel, "shapeAnchor", new Class[]{RectF.class, float.class}, shade, s);
        RectF item = (RectF) invoke(panel, "shapeMenuItem", new Class[]{RectF.class, int.class, float.class},
                shapeMenu(panel, anchor, choices.length, top, s), index, s);
        click(panel, item);
    }

    private static int pendingCount(DisplayModePanel panel) throws Exception {
        return (int) invoke(panel, "pendingShapeCount", new Class[]{});
    }

    @SuppressWarnings("unchecked")
    private static int pending(DisplayModePanel panel, int task) throws Exception {
        Integer layout = ((Map<Integer, Integer>) Window979Fixture.field(panel, "pendingShapes")).get(task);
        return layout == null ? -1 : layout;
    }

    private static int listPosition(DisplayModePanel panel, DisplayModePanel.WindowTarget target) throws Exception {
        return (int) invoke(panel, "listPosition", new Class[]{DisplayModePanel.WindowTarget.class}, target);
    }

    private static Object invoke(Object target, String name, Class<?>[] types, Object... args) throws Exception {
        Method method = DisplayModePanel.class.getDeclaredMethod(name, types);
        method.setAccessible(true);
        return method.invoke(target, args);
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
            public boolean applyWindowLayout(DisplayModePanel.WindowTarget target, int layout) {
                applied.add(target.taskId + ":" + layout);
                if (refuseApply) return false;
                synchronized (live) {
                    for (int i = 0; i < live.size(); i++) {
                        DisplayModePanel.WindowTarget old = live.get(i);
                        if (old.taskId != target.taskId) continue;
                        int[] wh = size(layout);
                        live.set(i, new DisplayModePanel.WindowTarget(old.displayId, old.taskId, old.packageName,
                                old.componentName, old.label, wh[0], wh[1], old.layoutChangeSupported,
                                old.ultraWideSupported));
                    }
                }
                return true;
            }
            public boolean relaunchWindow(DisplayModePanel.WindowTarget target) { return true; }
            public boolean closeWindow(DisplayModePanel.WindowTarget target) { return true; }
            public boolean moveWindow(DisplayModePanel.WindowTarget target, int rule) {
                moved.add(target.taskId + ":" + rule);
                known.put(target.taskId, rule);
                return true;
            }
            public int lastKnownPosition(DisplayModePanel.WindowTarget target) {
                Integer rule = known.get(target.taskId);
                return rule == null ? WindowPositionRules.DEFAULT : rule;
            }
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
