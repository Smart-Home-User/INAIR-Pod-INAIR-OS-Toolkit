package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Bundle;

/** Isolated preference migration test; never starts a controller or assistant. */
public final class PodAssistantMigrationInstrumentation extends Instrumentation {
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
                    return base.getSharedPreferences("pod_assistant565_fixture_" + name, mode);
                }
            };
            SharedPreferences prefs = fixture.getSharedPreferences("inair_os_toolkit", 0);
            check(prefs.edit().clear()
                    .putString("home_standalone_action", "SYSTEM_ASSISTANT")
                    .putString("center_home_standalone_action", "SYSTEM_ASSISTANT")
                    .putString("center_volume_standalone_action", "SYSTEM_ASSISTANT")
                    .putString("bottom_hold_action", "SYSTEM_ASSISTANT")
                    .putBoolean("bottom_center_recenter", true)
                    .putString("top_hold_action", "SYSTEM_ASSISTANT")
                    .putString("left_hold_action", "SYSTEM_ASSISTANT")
                    .putString("right_hold_action", "SYSTEM_ASSISTANT")
                    .commit(), "fixture setup");
            AppPreferences.setExternalActionCode(fixture, ExternalShortcutPolicy.SINGLE,
                    ExternalShortcutPolicy.RIGHT_HOLD,
                    AppPreferences.ShortcutAction.WINDOW_CONTROLS.code);

            check(AppPreferences.getStandaloneHomeAction(fixture)
                    == AppPreferences.HomeAction.NONE, "Pod Long Home becomes No action");
            check(AppPreferences.getCenterHomeAction(fixture, false)
                    == AppPreferences.ShortcutAction.NATIVE_DEFAULT,
                    "Pod center Home preserves native behavior");
            check(AppPreferences.getCenterVolumeAction(fixture, false)
                    == AppPreferences.ShortcutAction.NATIVE_DEFAULT,
                    "Pod center Volume preserves native behavior");

            // Reading an inherited external assignment first must preserve it
            // even though the same legacy edge key is migrated for Pod-only use.
            check(AppPreferences.getExternalActionCode(fixture, ExternalShortcutPolicy.SINGLE,
                    ExternalShortcutPolicy.TOP_HOLD)
                    == AppPreferences.ShortcutAction.SYSTEM_ASSISTANT.code,
                    "Inherited external top hold stays Voice Assistant");
            check(AppPreferences.getTopHoldAction(fixture)
                    == AppPreferences.ShortcutAction.NONE, "Pod top hold becomes No action");
            check(AppPreferences.getExternalActionCode(fixture, ExternalShortcutPolicy.MULTI,
                    ExternalShortcutPolicy.TOP_HOLD)
                    == AppPreferences.ShortcutAction.SYSTEM_ASSISTANT.code,
                    "Both external modes retain top hold");

            check(AppPreferences.getEffectiveBottomHoldAction(fixture)
                    == AppPreferences.ShortcutAction.NONE, "Pod bottom hold becomes No action");
            check(!AppPreferences.getBottomCenterRecenter(fixture),
                    "Bottom enabled flag follows No action");
            check(AppPreferences.getExternalActionCode(fixture, ExternalShortcutPolicy.MULTI,
                    ExternalShortcutPolicy.BOTTOM_HOLD)
                    == AppPreferences.ShortcutAction.SYSTEM_ASSISTANT.code,
                    "External bottom hold remains Voice Assistant");

            check(AppPreferences.getSideHoldAction(fixture, false)
                    == AppPreferences.ShortcutAction.NONE, "Pod left hold becomes No action");
            check(AppPreferences.getSideHoldAction(fixture, true)
                    == AppPreferences.ShortcutAction.NONE, "Pod right hold becomes No action");
            check(AppPreferences.getExternalActionCode(fixture, ExternalShortcutPolicy.SINGLE,
                    ExternalShortcutPolicy.RIGHT_HOLD)
                    == AppPreferences.ShortcutAction.WINDOW_CONTROLS.code,
                    "Explicit external right hold stays Window Controls");
            check(AppPreferences.getExternalActionCode(fixture, ExternalShortcutPolicy.MULTI,
                    ExternalShortcutPolicy.RIGHT_HOLD)
                    == AppPreferences.ShortcutAction.SYSTEM_ASSISTANT.code,
                    "Inherited external right hold stays Voice Assistant");
            check("NONE".equals(prefs.getString("home_standalone_action", ""))
                    && "NONE".equals(prefs.getString("top_hold_action", ""))
                    && "NATIVE_DEFAULT".equals(prefs.getString(
                            "center_volume_standalone_action", "")),
                    "Pod migrations persisted");
            check(prefs.edit().putString("center_home_standalone_action", "NONE")
                    .putString("center_volume_standalone_action", "NONE").commit(),
                    "legacy blocked center setup");
            check(AppPreferences.getCenterHomeAction(fixture, false)
                    == AppPreferences.ShortcutAction.NATIVE_DEFAULT
                    && AppPreferences.getCenterVolumeAction(fixture, false)
                    == AppPreferences.ShortcutAction.NATIVE_DEFAULT,
                    "Legacy blocked center buttons become native");
            result.putString("result", "PASS: Pod-only assistant mappings removed; external modes preserved");
            finish(-1, result);
        } catch (Throwable failure) {
            result.putString("result", "FAIL: " + android.util.Log.getStackTraceString(failure));
            finish(0, result);
        }
    }

    private static void check(boolean passed, String message) {
        if (!passed) throw new AssertionError(message);
    }
}
