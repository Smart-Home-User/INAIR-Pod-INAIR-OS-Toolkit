package app.inairos.toolkit;

/**
 * The Pod Sound Meter's buttons and its Meter Settings child page, shared by the app (artwork) and the
 * privileged helper (touch). Pure geometry so the layout can be checked without Android.
 *
 * <p>The gauge arc (centre 208,236, radius 117, stroke 14, 145 deg + 250 deg) ends at about (112,303) and
 * (304,303); its round caps reach y 310. The buttons sit below that, and above the deck footer (taps below
 * y 350 belong to the footer).
 */
final class SoundMeterLayout {
    private SoundMeterLayout() {}

    /** Helper sensor-tool mode for the Meter Settings page (after MODE_COMPASS_GUIDE = 9). */
    static final int MODE_SETTINGS = 10;

    // Widget actions (2200 block; nothing else uses it).
    static final int ACTION_SETTINGS = 2200, ACTION_SETTINGS_BACK = 2201,
            ACTION_RESPONSE_SLOW = 2202, ACTION_RESPONSE_FAST = 2203,
            ACTION_CAL_DOWN = 2204, ACTION_CAL_UP = 2205, ACTION_CAL_RESET = 2206,
            /** High-pitch correction: Auto or Off (Meter Settings, beside Slow / Fast). */
            ACTION_PITCH_AUTO = 2207, ACTION_PITCH_OFF = 2208;
    static final int FIRST_ACTION = ACTION_SETTINGS, LAST_ACTION = ACTION_PITCH_OFF;

    static boolean isAction(int action) { return action >= FIRST_ACTION && action <= LAST_ACTION; }

    // ---- meter page ----
    static final float ARC_CAP_BOTTOM = 310f;
    static final float BUTTON_TOP = 318f, BUTTON_BOTTOM = 350f;
    static final float RESET_LEFT = 64f, RESET_RIGHT = 180f;
    static final float WEIGHTING_LEFT = 236f, WEIGHTING_RIGHT = 352f;
    static final float GEAR_X = 208f, GEAR_Y = 334f, GEAR_SIZE = 22f;
    /** Touch areas: a little larger than the artwork, never overlapping each other. */
    static final float HIT_PAD = 4f, GEAR_HIT_LEFT = 186f, GEAR_HIT_RIGHT = 230f;
    /** The "Fix access" button is drawn (only while microphone access is missing) here; it only reacts here. */
    static final float FIX_LEFT = 130f, FIX_TOP = 248f, FIX_RIGHT = 286f, FIX_BOTTOM = 290f;
    static final float FOOTER_TOP = 350f;

    static final int NONE = 0, RESET = 1, WEIGHTING = 2, SETTINGS = 3, FIX = 4;

    /** Which meter-page button a point is on (down and up must agree; see {@link #tap}). */
    static int meterButtonAt(float x, float y) {
        if (!Float.isFinite(x) || !Float.isFinite(y)) return NONE;
        if (y >= BUTTON_TOP - HIT_PAD && y <= BUTTON_BOTTOM) {
            if (x >= RESET_LEFT - HIT_PAD && x <= RESET_RIGHT + HIT_PAD) return RESET;
            if (x >= GEAR_HIT_LEFT && x <= GEAR_HIT_RIGHT) return SETTINGS;
            if (x >= WEIGHTING_LEFT - HIT_PAD && x <= WEIGHTING_RIGHT + HIT_PAD) return WEIGHTING;
            return NONE;
        }
        if (x >= FIX_LEFT && x <= FIX_RIGHT && y >= FIX_TOP && y <= FIX_BOTTOM) return FIX;
        return NONE;
    }

    /** A tap only counts when it starts and ends on the same button without travelling (no swipe). */
    static int tap(float downX, float downY, float x, float y) {
        int button = meterButtonAt(downX, downY);
        if (button == NONE || button != meterButtonAt(x, y)) return NONE;
        return Math.hypot(x - downX, y - downY) < 22d ? button : NONE;
    }

