package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.graphics.Bitmap;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;

/**
 * Emulator-only renders of the Window controls popup with INAIR OS Toolkit as the target window,
 * for comparing the Open INAIR OS Toolkit row and the Target window row. Pass -e label NAME.
 */
public final class BrandMarkMockupInstrumentation extends Instrumentation {
    private Bundle arguments;

    @Override public void onCreate(Bundle arguments) {
        this.arguments = arguments;
        super.onCreate(arguments);
        start();
    }

    @Override public void onStart() {
        Bundle out = new Bundle();
        Throwable[] error = {null};
        try {
            if (!(Build.MODEL.contains("sdk") || Build.FINGERPRINT.contains("generic")))
                throw new AssertionError("Isolated emulator required");
            String label = arguments == null ? "draft" : arguments.getString("label", "draft");
            Context context = getTargetContext();
            runOnMainSync(() -> {
                try { render(context, label); } catch (Throwable t) { error[0] = t; }
            });
            if (error[0] != null) throw error[0];
            out.putString("result", "PASS: rendered " + label);
            finish(-1, out);
        } catch (Throwable t) {
            out.putString("result", "FAIL: " + android.util.Log.getStackTraceString(t));
            finish(0, out);
        }
    }

    private static void set(Object target, String name, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    private static Object get(Object target, String name) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(target);
    }

    private static void render(Context context, String label) throws Exception {
        DisplayModePanel panel = new DisplayModePanel(context, new DisplayModePanel.Host() {
            public int[] getTargetDisplayInfo() { return new int[]{25, 810, 1080}; }
            public DisplayModePanel.DisplayCapabilities getDisplayCapabilities() { throw new AssertionError("Native read"); }
            public List<DisplayModePanel.WindowTarget> getAppWindows() { return List.of(); }
            public int getPreferredWindowLayout(DisplayModePanel.WindowTarget target) { return 1; }
            public boolean applyWindowLayout(DisplayModePanel.WindowTarget target, int layout) { throw new AssertionError("Apply"); }
            public boolean relaunchWindow(DisplayModePanel.WindowTarget target) { throw new AssertionError("Launch"); }
            public float readPreferredWindowDistance() { return 7f; }
            public boolean previewWindowDistance(float value) { return true; }
            public boolean isDpadNavigationEnabled() { return false; }
            public void onDpadNavigationRequested(boolean enabled) { throw new AssertionError("Input mode"); }
            public void onDismissRequested(DisplayModePanel.DismissReason reason) { }
            public void onHaptic(int type) { }
            public void onDpadSelectArmed() { }
            public void onResultReady(String title, String detail) { throw new AssertionError("Apply result"); }
        }, new DisplayModePanel.ModeBackend() {
            public DisplayModePanel.ModeState read() { throw new AssertionError("Native read"); }
            public void prepare(boolean reconnect) { throw new AssertionError("Native prepare"); }
            public boolean write(DisplayModePanel.ModeState state) { throw new AssertionError("Native write"); }
            public void transition(boolean reconnect) { throw new AssertionError("Display transition"); }
        });
        panel.setNativePointerView(new View(context));
        @SuppressWarnings("unchecked") List<DisplayModePanel.WindowTarget> windows =
                (List<DisplayModePanel.WindowTarget>) get(panel, "windows");
        windows.add(new DisplayModePanel.WindowTarget(25, 1, "app.inairos.toolkit",
                "app.inairos.toolkit.MainActivity", "INAIR OS Toolkit", 1440, 1080, true, false));
        set(panel, "selectedWindowIndex", 0);
        set(panel, "draftWindowLayout", 1);
        Method draw = DisplayModePanel.class.getDeclaredMethod("drawPanel", int.class, int.class);
        draw.setAccessible(true);
        for (int[] size : new int[][]{{1920, 1080}, {810, 1080}}) {
            for (boolean hover : new boolean[]{false, true}) {
                DisplayModePanel.ModeState state = new DisplayModePanel.ModeState(0, false, true, "1920x1080x60", true);
                set(panel, "actual", state); set(panel, "draft", state.copy()); set(panel, "page", 0);
                set(panel, "visible", true); set(panel, "applying", false); set(panel, "discardConfirmation", false);
                set(panel, "targetPickerOpen", false); set(panel, "openToolkitFocused", hover);
                set(panel, "panelWidth", size[0]); set(panel, "panelHeight", size[1]);
                Bitmap frame = (Bitmap) draw.invoke(panel, size[0], size[1]);
                File file = new File(context.getCacheDir(), "brand-" + label + "-" + size[0] + "x" + size[1]
                        + (hover ? "-hover" : "") + ".png");
                try (FileOutputStream stream = new FileOutputStream(file)) {
                    if (!frame.compress(Bitmap.CompressFormat.PNG, 100, stream)) throw new AssertionError("PNG");
                } finally { frame.recycle(); }
            }
        }
        panel.hide();
    }
}
