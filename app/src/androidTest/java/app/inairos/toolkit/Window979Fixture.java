package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.RectF;
import android.view.Display;
import android.view.View;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;

/**
 * The Window &amp; Display popup's new look. Draws every view
 * from a synthetic sample state (canvas only: no window, no native read or write) and checks:
 * <ul>
 *   <li>pointing at each control through the popup's own pointer handling lights that control (the tap areas moved
 *       with the shorter buttons and the higher title row);</li>
 *   <li>the glasses line sits on a band edge to edge, its text centred in it, the band midway between the title and
 *       the D-pad row, and lighter than the panel above and below it;</li>
 *   <li>the panel is one background: just above and just below the band it's the same colour (no change partway
 *       down), and it isn't plain black;</li>
 *   <li>text keeps 978's size (same scale) while the card is shorter.</li>
 * </ul>
 * Run by PopupPolishInstrumentation with "-e fixture window979". Pictures go to the app's external files folder,
 * window979/ (the views) and window979/hover/ (close-ups).
 */
final class Window979Fixture {
    private int checks;

    private Window979Fixture() {}

    static String run(Context context) throws Exception {
        return new Window979Fixture().runAll(context);
    }

    private String runAll(Context context) throws Exception {
        File folder = new File(context.getExternalFilesDir(null), "window979");
        File hover = new File(folder, "hover");
        if (!hover.isDirectory() && !hover.mkdirs()) throw new AssertionError("No picture folder");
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
            public void onDpadNavigationRequested(boolean enabled) { throw new AssertionError("Input mode"); }
            public void onDismissRequested(DisplayModePanel.DismissReason reason) {}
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
            Display.Mode m60 = mode(1, 1920, 1080, 60f), m90 = mode(2, 1920, 1080, 90f), dual = mode(3, 3840, 1080, 60f);
            set(panel, "capabilities", new DisplayModePanel.DisplayCapabilities(42, "XREAL One Pro", m90,
                    new Display.Mode[]{m60, m90, dual}, true, true));
            set(panel, "pendingCapabilities", null);
            @SuppressWarnings("unchecked")
            List<DisplayModePanel.WindowTarget> windows = (List<DisplayModePanel.WindowTarget>) field(panel, "windows");
            windows.clear();
            windows.add(new DisplayModePanel.WindowTarget(25, 201, "com.android.settings",
                    "com.android.settings/.Settings", "Settings", 1920, 1080, true, false));
            windows.add(new DisplayModePanel.WindowTarget(26, 202, BuildConfig.APPLICATION_ID,
                    BuildConfig.APPLICATION_ID + "/.MainActivity", "INAIR OS Toolkit", 1440, 1080, true, false));
            windows.add(new DisplayModePanel.WindowTarget(27, 203, "com.android.documentsui",
                    "com.android.documentsui/.files.FilesActivity", "Files", 1080, 1440, true, false));
            windows.add(new DisplayModePanel.WindowTarget(28, 204, "com.android.deskclock",
                    "com.android.deskclock/.DeskClock", "Clock", 1440, 1080, true, false));
            reset(panel, 1);
            set(panel, "draft", new DisplayModePanel.ModeState(3, true, false, "1920x1080x60", true));
            Bitmap display = draw(panel, 1920, 1080).copy(Bitmap.Config.ARGB_8888, false);
            try {
                band(display);
            } finally {
                display.recycle();
            }
            sizing();
            saved += pointerTargets(panel, hover);
            saved += views(panel, folder);
        } finally {
            panel.destroy();
        }
        return checks + " checks, " + saved + " pictures";
    }

    /** Text keeps 978's size: the popup scale is the one 978's tallest card gave, and the card is shorter. */
    private void sizing() {
        float scale = PopupSizing.controls(1920, 1080);
        // 978's scale: the same fit with its tallest card and a 3% margin of the shorter side.
        float margin = 1080f * .03f;
        float s978 = Math.min(1.24f, Math.min((1920f - margin * 2f) / 764f, (1080f - margin * 2f) / 848f));
        check(Math.abs(scale - s978) < 1e-4f, "Text keeps 978's size on a 1080p screen (scale " + scale
                + ", 978 " + s978 + ")");
        check(PopupControlLayout.MAX_CARD_HEIGHT < 848f, "The card is shorter than 978's ("
                + PopupControlLayout.MAX_CARD_HEIGHT + ")");
    }

    /** The band and the background, measured on the Display tab as drawn for a 1080p screen. */
    private void band(Bitmap image) {
        float s = PopupSizing.controls(1920, 1080);
        float pad = 2f * s;
        int bandTop = Math.round(pad + PopupControlLayout.BAND_TOP * s);
        int bandBottom = Math.round(pad + PopupControlLayout.BAND_BOTTOM * s);
        int dpadTop = Math.round(pad + PopupControlLayout.DPAD_TOP * s);
        int cardLeft = Math.round(pad), cardRight = Math.round(pad + 760f * s);
        // A column with no text: right of the glasses line, left of the D-pad switch's column.
        int x = Math.round(pad + 560f * s);
        int middle = (bandTop + bandBottom) / 2;
        int above = area(image, x, bandTop - Math.round(10 * s)), inside = area(image, x, middle);
        int below = area(image, x, bandBottom + Math.round(10 * s));
        check(inside >= above + 3 && inside >= below + 3, "The glasses line sits on a band lighter than the panel"
                + " above and below it (above " + above + ", band " + inside + ", below " + below + ")");
        // Edge to edge: the band is there at both sides too, just inside the glass edge.
        int edge = Math.round(8 * s);
        int leftBand = area(image, cardLeft + edge, middle);
        int leftAbove = area(image, cardLeft + edge, bandTop - Math.round(10 * s));
        int rightBand = area(image, cardRight - edge, middle);
        int rightAbove = area(image, cardRight - edge, bandTop - Math.round(10 * s));
        check(leftBand > leftAbove && rightBand > rightAbove, "The band runs edge to edge");
        // One background: just above and just below the band the panel is the same colour.
        for (int column : new int[]{Math.round(pad + 200f * s), x, Math.round(pad + 700f * s)}) {
            int[] a = rgb(image, column, bandTop - Math.round(10 * s));
            int[] b = rgb(image, column, bandBottom + Math.round(10 * s));
            check(Math.abs(a[0] - b[0]) <= 6 && Math.abs(a[1] - b[1]) <= 6 && Math.abs(a[2] - b[2]) <= 6,
                    "No colour change partway down at x=" + column + " (above " + a[0] + "," + a[1] + "," + a[2]
                            + " below " + b[0] + "," + b[1] + "," + b[2] + ")");
        }
        int[] field = rgb(image, x, bandTop - Math.round(10 * s));
        check(field[2] >= 30 && field[2] > field[0] + 8, "The panel is a navy field, not plain black ("
                + field[0] + "," + field[1] + "," + field[2] + ")");
        // The glasses line's text, centred in the band.
        int textLeft = Math.round(pad + 54f * s), textRight = Math.round(pad + 400f * s);
        int inkTop = -1, inkBottom = -1;
        for (int y = bandTop + 2; y < bandBottom - 1; y++) {
            for (int px = textLeft; px < textRight; px++) {
                if (luma(image, px, y) > 150) {
                    if (inkTop < 0) inkTop = y;
                    inkBottom = y;
                    break;
                }
            }
        }
        check(inkTop > 0, "The glasses line is drawn inside the band");
        float gapAbove = inkTop - bandTop, gapBelow = bandBottom - inkBottom;
        check(Math.abs(gapAbove - gapBelow) <= 2.5f, "The glasses line is centred in its band (" + gapAbove
                + " px above, " + gapBelow + " px below)");
        // The band sits midway between the title's lowest ink and the D-pad row.
        int titleBottom = -1;
        for (int y = Math.round(pad + 20f * s); y < bandTop - 1; y++) {
            for (int px = Math.round(pad + 32f * s); px < Math.round(pad + 360f * s); px++) {
                if (luma(image, px, y) > 170) { titleBottom = y; break; }
            }
        }
        check(titleBottom > 0, "The title is drawn above the band");
        float overBand = bandTop - titleBottom, underBand = dpadTop - bandBottom;
        check(Math.abs(overBand - underBand) <= 4f, "The band sits midway between the title and the D-pad row ("
                + overBand + " px above, " + underBand + " px below)");
    }

    /** Pointing at each control lights that control: the tap areas follow the new drawing. */
    private int pointerTargets(DisplayModePanel panel, File folder) throws Exception {
        float s = PopupSizing.controls(1920, 1080);
        float left = (1920f - 760f * s) / 2f, top = (1080f - PopupControlLayout.MAX_CARD_HEIGHT * s) / 2f;
        float cl = left + 32f * s, cr = left + 728f * s;
        RectF[] system = DisplayModePanel.footerSlots(cl, cr, top + PopupControlLayout.SYSTEM_FOOTER_TOP * s,
                top + PopupControlLayout.SYSTEM_FOOTER_BOTTOM * s, s);
        RectF footer = new RectF(cl, top + PopupControlLayout.SYSTEM_FOOTER_TOP * s, cr,
                top + PopupControlLayout.SYSTEM_FOOTER_BOTTOM * s);
        RectF tabs = new RectF(cl, top + PopupControlLayout.TABS_TOP * s, cr, top + PopupControlLayout.TABS_BOTTOM * s);
        RectF header = new RectF(left + 380f * s, top + PopupControlLayout.CLOSE_TOP * s, left + 740f * s,
                top + PopupControlLayout.CLOSE_BOTTOM * s);
        float rowTop = PopupControlLayout.systemRowTop(0);
        RectF tracking = new RectF(cl, top + rowTop * s, cr, top + (rowTop + PopupControlLayout.SYSTEM_TRACK_BOTTOM) * s);
        float choiceY = top + (rowTop + (PopupControlLayout.ROW_TRACK_TOP + PopupControlLayout.SYSTEM_TRACK_BOTTOM) / 2f) * s;
        int count = 0;
        reset(panel, 1);
        panel.handlePointer(cl + 696f * s / 2f, tabs.centerY(), false);
        check(intField(panel, "pointerHoverTab") == 0, "Pointer on the Window tab lights it");
        count += crop(panel, folder, "tabs-hover", tabs, s);
        reset(panel, 1);
        panel.handlePointer(cl + 696f * s * .25f, choiceY, false);
        check(intField(panel, "pointerHoverToken") == 300, "Pointer on 0DoF lights it");
        count += crop(panel, folder, "choice-hover", tracking, s);
        reset(panel, 1);
        panel.handlePointer(cl + 696f * s * .75f, choiceY, false);
        check(intField(panel, "pointerHoverToken") == 301, "Pointer on 3DoF lights it");
        reset(panel, 1);
        panel.handlePointer(system[2].centerX(), system[2].centerY(), false);
        check(intField(panel, "focus") == 5, "Pointer on Done lights it");
        count += crop(panel, folder, "done-hover", footer, s);
        reset(panel, 1);
        panel.handlePointer(system[1].centerX(), system[1].centerY(), false);
        check(intField(panel, "focus") == 4, "Pointer on Cancel lights it");
        reset(panel, 1);
        panel.handlePointer(DisplayModePanel.appsCenterX(system[0], s), system[0].centerY(), false);
        check(boolField(panel, "appsFocused"), "Pointer on Apps lights it");
        RectF dpadRow = new RectF(cl, top + PopupControlLayout.DPAD_TOP * s, cr, top + PopupControlLayout.DPAD_BOTTOM * s);
        reset(panel, 1);
        panel.handlePointer(left + 380f * s, dpadRow.centerY(), false);
        check(boolField(panel, "inputToggleFocused"), "Pointer on the D-pad row lights its switch");
        count += crop(panel, folder, "switch-hover", dpadRow, s);
        reset(panel, 1);
        panel.handlePointer(left + 760f * s - 53f * s, top + (PopupControlLayout.CLOSE_TOP + PopupControlLayout.CLOSE_BOTTOM) / 2f * s,
                false);
        check(boolField(panel, "closeFocused"), "Pointer on the X lights it");
        count += crop(panel, folder, "x-hover", header, s);
        Method link = DisplayModePanel.class.getDeclaredMethod("toolkitLinkTarget", float.class, float.class,
                float.class, float.class);
        link.setAccessible(true);
        RectF linkTarget = (RectF) link.invoke(panel, cl, cr, top, s);
        check(Math.abs(linkTarget.centerY() - (top + PopupControlLayout.TITLE_LINK_CENTER_Y * s)) <= 2f * s,
                "Open INAIR OS Toolkit's tap area is on its line");
        reset(panel, 1);
        panel.handlePointer(linkTarget.centerX(), linkTarget.centerY(), false);
        check(boolField(panel, "openToolkitFocused"), "Pointer on Open INAIR OS Toolkit lights it");
        count += crop(panel, folder, "link-hover", header, s);
        // Pointing at the band (the glasses line) lights nothing: it isn't a control.
        reset(panel, 1);
        panel.handlePointer(cl + 200f * s, top + PopupControlLayout.STATUS_CENTER * s, false);
        check(!boolField(panel, "openToolkitFocused") && !boolField(panel, "closeFocused")
                        && !boolField(panel, "inputToggleFocused") && intField(panel, "focus") == -1,
                "The glasses line isn't a control");
        // The Target window bar itself does nothing (only its buttons react); "App windows" above it opens the list.
        RectF selector = new RectF(cl, top + (PopupControlLayout.WINDOW_TARGET_LABEL - 28f) * s, cr,
                top + PopupControlLayout.WINDOW_SELECTOR_BOTTOM * s);
        reset(panel, 0);
        panel.handlePointer(cl + 300f * s, top + (PopupControlLayout.WINDOW_SELECTOR_TOP + 26f) * s, false);
        check(intField(panel, "focus") == -1, "Pointer on the Target window bar's name lights nothing");
        Method linkOf = DisplayModePanel.class.getDeclaredMethod("appWindowsLinkRect", float.class, float.class, float.class);
        linkOf.setAccessible(true);
        RectF appWindows = (RectF) linkOf.invoke(panel, cr, top, s);
        panel.handlePointer(appWindows.centerX(), appWindows.centerY(), false);
        check(intField(panel, "focus") == 1, "Pointer on App windows lights it");
        count += crop(panel, folder, "target-hover", selector, s);
        Method dropdown = DisplayModePanel.class.getDeclaredMethod("ruleDropdownBounds", int.class, float.class,
                float.class, float.class, float.class);
        dropdown.setAccessible(true);
        reset(panel, 0);
        Method shiftOf = DisplayModePanel.class.getDeclaredMethod("windowShift");
        shiftOf.setAccessible(true);
        // The distance section sits higher with the old shape row gone.
        RectF rule = (RectF) dropdown.invoke(null, 6, cl, cr, top - (float) shiftOf.invoke(panel) * s, s);
        panel.handlePointer(rule.centerX(), rule.centerY(), false);
        check(intField(panel, "focus") == 6, "Pointer on the distance dropdown lights it");
        count += crop(panel, folder, "dropdown-hover", new RectF(cl, rule.top, cr, rule.bottom), s);
        Method shadeOf = DisplayModePanel.class.getDeclaredMethod("targetPickerShade", float.class, float.class,
                float.class, float.class);
        shadeOf.setAccessible(true);
        Method rowOf = DisplayModePanel.class.getDeclaredMethod("targetPickerRow", RectF.class, int.class, float.class);
        rowOf.setAccessible(true);
        RectF shade = (RectF) shadeOf.invoke(panel, left, 760f * s, top, s);
        RectF row1 = (RectF) rowOf.invoke(panel, shade, 1, s);
        reset(panel, 0);
        set(panel, "targetPickerOpen", true);
        panel.handlePointer(row1.left + 120f * s, row1.centerY(), false);
        check(intField(panel, "pointerHoverPickerIndex") == 1, "Pointer on a window list row lights it");
        count += crop(panel, folder, "list-hover", new RectF(shade.left, row1.top - 20f * s, shade.right,
                row1.bottom + 20f * s), s);
        return count;
    }

    private int views(DisplayModePanel panel, File folder) throws Exception {
        int saved = 0;
        reset(panel, 0);
        set(panel, "targetPickerOpen", true);
        set(panel, "pointerActive", true);
        save(panel, new File(folder, "picker.png"), 1920, 1080);
        reset(panel, 0);
        set(panel, "distanceMenu", 6);
        set(panel, "distanceMenuIndex", 2);
        set(panel, "pointerActive", true);
        save(panel, new File(folder, "menu.png"), 1920, 1080);
        reset(panel, 1);
        set(panel, "draft", new DisplayModePanel.ModeState(3, true, false, "1920x1080x60", true));
        set(panel, "discardConfirmation", true);
        set(panel, "pointerActive", true);
        save(panel, new File(folder, "discard.png"), 1920, 1080);
        saved += 3;
        for (int page : new int[]{1, 0, 2}) {
            reset(panel, page);
            if (page == 1) {
                // Display: 3DoF and Multi-window applied (green), 3D chosen but not applied yet (blue).
                DisplayModePanel.ModeState state = new DisplayModePanel.ModeState(3, false, false, "1920x1080x60", true);
                set(panel, "actual", state);
                set(panel, "draft", new DisplayModePanel.ModeState(3, true, false, "1920x1080x60", true));
                save(panel, new File(folder, "display.png"), 1920, 1080);
                set(panel, "draft", state.copy());
                save(panel, new File(folder, "display-done.png"), 1920, 1080);
                saved += 2;
            } else {
                save(panel, new File(folder, page == 0 ? "window.png" : "hidden.png"), 1920, 1080);
                saved++;
            }
        }
        // Half side-by-side 3D: each eye gets 960 x 1080, so the panel draws smaller.
        reset(panel, 1);
        set(panel, "panelWidth", 960);
        save(panel, new File(folder, "display-sbs-eye.png"), 960, 1080);
        return saved + 1;
    }

    // ---- helpers ----------------------------------------------------------------------------------------------------
    private static int luma(Bitmap image, int x, int y) {
        int c = image.getPixel(Math.max(0, Math.min(image.getWidth() - 1, x)),
                Math.max(0, Math.min(image.getHeight() - 1, y)));
        return lumaOf(Color.red(c), Color.green(c), Color.blue(c));
    }

    static int lumaOf(int r, int g, int b) {
        return (r * 2126 + g * 7152 + b * 722) / 10000;
    }

    /** The panel colour around a point: a 9 x 9 average, so the fine frosted grain doesn't count as a change. */
    static int[] rgb(Bitmap image, int x, int y) {
        int r = 0, g = 0, b = 0, n = 0;
        for (int dy = -4; dy <= 4; dy++) {
            for (int dx = -4; dx <= 4; dx++) {
                int c = image.getPixel(Math.max(0, Math.min(image.getWidth() - 1, x + dx)),
                        Math.max(0, Math.min(image.getHeight() - 1, y + dy)));
                r += Color.red(c);
                g += Color.green(c);
                b += Color.blue(c);
                n++;
            }
        }
        return new int[]{r / n, g / n, b / n};
    }

    static int area(Bitmap image, int x, int y) {
        int[] c = rgb(image, x, y);
        return lumaOf(c[0], c[1], c[2]);
    }

    static Bitmap draw(DisplayModePanel panel, int width, int height) throws Exception {
        Method draw = DisplayModePanel.class.getDeclaredMethod("drawPanel", int.class, int.class);
        draw.setAccessible(true);
        return (Bitmap) draw.invoke(panel, width, height);
    }

    private static int crop(DisplayModePanel panel, File folder, String name, RectF screen, float s) throws Exception {
        Bitmap image = draw(panel, 1920, 1080);
        float left = (1920f - 760f * s) / 2f - 2f * s, top = (1080f - PopupControlLayout.MAX_CARD_HEIGHT * s) / 2f - 2f * s;
        int pad = Math.round(14f * s);
        int x0 = Math.max(0, Math.round(screen.left - left) - pad), y0 = Math.max(0, Math.round(screen.top - top) - pad);
        int x1 = Math.min(image.getWidth(), Math.round(screen.right - left) + pad);
        int y1 = Math.min(image.getHeight(), Math.round(screen.bottom - top) + pad);
        Bitmap part = Bitmap.createBitmap(image, x0, y0, x1 - x0, y1 - y0);
        try (FileOutputStream out = new FileOutputStream(new File(folder, name + ".png"))) {
            if (!part.compress(Bitmap.CompressFormat.PNG, 100, out)) throw new AssertionError("PNG " + name);
        } finally {
            part.recycle();
        }
        return 1;
    }

    static void save(DisplayModePanel panel, File file, int width, int height) throws Exception {
        // drawPanel reuses one frame; copy before writing so the next draw can't change it.
        Bitmap copy = draw(panel, width, height).copy(Bitmap.Config.ARGB_8888, false);
        try (FileOutputStream out = new FileOutputStream(file)) {
            if (!copy.compress(Bitmap.CompressFormat.PNG, 100, out)) throw new AssertionError("PNG " + file);
        } finally {
            copy.recycle();
        }
    }

    static Display.Mode mode(int id, int width, int height, float rate) throws Exception {
        return (Display.Mode) org.lsposed.hiddenapibypass.HiddenApiBypass.newInstance(
                Display.Mode.class, id, width, height, rate);
    }

    static void set(DisplayModePanel panel, String name, Object value) throws Exception {
        Field field = DisplayModePanel.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(panel, value);
    }

    static Object field(DisplayModePanel panel, String name) throws Exception {
        Field field = DisplayModePanel.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(panel);
    }

    static int intField(DisplayModePanel panel, String name) throws Exception {
        return (Integer) field(panel, name);
    }

    static boolean boolField(DisplayModePanel panel, String name) throws Exception {
        return (Boolean) field(panel, name);
    }

    static void reset(DisplayModePanel panel, int page) throws Exception {
        DisplayModePanel.ModeState state = new DisplayModePanel.ModeState(3, false, false, "1920x1080x60", true);
        set(panel, "actual", state);
        set(panel, "draft", state.copy());
        set(panel, "visible", true);
        set(panel, "applying", false);
        set(panel, "discardConfirmation", false);
        set(panel, "targetPickerOpen", false);
        set(panel, "page", page);
        set(panel, "panelWidth", 1920);
        set(panel, "panelHeight", 1080);
        set(panel, "panelDisplayId", 23);
        set(panel, "actionDisplayId", 25);
        set(panel, "selectedWindowIndex", 0);
        set(panel, "actualWindowLayout", DisplayModePanel.LAYOUT_WIDE);
        set(panel, "draftWindowLayout", DisplayModePanel.LAYOUT_WIDE);
        set(panel, "openingWindowDistance", 3.0f);
        set(panel, "draftWindowDistance", 3.0f);
        set(panel, "distancePreviewed", false);
        set(panel, "ruleKnown", true);
        set(panel, "openingRuleApply", true);
        set(panel, "draftRuleApply", true);
        set(panel, "temporaryDistance", false);
        set(panel, "openingRuleTiming", WindowSceneControl.TIMING_EVERY_WINDOW);
        set(panel, "draftRuleTiming", WindowSceneControl.TIMING_EVERY_WINDOW);
        set(panel, "distanceMenu", 0);
        set(panel, "focus", -1);
        set(panel, "pointerActive", false);
        set(panel, "closeFocused", false);
        set(panel, "inputToggleFocused", false);
        set(panel, "dpadNavigationEnabled", false);
        set(panel, "appsFocused", false);
        set(panel, "openToolkitFocused", false);
        set(panel, "statusMessage", null);
        set(panel, "pointerHoverToken", -1);
        set(panel, "pointerHoverTab", -1);
        set(panel, "pickerIndex", 0);
        set(panel, "pointerHoverPickerIndex", -1);
        set(panel, "pointerHoverPickerClose", -1);
        set(panel, "pointerHoverCloseAll", false);
        set(panel, "pickerCloseFocused", false);
        set(panel, "closeAllFocused", false);
        set(panel, "discardHover", -1);
        set(panel, "discardFocus", 0);
        set(panel, "distanceMenuIndex", 0);
        set(panel, "pointerHoverMenuIndex", -1);
        set(panel, "selectionArmed", false);
    }

    private void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
        checks++;
    }
}
