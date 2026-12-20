package app.inairos.toolkit;

import java.util.Arrays;
import java.util.Locale;

/**
 * Custom fan speed (Pods with a fan). INAIR's fan service drives the fan from a four-step speed table (duty in percent,
 * saved as the global setting {@code fans-speed}) while Fan mode is Auto (INAIR's Default); Silent is a fixed speed and
 * Off stops it. Toolkit sets one steady speed by writing all four steps the same, or a curve's four speeds
 * ({@link FanCurve}), and keeps the Pod's own table so it can put it back. INAIR keeps the fan at or under about 33,000 rpm, so 65% is the most that lasts; it runs at 5% (about
 * 10,000 rpm on the tested fan) and stops at 1%. Pure apart from formatting; the helper does the reads and writes
 * ({@link FanSpeedCommand}).
 */
final class FanSpeed {
    private FanSpeed() {}

    static final int MIN = 5, MAX = 65, FULL = 65;
    /** INAIR's own fan settings (global). */
    static final String TABLE_KEY = "fans-speed";
    static final String FAN_TYPE_KEY = "dp_fan_type";
    /** Toolkit's keys (global, written by the helper): the chosen speed, and the Pod's own table while one is set. */
    static final String CUSTOM_KEY = "inair_toolkit_fan_custom", STOCK_KEY = "inair_toolkit_fan_stock";
    /** The Pod had no saved table (INAIR then uses its built-in one). */
    static final String UNSET = "unset";
    /** INAIR's built-in table, used when the setting is missing. */
    static final int[] BUILT_IN = {0, 30, 60, 100};

    /** Fan mode's Custom choice: its page title and the searchable name. */
    static final String TITLE = "Custom fan speed", INAIR_SPEEDS = "INAIR's speeds", CUSTOM = "Custom";
    static final String LIMIT_NOTE = "INAIR keeps the fan at or under about 33,000 rpm, so 65% is the most it allows.";
    static final String DEFAULT_NOTE = "Automations set to Silent or Off still use those while they run; ones set to "
            + "Auto use this speed.";
    static final String STAYS_NOTE = "The fan runs only with an external display connected. Your speed stays through "
            + "unplugging and restarts until you choose another Fan mode.";

    /** "45,45,45,45" → {45,45,45,45}; null for anything else (including "null"). */
    static int[] parse(String text) {
        if (text == null || !text.matches("\\d{1,3},\\d{1,3},\\d{1,3},\\d{1,3}")) return null;
        String[] parts = text.split(",");
        int[] table = new int[4];
        for (int i = 0; i < 4; i++) {
            table[i] = Integer.parseInt(parts[i]);
            if (table[i] > 100) return null;
        }
        return table;
    }

    static String encode(int[] table) {
        return table[0] + "," + table[1] + "," + table[2] + "," + table[3];
    }

    static int[] uniform(int percent) {
        return new int[]{percent, percent, percent, percent};
    }

    static boolean valid(int percent) {
        return percent >= MIN && percent <= MAX;
    }

    /** A table Toolkit writes: all four steps the same, within MIN..MAX. */
    static boolean toolkitTable(int[] table) {
        return table != null && valid(table[0]) && table[0] == table[1] && table[1] == table[2] && table[2] == table[3];
    }

    static final int NONE = 0, WRITE = 1, NOT_OURS = 2, BAD_READ = 3;

    /**
     * What to do to make INAIR's table match what Toolkit wants.
     *
     * @param action NONE, WRITE (see the fields) or a reason nothing is written
     * @param stock  the Pod's own table to remember first (encoded, or UNSET), or null to leave the memory as it is
     * @param write  the table to send, or null
     * @param deleteTable remove INAIR's saved table after writing (the Pod had none: INAIR goes back to its built-in one)
     * @param clearStock  forget the Pod's own table afterwards (it is back)
     */
    record Plan(int action, String stock, int[] write, boolean deleteTable, boolean clearStock) {
        static final Plan NOTHING = new Plan(NONE, null, null, false, false);
        static Plan refused(int why) { return new Plan(why, null, null, false, false); }
    }

