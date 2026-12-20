package app.inairos.toolkit;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Scroll settings for the Pod's own gesture modes: scroll speed and direction for Scroll mode and Reader's
 * up/down scrolling, also used by the Trackpad's "two fingers scroll like a mouse wheel". App-local, portable, in
 * backups. The defaults are 962–970's behaviour: 1× and natural (the content follows the finger).
 */
final class ScrollSettings {
    static final String STORE = "toolkit_scroll", KEY_SPEED = "speed", KEY_NATURAL = "natural";
    static final float MIN_SPEED = .5f, MAX_SPEED = 3f, DEFAULT_SPEED = 1f;
    static final boolean DEFAULT_NATURAL = true;

    private ScrollSettings() {}

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(STORE, Context.MODE_PRIVATE);
    }

    static float normalizeSpeed(float value) {
        return Float.isFinite(value) ? Math.max(MIN_SPEED, Math.min(MAX_SPEED, value)) : DEFAULT_SPEED;
    }

    static float speed(Context context) {
        try { return normalizeSpeed(prefs(context).getFloat(KEY_SPEED, DEFAULT_SPEED)); }
        catch (ClassCastException ignored) { return DEFAULT_SPEED; }
    }

    static boolean natural(Context context) {
        try { return prefs(context).getBoolean(KEY_NATURAL, DEFAULT_NATURAL); }
        catch (ClassCastException ignored) { return DEFAULT_NATURAL; }
    }

    static void setSpeed(Context context, float speed) {
        prefs(context).edit().putFloat(KEY_SPEED, normalizeSpeed(speed)).apply();
    }

    static void setNatural(Context context, boolean natural) {
        prefs(context).edit().putBoolean(KEY_NATURAL, natural).apply();
    }

    static void save(Context context, float speed, boolean natural) {
        prefs(context).edit().putFloat(KEY_SPEED, normalizeSpeed(speed)).putBoolean(KEY_NATURAL, natural).apply();
    }

    static void reset(Context context) { prefs(context).edit().clear().apply(); }

    static boolean isDefault(Context context) {
        return Math.abs(speed(context) - DEFAULT_SPEED) < .001f && natural(context) == DEFAULT_NATURAL;
    }

    /** Scroll's settings and the Trackpad's extra acceleration and two-finger wheel, in one call (helper 971+). */
    static void push(Context context, PrivilegeBridge bridge) {
        bridge.configureScrollFeel(speed(context), natural(context), TrackpadSettings.extraAcceleration(context),
                TrackpadSettings.twoFingerWheel(context));
    }
}
