package app.inairos.toolkit;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.PowerManager;
import android.provider.Settings;
import android.widget.Toast;

/** Shared, user-confirmed Android battery-optimization flow for both Toolkit entry points. */
final class BatteryOptimizationFlow {
    private BatteryOptimizationFlow() {}

    static boolean isExempt(Context context) {
        PowerManager manager = context.getSystemService(PowerManager.class);
        return manager != null && manager.isIgnoringBatteryOptimizations(context.getPackageName());
    }

    static void show(Activity owner) {
        boolean exempt = isExempt(owner);
        PrivilegeBridge bridge = PrivilegeBridge.get(owner);
        boolean direct = bridge.isModeReady(AppPreferences.getPrivilegeMode(owner));
        BatteryOptimizationDialog.show(owner, exempt, direct,
                () -> { if (direct) changeExemption(owner, bridge, true);
                        else requestExemption(owner); },
                () -> { if (direct) changeExemption(owner, bridge, false);
                        else openOptimizationList(owner); },
                () -> openAppSettings(owner),
                () -> openOptimizationList(owner));
    }

    private static void changeExemption(Activity owner, PrivilegeBridge bridge, boolean exempt) {
        bridge.setToolkitBatteryExemption(exempt, status -> {
            if (owner.isFinishing() || owner.isDestroyed()) return;
            boolean current = isExempt(owner);
            refreshOwner(owner);
            if (current == exempt) {
                Toast.makeText(owner, exempt ? "Battery optimization disabled"
                        : "Battery optimization restored", Toast.LENGTH_SHORT).show();
            } else if ("unavailable".equals(status)) {
                if (exempt) requestExemption(owner);
                else openOptimizationList(owner);
            } else if ("busy".equals(status)) {
                Toast.makeText(owner, "Battery change already in progress",
                        Toast.LENGTH_SHORT).show();
            } else {
                Toast.makeText(owner, "Battery change may still finish; check Android settings",
                        Toast.LENGTH_LONG).show();
            }
        });
    }

    private static void refreshOwner(Activity owner) {
        if (owner instanceof MainActivity) ((MainActivity) owner).refresh();
        else if (owner instanceof SettingsHubActivity)
            ((SettingsHubActivity) owner).refreshCurrentPage();
    }

    private static void requestExemption(Activity owner) {
        // A normal app may request its own exemption; Android owns the confirmation.
        // Shizuku/Root selection must not silently change this persistent OS setting.
        if (isExempt(owner)) return;
        Intent request = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                packageUri(owner));
        if (!launch(owner, request)) openAppSettings(owner);
    }

    private static void openAppSettings(Activity owner) {
        Intent details = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                packageUri(owner));
        if (!launch(owner, details) && !launch(owner,
                new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))) {
            Toast.makeText(owner, "Android battery settings are unavailable",
                    Toast.LENGTH_SHORT).show();
        }
    }

    private static void openOptimizationList(Activity owner) {
        if (!launch(owner, new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))) {
            openAppSettings(owner);
        }
    }

    private static Uri packageUri(Context context) {
        return Uri.parse("package:" + context.getPackageName());
    }

    private static boolean launch(Activity owner, Intent intent) {
        try {
            ExternalUiScaleRecovery.markExternalLaunch();
            owner.startActivity(intent);
            return true;
        } catch (RuntimeException unavailable) {
            return false;
        }
    }
}
