package app.inairos.toolkit;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;

/**
 * Custom fan speed's By temperature choice (Pods with a fan). INAIR's fan service picks one of four steps from its own
 * temperature reading (the average of thermal zones 20 to 33, smoothed) and from processor and graphics load, each
 * against three points; each step has a speed in its speed table ({@link FanSpeed}). It speeds up past the "up"
 * points and slows only once below the "down" points, and while the reading rises it never slows.
 *
 * <p>A curve is three temperatures and four speeds: up to the first, and over each temperature. Toolkit writes the
 * temperatures as INAIR's "up" points, 5 °C lower as its "down" points, and the speeds as the speed table. With
 * the load checkbox off (temperatureOnly), the load points go to 100% so CPU and GPU load never raise the
 * step. The Pod's own points are kept while a curve is set and put back afterwards. Pure apart
 * from {@link #inairTemperature}.
 */
final class FanCurve {
    private FanCurve() {}

    /** Toolkit's keys (global, written by the helper): the chosen curve, and the Pod's own points while one is set. */
    static final String KEY = "inair_toolkit_fan_curve", STOCK_KEY = "inair_toolkit_fan_stock_points";
    /** INAIR's point tables: their saved settings and broadcast types, and INAIR's built-in values. */
    static final String[] TABLE_KEYS = {"fans-temp-up", "fans-temp-down", "fans-cpu-up", "fans-cpu-down",
            "fans-gpu-up", "fans-gpu-down"};
    static final String[] TYPES = {"temp-up", "temp-down", "cpu-up", "cpu-down", "gpu-up", "gpu-down"};
    static final int[][] BUILT_IN = {{40, 50, 55}, {39, 45, 50}, {44, 56, 69}, {25, 44, 56}, {35, 45, 55}, {0, 45, 55}};
    static final int TEMP_UP = 0, TEMP_DOWN = 1, CPU_UP = 2, GPU_UP = 4;

    /** Temperatures (°C) a curve may use, the least gap between them, and how much lower the fan slows again. */
    static final int MIN_C = 30, MAX_C = 80, GAP = 2, SLOWER = 5;
    /** Load points that never raise the step (INAIR compares load at or below a point). */
    static final int LOAD_OFF = 100;

    /** The page's words. */
    static final String SAME_TAB = "Same speed", TEMP_TAB = "By temperature";
    static final String SAME_HINT = "The fan always runs at the speed you pick.",
            TEMP_HINT = "The fan speeds up as the Pod warms. The highlight previews this curve at the current temperature.";
    static final String ROW_VALUE = FanSpeed.CUSTOM + " · " + TEMP_TAB;
    /** The rows' column headings, and the words before their temperatures. */
    static final String HEADING_TEMP = "Pod temperature", HEADING_SPEED = "Fan speed";
    static final String UP_TO = "Up to", OVER = "Over";
    /** The load checkbox: ticked lets INAIR's own CPU/GPU load points pick a faster row too (the curve's temperatureOnly off). */
    static final String BUSY = "Also speed up under heavy CPU or GPU load";
    static final String BUSY_NOTE = "When CPU or GPU load is high, INAIR can run the fan at one of your faster rows "
            + "above, even while the Pod is cool.";
    static String slowsNote(boolean fahrenheit) {
        return "Slows again " + (fahrenheit ? Math.round(SLOWER * 9 / 5f) + " °F" : SLOWER + " °C") + " lower";
    }
    static final String READING_NOTE =
            "These temperatures are an average from the Pod's built-in sensors, so they're usually lower than the processor's hottest spot.";
    static final String AUTO_NOTE =
            "The fan stops following these temperatures when:\n"
            + "• an automation sets it to Silent or Off\n"
            + "• the Pod gets hot and you've chosen Full speed for when it's hot";
    static final String START = "Start from INAIR's curve";
    /** Its settings search and All settings name. */
    static final String SEARCH_TITLE = "Fan speed by temperature";

