package app.inairos.toolkit;

import android.content.Context;
import android.os.Build;
import android.os.PowerManager;
import android.util.Log;

/**
 * Android's Low Power Standby: while it's on and the Pod is idle, Android can pause the network of apps in the
 * background, Toolkit's TV remotes included. Toolkit only reads it, and turns it on or off when asked, through
 * Shizuku or Root. It's Android's own setting, not one of Toolkit's: not backed up, restored or reset.
 */
final class LowPowerStandby {
    static final String TAG = "ToolkitLowPowerStandby";
    static final String TITLE = "Low Power Standby", TURN_OFF = "Turn off Low Power Standby";
    /** Shown after turning it off: a network pause that already started can stay until a restart. */
    static final String STILL_PAUSED = "If TV controls stay paused, restart the Pod";
    /** Explanation under its switch in the app's Remote Controls settings. */
    static final String NOTE = "When it’s on, Android can pause the network of TV and media remotes while the Pod "
            + "is idle.";
    /** The line below it ({@link PodUi#withRequires}). */
    static final String NEEDS = "Shizuku or Root to change it";

    private LowPowerStandby() {}

    /**
     * Its default on this device, read from the system it ships with (INAIR OS turns it on): "Default: On" or
     * "Default: Off", "" when the device doesn't report one. Works in the helper too.
     */
    static String defaultLabel() {
        String label = defaultLabel;
        if (label == null) defaultLabel = label = readDefault();
        return label;
    }

    private static volatile String defaultLabel;

    /** Its name with the default after it, muted ("Low Power Standby  Default: On"), for the app's switches. */
    static CharSequence title(boolean enabled) {
        String note = defaultLabel();
        if (note.isEmpty()) return TITLE;
        android.text.SpannableString text = new android.text.SpannableString(TITLE + "\u2002\u2002" + note);
        text.setSpan(new android.text.style.ForegroundColorSpan(enabled ? PodUi.SECONDARY : PodUi.DISABLED_TEXT),
                TITLE.length(), text.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return text;
    }

    /** What a screen reader says for its switch. */
    static String description() {
        String note = defaultLabel();
        return note.isEmpty() ? TITLE : TITLE + ", " + note.toLowerCase(java.util.Locale.ROOT).replace(":", "");
    }

    @android.annotation.SuppressLint("DiscouragedApi")  // An Android setting's default has no public name
    private static String readDefault() {
        try {
            android.content.res.Resources system = android.content.res.Resources.getSystem();
            int id = system.getIdentifier("config_lowPowerStandbyEnabledByDefault", "bool", "android");
            return id == 0 ? "" : system.getBoolean(id) ? "Default: On" : "Default: Off";
        } catch (RuntimeException unreadable) {
            return "";
        }
    }

    /** 1 on, 0 off, -1 unknown (before Android 13, or it couldn't be read). */
    static int state(Context context) {
        if (Build.VERSION.SDK_INT < 33) return -1;
        try {
            PowerManager power = context.getSystemService(PowerManager.class);
            return power == null ? -1 : power.isLowPowerStandbyEnabled() ? 1 : 0;
        } catch (RuntimeException unreadable) {
            return -1;
        }
    }

    /** Whether Toolkit can change it now (Shizuku or Root connected, Android 13 or later). */
    static boolean canChange(Context context) {
        return Build.VERSION.SDK_INT >= 33 && PrivilegeBridge.get(context).isConnected();
    }

    /** Turns it on or off; {@code done} gets null, or why it couldn't (main thread). */
    static void set(Context context, boolean enabled, java.util.function.Consumer<String> done) {
        Context app = context.getApplicationContext();
        if (!canChange(app)) { done.accept("Connect Shizuku or Root to change it"); return; }
        PrivilegeBridge.get(app).setLowPowerStandby(enabled, result -> {
            Log.i(TAG, "set " + (enabled ? 1 : 0) + " result=" + result);
            done.accept(result == 0 ? null : result == -2 ? "Connect Shizuku or Root to change it"
                    : "Couldn’t change it · Try again");
        });
    }
}
