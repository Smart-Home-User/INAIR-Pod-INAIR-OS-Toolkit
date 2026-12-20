package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Bundle;
import org.json.JSONObject;
import java.nio.charset.StandardCharsets;

/** Synthetic settings only; never runs a controller or privileged helper. */
public final class ExternalModeAssignmentsInstrumentation extends Instrumentation {
    @Override public void onCreate(Bundle args) { super.onCreate(args); start(); }

    @Override public void onStart() {
        Bundle result = new Bundle();
        try {
            check(Build.MODEL.contains("sdk") || Build.FINGERPRINT.contains("generic"),
                    "Isolated emulator required");
            Context base = getTargetContext();
            Context fixture = new ContextWrapper(base) {
                @Override public Context getApplicationContext() { return this; }
                @Override public Context createDeviceProtectedStorageContext() { return this; }
                @Override public SharedPreferences getSharedPreferences(String name, int mode) {
                    return base.getSharedPreferences("mode534_fixture_" + name, mode);
                }
            };
            SharedPreferences prefs = fixture.getSharedPreferences("inair_os_toolkit", 0);
            check(prefs.edit().clear().putBoolean("controller_requested", false)
                    .putString("controller_state", "STOPPED")
                    .putString("home_external_action", "WINDOW_CONTROLS")
                    .putString("bottom_hold_action", "RECENTER_VIEW")
                    .putBoolean("bottom_center_recenter", true).commit(), "fixture setup");

            check(AppPreferences.getExternalActionCode(fixture, ExternalShortcutPolicy.MULTI,
                    ExternalShortcutPolicy.BOTTOM_HOLD)
                    == AppPreferences.ShortcutAction.RECENTER_VIEW.code,
                    "Legacy Multi-window Recenter survives upgrade");
            check(AppPreferences.getExternalActionCode(fixture, ExternalShortcutPolicy.SINGLE,
                    ExternalShortcutPolicy.BOTTOM_HOLD)
                    == AppPreferences.ShortcutAction.NONE.code,
                    "Single-window cannot inherit Recenter");
            check(AppPreferences.HomeAction.RECENTER_VIEW.code
                    == AppPreferences.ShortcutAction.RECENTER_VIEW.code,
                    "Long Home and shortcut scene-recenter dispatch codes stay aligned");
            for (int source = ExternalShortcutPolicy.LONG_HOME;
                    source <= ExternalShortcutPolicy.RIGHT_HOLD; source++) {
                check(ExternalShortcutPolicy.safeAction(ExternalShortcutPolicy.MULTI, source,
                        AppPreferences.ShortcutAction.RECENTER_VIEW.code)
                        == AppPreferences.ShortcutAction.RECENTER_VIEW.code,
                        "Scene recenter accepted in Multi-window source=" + source);
                check(ExternalShortcutPolicy.safeAction(ExternalShortcutPolicy.SINGLE, source,
                        AppPreferences.ShortcutAction.RECENTER_VIEW.code)
                        != AppPreferences.ShortcutAction.RECENTER_VIEW.code,
                        "Scene recenter rejected in Single-window source=" + source);
                AppPreferences.setExternalActionCode(fixture, ExternalShortcutPolicy.MULTI,
                        source, AppPreferences.ShortcutAction.RECENTER_VIEW.code);
                check(AppPreferences.getExternalActionCode(fixture, ExternalShortcutPolicy.MULTI,
                        source) == AppPreferences.ShortcutAction.RECENTER_VIEW.code,
                        "Scene recenter assignment survives readback source=" + source);
                check(ExternalShortcutPolicy.safeAction(ExternalShortcutPolicy.MULTI, source,
                        AppPreferences.ShortcutAction.TOGGLE_APP_FULLSCREEN.code)
                        == AppPreferences.ShortcutAction.TOGGLE_APP_FULLSCREEN.code,
                        "Fullscreen toggle accepted in Multi-window source=" + source);
                check(ExternalShortcutPolicy.safeAction(ExternalShortcutPolicy.SINGLE, source,
                        AppPreferences.ShortcutAction.TOGGLE_APP_FULLSCREEN.code)
                        != AppPreferences.ShortcutAction.TOGGLE_APP_FULLSCREEN.code,
                        "Fullscreen toggle rejected in Single-window source=" + source);
            }
            SettingsBackup.Snapshot recenterSaved = SettingsBackup.capture(fixture);
            AppPreferences.resetExternalActions(fixture, ExternalShortcutPolicy.MULTI);
            SettingsBackup.restore(fixture, recenterSaved);
            for (int source = ExternalShortcutPolicy.LONG_HOME;
                    source <= ExternalShortcutPolicy.RIGHT_HOLD; source++) {
                check(AppPreferences.getExternalActionCode(fixture, ExternalShortcutPolicy.MULTI,
                        source) == AppPreferences.ShortcutAction.RECENTER_VIEW.code,
                        "Scene recenter backup restores source=" + source);
            }
            check(rejectsBackupSetting("inair_os_toolkit/home_external_action_single",
                    "RECENTER_VIEW"), "Imported Single-window scene Recenter rejected");
            check(rejectsBackupSetting("inair_os_toolkit/center_side_external_action_multi",
                    "RECENTER_VIEW"), "Imported unknown shortcut source rejected");
            check(rejectsBackupSetting("inair_os_toolkit/home_external_action_multi",
                    "999"), "Imported unknown action code rejected");
            AppPreferences.setExternalActionCode(fixture, ExternalShortcutPolicy.MULTI,
                    ExternalShortcutPolicy.RIGHT_HOLD,
                    AppPreferences.ShortcutAction.TOGGLE_APP_FULLSCREEN.code);
            check(AppPreferences.getExternalActionCode(fixture, ExternalShortcutPolicy.MULTI,
                    ExternalShortcutPolicy.RIGHT_HOLD)
                    == AppPreferences.ShortcutAction.TOGGLE_APP_FULLSCREEN.code,
                    "Fullscreen edge assignment survives readback");
            AppPreferences.setExternalActionCode(fixture, ExternalShortcutPolicy.SINGLE,
                    ExternalShortcutPolicy.LONG_HOME, AppPreferences.HomeAction.LAUNCH_APP.code);
            AppPreferences.setExternalAppPackage(fixture, ExternalShortcutPolicy.SINGLE,
                    ExternalShortcutPolicy.LONG_HOME, "com.example.single");
            AppPreferences.setExternalActionCode(fixture, ExternalShortcutPolicy.MULTI,
                    ExternalShortcutPolicy.LONG_HOME, AppPreferences.HomeAction.NONE.code);
            check(AppPreferences.getExternalActionCode(fixture, ExternalShortcutPolicy.SINGLE,
                    ExternalShortcutPolicy.LONG_HOME) == AppPreferences.HomeAction.LAUNCH_APP.code
                    && AppPreferences.getExternalActionCode(fixture, ExternalShortcutPolicy.MULTI,
                    ExternalShortcutPolicy.LONG_HOME) == AppPreferences.HomeAction.NONE.code
                    && AppPreferences.getExternalAppPackage(fixture, ExternalShortcutPolicy.SINGLE,
                    ExternalShortcutPolicy.LONG_HOME).equals("com.example.single"),
                    "Mode-specific actions and launch target stay separate");

            SettingsBackup.Snapshot saved = SettingsBackup.capture(fixture);
            AppPreferences.resetExternalActions(fixture, ExternalShortcutPolicy.SINGLE);
            check(AppPreferences.getExternalActionCode(fixture, ExternalShortcutPolicy.SINGLE,
                    ExternalShortcutPolicy.LONG_HOME) == AppPreferences.HomeAction.INAIR_DEFAULT.code
                    && AppPreferences.getExternalActionCode(fixture, ExternalShortcutPolicy.MULTI,
                    ExternalShortcutPolicy.LONG_HOME) == AppPreferences.HomeAction.NONE.code,
                    "Reset changes only selected mode");
            SettingsBackup.restore(fixture, saved);
            check(AppPreferences.getExternalActionCode(fixture, ExternalShortcutPolicy.SINGLE,
                    ExternalShortcutPolicy.LONG_HOME) == AppPreferences.HomeAction.LAUNCH_APP.code
                    && AppPreferences.getExternalActionCode(fixture, ExternalShortcutPolicy.MULTI,
                    ExternalShortcutPolicy.LONG_HOME) == AppPreferences.HomeAction.NONE.code,
                    "Backup restores both modes");

            AppPreferences.setExternalAssignments(fixture, ExternalShortcutPolicy.LONG_HOME,
                    AppPreferences.HomeAction.NONE.code, "", true,
                    AppPreferences.HomeAction.LAUNCH_APP.code, "com.example.multi", true);
            check(AppPreferences.getExternalActionCode(fixture, ExternalShortcutPolicy.SINGLE,
                    ExternalShortcutPolicy.LONG_HOME) == AppPreferences.HomeAction.NONE.code
                    && AppPreferences.getExternalActionCode(fixture, ExternalShortcutPolicy.MULTI,
                    ExternalShortcutPolicy.LONG_HOME) == AppPreferences.HomeAction.LAUNCH_APP.code
                    && AppPreferences.getExternalAppPackage(fixture, ExternalShortcutPolicy.MULTI,
                    ExternalShortcutPolicy.LONG_HOME).equals("com.example.multi"),
                    "Done commits both actions and app targets together");

            AppPreferences.setExternalActionCode(fixture, ExternalShortcutPolicy.SINGLE,
                    ExternalShortcutPolicy.TOP_HOLD, AppPreferences.ShortcutAction.WINDOW_CONTROLS.code);
            AppPreferences.setExternalActionCode(fixture, ExternalShortcutPolicy.MULTI,
                    ExternalShortcutPolicy.TOP_HOLD, AppPreferences.ShortcutAction.TOGGLE_GESTURES.code);
            AppPreferences.setExternalAssignments(fixture, ExternalShortcutPolicy.TOP_HOLD,
                    AppPreferences.ShortcutAction.WINDOW_CONTROLS.code, "", true,
                    AppPreferences.ShortcutAction.NONE.code, "", false);
            check(AppPreferences.getExternalActionCode(fixture, ExternalShortcutPolicy.MULTI,
                    ExternalShortcutPolicy.TOP_HOLD)
                    == AppPreferences.ShortcutAction.TOGGLE_GESTURES.code,
                    "Done does not create or replace an untouched mode override");
            AppPreferences.setExternalActionCode(fixture, ExternalShortcutPolicy.SINGLE,
                    ExternalShortcutPolicy.CENTER_HOME, AppPreferences.ShortcutAction.WINDOW_CONTROLS.code);
            AppPreferences.resetExternalEdgeHolds(fixture, ExternalShortcutPolicy.SINGLE);
            check(AppPreferences.getExternalActionCode(fixture, ExternalShortcutPolicy.SINGLE,
                    ExternalShortcutPolicy.TOP_HOLD) == AppPreferences.ShortcutAction.NONE.code
                    && AppPreferences.getExternalActionCode(fixture, ExternalShortcutPolicy.MULTI,
                    ExternalShortcutPolicy.TOP_HOLD) == AppPreferences.ShortcutAction.TOGGLE_GESTURES.code
                    && AppPreferences.getExternalActionCode(fixture, ExternalShortcutPolicy.SINGLE,
                    ExternalShortcutPolicy.CENTER_HOME) == AppPreferences.ShortcutAction.WINDOW_CONTROLS.code,
                    "Edge reset changes only selected mode and only edge shortcuts");

            for (int mode : new int[] {ExternalShortcutPolicy.SINGLE, ExternalShortcutPolicy.MULTI}) {
                AppPreferences.setExternalActionCode(fixture, mode,
                        ExternalShortcutPolicy.LONG_HOME, AppPreferences.HomeAction.LAUNCH_APP.code);
                AppPreferences.setExternalAppPackage(fixture, mode,
                        ExternalShortcutPolicy.LONG_HOME, "com.example.reset");
                AppPreferences.setExternalActionCode(fixture, mode,
                        ExternalShortcutPolicy.CENTER_HOME,
                        AppPreferences.ShortcutAction.SYSTEM_ASSISTANT.code);
                AppPreferences.setExternalActionCode(fixture, mode,
                        ExternalShortcutPolicy.CENTER_VOLUME,
                        AppPreferences.ShortcutAction.SYSTEM_ASSISTANT.code);
                for (int source = ExternalShortcutPolicy.BOTTOM_HOLD;
                        source <= ExternalShortcutPolicy.RIGHT_HOLD; source++) {
                    AppPreferences.setExternalActionCode(fixture, mode, source,
                            AppPreferences.ShortcutAction.WINDOW_CONTROLS.code);
                    AppPreferences.setExternalAppPackage(fixture, mode, source,
                            "com.example.edge");
                }
            }
            AppPreferences.resetExternalActions(fixture,
                    ExternalShortcutPolicy.SINGLE, ExternalShortcutPolicy.MULTI);
            for (int mode : new int[] {ExternalShortcutPolicy.SINGLE, ExternalShortcutPolicy.MULTI}) {
                check(AppPreferences.getExternalActionCode(fixture, mode,
                        ExternalShortcutPolicy.LONG_HOME)
                        == AppPreferences.HomeAction.INAIR_DEFAULT.code
                        && AppPreferences.getExternalAppPackage(fixture, mode,
                        ExternalShortcutPolicy.LONG_HOME).isEmpty()
                        && AppPreferences.getExternalActionCode(fixture, mode,
                        ExternalShortcutPolicy.CENTER_HOME)
                        == AppPreferences.ShortcutAction.WINDOW_CONTROLS.code
                        && AppPreferences.getExternalActionCode(fixture, mode,
                        ExternalShortcutPolicy.CENTER_VOLUME)
                        == AppPreferences.ShortcutAction.GESTURE_CONTROLS.code,
                        "Reset all modes restores three button shortcuts in mode=" + mode);
                for (int source = ExternalShortcutPolicy.BOTTOM_HOLD;
                        source <= ExternalShortcutPolicy.RIGHT_HOLD; source++) {
                    check(AppPreferences.getExternalActionCode(fixture, mode, source)
                            == AppPreferences.ShortcutAction.WINDOW_CONTROLS.code
                            && AppPreferences.getExternalAppPackage(fixture, mode, source)
                            .equals("com.example.edge"),
                            "Button reset leaves edge holds and targets in mode=" + mode
                                    + " source=" + source);
                }
            }
            AppPreferences.setExternalActionCode(fixture, ExternalShortcutPolicy.SINGLE,
                    ExternalShortcutPolicy.CENTER_HOME,
                    AppPreferences.ShortcutAction.SYSTEM_ASSISTANT.code);
            AppPreferences.resetExternalEdgeHolds(fixture,
                    ExternalShortcutPolicy.SINGLE, ExternalShortcutPolicy.MULTI);
            for (int mode : new int[] {ExternalShortcutPolicy.SINGLE, ExternalShortcutPolicy.MULTI}) {
                for (int source = ExternalShortcutPolicy.BOTTOM_HOLD;
                        source <= ExternalShortcutPolicy.RIGHT_HOLD; source++) {
                    check(AppPreferences.getExternalActionCode(fixture, mode, source)
                            == AppPreferences.ShortcutAction.NONE.code
                            && AppPreferences.getExternalAppPackage(fixture, mode, source).isEmpty(),
                            "Reset all edge holds clears both modes source=" + source);
                }
            }
            check(AppPreferences.getExternalActionCode(fixture, ExternalShortcutPolicy.SINGLE,
                    ExternalShortcutPolicy.CENTER_HOME)
                    == AppPreferences.ShortcutAction.SYSTEM_ASSISTANT.code,
                    "Edge reset leaves button shortcuts unchanged");

            for (int mode : new int[] {ExternalShortcutPolicy.SINGLE,
                    ExternalShortcutPolicy.MULTI}) {
                for (int source : new int[] {ExternalShortcutPolicy.CENTER_HOME,
                        ExternalShortcutPolicy.CENTER_VOLUME}) {
                    String key = source == ExternalShortcutPolicy.CENTER_HOME
                            ? "center_home_external_action" : "center_volume_external_action";
                    check(prefs.edit().putString(key + ExternalShortcutPolicy.suffix(mode),
                            "NONE").commit(), "legacy blocked center setup");
                    check(AppPreferences.getExternalActionCode(fixture, mode, source)
                            == AppPreferences.ShortcutAction.NATIVE_DEFAULT.code
                            && "NATIVE_DEFAULT".equals(prefs.getString(
                                    key + ExternalShortcutPolicy.suffix(mode), "")),
                            "Legacy blocked center button migrated mode=" + mode
                                    + " source=" + source);
                    AppPreferences.setExternalActionCode(fixture, mode, source,
                            AppPreferences.ShortcutAction.NONE.code);
                    check(AppPreferences.getExternalActionCode(fixture, mode, source)
                            == AppPreferences.ShortcutAction.NATIVE_DEFAULT.code,
                            "Blocked center button converts to native mode=" + mode
                                    + " source=" + source);
                    check(ExternalShortcutPolicy.safeAction(mode, source,
                            AppPreferences.ShortcutAction.NONE.code)
                            == AppPreferences.ShortcutAction.NATIVE_DEFAULT.code,
                            "Blocked center button rejected by policy");
                }
            }

            byte[] old = new JSONObject().put("format", SettingsBackup.FORMAT).put("schema", 1)
                    .put("settings", new JSONObject().put(
                            "inair_os_toolkit/home_external_action", "WINDOW_CONTROLS"))
                    .toString().getBytes(StandardCharsets.UTF_8);
            SettingsBackup.restore(fixture, SettingsBackup.decode(old));
            check(AppPreferences.getExternalActionCode(fixture, ExternalShortcutPolicy.SINGLE,
                    ExternalShortcutPolicy.LONG_HOME) == AppPreferences.HomeAction.WINDOW_CONTROLS.code
                    && AppPreferences.getExternalActionCode(fixture, ExternalShortcutPolicy.MULTI,
                    ExternalShortcutPolicy.LONG_HOME) == AppPreferences.HomeAction.WINDOW_CONTROLS.code,
                    "Older backup clears mode overrides");

            AppPreferences.setExternalActionCode(fixture, ExternalShortcutPolicy.SINGLE,
                    ExternalShortcutPolicy.BOTTOM_HOLD,
                    AppPreferences.ShortcutAction.RECENTER_VIEW.code);
            check(AppPreferences.getExternalActionCode(fixture, ExternalShortcutPolicy.SINGLE,
                    ExternalShortcutPolicy.BOTTOM_HOLD) == AppPreferences.ShortcutAction.NONE.code,
                    "Even direct Single-window Recenter assignment is rejected");
            for (int mode : new int[] {ExternalShortcutPolicy.SINGLE, ExternalShortcutPolicy.MULTI}) {
                for (int source = 0; source < ExternalShortcutPolicy.COUNT; source++) {
                    AppPreferences.setExternalActionCode(fixture, mode, source,
                            AppPreferences.ShortcutAction.RECENTER_CURSOR.code);
                    check(AppPreferences.getExternalActionCode(fixture, mode, source)
                            == AppPreferences.ShortcutAction.RECENTER_CURSOR.code,
                            "Cursor recenter accepted for external mode=" + mode + " source=" + source);
                }
            }
            SettingsBackup.Snapshot cursorSaved = SettingsBackup.capture(fixture);
            AppPreferences.resetExternalActions(fixture, ExternalShortcutPolicy.SINGLE);
            SettingsBackup.restore(fixture, cursorSaved);
            check(AppPreferences.getExternalActionCode(fixture, ExternalShortcutPolicy.SINGLE,
                    ExternalShortcutPolicy.LONG_HOME)
                    == AppPreferences.HomeAction.RECENTER_CURSOR.code
                    && AppPreferences.getExternalActionCode(fixture, ExternalShortcutPolicy.MULTI,
                    ExternalShortcutPolicy.RIGHT_HOLD)
                    == AppPreferences.ShortcutAction.RECENTER_CURSOR.code,
                    "Cursor recenter backup restores both modes");
            check(!WindowSceneControl.recenterCursor(fixture),
                    "Unsupported emulator cannot send a privileged cursor command");
            AppPreferences.setExternalAssignments(fixture, ExternalShortcutPolicy.TOP_HOLD,
                    AppPreferences.ShortcutAction.SYSTEM_ASSISTANT.code, "",
                    "com.example.singleassistant", true,
                    AppPreferences.ShortcutAction.SYSTEM_ASSISTANT.code, "",
                    "com.example.multiassistant", true);
            AppPreferences.setStandaloneAssistantPackage(fixture,
                    ExternalShortcutPolicy.TOP_HOLD, "com.example.podassistant");
            check(AppPreferences.getExternalAssistantPackage(fixture,
                    ExternalShortcutPolicy.SINGLE, ExternalShortcutPolicy.TOP_HOLD)
                    .equals("com.example.singleassistant")
                    && AppPreferences.getExternalAssistantPackage(fixture,
                    ExternalShortcutPolicy.MULTI, ExternalShortcutPolicy.TOP_HOLD)
                    .equals("com.example.multiassistant")
                    && AppPreferences.getStandaloneAssistantPackage(fixture,
                    ExternalShortcutPolicy.TOP_HOLD).equals("com.example.podassistant"),
                    "Assistant choices are independent across all three contexts");
            SettingsBackup.Snapshot assistantSaved = SettingsBackup.capture(fixture);
            AppPreferences.resetExternalEdgeHolds(fixture, ExternalShortcutPolicy.SINGLE);
            check(AppPreferences.getExternalAssistantPackage(fixture,
                    ExternalShortcutPolicy.SINGLE, ExternalShortcutPolicy.TOP_HOLD).isEmpty()
                    && AppPreferences.getExternalAssistantPackage(fixture,
                    ExternalShortcutPolicy.MULTI, ExternalShortcutPolicy.TOP_HOLD)
                    .equals("com.example.multiassistant")
                    && AppPreferences.getStandaloneAssistantPackage(fixture,
                    ExternalShortcutPolicy.TOP_HOLD).equals("com.example.podassistant"),
                    "Single-window reset leaves Multi-window and Pod assistant choices intact");
            SettingsBackup.restore(fixture, assistantSaved);
            check(AppPreferences.getExternalAssistantPackage(fixture,
                    ExternalShortcutPolicy.SINGLE, ExternalShortcutPolicy.TOP_HOLD)
                    .equals("com.example.singleassistant"),
                    "Backup restores the per-mode assistant choice");
            SettingsBackup.resetPortable(fixture);
            check(AppPreferences.getExternalAssistantPackage(fixture,
                    ExternalShortcutPolicy.SINGLE, ExternalShortcutPolicy.TOP_HOLD).isEmpty()
                    && AppPreferences.getStandaloneAssistantPackage(fixture,
                    ExternalShortcutPolicy.TOP_HOLD).isEmpty(),
                    "Reset preferences clears assistant choices");
            for (int mode : new int[] {ExternalShortcutPolicy.SINGLE, ExternalShortcutPolicy.MULTI})
                for (int source = 0; source < ExternalShortcutPolicy.COUNT; source++) {
                    AppPreferences.setExternalActionCode(fixture, mode, source, AppPreferences.ShortcutAction.TOGGLE_AI3D.code);
                    check(AppPreferences.getExternalActionCode(fixture, mode, source)==11,
                            "AI3D mapping accepted for mode="+mode+" source="+source);
                }
            SettingsBackup.Snapshot aiSaved=SettingsBackup.capture(fixture);
            AppPreferences.resetExternalActions(fixture, ExternalShortcutPolicy.SINGLE, ExternalShortcutPolicy.MULTI);
            SettingsBackup.restore(fixture, aiSaved);
            for (int mode : new int[] {ExternalShortcutPolicy.SINGLE, ExternalShortcutPolicy.MULTI})
                for (int source = 0; source < ExternalShortcutPolicy.COUNT; source++)
                    check(AppPreferences.getExternalActionCode(fixture,mode,source)==11,"AI3D backup round trip");
            prefs.edit().putString("home_standalone_action","TOGGLE_AI3D")
                    .putString("center_home_standalone_action","TOGGLE_AI3D")
                    .putString("center_volume_standalone_action","TOGGLE_AI3D").commit();
            check(AppPreferences.getStandaloneHomeAction(fixture)!=AppPreferences.HomeAction.TOGGLE_AI3D,"Stale standalone Home AI3D normalized");
            check(AppPreferences.getCenterHomeAction(fixture,false)!=AppPreferences.ShortcutAction.TOGGLE_AI3D,"Stale standalone center Home AI3D normalized");
            check(AppPreferences.getCenterVolumeAction(fixture,false)!=AppPreferences.ShortcutAction.TOGGLE_AI3D,"Stale standalone center Volume AI3D normalized");
            check(rejectsBackupSetting("inair_os_toolkit/home_standalone_action","TOGGLE_AI3D"),"AI3D not imported into standalone Home");
            check(rejectsBackupSetting("inair_os_toolkit/center_home_standalone_action","TOGGLE_AI3D"),"AI3D not imported into standalone center");
            SettingsBackup.resetPortable(fixture);
            for (int mode : new int[] {ExternalShortcutPolicy.SINGLE, ExternalShortcutPolicy.MULTI})
                for (int source = 0; source < ExternalShortcutPolicy.COUNT; source++)
                    check(AppPreferences.getExternalActionCode(fixture,mode,source)!=11,"Global reset clears AI3D mappings");
            // App drawer: every external source in both window modes, kept through a backup.
            for (int mode : new int[] {ExternalShortcutPolicy.SINGLE, ExternalShortcutPolicy.MULTI})
                for (int source = 0; source < ExternalShortcutPolicy.COUNT; source++) {
                    AppPreferences.setExternalActionCode(fixture, mode, source, AppPreferences.ShortcutAction.APP_DRAWER.code);
                    check(AppPreferences.getExternalActionCode(fixture, mode, source)==12
                            && ExternalShortcutPolicy.safeAction(mode, source, 12)==12,
                            "App drawer mapping accepted for mode="+mode+" source="+source);
                }
            SettingsBackup.Snapshot drawerSaved=SettingsBackup.capture(fixture);
            AppPreferences.resetExternalActions(fixture, ExternalShortcutPolicy.SINGLE, ExternalShortcutPolicy.MULTI);
            SettingsBackup.restore(fixture, drawerSaved);
            for (int mode : new int[] {ExternalShortcutPolicy.SINGLE, ExternalShortcutPolicy.MULTI})
                for (int source = 0; source < ExternalShortcutPolicy.COUNT; source++)
                    check(AppPreferences.getExternalActionCode(fixture,mode,source)==12,"App drawer backup round trip");
            check(rejectsBackupSetting("inair_os_toolkit/home_standalone_action","APP_DRAWER"),"App drawer not imported into standalone Home");
            check(AppPreferences.HomeAction.APP_DRAWER.code==AppPreferences.ShortcutAction.APP_DRAWER.code,
                    "Home and shortcut App drawer share one code");
            SettingsBackup.resetPortable(fixture);
            result.putString("result", "PASS: mode-specific actions, resets, backup, assistant choices, legacy restore, scene/cursor/AI3D guards and all-source AI3D backup/reset");
            finish(-1, result);
        } catch (Throwable failure) {
            result.putString("result", "FAIL: " + android.util.Log.getStackTraceString(failure));
            finish(0, result);
        }
    }

    private static boolean rejectsBackupSetting(String key, String value) throws Exception {
        byte[] bytes = new JSONObject().put("format", SettingsBackup.FORMAT)
                .put("schema", 1).put("settings", new JSONObject().put(key, value))
                .toString().getBytes(StandardCharsets.UTF_8);
        try {
            SettingsBackup.decode(bytes);
            return false;
        } catch (SettingsBackup.Invalid expected) {
            return true;
        }
    }

    private static void check(boolean passed, String reason) {
        if (!passed) throw new AssertionError(reason);
    }
}