    /**
     * A curve: the fan runs at {@code s0} up to {@code t1}, then {@code s1}, {@code s2} and {@code s3} over {@code t1},
     * {@code t2} and {@code t3} °C (INAIR moves up a row once its reading is above that row's temperature). {@code s0}
     * may be 0 (off); the others are {@link FanSpeed#MIN}..{@link FanSpeed#MAX}.
     */
    record Curve(int t1, int t2, int t3, int s0, int s1, int s2, int s3, boolean temperatureOnly) {
        int[] temps() { return new int[]{t1, t2, t3}; }
        int[] speeds() { return new int[]{s0, s1, s2, s3}; }

        boolean valid() {
            return t1 >= MIN_C && t2 >= t1 + GAP && t3 >= t2 + GAP && t3 <= MAX_C
                    && (s0 == 0 || FanSpeed.valid(s0)) && FanSpeed.valid(s1) && FanSpeed.valid(s2) && FanSpeed.valid(s3)
                    && s0 <= s1 && s1 <= s2 && s2 <= s3;
        }

        /** "45,55,65,10,30,50,65,1". */
        String encode() {
            return t1 + "," + t2 + "," + t3 + "," + s0 + "," + s1 + "," + s2 + "," + s3 + "," + (temperatureOnly ? 1 : 0);
        }

        Curve withTemps(int[] t) { return new Curve(t[0], t[1], t[2], s0, s1, s2, s3, temperatureOnly); }
        Curve withSpeeds(int[] s) { return new Curve(t1, t2, t3, s[0], s[1], s[2], s[3], temperatureOnly); }
        Curve withTemperatureOnly(boolean on) { return new Curve(t1, t2, t3, s0, s1, s2, s3, on); }

        /** INAIR's point table {@code index} for this curve, or null for one it leaves as the Pod's own. */
        int[] table(int index) {
            if (index == TEMP_UP) return temps();
            if (index == TEMP_DOWN) return new int[]{t1 - SLOWER, t2 - SLOWER, t3 - SLOWER};
            return temperatureOnly ? new int[]{LOAD_OFF, LOAD_OFF, LOAD_OFF} : null;
        }

        /** The row (0..3) the fan follows at this temperature while it warms, or -1 when unknown. */
        int row(int tenths) {
            if (tenths == Integer.MIN_VALUE) return -1;
            return tenths > t3 * 10 ? 3 : tenths > t2 * 10 ? 2 : tenths > t1 * 10 ? 1 : 0;
        }
    }

    /** A saved curve, or null for anything else. */
    static Curve parse(String text) {
        if (text == null || !text.matches("\\d{1,3}(,\\d{1,3}){6},[01]")) return null;
        int[] v = Arrays.stream(text.split(",")).mapToInt(Integer::parseInt).toArray();
        Curve curve = new Curve(v[0], v[1], v[2], v[3], v[4], v[5], v[6], v[7] == 1);
        return curve.valid() ? curve : null;
    }

    /**
     * The Pod's own curve, for Start from INAIR's curve and the first look at the tab: INAIR's up points and speed
     * table (null: INAIR's built-in ones), brought into the curve's limits. The load setting is left to the caller.
     */
    static Curve starter(int[] ownTemps, int[] ownSpeeds, boolean temperatureOnly) {
        int[] t = ownTemps != null && ownTemps.length == 3 ? ownTemps.clone() : BUILT_IN[TEMP_UP].clone();
        int[] s = ownSpeeds != null && ownSpeeds.length == 4 ? ownSpeeds.clone() : FanSpeed.BUILT_IN.clone();
        t[0] = clamp(t[0], MIN_C, MAX_C - 2 * GAP);
        t[1] = clamp(t[1], t[0] + GAP, MAX_C - GAP);
        t[2] = clamp(t[2], t[1] + GAP, MAX_C);
        s[0] = s[0] < FanSpeed.MIN ? 0 : Math.min(s[0], FanSpeed.MAX);
        for (int i = 1; i < 4; i++) s[i] = clamp(s[i], Math.max(FanSpeed.MIN, s[i - 1]), FanSpeed.MAX);
        return new Curve(t[0], t[1], t[2], s[0], s[1], s[2], s[3], temperatureOnly);
    }

