package app.inairos.toolkit;

import android.app.Instrumentation;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.RectF;
import android.view.Display;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;

/**
 * Window controls popup, "Use Pod touchscreen as D-pad in this popup" row: the same card in both states (the switch
 * shows on or off), the app's off switch (dark knob on a gray track), the D-pad icon (gray off, blue on), a gray-white
 * line when on (amber while a selection waits), and a clear gap before the switch. Reads pixels of the real panel
 * picture; synthetic display and windows, no helper or backend.
 */
final class DpadCard1080Checks {
    private static final int W = 1920, H = 1080;
    private static final int OFF_TRACK = Color.rgb(116, 124, 136), OFF_KNOB = Color.rgb(38, 42, 48);
    private static final int ON_TRACK = Color.rgb(47, 125, 244), ON_KNOB = Color.rgb(245, 247, 250);
    private static final int GRAY = Color.rgb(176, 185, 197), BLUE_BRIGHT = Color.rgb(102, 166, 255);
    private static final int ON_TEXT = Color.rgb(206, 211, 219), WARNING = Color.rgb(255, 208, 115);

    private static void require(boolean ok, String why) { if (!ok) throw new AssertionError(why); }

    private static <T> T onMain(Instrumentation test, Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        test.runOnMainSync(task);
        return task.get();
    }

    private static void set(Object o, String name, Object value) throws Exception {
        Field f = DisplayModePanel.class.getDeclaredField(name);
        f.setAccessible(true);
        f.set(o, value);
    }

    private static Object get(Object o, String name) throws Exception {
        Field f = DisplayModePanel.class.getDeclaredField(name);
        f.setAccessible(true);
        return f.get(o);
    }

    private static Object invoke(Object o, String name, Class<?>[] types, Object... args) throws Exception {
        Method m = DisplayModePanel.class.getDeclaredMethod(name, types);
        m.setAccessible(true);
        return m.invoke(o, args);
    }

    private static int diff(int a, int b) {
        return Math.max(Math.abs(Color.red(a) - Color.red(b)),
                Math.max(Math.abs(Color.green(a) - Color.green(b)), Math.abs(Color.blue(a) - Color.blue(b))));
    }

    /** Pixels in the box within {@code tolerance} of the color. */
    private static int count(Bitmap image, RectF box, int color, int tolerance) {
        int n = 0;
        for (int y = Math.max(0, (int) box.top); y < Math.min(image.getHeight(), (int) Math.ceil(box.bottom)); y++)
            for (int x = Math.max(0, (int) box.left); x < Math.min(image.getWidth(), (int) Math.ceil(box.right)); x++)
                if (diff(image.getPixel(x, y), color) <= tolerance) n++;
        return n;
    }

    /** Light pixels (text) in the box. */
    private static int light(Bitmap image, RectF box) {
        int n = 0;
        for (int y = Math.max(0, (int) box.top); y < Math.min(image.getHeight(), (int) Math.ceil(box.bottom)); y++)
            for (int x = Math.max(0, (int) box.left); x < Math.min(image.getWidth(), (int) Math.ceil(box.right)); x++) {
                int c = image.getPixel(x, y);
                if (Color.red(c) + Color.green(c) + Color.blue(c) > 330) n++;
            }
        return n;
    }

    static String run(Instrumentation test) throws Exception {
        return onMain(test, () -> {
            DisplayModePanel p = new DisplayModePanel(test.getTargetContext(), null);
            try { return check(test, p); } finally { p.destroy(); }
        });
    }