    /**
     * @param current    INAIR's saved table as read ("null" when unset; null when it couldn't be read)
     * @param stock      Toolkit's memory of the Pod's own table ("null" when none is held)
     * @param custom     the chosen speed (0 = INAIR's speeds, or a curve below)
     * @param hotFull    the heat rule wants full speed now
     * @param userAction the user just chose a speed (written even if the table was changed elsewhere)
     */
    static Plan plan(String current, String stock, int custom, boolean hotFull, boolean userAction) {
        return plan(current, stock, custom, null, hotFull, userAction);
    }

    /** The same, with a curve's four speeds ({@link FanCurve}; null for none), which win over {@code custom}. */
    static Plan plan(String current, String stock, int custom, int[] curve, boolean hotFull, boolean userAction) {
        if (current == null || stock == null) return Plan.refused(BAD_READ);
        boolean unsetNow = "null".equals(current);
        int[] now = unsetNow ? null : parse(current);
        if (!unsetNow && now == null) return Plan.refused(BAD_READ);
        boolean held = !"null".equals(stock);
        boolean stockUnset = UNSET.equals(stock);
        int[] own = held ? (stockUnset ? null : parse(stock)) : now;
        if (held && !stockUnset && own == null) return Plan.refused(BAD_READ);
        boolean ours = unsetNow ? stockUnset
                : Arrays.equals(now, own) || toolkitTable(now) || curve != null && Arrays.equals(now, curve);
        int[] want = hotFull ? uniform(FULL) : curve != null ? curve.clone() : valid(custom) ? uniform(custom) : null;
        if (want == null) {
            if (!held) return Plan.NOTHING;
            if (!userAction && !ours) return Plan.refused(NOT_OURS);
            if (stockUnset) {
                return unsetNow ? new Plan(WRITE, null, null, false, true)
                        : new Plan(WRITE, null, BUILT_IN.clone(), true, true);
            }
            return Arrays.equals(now, own) ? new Plan(WRITE, null, null, false, true)
                    : new Plan(WRITE, null, own, false, true);
        }
        if (Arrays.equals(now, want)) return Plan.NOTHING;
        if (held && !userAction && !ours) return Plan.refused(NOT_OURS);
        String remember = held ? null : unsetNow ? UNSET : encode(now);
        return new Plan(WRITE, remember, want, false, false);
    }

    /** Measured on the tested fan (type 1): duty percent → rpm. Between points it's a straight line. */
    private static final int[][] MEASURED = {{5, 10440}, {8, 12180}, {10, 13140}, {12, 14010}, {15, 15420},
            {20, 17520}, {25, 19590}, {30, 21000}, {50, 27900}, {65, 32000}};

    /** About how fast the tested fan type turns at this speed, rounded to 100 rpm; -1 outside MIN..MAX. */
    static int estimateRpm(int percent) {
        if (!valid(percent)) return -1;
        for (int i = 1; i < MEASURED.length; i++) {
            int[] a = MEASURED[i - 1], b = MEASURED[i];
            if (percent <= b[0]) {
                float t = (percent - a[0]) / (float) (b[0] - a[0]);
                return Math.round((a[1] + t * (b[1] - a[1])) / 100f) * 100;
            }
        }
        return -1;
    }

    /** "21,000 rpm". */
    static String rpm(int rpm) {
        return String.format(Locale.US, "%,d rpm", rpm);
    }

    /** "45% · about 25,600 rpm" for the slider (the estimate only on the tested fan type). */
    static String choice(int percent, boolean estimate) {
        int rpm = estimate ? estimateRpm(percent) : -1;
        return rpm > 0 ? percent + "% · about " + rpm(rpm) : percent + "%";
    }

    /** The live line: "Fan 30% · 21,000 rpm", "Fan stopped", or "" when unknown. */
    static String live(int duty, int rpm) {
        if (rpm < 0 || duty < 0) return "";
        if (rpm == 0 || duty == 0) return "Fan stopped";
        return "Fan " + duty + "% · " + rpm(rpm);
    }

    /** The Settings row value. */
    static String label(int custom) {
        return valid(custom) ? CUSTOM + " " + custom + "%" : INAIR_SPEEDS;
    }
}