    /**
     * Steps one temperature by {@code delta} °C, keeping the others in order (they move along when needed) and every
     * one within the limits; the same array when it can't move.
     */
    static int[] stepTemp(int[] temps, int index, int delta) {
        int[] t = temps.clone();
        int lowest = MIN_C + index * GAP, highest = MAX_C - (2 - index) * GAP;
        t[index] = clamp(t[index] + delta, lowest, highest);
        for (int i = index + 1; i < 3; i++) t[i] = Math.max(t[i], t[i - 1] + GAP);
        for (int i = index - 1; i >= 0; i--) t[i] = Math.min(t[i], t[i + 1] - GAP);
        return t;
    }

    /**
     * Steps one speed by {@code delta} percent, keeping the others in order (they move along when needed). The first
     * goes between Off and {@link FanSpeed#MIN}; the others never go below MIN.
     */
    static int[] stepSpeed(int[] speeds, int index, int delta) {
        int[] s = speeds.clone();
        int value = s[index] + delta;
        if (index == 0 && value < FanSpeed.MIN) value = delta < 0 ? 0 : FanSpeed.MIN;
        if (index == 0 && s[0] == 0 && delta > 0) value = FanSpeed.MIN;
        s[index] = index == 0 && value == 0 ? 0 : clamp(value, FanSpeed.MIN, FanSpeed.MAX);
        for (int i = index + 1; i < 4; i++) s[i] = Math.max(s[i], Math.max(FanSpeed.MIN, s[i - 1]));
        for (int i = index - 1; i >= 0; i--) s[i] = i == 0 && s[i] == 0 ? 0 : Math.min(s[i], s[i + 1]);
        return s;
    }

    /** Whether a speed can still go down or up (the + of the last row stops at MAX; the first row's − at Off). */
    static boolean canStepSpeed(int[] speeds, int index, int delta) {
        return !Arrays.equals(stepSpeed(speeds, index, delta), speeds);
    }

    static boolean canStepTemp(int[] temps, int index, int delta) {
        return !Arrays.equals(stepTemp(temps, index, delta), temps);
    }

    /** "Off", "30%". */
    static String speedLabel(int percent) {
        return percent == 0 ? "Off" : percent + "%";
    }

    /** The grey line under a row's speed: "about 21,000 rpm", "Fan stopped" for Off, "" when unknown. */
    static String rpmLine(int percent, boolean estimate) {
        if (percent == 0) return "Fan stopped";
        int rpm = estimate ? FanSpeed.estimateRpm(percent) : -1;
        return rpm > 0 ? "about " + FanSpeed.rpm(rpm) : "";
    }

    /** The first row's temperature words, "Up to 45 °C" (it follows the second row's); the others say "Over". */
    static String upToLabel(int t1, boolean fahrenheit) {
        return UP_TO + " " + FanHeatRule.degrees(t1, fahrenheit);
    }

    // ----- What the helper writes -----

    static final int NONE = 0, WRITE = 1, NOT_OURS = 2, BAD_READ = 3;

    /**
     * What to do to make INAIR's six point tables match what Toolkit wants.
     *
     * @param write  per table: the values to send, or null to leave it
     * @param delete per table: remove INAIR's saved setting after sending (the Pod had none: INAIR goes back to its
     *               built-in values)
     * @param stock  the Pod's own points to remember first (encoded), or null to leave the memory as it is
     */
    record Plan(int action, int[][] write, boolean[] delete, String stock, boolean clearStock) {
        static final Plan NOTHING = new Plan(NONE, new int[6][], new boolean[6], null, false);
        static Plan refused(int why) { return new Plan(why, new int[6][], new boolean[6], null, false); }
    }

