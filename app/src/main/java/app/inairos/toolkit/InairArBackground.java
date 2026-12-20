package app.inairos.toolkit;

/** Holds INAIR's immersion at full while a Toolkit AR Space override is active. */
final class InairArBackground {
    private static final String MISSING = "null";

    private record Immersion(String auto, String level) {
        String encoded() { return auto + "," + level; }
    }

    private InairArBackground() {}

    static int state(InairSettingsCommand.Runner runner) {
        String preference = preference(runner);
        String saved = get(runner, "global", InairSettings.IMMERSION_RESTORE);
        if (preference == null || (decode(saved) == null && !MISSING.equals(saved))) return -1;
        if (!MISSING.equals(saved)) return 2;
        return "0".equals(preference) ? 0 : 1;
    }

    static boolean arSpaceChanged(InairSettingsCommand.Runner runner, boolean on) {
        if (!on) return restore(runner) || restore(runner.recovery());
        String preference = preference(runner);
        return preference != null && ("0".equals(preference) || hold(runner));
    }

    static boolean setPreference(InairSettingsCommand.Runner runner, boolean keep, boolean arSpaceOn) {
        if (!keep && !arSpaceChanged(runner, false)) return false;
        return put(runner, "global", InairSettings.KEEP_BACKGROUND, keep ? "1" : "0")
                && (!keep || !arSpaceOn || hold(runner));
    }

    private static boolean hold(InairSettingsCommand.Runner runner) {
        String saved = get(runner, "global", InairSettings.IMMERSION_RESTORE);
        Immersion before = current(runner);
        if (before == null) return false;
        if (MISSING.equals(saved)) {
            // Save the recovery values before either firmware setting can change.
            if (!put(runner, "global", InairSettings.IMMERSION_RESTORE, before.encoded())) return false;
        } else if (decode(saved) == null) return false;
        if (("0".equals(before.auto) || put(runner, "system", InairSettings.AUTO_IMMERSION, "0"))
                && (isFull(get(runner, "system", InairSettings.IMMERSION_LEVEL))
                || put(runner, "system", InairSettings.IMMERSION_LEVEL, "255"))
                && "0".equals(get(runner, "system", InairSettings.AUTO_IMMERSION))) return true;
        restore(runner.recovery());
        return false;
    }

    static boolean restore(InairSettingsCommand.Runner runner) {
        String saved = get(runner, "global", InairSettings.IMMERSION_RESTORE);
        if (MISSING.equals(saved)) return true;
        Immersion original = decode(saved);
        Immersion now = current(runner);
        if (original == null || now == null) return false;
        // An explicit stock change made after our override takes precedence.
        if (isFull(now.level) && !sameLevel(original.level, now.level)
                && !put(runner, "system", InairSettings.IMMERSION_LEVEL, original.level)) return false;
        if ("0".equals(now.auto) && !now.auto.equals(original.auto)
                && !put(runner, "system", InairSettings.AUTO_IMMERSION, original.auto)) return false;
        return put(runner, "global", InairSettings.IMMERSION_RESTORE, MISSING);
    }

    private static Immersion current(InairSettingsCommand.Runner runner) {
        String auto = get(runner, "system", InairSettings.AUTO_IMMERSION);
        String level = get(runner, "system", InairSettings.IMMERSION_LEVEL);
        return validAuto(auto) && validLevel(level) ? new Immersion(auto, level) : null;
    }

    private static Immersion decode(String text) {
        if (text == null) return null;
        String[] values = text.split(",", -1);
        return values.length == 2 && validAuto(values[0]) && validLevel(values[1])
                ? new Immersion(values[0], values[1]) : null;
    }

    private static String preference(InairSettingsCommand.Runner runner) {
        String value = get(runner, "global", InairSettings.KEEP_BACKGROUND);
        return validAuto(value) ? value : null;
    }

    private static boolean validAuto(String value) {
        return MISSING.equals(value) || "0".equals(value) || "1".equals(value);
    }

    private static boolean validLevel(String value) {
        if (MISSING.equals(value)) return true;
        if (value == null || !value.matches("[0-9.Ee+\\-]{1,24}")) return false;
        try {
            float level = Float.parseFloat(value);
            return level >= 0 && level <= 255;
        } catch (NumberFormatException invalid) { return false; }
    }

    private static boolean isFull(String value) { return sameLevel("255", value); }

    private static boolean sameLevel(String expected, String actual) {
        if (expected.equals(actual)) return true;
        return validLevel(actual) && !MISSING.equals(actual) && !MISSING.equals(expected)
                && Float.compare(Float.parseFloat(expected), Float.parseFloat(actual)) == 0;
    }

    private static String get(InairSettingsCommand.Runner runner, String table, String key) {
        String result = runner.run("/system/bin/settings", "--user", "0", "get", table, key);
        return result == null ? null : result.trim();
    }

    private static boolean put(InairSettingsCommand.Runner runner, String table, String key, String value) {
        String reply = MISSING.equals(value)
                ? runner.run("/system/bin/settings", "--user", "0", "delete", table, key)
                : runner.run("/system/bin/settings", "--user", "0", "put", table, key, value);
        if (reply == null) return false;
        String actual = get(runner, table, key);
        return InairSettings.IMMERSION_LEVEL.equals(key) ? sameLevel(value, actual) : value.equals(actual);
    }
}
