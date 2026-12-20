package app.inairos.toolkit;

import android.net.Uri;
import android.os.Build;
import android.provider.Settings;

import java.util.List;

/** Live INAIR OS preferences. Toolkit does not keep a second copy. */
final class InairSettings {
    static final String TITLE = "INAIR settings";
    static final int AR_SPACE = 0;
    static final int EDGE_FADE = 1;
    static final int FAN_MODE = 2;
    static final int AR_BACKGROUND = 3;
    static final int RESTORE_IMMERSION = 4;

    static final String DOF = "dp_dof_mode";
    static final String XR_SUPPORTED = "dp_support_xr_device";
    static final String AR = "ar_space_enable";
    static final String AR_6DOF = "ar_space_enable_6dof";
    static final String AR_ACTIVE = "is_ar_space_active";
    static final String AUTO_IMMERSION = "screen_immersion_auto_enable";
    static final String IMMERSION_LEVEL = "screen_immersion_level";
    static final String KEEP_BACKGROUND = "inair_toolkit_keep_ar_background";
    static final String IMMERSION_RESTORE = "inair_toolkit_ar_immersion_restore";
    static final String EDGE = "edge_fade_effect_enable";
    static final String EDGE_6DOF = "edge_fade_effect_enable_6dof";
    static final String EDGE_ACTIVE = "use_edge_fade";
    static final String FAN_AVAILABLE = "dp_pref_fan_service_available";
    static final String FAN = "dp_preferred_fan_mode";
    /** Fan mode names: INAIR's Default is shown as Auto (it sets the speed by itself), Silent and Off. */
    static final List<String> FAN_LABELS = List.of("Auto", "Silent", "Off");
    /** Auto where Fan mode is chosen from a list, with INAIR's own name for it. */
    static final String FAN_AUTO_CHOICE = "Auto (INAIR default)";

    static final List<Uri> OBSERVED = List.of(Settings.Global.getUriFor(DOF),
            Settings.Global.getUriFor(XR_SUPPORTED),
            Settings.Global.getUriFor(AR), Settings.System.getUriFor(AR_6DOF),
            Settings.System.getUriFor(EDGE), Settings.System.getUriFor(EDGE_6DOF),
            Settings.Global.getUriFor(FAN_AVAILABLE), Settings.Global.getUriFor(FAN),
            Settings.Global.getUriFor(KEEP_BACKGROUND), Settings.Global.getUriFor(IMMERSION_RESTORE));

    record Snapshot(int dof, boolean xrSupported, boolean arSpace, boolean edgeFade,
                    boolean hasFan, int fanMode, int background) {
        Snapshot(int dof, boolean xrSupported, boolean arSpace, boolean edgeFade, boolean hasFan, int fanMode) {
            this(dof, xrSupported, arSpace, edgeFade, hasFan, fanMode, -1);
        }
        int[] toWire() {
            return new int[] {dof, xrSupported ? 1 : 0, arSpace ? 1 : 0, edgeFade ? 1 : 0,
                    hasFan ? 1 : 0, fanMode, background};
        }
    }

    static boolean supported() {
        return supported(Build.MODEL, Build.DISPLAY);
    }

    static boolean supported(String model, String firmware) {
        return "Pod".equals(model) && firmware != null && firmware.startsWith("DP2_");
    }

    static boolean trackingMode(int dof) {
        return dof == 3 || dof == 6;
    }

    static Snapshot fromWire(int[] values) {
        if (values == null || (values.length != 6 && values.length != 7) || values[0] < 0
                || values[5] < -1 || values[5] >= FAN_LABELS.size()) return null;
        int background = values.length == 7 ? values[6] : -1;
        if (background < -1 || background > 2) return null;
        for (int i = 1; i <= 4; i++) {
            if (values[i] != 0 && values[i] != 1) return null;
        }
        return new Snapshot(values[0], values[1] == 1, values[2] == 1, values[3] == 1,
                values[4] == 1, values[5], background);
    }

    static boolean valid(int setting, int value) {
        if (value < 0) return false;
        return switch (setting) {
            case AR_SPACE, EDGE_FADE, AR_BACKGROUND -> value <= 1;
            case FAN_MODE -> value < FAN_LABELS.size();
            case RESTORE_IMMERSION -> value == 0;
            default -> false;
        };
    }

    private InairSettings() {}
}