    // ---- Meter Settings page ----
    static final String SETTINGS_TITLE = "Meter Settings";
    /**
     * Top row: RESPONSE (Slow / Fast), caption above, one-line hint below. Weighting is not repeated here: it is one
     * tap away on the meter page (2026-11-15).
     */
    static final float CHOICE_CAPTION_BASELINE = 100f;
    static final float CHOICE_TOP = 108f, CHOICE_BOTTOM = 138f;
    static final float RESPONSE_LEFT = 120f, RESPONSE_RIGHT = 296f;
    static final float RESPONSE_CELL = (RESPONSE_RIGHT - RESPONSE_LEFT) / 2f;
    static final float RESPONSE_HINT_BASELINE = 157f;
    static final String RESPONSE_CAPTION = "RESPONSE";
    /**
     * Meter Settings' top row holds two choices side by side: RESPONSE (Slow / Fast) on the left, HIGH PITCH (Auto /
     * Off) on the right, each with its caption above; under them the response hint and the high-pitch note. The
     * Magnetometer Settings page keeps the single centred RESPONSE choice above.
     */
    static final float SOUND_RESPONSE_LEFT = 64f, SOUND_RESPONSE_RIGHT = 200f, PITCH_LEFT = 216f, PITCH_RIGHT = 352f;
    static final float SOUND_HINT_BASELINE = 154f, PITCH_NOTE_BASELINE = 169f, SOUND_MATCH_CAPTION_BASELINE = 190f;
    static final String PITCH_CAPTION = "HIGH PITCH", PITCH_NOTE = "Whistles, hiss and beeps still read low";
    /** 0 left cell, 1 right cell of a two-cell choice, or -1. */
    private static int cellAt(float x, float y, float left, float right) {
        if (!Float.isFinite(x) || !Float.isFinite(y)) return -1;
        if (y < CHOICE_TOP - 4f || y > CHOICE_BOTTOM + 4f || x < left || x > right) return -1;
        return x < (left + right) / 2f ? 0 : 1;
    }
    static final float MATCH_CAPTION_BASELINE = 186f;  // Magnetometer Settings' ALERT caption (Meter Settings: SOUND_MATCH_CAPTION_BASELINE)
    static final float STEP_Y = 222f, STEP_RADIUS = 20f, STEP_HIT = 30f;
    static final float MINUS_X = 122f, PLUS_X = 294f;
    /** The offset sits between − and + (they change it); the Pod's reading is the line under it. */
    static final float OFFSET_VALUE_BASELINE = 232f, OFFSET_VALUE_SIZE = 28f;
    static final float READING_LINE_BASELINE = 254f, READING_LINE_SIZE = 13f;
    static final float AVERAGE_NOTE_BASELINE = 274f;
    static final String AVERAGE_NOTE = "3 s average · match it to the reference";
    /** Shown instead while the microphone is over range (those readings stay out of the average). */
    static final String OVER_RANGE_NOTE = "Over range · move the sound further away";
    static final float RESET_CAL_LEFT = 136f, RESET_CAL_TOP = 284f, RESET_CAL_RIGHT = 280f, RESET_CAL_BOTTOM = 314f;
    static final float GUIDE_BASELINE = 333f, QUIET_NOTE_BASELINE = 348f;
    static final String MATCH_CAPTION = "MATCH A REFERENCE METER";
    static final String RESET_CAL_LABEL = "RESET TO 0 dB";
    /** Calibrating: the microphone is in the Pod's top edge, and high sounds read low from other directions. */
    static final String GUIDE = "Point the top edge at the sound · steady 60–80 dB";
    /** Below roughly 45 dB(A) the reading is the microphone's own noise (measured: a quiet room read about 8 dB high). */
    static final String QUIET_NOTE = "Quiet rooms read high: the Pod mic's own noise";

    /** One short line under the Slow / Fast choice. */
    static String responseHint(int response) {
        return SoundResponse.sanitize(response) == SoundResponse.FAST
                ? "Fast: 1/8 s · follows quick changes"
                : "Slow: 1 s average · steadier, like most meters";
    }

    /** Response cell 0 = Slow, 1 = Fast (left to right), or -1. */
    static int responseCellAt(float x, float y) {
        if (!Float.isFinite(x) || !Float.isFinite(y)) return -1;
        if (y < CHOICE_TOP - 4f || y > CHOICE_BOTTOM + 4f || x < RESPONSE_LEFT || x > RESPONSE_RIGHT) return -1;
        return Math.max(0, Math.min(1, (int) ((x - RESPONSE_LEFT) / RESPONSE_CELL)));
    }

    /** The settings-page action a point is on, or 0. */
    static int settingsActionAt(float x, float y) {
        if (!Float.isFinite(x) || !Float.isFinite(y)) return 0;
        int response = cellAt(x, y, SOUND_RESPONSE_LEFT, SOUND_RESPONSE_RIGHT);
        if (response >= 0) return response == 0 ? ACTION_RESPONSE_SLOW : ACTION_RESPONSE_FAST;
        int pitch = cellAt(x, y, PITCH_LEFT, PITCH_RIGHT);
        if (pitch >= 0) return pitch == 0 ? ACTION_PITCH_AUTO : ACTION_PITCH_OFF;
        if (Math.hypot(x - MINUS_X, y - STEP_Y) <= STEP_HIT) return ACTION_CAL_DOWN;
        if (Math.hypot(x - PLUS_X, y - STEP_Y) <= STEP_HIT) return ACTION_CAL_UP;
        if (x >= RESET_CAL_LEFT - HIT_PAD && x <= RESET_CAL_RIGHT + HIT_PAD
                && y >= RESET_CAL_TOP - HIT_PAD && y <= RESET_CAL_BOTTOM + HIT_PAD) return ACTION_CAL_RESET;
        return 0;
    }

    /** Settings-page tap: same action at down and up, little travel. */
    static int settingsTap(float downX, float downY, float x, float y) {
        int action = settingsActionAt(downX, downY);
        if (action == 0 || action != settingsActionAt(x, y)) return 0;
        return Math.hypot(x - downX, y - downY) < 22d ? action : 0;
    }

    /** Calibration offsets are whole dB within the existing -20..+20 range (same as the app's dialog). */
    static final int OFFSET_MIN = -SoundCalibrationProfile.LIMIT_DB, OFFSET_MAX = SoundCalibrationProfile.LIMIT_DB;

    static int stepOffset(float current, int direction) {
        int whole = Float.isFinite(current) ? Math.round(current) : 0;
        int next = whole + (direction > 0 ? 1 : direction < 0 ? -1 : 0);
        return Math.max(OFFSET_MIN, Math.min(OFFSET_MAX, next));
    }

    /** The offset between − and +: "+11 dB", "0 dB", "−3 dB". */
    static String offsetValue(float offset) {
        int whole = Float.isFinite(offset) ? Math.round(offset) : 0;
        return (whole > 0 ? "+" : whole < 0 ? "−" : "") + Math.abs(whole) + " dB";
    }

    /** The line under the offset: "Pod reading: 84.6 dB(A)". */
    static String readingLine(float averageDb, int weighting) {
        return "Pod reading: " + String.format(java.util.Locale.US, "%.1f", averageDb) + " " + SoundWeighting.unit(weighting);
    }
}
