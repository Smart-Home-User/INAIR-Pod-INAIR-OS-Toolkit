package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Bundle;

/** Isolated geometry and settings checks; never starts the privileged helper. */
public final class EdgeZoneInstrumentation extends Instrumentation {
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
                    return base.getSharedPreferences("edge537_fixture_" + name, mode);
                }
            };
            check(fixture.getSharedPreferences("inair_os_toolkit", 0)
                    .edit().clear().commit(), "fixture reset");
            AppPreferences.EdgeZoneSettings defaults = AppPreferences.getEdgeZoneSettings(fixture);
            check(defaults.shared() && defaults.effectiveTop() == 72
                    && defaults.effectiveBottom() == 72 && defaults.effectiveLeft() == 72
                    && defaults.effectiveRight() == 72, "existing 72-unit default retained");

            AppPreferences.EdgeZoneSettings custom = new AppPreferences.EdgeZoneSettings(
                    false, 72, 48, 112, 80, 96);
            check(AppPreferences.saveEdgeZoneSettings(fixture, custom), "valid save");
            check(AppPreferences.getEdgeZoneSettings(fixture).equals(custom), "saved values");
            check(EdgeCenterHoldZone.configure(custom.effectiveTop(), custom.effectiveBottom(),
                    custom.effectiveLeft(), custom.effectiveRight()), "valid helper geometry");
            check(EdgeCenterHoldZone.containsTop(208, 48)
                    && !EdgeCenterHoldZone.containsTop(208, 49), "top boundary");
            check(EdgeCenterHoldZone.containsBottom(208, 304)
                    && !EdgeCenterHoldZone.containsBottom(208, 303), "bottom boundary");
            check(EdgeCenterHoldZone.containsLeft(80, 208)
                    && !EdgeCenterHoldZone.containsLeft(81, 208), "left boundary");
            check(EdgeCenterHoldZone.containsRight(320, 208)
                    && !EdgeCenterHoldZone.containsRight(319, 208), "right boundary");
            check(!EdgeCenterHoldZone.containsTop(127, 30)
                    && !EdgeCenterHoldZone.containsLeft(30, 127), "center strips remain bounded");
            check(!EdgeCenterHoldZone.configure(47, 112, 80, 96)
                    && EdgeCenterHoldZone.current().equals(
                            new EdgeCenterHoldZone.Depths(48, 112, 80, 96)),
                    "invalid helper update is atomic");
            check(!AppPreferences.saveEdgeZoneSettings(fixture,
                    new AppPreferences.EdgeZoneSettings(false, 72, 113, 72, 72, 72))
                    && AppPreferences.getEdgeZoneSettings(fixture).equals(custom),
                    "invalid preference save rejected");

            SettingsBackup.Snapshot backup = SettingsBackup.capture(fixture);
            check(AppPreferences.saveEdgeZoneSettings(fixture,
                    new AppPreferences.EdgeZoneSettings(true, 100, 72, 72, 72, 72)),
                    "linked save");
            check(AppPreferences.getEdgeZoneSettings(fixture).effectiveRight() == 100,
                    "linked effective value");
            SettingsBackup.restore(fixture, backup);
            check(AppPreferences.getEdgeZoneSettings(fixture).equals(custom),
                    "backup restores linked state and four depths");
            result.putString("result", "PASS: default, four independent bounds, atomic rejection, linked value, backup restore");
            finish(-1, result);
        } catch (Throwable failure) {
            result.putString("result", "FAIL: " + android.util.Log.getStackTraceString(failure));
            finish(0, result);
        } finally {
            EdgeCenterHoldZone.configure(72, 72, 72, 72);
        }
    }

    private static void check(boolean passed, String reason) {
        if (!passed) throw new AssertionError(reason);
    }
}
