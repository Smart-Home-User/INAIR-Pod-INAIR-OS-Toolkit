package app.inairos.toolkit;

import android.content.Context;

/**
 * Bluetooth Input's connection: Classic Bluetooth (ClassicMouseHost) or Bluetooth LE (BluetoothMouseTransport's own
 * GATT mouse). Device-only, never backed up: Classic needs this Pod's Bluetooth profile switched on with root, which a
 * backup can't carry to another Pod.
 */
final class ClassicInputSettings {
    static final String STORE = "toolkit_bluetooth_classic", ON = "on";

    private ClassicInputSettings() {}

    static boolean on(Context c) {
        try { return c.getSharedPreferences(STORE, Context.MODE_PRIVATE).getBoolean(ON, false); }
        catch (ClassCastException | IllegalStateException unreadable) { return false; }
    }

    static final int BLUETOOTH_UNKNOWN = -100;
    private static boolean changingProfile; // Main thread. One approved system change across the app and widget.

    static boolean changing() { return changingProfile; }
    static boolean beginChange() {
        if (changingProfile) return false;
        changingProfile = true;
        return true;
    }
    static void endChange() { changingProfile = false; }

    /** Blocking. A running Classic profile can still be selected without a helper. */
    static int profile(Context context) {
        int flags = PrivilegeBridge.get(context).classicInputProfile(ClassicMouseHost.READ);
        if (flags >= 0) return flags;
        int local = ClassicInputLink.profileState(context);
        return local == ClassicInputLink.PROFILE_RUNS ? ClassicMouseHost.PROFILE_ON | ClassicMouseHost.PROFILE_RUNNING
                : local == ClassicInputLink.PROFILE_UNKNOWN ? BLUETOOTH_UNKNOWN : ClassicMouseHost.FAIL_UNAVAILABLE;
    }

    static void select(Context context, boolean classic) {
        if (on(context) == classic) return;
        set(context, classic);
        BluetoothMouseTransport.connectionChanged();
    }

    static void set(Context c, boolean on) {
        c.getSharedPreferences(STORE, Context.MODE_PRIVATE).edit().putBoolean(ON, on).apply();
    }
}
