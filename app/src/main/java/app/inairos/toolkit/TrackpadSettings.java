package app.inairos.toolkit;

import android.content.Context;
import android.content.SharedPreferences;

/** App-local values; never writes Android or INAIR system pointer settings. */
final class TrackpadSettings {
    static final String STORE = "toolkit_trackpad";
    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(STORE, Context.MODE_PRIVATE);
    }
    static float speed(Context c) { return prefs(c).getFloat("speed", 2f); }
    /** Experimental, opt-in; never changes Android pointer settings. */
    static boolean accelerationCompensation(Context c) {
        return prefs(c).getBoolean("acceleration_compensation", false);
    }
    static boolean hold(Context c) { return prefs(c).getBoolean("hold", true); }
    /** PC-style pointer, on by default. */
    static boolean smoothPointer(Context c) { return prefs(c).getBoolean("smooth_pointer", true); }
    /** Preserve existing feel until the user chooses a smoothing preset. */
    static int pointerPacing(Context c) {
        return TrackpadPointerPacing.normalize(prefs(c).getInt("pointer_pacing", TrackpadPointerPacing.OFF));
    }
    static int slowDragAssist(Context c) {
        return TrackpadSlowDragAssist.normalize(
                prefs(c).getInt("slow_drag_assist", TrackpadSlowDragAssist.STANDARD));
    }
    /** Tap to click is always on; an older saved "tap" choice is dropped here. */
    static void save(Context c, float speed, boolean smooth, boolean hold, int assistLevel) {
        save(c, speed, smooth, hold, assistLevel, pointerPacing(c));
    }
    static void save(Context c, float speed, boolean smooth, boolean hold, int assistLevel, int pacing) {
        save(c, speed, smooth, hold, assistLevel, pacing, accelerationCompensation(c));
    }
    static void save(Context c, float speed, boolean smooth, boolean hold, int assistLevel, int pacing,
            boolean compensation) {
        prefs(c).edit().putFloat("speed", speed).remove("tap")
                .putBoolean("smooth_pointer", smooth)
                .putBoolean("acceleration_compensation", compensation)
                .putInt("pointer_pacing", TrackpadPointerPacing.normalize(pacing))
                .putBoolean("hold", hold)
                .putInt("slow_drag_assist", TrackpadSlowDragAssist.normalize(assistLevel)).apply();
    }
    /**
     * Extra acceleration (0 = Off, default; up to 2: fast swipes up to 3× farther) and whether two fingers
     * scroll like a mouse wheel where the cursor is (off, default: they drag the content as before). Portable, in
     * backups.
     */
    static final String EXTRA = "extra_accel", TWO_FINGER_WHEEL = "two_finger_wheel";
    static float extraAcceleration(Context c) {
        try {
            float value = prefs(c).getFloat(EXTRA, 0f);
            return Float.isFinite(value) ? Math.max(0f, Math.min(TrackpadPointerFeel.MAX_EXTRA, value)) : 0f;
        } catch (ClassCastException ignored) { return 0f; }
    }
    static boolean twoFingerWheel(Context c) {
        try { return prefs(c).getBoolean(TWO_FINGER_WHEEL, false); }
        catch (ClassCastException ignored) { return false; }
    }
    static void saveFeel(Context c, float extra, boolean wheel) {
        float safe = Float.isFinite(extra) ? Math.max(0f, Math.min(TrackpadPointerFeel.MAX_EXTRA, extra)) : 0f;
        prefs(c).edit().putFloat(EXTRA, safe).putBoolean(TWO_FINGER_WHEEL, wheel).apply();
    }
    /**
     * Apps built with Flutter ignore Trackpad taps, because INAIR delivers a mouse
     * click to app windows with no button pressed. With this on (default), Toolkit catches that click over a Flutter
     * app and sends it again as a normal left click. Portable, in backups.
     */
    static final String FLUTTER_CLICKS = "flutter_click_fix";
    static final boolean DEFAULT_FLUTTER_CLICKS = true;
    static boolean flutterClickFix(Context c) {
        try { return prefs(c).getBoolean(FLUTTER_CLICKS, DEFAULT_FLUTTER_CLICKS); }
        catch (ClassCastException ignored) { return DEFAULT_FLUTTER_CLICKS; }
    }
    static void saveFlutterClickFix(Context c, boolean on) {
        prefs(c).edit().putBoolean(FLUTTER_CLICKS, on).apply();
    }
    static void push(Context c, PrivilegeBridge bridge) {
        bridge.configureTrackpad(speed(c), true, hold(c), slowDragAssist(c));
        bridge.configureTrackpadFeel(smoothPointer(c));
        bridge.configureTrackpadPacing(pointerPacing(c));
        bridge.configureTrackpadAccelerationCompensation(accelerationCompensation(c));
        ScrollSettings.push(c, bridge);
        bridge.configureTrackpadClickFix(flutterClickFix(c));
    }
}