    /**
     * @param current    INAIR's six saved tables as read ("null" when unset; null when one couldn't be read)
     * @param stock      Toolkit's memory of the Pod's own points ("null" when none is held)
     * @param curve      the chosen curve, or null for none
     * @param userAction the user just chose (written even if a table was changed elsewhere)
     */
    static Plan plan(String[] current, String stock, Curve curve, boolean userAction) {
        if (current == null || current.length != 6 || stock == null) return Plan.refused(BAD_READ);
        int[][] now = new int[6][];
        boolean[] unset = new boolean[6];
        for (int i = 0; i < 6; i++) {
            if (current[i] == null) return Plan.refused(BAD_READ);
            unset[i] = "null".equals(current[i]);
            if (!unset[i] && (now[i] = parse3(current[i])) == null) return Plan.refused(BAD_READ);
        }
        boolean held = !"null".equals(stock);
        int[][] own;
        boolean[] ownUnset = new boolean[6];
        if (held) {
            own = parseStock(stock);
            if (own == null) return Plan.refused(BAD_READ);
            for (int i = 0; i < 6; i++) ownUnset[i] = own[i] == null;
        } else {
            if (curve == null) return Plan.NOTHING;
            own = now;
            ownUnset = unset;
        }
        int[][] write = new int[6][];
        boolean[] delete = new boolean[6];
        boolean any = false;
        for (int i = 0; i < 6; i++) {
            int[] want = curve == null ? null : curve.table(i);
            boolean wantUnset = want == null && ownUnset[i];
            if (want == null) want = own[i];
            boolean matches = wantUnset ? unset[i] : !unset[i] && Arrays.equals(now[i], want);
            if (matches) continue;
            boolean ours = unset[i] ? ownUnset[i] : !ownUnset[i] && Arrays.equals(now[i], own[i]);
            if (!userAction && !ours && !(curve != null && held)) return Plan.refused(NOT_OURS);
            if (wantUnset) {
                // INAIR keeps the values it was sent until it restarts, so send its built-in ones, then remove the setting.
                write[i] = BUILT_IN[i].clone();
                delete[i] = true;
            } else {
                write[i] = want.clone();
            }
            any = true;
        }
        String remember = curve != null && !held ? encodeStock(now) : null;
        boolean clear = curve == null && held;
        if (!any && remember == null && !clear) return Plan.NOTHING;
        return new Plan(WRITE, write, delete, remember, clear);
    }

    /** "40,50,55" → {40,50,55}; null for anything else. */
    static int[] parse3(String text) {
        if (text == null || !text.matches("\\d{1,3},\\d{1,3},\\d{1,3}")) return null;
        int[] v = Arrays.stream(text.split(",")).mapToInt(Integer::parseInt).toArray();
        for (int value : v) if (value > 999) return null;
        return v;
    }

    static String encode3(int[] v) {
        return v[0] + "," + v[1] + "," + v[2];
    }