    @SuppressWarnings("unchecked")
    private static String check(Instrumentation test, DisplayModePanel p) throws Exception {
        Display.Mode hd = (Display.Mode) org.lsposed.hiddenapibypass.HiddenApiBypass.newInstance(Display.Mode.class, 1, 1920, 1080, 60f);
        Display.Mode fourK = (Display.Mode) org.lsposed.hiddenapibypass.HiddenApiBypass.newInstance(Display.Mode.class, 3, 3840, 2160, 30f);
        List<DisplayModePanel.WindowTarget> windows = (List<DisplayModePanel.WindowTarget>) get(p, "windows");
        windows.add(new DisplayModePanel.WindowTarget(25, 101, "synthetic.one", "synthetic.one/.Main", "Example app", 1080, 810, true, false));
        set(p, "selectedWindowIndex", 0); set(p, "actualWindowLayout", 1); set(p, "draftWindowLayout", 2);
        set(p, "capabilities", new DisplayModePanel.DisplayCapabilities(42, "Example HDMI display", hd, new Display.Mode[]{hd, fourK}, false, true));
        set(p, "pendingCapabilities", null);
        DisplayModePanel.ModeState actual = new DisplayModePanel.ModeState(0, false, true, "1920x1080x60", true);
        set(p, "actual", actual); set(p, "draft", actual.copy()); set(p, "page", 0);
        set(p, "statusMessage", "Live system state");

        float s = (Float) invoke(p, "panelScale", new Class[]{int.class, int.class}, W, H);
        float left = 2f * s, top = 2f * s;
        RectF row = new RectF(left + 32f * s, top + PopupControlLayout.DPAD_TOP * s,
                left + (760f - 32f) * s, top + PopupControlLayout.DPAD_BOTTOM * s);
        RectF sw = new RectF(row.right - 92f * s, row.top + PopupControlLayout.DPAD_SWITCH_INSET * s,
                row.right - 16f * s, row.bottom - PopupControlLayout.DPAD_SWITCH_INSET * s);
        RectF icon = new RectF(row.left + 19f * s, row.centerY() - 15f * s, row.left + 49f * s, row.centerY() + 15f * s);
        RectF hint = new RectF(row.left + 62f * s, top + (PopupControlLayout.DPAD_HINT - 15f) * s,
                sw.left - 20f * s, top + (PopupControlLayout.DPAD_HINT + 5f) * s);
        RectF gap = new RectF(sw.left - 20f * s + 1f, row.top + 4f * s, sw.left - 1f, row.bottom - 4f * s);
        int knobY = Math.round(sw.centerY()), knobLeft = Math.round(sw.left + 18f * s), knobRight = Math.round(sw.right - 18f * s);
        int cardX = Math.round(row.right - 110f * s), cardY = Math.round(row.top + 6f * s);

        set(p, "dpadNavigationEnabled", false);
        Bitmap off = (Bitmap) invoke(p, "drawPanel", new Class[]{int.class, int.class}, W, H);
        off = off.copy(Bitmap.Config.ARGB_8888, false);
        set(p, "dpadNavigationEnabled", true);
        Bitmap on = (Bitmap) invoke(p, "drawPanel", new Class[]{int.class, int.class}, W, H);
        on = on.copy(Bitmap.Config.ARGB_8888, false);
        set(p, "selectionArmed", true); set(p, "inputToggleFocused", true);
        Bitmap armed = (Bitmap) invoke(p, "drawPanel", new Class[]{int.class, int.class}, W, H);
        armed = armed.copy(Bitmap.Config.ARGB_8888, false);
        set(p, "selectionArmed", false);
        try {
            require(diff(off.getPixel(knobLeft, knobY), OFF_KNOB) <= 6, "Off knob is the app's dark knob");
            require(diff(off.getPixel(knobRight, knobY), OFF_TRACK) <= 6, "Off track is the app's solid gray");
            require(diff(on.getPixel(knobRight, knobY), ON_KNOB) <= 6, "On knob is white");
            require(diff(on.getPixel(knobLeft, knobY), ON_TRACK) <= 6, "On track is blue");
            require(diff(off.getPixel(cardX, cardY), on.getPixel(cardX, cardY)) <= 2,
                    "The card is the same in both states (off " + Integer.toHexString(off.getPixel(cardX, cardY))
                            + ", on " + Integer.toHexString(on.getPixel(cardX, cardY)) + ")");
            require(count(off, icon, GRAY, 24) >= 12 && count(off, icon, BLUE_BRIGHT, 30) == 0, "Gray D-pad icon while off");
            require(count(on, icon, BLUE_BRIGHT, 24) >= 12, "Blue D-pad icon while on");
            require(count(off, hint, GRAY, 30) >= 8, "Gray line while off");
            require(count(on, hint, ON_TEXT, 30) >= 8 && count(on, hint, BLUE_BRIGHT, 30) == 0, "Gray-white line while on, no blue");
            require(count(armed, hint, WARNING, 30) >= 8, "Amber line while a selection waits");
            for (Bitmap image : new Bitmap[]{off, on, armed})
                require(light(image, gap) == 0, "A clear gap before the switch");
            require("Swipe and tap on the Pod instead of pointing".equals(DisplayModePanel.DPAD_OFF_HINT), "Off line text");
            File folder = new File(test.getTargetContext().getExternalFilesDir(null), "audit/dpad1080");
            require(folder.isDirectory() || folder.mkdirs(), "Preview directory");
            String[] names = {"off", "on", "armed"};
            Bitmap[] images = {off, on, armed};
            for (int i = 0; i < 3; i++)
                try (FileOutputStream out = new FileOutputStream(new File(folder, names[i] + ".png"))) {
                    require(images[i].compress(Bitmap.CompressFormat.PNG, 100, out), "Preview saved");
                }
        } finally {
            off.recycle(); on.recycle(); armed.recycle();
        }
        return "D-pad row: same card on and off, app switch colors, icon gray/blue, gray-white or amber line, gap before the switch";
    }
}
