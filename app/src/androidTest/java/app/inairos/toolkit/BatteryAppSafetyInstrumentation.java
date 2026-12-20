package app.inairos.toolkit;

import android.app.Instrumentation;
import android.os.Bundle;

/** Checks that malformed and core-system targets stop before a command is run. */
public final class BatteryAppSafetyInstrumentation extends Instrumentation {
    private int checks;

    private void check(boolean value, String label) {
        checks++;
        if (!value) throw new AssertionError(label);
    }

    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        Bundle result = new Bundle();
        try {
            String emulator = (String) Class.forName("android.os.SystemProperties")
                    .getMethod("get", String.class).invoke(null, "ro.kernel.qemu");
            check("1".equals(emulator), "Owned emulator only");
            check(BatteryAppCommand.validPackage("app.inairos.toolkit"), "Known package accepted");
            for (String invalid : new String[] {"", "android", "com.test;id", "com.test/evil",
                    "com.test\nother", "-com.test", "com..test"}) {
                check(!BatteryAppCommand.validPackage(invalid), "Rejected: " + invalid);
                check("unavailable".equals(BatteryAppCommand.setBackgroundMode(
                        getTargetContext(), invalid, "ignore")), "No write for invalid package");
                check("unavailable".equals(BatteryAppCommand.setExemption(
                        getTargetContext(), invalid, true)), "No whitelist for invalid package");
            }
            check("unavailable".equals(BatteryAppCommand.setBackgroundMode(
                    getTargetContext(), "com.android.systemui", "ignore")),
                    "System UI cannot be restricted");
            check("unavailable".equals(BatteryAppCommand.setExemption(
                    getTargetContext(), "com.android.systemui", true)),
                    "System UI cannot be exempted by manager");
            check("unavailable".equals(BatteryAppCommand.setBackgroundMode(
                    getTargetContext(), "app.inairos.toolkit", "shell;id")),
                    "Invalid mode rejected before command");
            result.putString("result", "PASS: " + checks + " battery command guard checks");
            finish(-1, result);
        } catch (Throwable error) {
            result.putString("result", "FAIL: " + android.util.Log.getStackTraceString(error));
            finish(0, result);
        }
    }
}
