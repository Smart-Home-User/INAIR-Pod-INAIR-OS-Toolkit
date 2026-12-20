package app.inairos.toolkit;

/**
 * The Pod Magnetometer's buttons and its Magnetometer Settings child page, shared by the app (artwork)
 * and the privileged helper (touch), plus the alert / response settings. Pure, so it can be checked without Android.
 *
 * <p>The meter page reuses the Sound Meter's button row (below the gauge arc, gear in the middle): SET BASELINE on the
 * left, ALERT on/off on the right. The settings page reuses the Meter Settings geometry: RESPONSE Slow / Fast on top,
 * then the alert threshold between − and +, then Reset to defaults.
 *
 * <p>Alert: vibrate once when the field moves this far (either way) from the reference: the baseline when one is set,
 * otherwise the field when the meter opened. It re-arms after the field comes back. Off = 0.
 */
final class MagnetLayout {
    private MagnetLayout() {}

    /** Helper sensor-tool mode for Magnetometer Settings (after the Sound Meter's 10). */
    static final int MODE_SETTINGS = 11;

    // Widget actions (2210 block; nothing else uses it).
    static final int ACTION_SETTINGS = 2210, ACTION_SETTINGS_BACK = 2211,
            ACTION_RESPONSE_SLOW = 2212, ACTION_RESPONSE_FAST = 2213,
            ACTION_ALERT_DOWN = 2214, ACTION_ALERT_UP = 2215, ACTION_DEFAULTS = 2216, ACTION_ALERT_TOGGLE = 2217;
    static final int FIRST_ACTION = ACTION_SETTINGS, LAST_ACTION = ACTION_ALERT_TOGGLE;

    static boolean isAction(int action) { return action >= FIRST_ACTION && action <= LAST_ACTION; }

    // ---- alert / response settings ------------------------------------------------------------------------
    static final int ALERT_OFF = 0, ALERT_MIN = 5, ALERT_MAX = 100, ALERT_STEP = 5, ALERT_DEFAULT = 20;
    static final int RESPONSE_DEFAULT = SoundResponse.SLOW;
    /** Field smoothing: Fast keeps the 46 ms the meter always used; Slow averages about a quarter second. */
    static final long FAST_TIME_NS = 46_000_000L, SLOW_TIME_NS = 250_000_000L;
    /** Re-arm when the change drops below this share of the threshold (no buzzing right at the edge). */
    static final float REARM_FRACTION = 0.75f;
    static final long ALERT_GAP_MS = 2_500L;

    static int sanitizeAlert(int value) {
        if (value <= ALERT_OFF) return ALERT_OFF;
        int clamped = Math.max(ALERT_MIN, Math.min(ALERT_MAX, value));
        return Math.round(clamped / (float) ALERT_STEP) * ALERT_STEP;
    }

    /** − from the smallest step turns the alert off; + from off starts at the smallest step. */
    static int stepAlert(int current, int direction) {
        int value = sanitizeAlert(current);
        if (direction > 0) return value == ALERT_OFF ? ALERT_MIN : Math.min(ALERT_MAX, value + ALERT_STEP);
        if (direction < 0) return value <= ALERT_MIN ? ALERT_OFF : value - ALERT_STEP;
        return value;
    }

    /** The meter's ALERT button: off ↔ the last value that was on (or the default). */
    static int toggleAlert(int current, int lastOn) {
        if (sanitizeAlert(current) != ALERT_OFF) return ALERT_OFF;
        int last = sanitizeAlert(lastOn);
        return last == ALERT_OFF ? ALERT_DEFAULT : last;
    }

    static long smoothingNs(int response) {
        return SoundResponse.sanitize(response) == SoundResponse.FAST ? FAST_TIME_NS : SLOW_TIME_NS;
    }

    /** Between − and +: "±20 µT" or "Off". */
    static String alertValue(int alert) {
        int value = sanitizeAlert(alert);
        return value == ALERT_OFF ? "Off" : "±" + value + " µT";
    }

    /** The meter's right button. */
    static String alertButton(int alert) {
        int value = sanitizeAlert(alert);
        return value == ALERT_OFF ? "ALERT OFF" : "ALERT ±" + value;
    }

    static String responseHint(int response) {
        return SoundResponse.sanitize(response) == SoundResponse.FAST
                ? "Fast: follows quick changes"
                : "Slow: ¼ s average · steadier number";
    }

    /** The line under the threshold: how far the field is from the reference now. */
    static String changeLine(float strength, float reference, boolean baseline) {
        if (!Float.isFinite(strength) || !Float.isFinite(reference)) return "Waiting for a fresh reading";
        return String.format(java.util.Locale.US, "Now %+.1f µT from %s", strength - reference,
                baseline ? "your baseline" : "when the meter opened");
    }

