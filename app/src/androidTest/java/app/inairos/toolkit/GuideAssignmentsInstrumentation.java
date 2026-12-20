package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Bundle;

/** Owned emulator settings only. Reads guide data without a backend or input action. */
public final class GuideAssignmentsInstrumentation extends Instrumentation {
    private int checks;
    private boolean cycleOnly;

    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        cycleOnly = args != null && "volumeCycle".equals(args.getString("fixture"));
        start();
    }
    @Override public void onStart() {
        Bundle result = new Bundle();
        try {
            check("1".equals(Class.forName("android.os.SystemProperties").getMethod("get", String.class)
                    .invoke(null, "ro.kernel.qemu")) && Build.MODEL.contains("sdk") && Build.VERSION.SDK_INT == 35,
                    "Owned API35 emulator only");
            Context base = getTargetContext();
            Context owner = new ContextWrapper(base) {
                @Override public Context getApplicationContext() { return this; }
                @Override public Context createDeviceProtectedStorageContext() { return this; }
                @Override public SharedPreferences getSharedPreferences(String name, int mode) {
                    return base.getSharedPreferences("guide567_fixture_" + name, mode);
                }
            };
            boolean knownExternalMode = ExternalShortcutPolicy.validMode(
                    WindowSceneControl.currentMode(owner));
            check(!ControlOverlayService.isRunning() && !rikka.shizuku.Shizuku.pingBinder(), "No protected backend");
            if (cycleOnly) {
                AppPreferences.ShortcutAction action = AppPreferences.ShortcutAction.GESTURE_CONTROLS;
                AppPreferences.setCenterVolumeAction(owner, false, action);
                GuideAssignments state = GuideAssignments.read(owner, false);
                check(state.centerVolume.equals("Cycle gesture modes"), "Guide names the assigned cycle");
                checkCycleDirections(state);
                String detail = ShortcutActionChoices.detail(action, ShortcutActionChoices.SOURCE_CENTER_VOLUME);
                check(detail.contains("Volume Up selects the previous mode")
                                && detail.contains("Volume Down selects the next mode"),
                        "Remapping directions agree with the Guide");
                result.putString("result", "PASS: Guide and remapping show the corrected gesture cycle directions");
                finish(-1, result);
                return;
            }
            for (boolean external : new boolean[]{false, true}) {
                for (AppPreferences.HomeAction action : AppPreferences.HomeAction.values()) {
                    if (external) AppPreferences.setExternalHomeAction(owner, action);
                    else AppPreferences.setStandaloneHomeAction(owner, action);
                    GuideAssignments state = GuideAssignments.read(owner, external);
                    AppPreferences.HomeAction expectedHome = !external
                            && (action == AppPreferences.HomeAction.SYSTEM_ASSISTANT
                                || action == AppPreferences.HomeAction.TOGGLE_AI3D)
                            ? AppPreferences.HomeAction.NONE : action;
                    check(state.external == external
                            && state.home.equals(external && !knownExternalMode
                                    ? "Check Button & touch remapping" : expectedHome.label),
                            "Safe saved Home assignment: " + action);
                }
                for (AppPreferences.ShortcutAction action : AppPreferences.ShortcutAction.values()) {
                    AppPreferences.setCenterHomeAction(owner, external, action);
                    AppPreferences.setCenterVolumeAction(owner, external, action);
                    GuideAssignments state = GuideAssignments.read(owner, external);
                    AppPreferences.ShortcutAction expected = action == AppPreferences.ShortcutAction.NONE
                            || (!external
                                && (action == AppPreferences.ShortcutAction.SYSTEM_ASSISTANT
                                    || action == AppPreferences.ShortcutAction.TOGGLE_AI3D))
                            ? AppPreferences.ShortcutAction.NATIVE_DEFAULT : action;
                    String expectedCenter = external && !knownExternalMode
                            ? "Check Button & touch remapping" : expected.label;
                    String expectedVolume = expected == AppPreferences.ShortcutAction.GESTURE_CONTROLS
                            && (!external || knownExternalMode) ? "Cycle gesture modes" : expectedCenter;
                    check(state.centerHome.equals(expectedCenter)
                            && state.centerVolume.equals(expectedVolume),
                            "Safe saved center assignment: " + action);
                    if (external && !knownExternalMode)
                        check(state.volumeHint.contains("Open Button & touch remapping"),
                                "Unknown window mode does not invent an assignment");
                    else if (action == AppPreferences.ShortcutAction.GESTURE_CONTROLS)
                        checkCycleDirections(state);
                    else if (expected == AppPreferences.ShortcutAction.NATIVE_DEFAULT)
                        check(state.volumeHint.contains("default button behavior"), "Default is native, not no action");
                    else check(state.volumeHint.contains("uses Volume Up") && !state.volumeHint.contains("Volume Down"), "Other custom actions use Up");
                }
            }
            check(!AppPreferences.ShortcutAction.NONE.label.equals(AppPreferences.ShortcutAction.NATIVE_DEFAULT.label), "None and default labels differ");
            AppPreferences.setExternalHomeAction(owner, AppPreferences.HomeAction.WINDOW_CONTROLS);
            AppPreferences.setStandaloneHomeAction(owner, AppPreferences.HomeAction.PREFERRED_WIDGET);
            var main = owner.getSharedPreferences("inair_os_toolkit", 0);
            var shortcuts = owner.getSharedPreferences("toolkit_shortcut", 0);
            for (int mask = 0; mask < 4; mask++) {
                StandbyShortcutSettings.save(owner, (mask & 1) != 0);
                WidgetScreenshotSettings.save(owner, (mask & 2) != 0);
                var before = main.getAll();
                var beforeShortcuts = shortcuts.getAll();
                for (boolean external : new boolean[]{true, false}) {
                    GuideAssignments state = GuideAssignments.read(owner, external);
                    check(state.serviceEnabled == ((mask & 1) != 0) && state.screenshotEnabled == ((mask & 2) != 0), "Saved shortcut flags only, not live availability");
                    check(state.home.equals(external && !knownExternalMode
                            ? "Check Button & touch remapping"
                            : (external ? AppPreferences.HomeAction.WINDOW_CONTROLS
                                    : AppPreferences.HomeAction.PREFERRED_WIDGET).label),
                            "Profile preview reads its own saved action");
                }
                check(before.equals(main.getAll()) && beforeShortcuts.equals(shortcuts.getAll()), "Reading both profiles never writes preferences");
            }
            check(!ControlOverlayService.isRunning() && !PrivilegeBridge.get(owner).isConnected(), "Guide data never starts protected controls");
            result.putString("result", "PASS: " + checks + " exact dual-profile assignment labels, mapping-specific hints, optional shortcut flags and read-only preview checks; owned emulator only");
            finish(-1, result);
        } catch (Throwable failure) {
            result.putString("result", "FAIL: " + android.util.Log.getStackTraceString(failure)); finish(0, result);
        }
    }
    private void checkCycleDirections(GuideAssignments state) {
        check(state.volumeHint.contains("Volume Up for the previous mode")
                        && state.volumeHint.contains("Volume Down for the next mode"),
                "Both mode directions only when assigned");
    }

    private void check(boolean value, String message) { checks++; if (!value) throw new AssertionError(message); }
}
