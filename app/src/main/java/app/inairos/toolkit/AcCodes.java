package app.inairos.toolkit;

/** Settings for manual AC learning. A setting is sent only when its recording exists. */
final class AcCodes {
    private AcCodes() {}

    /** Mode and fan names, in the order the remote's Mode and Fan speed buttons step through them. */
    static final String AUTO = "auto", COOL = "cool", DRY = "dry", HEAT = "heat", FAN = "fan";
    static final String[] MODES = {AUTO, COOL, DRY, HEAT, FAN};
    static final String[] MODE_NAMES = {"Auto", "Cool", "Dry", "Heat", "Fan"};
    static final String LOW = "low", MED = "med", HIGH = "high";
    static final String[] FANS = {AUTO, LOW, MED, HIGH};
    static final String[] FAN_NAMES = {"Auto", "Low", "Med", "High"};
    /** Optional buttons on AC remotes. */
    static final String SWING = "swing", DIRECT = "direct", SLEEP = "sleep", TURBO = "turbo", LED = "led", CLEAN = "clean";

    static final int MIN_C = 16, MAX_C = 30, MIN_F = 61, MAX_F = 86;

    /** A whole AC setting. Fahrenheit is how the temperature is counted. */
    record State(boolean on, String mode, int temp, String fan, boolean sleep, boolean fahrenheit) {
        State withOn(boolean v) { return new State(v, mode, temp, fan, sleep, fahrenheit); }
        State withMode(String v) { return new State(on, v, temp, fan, sleep, fahrenheit); }
        State withTemp(int v) { return new State(on, mode, v, fan, sleep, fahrenheit); }
        State withFan(String v) { return new State(on, mode, temp, v, sleep, fahrenheit); }
        State withSleep(boolean v) { return new State(on, mode, temp, fan, v, fahrenheit); }
        /** The same setting counted in the other unit. */
        State inUnit(boolean f) {
            if (f == fahrenheit) return this;
            int t = f ? Math.round(temp * 9f / 5f + 32f) : Math.round((temp - 32f) * 5f / 9f);
            return new State(on, mode, clampTemp(t, f), fan, sleep, f);
        }
        /** Auto and Dry run their own fan: the remote shows Auto. */
        String shownFan() { return AUTO.equals(mode) || DRY.equals(mode) ? AUTO : fan; }
    }

    static State defaults(boolean fahrenheit) {
        return new State(false, COOL, fahrenheit ? 75 : 24, AUTO, false, fahrenheit);
    }

    static int minTemp(boolean f) { return f ? MIN_F : MIN_C; }
    static int maxTemp(boolean f) { return f ? MAX_F : MAX_C; }
    static int clampTemp(int t, boolean f) { return Math.max(minTemp(f), Math.min(maxTemp(f), t)); }

    static int modeIndex(String mode) { return index(MODES, mode); }
    static int fanIndex(String fan) { return index(FANS, fan); }
    static String modeName(String mode) { int i = modeIndex(mode); return i < 0 ? mode : MODE_NAMES[i]; }
    static String fanName(String fan) { int i = fanIndex(fan); return i < 0 ? fan : FAN_NAMES[i]; }

    private static int index(String[] list, String v) {
        for (int i = 0; i < list.length; i++) if (list[i].equals(v)) return i;
        return -1;
    }
}