    // ---- meter page (Sound Meter's button row) ------------------------------------------------------------
    static final int NONE = 0, BASELINE = 1, ALERT = 2, SETTINGS = 3;

    static int meterButtonAt(float x, float y) {
        if (!Float.isFinite(x) || !Float.isFinite(y)) return NONE;
        if (y < SoundMeterLayout.BUTTON_TOP - SoundMeterLayout.HIT_PAD || y > SoundMeterLayout.BUTTON_BOTTOM) return NONE;
        if (x >= SoundMeterLayout.RESET_LEFT - SoundMeterLayout.HIT_PAD && x <= SoundMeterLayout.RESET_RIGHT + SoundMeterLayout.HIT_PAD)
            return BASELINE;
        if (x >= SoundMeterLayout.GEAR_HIT_LEFT && x <= SoundMeterLayout.GEAR_HIT_RIGHT) return SETTINGS;
        if (x >= SoundMeterLayout.WEIGHTING_LEFT - SoundMeterLayout.HIT_PAD
                && x <= SoundMeterLayout.WEIGHTING_RIGHT + SoundMeterLayout.HIT_PAD) return ALERT;
        return NONE;
    }

    /** Down and up on the same button without travelling. */
    static int tap(float downX, float downY, float x, float y) {
        int button = meterButtonAt(downX, downY);
        if (button == NONE || button != meterButtonAt(x, y)) return NONE;
        return Math.hypot(x - downX, y - downY) < 22d ? button : NONE;
    }

    /** The gauge area that pauses / resumes (above the button row). */
    static boolean pauseArea(float x, float y) {
        return x >= 112f && x <= 304f && y >= 112f && y < SoundMeterLayout.BUTTON_TOP - SoundMeterLayout.HIT_PAD;
    }

    // ---- settings page (Meter Settings geometry) ----------------------------------------------------------
    static final String SETTINGS_TITLE = "Magnetometer Settings";
    static final String RESPONSE_CAPTION = "RESPONSE";
    static final String ALERT_CAPTION = "VIBRATE WHEN IT CHANGES BY";
    static final String DEFAULTS_LABEL = "RESET TO DEFAULTS";
    static final String GUIDE = "Set a baseline on the meter to measure from it";
    static final String DEFAULTS_NOTE = "Defaults: ±" + ALERT_DEFAULT + " µT · Slow";

    static int settingsActionAt(float x, float y) {
        if (!Float.isFinite(x) || !Float.isFinite(y)) return 0;
        int response = SoundMeterLayout.responseCellAt(x, y);
        if (response >= 0) return response == 0 ? ACTION_RESPONSE_SLOW : ACTION_RESPONSE_FAST;
        if (Math.hypot(x - SoundMeterLayout.MINUS_X, y - SoundMeterLayout.STEP_Y) <= SoundMeterLayout.STEP_HIT) return ACTION_ALERT_DOWN;
        if (Math.hypot(x - SoundMeterLayout.PLUS_X, y - SoundMeterLayout.STEP_Y) <= SoundMeterLayout.STEP_HIT) return ACTION_ALERT_UP;
        if (x >= SoundMeterLayout.RESET_CAL_LEFT - SoundMeterLayout.HIT_PAD && x <= SoundMeterLayout.RESET_CAL_RIGHT + SoundMeterLayout.HIT_PAD
                && y >= SoundMeterLayout.RESET_CAL_TOP - SoundMeterLayout.HIT_PAD
                && y <= SoundMeterLayout.RESET_CAL_BOTTOM + SoundMeterLayout.HIT_PAD) return ACTION_DEFAULTS;
        return 0;
    }

    static int settingsTap(float downX, float downY, float x, float y) {
        int action = settingsActionAt(downX, downY);
        if (action == 0 || action != settingsActionAt(x, y)) return 0;
        return Math.hypot(x - downX, y - downY) < 22d ? action : 0;
    }

    /** Vibrate once per crossing; re-arm only after the field comes back (pure). */
    static final class Alert {
        private boolean armed = true;
        private long lastAt = Long.MIN_VALUE / 2;

        /** {@code change} = |field − reference| in µT. True = vibrate now. */
        boolean update(float change, int threshold, long now) {
            int value = sanitizeAlert(threshold);
            if (value == ALERT_OFF || !Float.isFinite(change)) { armed = true; return false; }
            if (change < value * REARM_FRACTION) { armed = true; return false; }
            if (!armed || change < value) return false;
            if (now >= lastAt && now - lastAt < ALERT_GAP_MS) return false;
            armed = false;
            lastAt = now;
            return true;
        }

        void reset() { armed = true; }
    }
}