    /** Six tables, "x" between them, "u" for one the Pod had no saved value for. */
    static String encodeStock(int[][] tables) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < 6; i++) {
            if (i > 0) out.append('x');
            out.append(tables[i] == null ? "u" : encode3(tables[i]));
        }
        return out.toString();
    }

    /** The memory back as six tables (null entries: unset); null when it doesn't read. */
    static int[][] parseStock(String text) {
        if (text == null) return null;
        String[] parts = text.split("x", -1);
        if (parts.length != 6) return null;
        int[][] tables = new int[6][];
        for (int i = 0; i < 6; i++) {
            if ("u".equals(parts[i])) continue;
            if ((tables[i] = parse3(parts[i])) == null) return null;
        }
        return tables;
    }

    // ----- The helper's status: the layout of readFanStatus's longer answer -----

    /**
     * After FanSpeedCommand's five values: INAIR's temperature, the curve (or -1s), the Pod's own speeds and up points
     * (STATUS_LENGTH, helper 1120), then from helper 1121 the Pod's own CPU and GPU load points (LOADS_LENGTH).
     */
    static final int AT_TEMP = 5, AT_CURVE = 6, AT_OWN_SPEEDS = 14, AT_OWN_TEMPS = 18, STATUS_LENGTH = 21,
            AT_OWN_LOADS = 21, LOADS_LENGTH = 27;

    /** The Pod's own load points in a status, {CPU, GPU}, or null when the status doesn't carry them. */
    static int[][] loadsIn(int[] status) {
        if (status == null || status.length < LOADS_LENGTH || status[AT_OWN_LOADS] < 0 || status[AT_OWN_LOADS + 3] < 0)
            return null;
        return new int[][]{Arrays.copyOfRange(status, AT_OWN_LOADS, AT_OWN_LOADS + 3),
                Arrays.copyOfRange(status, AT_OWN_LOADS + 3, AT_OWN_LOADS + 6)};
    }

    /**
     * The grey line under the load note: "INAIR's load levels: GPU over 35%, 45%, 55% · CPU over 44%, 56%, 69%"; null when
     * unknown or when a level isn't a load INAIR could reach.
     */
    static String levelsLine(int[][] loads) {
        if (loads == null || loads.length != 2) return null;
        for (int[] points : loads)
            if (points == null || points.length != 3) return null;
            else for (int point : points) if (point < 0 || point >= LOAD_OFF) return null;
        return "INAIR's load levels: GPU over " + percents(loads[1]) + " · CPU over " + percents(loads[0]);
    }

    private static String percents(int[] points) {
        return points[0] + "%, " + points[1] + "%, " + points[2] + "%";
    }

    /** The saved curve in a status, or null. */
    static Curve curveIn(int[] status) {
        if (status == null || status.length < STATUS_LENGTH || status[AT_CURVE] < 0) return null;
        Curve curve = new Curve(status[AT_CURVE], status[AT_CURVE + 1], status[AT_CURVE + 2], status[AT_CURVE + 3],
                status[AT_CURVE + 4], status[AT_CURVE + 5], status[AT_CURVE + 6], status[AT_CURVE + 7] == 1);
        return curve.valid() ? curve : null;
    }

    /** INAIR's temperature in a status (tenths of °C), or Integer.MIN_VALUE. */
    static int temperatureIn(int[] status) {
        return status == null || status.length < STATUS_LENGTH ? Integer.MIN_VALUE : status[AT_TEMP];
    }

    /** The starting curve a status suggests: the saved one, else the Pod's own. */
    static Curve startIn(int[] status) {
        Curve saved = curveIn(status);
        if (saved != null) return saved;
        boolean full = status != null && status.length >= STATUS_LENGTH;
        int[] speeds = full && status[AT_OWN_SPEEDS] >= 0 ? Arrays.copyOfRange(status, AT_OWN_SPEEDS, AT_OWN_SPEEDS + 4) : null;
        int[] temps = full && status[AT_OWN_TEMPS] >= 0 ? Arrays.copyOfRange(status, AT_OWN_TEMPS, AT_OWN_TEMPS + 3) : null;
        return starter(temps, speeds, true);
    }

    /** The Pod's own curve a status carries (for Start from INAIR's curve), keeping {@code temperatureOnly}. */
    static Curve ownIn(int[] status, boolean temperatureOnly) {
        boolean full = status != null && status.length >= STATUS_LENGTH;
        int[] speeds = full && status[AT_OWN_SPEEDS] >= 0 ? Arrays.copyOfRange(status, AT_OWN_SPEEDS, AT_OWN_SPEEDS + 4) : null;
        int[] temps = full && status[AT_OWN_TEMPS] >= 0 ? Arrays.copyOfRange(status, AT_OWN_TEMPS, AT_OWN_TEMPS + 3) : null;
        return starter(temps, speeds, temperatureOnly);
    }

    /**
     * INAIR's fan temperature now, in tenths of °C: the average of thermal zones 20 to 33, as its fan service reads
     * them (it also smooths them over time). Integer.MIN_VALUE when fewer than half read. Helper only.
     */
    static int inairTemperature() {
        long sum = 0;
        int count = 0;
        for (int zone = 20; zone <= 33; zone++) {
            int tenths;
            try {
                byte[] bytes = Files.readAllBytes(new File("/sys/class/thermal/thermal_zone" + zone + "/temp").toPath());
                tenths = bytes.length > 32 ? CpuTemperature.UNKNOWN
                        : CpuTemperature.tenths(new String(bytes, StandardCharsets.US_ASCII));
            } catch (java.io.IOException | RuntimeException unreadable) { tenths = CpuTemperature.UNKNOWN; }
            if (tenths == CpuTemperature.UNKNOWN) continue;
            sum += tenths;
            count++;
        }
        return count < 7 ? Integer.MIN_VALUE : (int) Math.round(sum / (double) count);
    }

    private static int clamp(int value, int low, int high) {
        return Math.max(low, Math.min(high, value));
    }
}
