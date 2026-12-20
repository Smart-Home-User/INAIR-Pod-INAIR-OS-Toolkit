package app.inairos.toolkit;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;

/**
 * Reads whether the installed Shizuku will start by itself after a Pod restart, from the state of its own
 * boot receiver (Shizuku switches that receiver with its Start on boot setting). Works without Shizuku or Root: it only
 * asks Android about another app's component; nothing is changed. The rules and texts are in ShizukuSetupSteps (pure).
 */
final class ShizukuBootStart {
    private ShizukuBootStart() {}

    /** Shizuku's boot receiver (the same class in Shizuku-Next, thedjchi and RikkaApps). */
    static final String RECEIVER = "moe.shizuku.manager.receiver.BootCompleteReceiver";

    /** ShizukuSetupSteps.BOOT_ON, BOOT_OFF or BOOT_UNKNOWN (not installed, no such receiver, or not readable). */
    static int read(Context context) {
        PackageManager pm = context.getPackageManager();
        ComponentName receiver = new ComponentName(ShizukuBuildCatalog.PACKAGE, RECEIVER);
        try {
            int state = pm.getComponentEnabledSetting(receiver);
            boolean manifest = pm.getReceiverInfo(receiver, PackageManager.MATCH_DISABLED_COMPONENTS).enabled;
            return ShizukuSetupSteps.bootStart(state, manifest);
        } catch (PackageManager.NameNotFoundException | IllegalArgumentException | SecurityException unreadable) {
            return ShizukuSetupSteps.BOOT_UNKNOWN;
        }
    }

    // One lookup per refresh. An enabled receiver is a setting, not evidence of a successful boot.
    record State(ShizukuBuildCatalog.Build build, int setting) {
        static final State UNKNOWN = new State(null, ShizukuSetupSteps.BOOT_UNKNOWN);

        boolean wirelessBoot() {
            return build != null && ShizukuSetupSteps.bootWithoutRoot(build.id());
        }

        String hint() {
            return build == null ? null : ShizukuSetupSteps.bootHint(build.id(), build.fullName(), setting);
        }

        String wirelessLine() {
            if (build == ShizukuBuildCatalog.RIKKA)
                return "After a restart, start Shizuku again with wireless debugging.";
            if (wirelessBoot() && setting == ShizukuSetupSteps.BOOT_ON) return ShizukuSetupSteps.BOOT_ON_LINE;
            if (wirelessBoot() && setting == ShizukuSetupSteps.BOOT_OFF)
                return "Start on boot is off. Start Shizuku again after a restart or enable it in " + ShizukuApp.name() + ".";
            return "After a restart, check Shizuku and start it if needed.";
        }

        String rootLine() {
            if (setting == ShizukuSetupSteps.BOOT_ON && build != null)
                return "Start on boot is on. Automatic startup needs valid root approval.";
            if (setting == ShizukuSetupSteps.BOOT_OFF && build != null)
                return "Start on boot is off. Start Shizuku again after a restart.";
            return "After a restart, check Shizuku and its root permission.";
        }

        String status(ShizukuKind live) {
            if (live == ShizukuKind.SUI) return "Sui depends on its Magisk module after a restart.";
            if (live == ShizukuKind.ROOT) return rootLine();
            if (live == ShizukuKind.NO_ROOT) return wirelessLine();
            if (build == null || setting == ShizukuSetupSteps.BOOT_UNKNOWN)
                return "Check Start on boot in " + ShizukuApp.name() + " after setup.";
            return setting == ShizukuSetupSteps.BOOT_ON
                    ? "Start on boot is on. Check Shizuku after a restart."
                    : "Start on boot is off. Start Shizuku again after a restart.";
        }
    }

    static State state(Context context) {
        PackageInfo installed = ShizukuSigners.installed(context.getPackageManager());
        ShizukuBuildCatalog.Build build = installed == null ? null : ShizukuSigners.buildOf(installed);
        return build == null ? State.UNKNOWN : new State(build, read(context));
    }
}
