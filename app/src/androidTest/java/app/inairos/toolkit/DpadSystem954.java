package app.inairos.toolkit;

import android.content.Context;
import android.view.Display;
import android.view.View;

import java.lang.reflect.Field;
import java.util.List;

/**
 * On Window Controls' Display page with the D-pad, left/right picks that side of a row (it flipped the
 * row either way) and the double-tap OK confirms it and moves to Apply instead of flipping it back (a 3DoF chosen with
 * right came back as 0DoF). Fake capabilities and backend only; never attaches a window. Runs on the main thread.
 */
final class DpadSystem954 {
    private final Context context;
    private DisplayModePanel panel;
    private int checks;

    DpadSystem954(Context context) { this.context = context; }

    private void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        checks++;
    }

    private void set(String name, Object value) throws Exception {
        Field field = DisplayModePanel.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(panel, value);
    }

    private Object get(String name) throws Exception {
        Field field = DisplayModePanel.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(panel);
    }

    private static Display.Mode mode(int id, int width, int height, float rate) throws Exception {
        return (Display.Mode) org.lsposed.hiddenapibypass.HiddenApiBypass.newInstance(Display.Mode.class, id, width, height, rate);
    }

    private DisplayModePanel.ModeState draft() throws Exception { return (DisplayModePanel.ModeState) get("draft"); }

    private void reset(boolean xr, String resolution) throws Exception {
        Display.Mode hd = mode(1, 1920, 1080, 60), fourK = mode(2, 3840, 2160, 30);
        var capabilities = new DisplayModePanel.DisplayCapabilities(42, xr ? "Synthetic XR" : "Synthetic HDMI", hd,
                new Display.Mode[]{hd, fourK}, xr, true);
        var state = new DisplayModePanel.ModeState(0, false, false, resolution, xr);
        set("actual", state);
        set("draft", state.copy());
        set("capabilities", capabilities);
        set("pendingCapabilities", null);
        set("page", 1);
        set("focus", 1);
        set("visible", true);
        set("applying", false);
        set("pointerActive", false);
        set("closeFocused", false);
        set("inputToggleFocused", false);
        set("dpadNavigationEnabled", true);
        set("panelWidth", 1920);
        set("panelHeight", 1080);
        set("panelDisplayId", 23);
        set("actionDisplayId", 25);
    }

    private void right() { panel.navigate(RawPodInputController.MENU_RIGHT); }
    private void left() { panel.navigate(RawPodInputController.MENU_LEFT); }
    private void ok() { panel.select(); panel.select(); }

    int run() throws Exception {
        panel = new DisplayModePanel(context, new DisplayModePanel.Host() {
            public int[] getTargetDisplayInfo() { return new int[]{25, 1920, 1080}; }
            public DisplayModePanel.DisplayCapabilities getDisplayCapabilities() { throw new AssertionError("Native capability query"); }
            public List<DisplayModePanel.WindowTarget> getAppWindows() { return List.of(); }
            public int getPreferredWindowLayout(DisplayModePanel.WindowTarget target) { return 0; }
            public boolean applyWindowLayout(DisplayModePanel.WindowTarget target, int layout) { throw new AssertionError("Layout"); }
            public boolean relaunchWindow(DisplayModePanel.WindowTarget target) { throw new AssertionError("App launch"); }
            public boolean isDpadNavigationEnabled() { return true; }
            public void onDpadNavigationRequested(boolean enabled) { throw new AssertionError("Input mutation"); }
            public void onDismissRequested(DisplayModePanel.DismissReason reason) { throw new AssertionError("Dismissed"); }
            public void onHaptic(int type) {}
            public void onDpadSelectArmed() {}
            public void onResultReady(String title, String detail) { throw new AssertionError("Applied"); }
        }, new DisplayModePanel.ModeBackend() {
            public DisplayModePanel.ModeState read() { throw new AssertionError("Native state read"); }
            public void prepare(boolean reconnect) { throw new AssertionError("Native preparation"); }
            public boolean write(DisplayModePanel.ModeState state) { throw new AssertionError("Settings mutation"); }
            public void transition(boolean reconnect) { throw new AssertionError("Display transition"); }
        });
        panel.setNativePointerView(new View(context));

        // Glasses: Tracking mode 0DoF | 3DoF.
        reset(true, "1920x1080x60");
        right();
        check(draft().dof == 3, "Right picks 3DoF");
        right();
        check(draft().dof == 3, "Right again stays on 3DoF (it used to flip back)");
        left();
        check(draft().dof == 0, "Left picks 0DoF");
        left();
        check(draft().dof == 0, "Left again stays on 0DoF");
        right();
        ok();
        int[] state = panel.systemDraftForTest();
        check(state[0] == 3 && state[3] == 5, "OK keeps 3DoF and moves to Apply: dof " + state[0] + " focus " + state[3]);
        check(String.valueOf(get("statusMessage")).startsWith("Selected"), "It says the choice is selected");
        // Display mode 2D | 3D.
        set("focus", 2);
        right();
        check(draft().is3d, "Right picks 3D");
        ok();
        check(draft().is3d && panel.systemDraftForTest()[3] == 5, "OK keeps 3D");
        set("focus", 2);
        left();
        check(!draft().is3d, "Left picks 2D");
        // Window mode Single | Multi.
        set("focus", 3);
        left();
        check(draft().single, "Left picks Single");
        right();
        check(!draft().single, "Right picks Multi");
        ok();
        check(!draft().single && panel.systemDraftForTest()[3] == 5, "OK keeps Multi");

        // HDMI or Miracast: 2D row and 3D row, 1080p | 4K.
        reset(false, "1920x1080x60");
        right();
        check("3840x2160x30".equals(draft().resolution) && !draft().is3d, "2D row: right picks 2D 4K");
        right();
        check("3840x2160x30".equals(draft().resolution), "Right again stays on 4K");
        left();
        check("1920x1080x60".equals(draft().resolution) && !draft().is3d, "Left picks 2D 1080p");
        set("focus", 2);
        right();
        check("3840x2160x30".equals(draft().resolution) && draft().is3d, "3D row: right picks 3D 4K");
        ok();
        check(draft().is3d && "3840x2160x30".equals(draft().resolution) && panel.systemDraftForTest()[3] == 5,
                "OK keeps 3D 4K and moves to Apply");
        return checks;
    }
}
