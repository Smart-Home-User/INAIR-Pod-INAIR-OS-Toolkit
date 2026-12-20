package app.inairos.toolkit;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.TreeSet;

/** Bluetooth-only preferences. Never reads or updates native Trackpad settings. */
final class BluetoothMouseSettings {
    static final String STORE = "toolkit_bluetooth_mouse";
    static final float DEFAULT_SPEED = 2f;
    /** Air mouse speed (same 0.5–4 range and steps as the trackpad's) and Move only while touching. */
    static final float DEFAULT_AIR_SPEED = 1.5f;
    // Off by default: like every other mode, Air mouse works as soon as its screen is open.
    static final boolean DEFAULT_AIR_TOUCH = false;
    static final String MODE = "input_mode", AIR_SPEED = "air_speed", AIR_TOUCH = "air_touch";

    private BluetoothMouseSettings() {}

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(STORE, Context.MODE_PRIVATE);
    }

    static float normalizeSpeed(float value) {
        return Float.isFinite(value) ? Math.max(.5f, Math.min(4f, value)) : DEFAULT_SPEED;
    }

    static float speed(Context c) {
        try { return normalizeSpeed(prefs(c).getFloat("speed", DEFAULT_SPEED)); }
        catch (ClassCastException ignored) { return DEFAULT_SPEED; }
    }

    static boolean slowPrecision(Context c) { return bool(c, "slow_precision", true); }
    static boolean hold(Context c) { return bool(c, "hold", true); }

    private static boolean bool(Context c, String key, boolean fallback) {
        try { return prefs(c).getBoolean(key, fallback); }
        catch (ClassCastException ignored) { return fallback; }
    }

    static int pointerPacing(Context c) {
        try { return TrackpadPointerPacing.normalize(prefs(c).getInt("pointer_pacing", 0)); }
        catch (ClassCastException ignored) { return TrackpadPointerPacing.OFF; }
    }

    static void save(Context c, float speed, boolean precision, boolean hold, int smoothing) {
        prefs(c).edit().putFloat("speed", normalizeSpeed(speed))
                .putBoolean("slow_precision", precision).putBoolean("hold", hold)
                .putInt("pointer_pacing", TrackpadPointerPacing.normalize(smoothing)).apply();
    }

    static void reset(Context c) {
        save(c, DEFAULT_SPEED, true, true, TrackpadPointerPacing.OFF);
        prefs(c).edit().remove(SCROLL_SPEED).remove(NATURAL).remove(EXTRA).apply();
    }

    // ---- Scrolling and acceleration (Trackpad), and Air mouse's extra settings ----

    /**
     * Scroll speed and direction for two-finger scrolling, extra
     * acceleration for the trackpad, and Air mouse's acceleration strength, smoothing, invert and hold to drag. Every
     * default is today's behaviour: traditional (mouse wheel) scrolling at 1×, no extra trackpad acceleration (the
     * connected device's own pointer curve still applies), Air mouse acceleration up to 2×, no extra smoothing, and
     * hold to drag on (new).
     */
    static final String SCROLL_SPEED = "scroll_speed", NATURAL = "natural_scroll", EXTRA = "extra_accel",
            AIR_SCROLL_SPEED = "air_scroll_speed", AIR_NATURAL = "air_natural_scroll", AIR_ACCEL = "air_accel",
            AIR_SMOOTHING = "air_smoothing", AIR_INVERT_X = "air_invert_x", AIR_INVERT_Y = "air_invert_y",
            AIR_HOLD = "air_hold";
    static final float MIN_SCROLL = .5f, MAX_SCROLL = 3f, DEFAULT_SCROLL = 1f;
    static final float MAX_ACCEL = 2f, DEFAULT_EXTRA = 0f, DEFAULT_AIR_ACCEL = 1f;
    static final int AIR_SMOOTHING_OFF = 0, AIR_SMOOTHING_MAX = 3;
    static final boolean DEFAULT_AIR_HOLD = true;

    static float normalizeScroll(float value) {
        return Float.isFinite(value) ? Math.max(MIN_SCROLL, Math.min(MAX_SCROLL, value)) : DEFAULT_SCROLL;
    }

    static float normalizeAccel(float value, float fallback) {
        return Float.isFinite(value) ? Math.max(0f, Math.min(MAX_ACCEL, value)) : fallback;
    }

    private static float floatValue(Context c, String key, float fallback) {
        try { return prefs(c).getFloat(key, fallback); }
        catch (ClassCastException ignored) { return fallback; }
    }

    static float scrollSpeed(Context c) { return normalizeScroll(floatValue(c, SCROLL_SPEED, DEFAULT_SCROLL)); }
    static boolean naturalScroll(Context c) { return bool(c, NATURAL, false); }
    static float extraAcceleration(Context c) { return normalizeAccel(floatValue(c, EXTRA, DEFAULT_EXTRA), DEFAULT_EXTRA); }
    static float airScrollSpeed(Context c) { return normalizeScroll(floatValue(c, AIR_SCROLL_SPEED, DEFAULT_SCROLL)); }
    static boolean airNaturalScroll(Context c) { return bool(c, AIR_NATURAL, false); }
    static float airAcceleration(Context c) {
        return normalizeAccel(floatValue(c, AIR_ACCEL, DEFAULT_AIR_ACCEL), DEFAULT_AIR_ACCEL);
    }
    static int airSmoothing(Context c) {
        return intValue(c, AIR_SMOOTHING, AIR_SMOOTHING_OFF, AIR_SMOOTHING_OFF, AIR_SMOOTHING_MAX);
    }
    static boolean airInvertX(Context c) { return bool(c, AIR_INVERT_X, false); }
    static boolean airInvertY(Context c) { return bool(c, AIR_INVERT_Y, false); }
    static boolean airHold(Context c) { return bool(c, AIR_HOLD, DEFAULT_AIR_HOLD); }

    static void saveScroll(Context c, float speed, boolean natural) {
        prefs(c).edit().putFloat(SCROLL_SPEED, normalizeScroll(speed)).putBoolean(NATURAL, natural).apply();
    }
    static void saveExtraAcceleration(Context c, float value) {
        prefs(c).edit().putFloat(EXTRA, normalizeAccel(value, DEFAULT_EXTRA)).apply();
    }
    static void saveAirFeel(Context c, float accel, int smoothing, boolean invertX, boolean invertY, boolean hold,
            float scroll, boolean natural) {
        int level = smoothing >= AIR_SMOOTHING_OFF && smoothing <= AIR_SMOOTHING_MAX ? smoothing : AIR_SMOOTHING_OFF;
        prefs(c).edit().putFloat(AIR_ACCEL, normalizeAccel(accel, DEFAULT_AIR_ACCEL)).putInt(AIR_SMOOTHING, level)
                .putBoolean(AIR_INVERT_X, invertX).putBoolean(AIR_INVERT_Y, invertY).putBoolean(AIR_HOLD, hold)
                .putFloat(AIR_SCROLL_SPEED, normalizeScroll(scroll)).putBoolean(AIR_NATURAL, natural).apply();
    }

    /** Everything Air mouse's engine needs, read once. */
    static BluetoothAirMouse.Feel airFeel(Context c) {
        return new BluetoothAirMouse.Feel(airSpeed(c), airTouchOnly(c), airAcceleration(c), airSmoothing(c),
                airInvertX(c), airInvertY(c), airHold(c), airScrollSpeed(c), airNaturalScroll(c));
    }

    // ---- The input mode and Air mouse ----

    /** The mode the trackpad screen shows (the last one chosen there). */
    static int inputMode(Context c) {
        try { return BluetoothInputMode.normalize(prefs(c).getInt(MODE, BluetoothInputMode.TRACKPAD)); }
        catch (ClassCastException ignored) { return BluetoothInputMode.TRACKPAD; }
    }

    static void setInputMode(Context c, int mode) {
        prefs(c).edit().putInt(MODE, BluetoothInputMode.normalize(mode)).apply();
    }

    static float airSpeed(Context c) {
        try {
            float value = prefs(c).getFloat(AIR_SPEED, DEFAULT_AIR_SPEED);
            return Float.isFinite(value) ? Math.max(.5f, Math.min(4f, value)) : DEFAULT_AIR_SPEED;
        } catch (ClassCastException ignored) { return DEFAULT_AIR_SPEED; }
    }

    /** On: the Pod's movement moves the cursor only while a finger rests on the screen. */
    static boolean airTouchOnly(Context c) { return bool(c, AIR_TOUCH, DEFAULT_AIR_TOUCH); }

    static void saveAir(Context c, float speed, boolean touchOnly) {
        float safe = Float.isFinite(speed) ? Math.max(.5f, Math.min(4f, speed)) : DEFAULT_AIR_SPEED;
        prefs(c).edit().putFloat(AIR_SPEED, safe).putBoolean(AIR_TOUCH, touchOnly).apply();
    }

    static void resetAir(Context c) {
        saveAir(c, DEFAULT_AIR_SPEED, DEFAULT_AIR_TOUCH);
        prefs(c).edit().remove(AIR_ACCEL).remove(AIR_SMOOTHING).remove(AIR_INVERT_X).remove(AIR_INVERT_Y)
                .remove(AIR_HOLD).remove(AIR_SCROLL_SPEED).remove(AIR_NATURAL).apply();
    }

    // ---- D-pad and media keys, the key modes' options, the mode list and Start in ----

    static final String READER_KEYS = "reader_keys", ORDER = "mode_order", HIDDEN = "mode_hidden", START = "start_mode";
    /**
     * The keys are always offered, and a center tap is always one tap,
     * so 964's "D-pad and media keys" and "D-pad: OK with a single tap" are gone. Their saved values are cleared and
     * older backups that carry them still import (SettingsBackup RETIRED).
     */
    static final String RETIRED_KEYS = "keys", RETIRED_DPAD_OK = "dpad_ok";
    /** Reader turns pages with Left/Right (default) or Page Up/Down. */
    static final int READER_ARROWS = 0, READER_PAGE_KEYS = 1;
    /** Start in: the last used mode (with each device), or a mode index. */
    static final int START_LAST = -1;

    private static int intValue(Context c, String key, int fallback, int min, int max) {
        try {
            int value = prefs(c).getInt(key, fallback);
            return value >= min && value <= max ? value : fallback;
        } catch (ClassCastException ignored) { return fallback; }
    }

    static boolean readerPageKeys(Context c) {
        return intValue(c, READER_KEYS, READER_ARROWS, READER_ARROWS, READER_PAGE_KEYS) == READER_PAGE_KEYS;
    }

    static void setReaderPageKeys(Context c, boolean pageKeys) {
        prefs(c).edit().putInt(READER_KEYS, pageKeys ? READER_PAGE_KEYS : READER_ARROWS)
                .remove(RETIRED_KEYS).remove(RETIRED_DPAD_OK).apply();
    }

    // ---- The last mode used with each paired device ----

    /**
     * Device-only (addresses), never in settings backups: which mode was last used with each paired device, so
     * connecting it opens that mode (a TV in D-pad, a PC in Trackpad) while Start in is Last used.
     */
    static final String DEVICE_MODES = "toolkit_bluetooth_input_device_modes";
    private static final int MAX_DEVICE_MODES = 32;
    private static final String RECENT_DEVICES = "recent";

    private static String deviceKey(String address) {
        return address != null && address.matches("[0-9A-Fa-f]{2}(:[0-9A-Fa-f]{2}){5}") ? address.toUpperCase(java.util.Locale.ROOT) : null;
    }

    /** The mode last used with {@code address}, or -1. */
    static int deviceMode(Context c, String address) {
        String key = deviceKey(address);
        if (key == null) return -1;
        try {
            int mode = c.getSharedPreferences(DEVICE_MODES, Context.MODE_PRIVATE).getInt(key, -1);
            return mode >= 0 && mode < BluetoothInputMode.COUNT ? mode : -1;
        } catch (ClassCastException ignored) { return -1; }
    }

    // Old versions stored only address -> mode. Keep those integers and put
    // the use order in the same device-only transaction as the mode change.
    private static LinkedHashSet<String> deviceOrder(Map<String, ?> entries) {
        LinkedHashSet<String> order = new LinkedHashSet<>();
        for (String key : new TreeSet<>(entries.keySet()))
            if (deviceKey(key) != null) order.add(key);
        if (entries.get(RECENT_DEVICES) instanceof String recent && recent.length() < 18 * MAX_DEVICE_MODES)
            for (String key : recent.split(","))
                if (order.remove(key)) order.add(key);
        return order;
    }

    static synchronized void setDeviceMode(Context c, String address, int mode) {
        String key = deviceKey(address);
        if (key == null || mode < 0 || mode >= BluetoothInputMode.COUNT) return;
        SharedPreferences store = c.getSharedPreferences(DEVICE_MODES, Context.MODE_PRIVATE);
        Map<String, ?> entries = store.getAll();
        LinkedHashSet<String> order = deviceOrder(entries);
        order.remove(key);
        order.add(key);
        SharedPreferences.Editor edit = store.edit();
        boolean evicting = order.size() > MAX_DEVICE_MODES;
        while (order.size() > MAX_DEVICE_MODES) {
            String oldest = order.iterator().next();
            order.remove(oldest);
            edit.remove(oldest);
        }
        String recent = String.join(",", order);
        if (!evicting && recent.equals(entries.get(RECENT_DEVICES)) && Integer.valueOf(mode).equals(entries.get(key))) return;
        edit.putString(RECENT_DEVICES, recent).putInt(key, mode).apply();
    }

    static synchronized void forgetDeviceMode(Context c, String address) {
        String key = deviceKey(address);
        if (key == null) return;
        SharedPreferences store = c.getSharedPreferences(DEVICE_MODES, Context.MODE_PRIVATE);
        LinkedHashSet<String> order = deviceOrder(store.getAll());
        if (!order.remove(key)) return;
        SharedPreferences.Editor edit = store.edit().remove(key);
        if (order.isEmpty()) edit.remove(RECENT_DEVICES);
        else edit.putString(RECENT_DEVICES, String.join(",", order));
        edit.apply();
    }

    private static String string(Context c, String key) {
        try { return prefs(c).getString(key, ""); }
        catch (ClassCastException ignored) { return ""; }
    }

    static int[] order(Context c) { return BluetoothInputMode.order(string(c, ORDER)); }

    static boolean[] hidden(Context c) { return BluetoothInputMode.hidden(string(c, HIDDEN)); }

    static void setOrder(Context c, int[] order) { prefs(c).edit().putString(ORDER, BluetoothInputMode.encode(order)).apply(); }

    /** False when hiding would leave no mode shown. */
    static boolean setShown(Context c, int mode, boolean shown) {
        boolean[] hidden = hidden(c);
        if (mode < 0 || mode >= BluetoothInputMode.COUNT) return false;
        hidden[mode] = !shown;
        boolean any = false;
        for (boolean hide : hidden) any |= !hide;
        if (!any) return false;
        prefs(c).edit().putString(HIDDEN, BluetoothInputMode.encodeHidden(hidden)).apply();
        return true;
    }

    static boolean orderIsDefault(Context c) {
        int[] order = order(c);
        for (int i = 0; i < order.length; i++) if (order[i] != i) return false;
        return true;
    }

    static boolean allShown(Context c) {
        for (boolean hide : hidden(c)) if (hide) return false;
        return true;
    }

    static void resetOrder(Context c) { prefs(c).edit().remove(ORDER).apply(); }

    static void showAll(Context c) { prefs(c).edit().remove(HIDDEN).apply(); }

    static int startMode(Context c) { return intValue(c, START, START_LAST, START_LAST, BluetoothInputMode.COUNT - 1); }

    static void setStartMode(Context c, int mode) {
        prefs(c).edit().putInt(START, mode >= 0 && mode < BluetoothInputMode.COUNT ? mode : START_LAST).apply();
    }

    /** The mode the trackpad screen opens in. */
    static int openingMode(Context c) { return BluetoothInputMode.opening(startMode(c), inputMode(c)); }
}
