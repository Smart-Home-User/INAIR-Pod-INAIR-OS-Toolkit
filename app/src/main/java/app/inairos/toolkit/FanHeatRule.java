package app.inairos.toolkit;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * The fan heat rule (Automations › Manage rules, Pods with a fan): while the Pod's processor is hot the fan goes to
 * Auto (INAIR's Default), over app fan rules set to Silent or Off and over the fan setting itself; once it cools to the lower
 * level the fan goes back to what those say. Toolkit's helper reads the temperature (the hottest CPU core) and switches
 * the fan; nothing saved is changed.
 *
 * <p>Levels are named and stored in °C; they are shown in Android's own temperature unit (°F where the region or
 * Regional preferences say so). Portable settings, backed up.
 */
final class FanHeatRule {
    private FanHeatRule() {}

    static final String STORE = PerAppAutomationSettings.STORE;
    /** The level (°C) the fan goes to Default at; 0 = the rule is off. */
    static final String ON = "fan_heat_on";
    /** The level (°C) it goes back at; always a level below ON. */
    static final String COOL = "fan_heat_cool";

    /**
     * The named levels, in °C of the hottest CPU core averaged over half a minute. The rule turns on at Warm, Hot or
     * Very hot and goes back at a level below. A fan Pod idles at about 41-46 °C and sits near 47 °C in a light app; a
     * heavy app takes it past 60 °C in about two minutes and past 70 °C in about seven, even with INAIR's Default fan
     * at its top step.
     */
    static final int COOL_LEVEL = 45, WARM = 50, HOT = 60, VERY_HOT = 70;
    static final int[] LEVELS = {COOL_LEVEL, WARM, HOT, VERY_HOT};
    static final String[] NAMES = {"Cool", "Warm", "Hot", "Very hot"};
    static final int[] ON_LEVELS = {WARM, HOT, VERY_HOT};

    /** The helper's notice key: the rule took the fan over. */
    static final String KEY = "toolkit.fan.heat";
    /** The popup when it takes over. */
    static final String NOTICE_TITLE = "FAN SET TO AUTO", NOTICE_HINT = "The Pod is hot. It goes back when the Pod cools.";

    /** Whether the fan runs at full speed (FanSpeed.FULL) while hot, instead of INAIR's own speeds. Portable. */
    static final String FULL = "fan_heat_full";
    /** The helper's notice key and popup for full speed. */
    static final String KEY_FULL = "toolkit.fan.heat.full";
    static final String FULL_TITLE = "FAN AT FULL SPEED", FULL_HINT = "The Pod is hot. It slows again when the Pod cools.";
    /** Said where Silent or Off is chosen while this rule is off. */
    static final String SILENT_HINT = "Turn on When the Pod is hot (Automations › Manage rules) so the fan comes back "
            + "if the Pod heats up.";
    /** The "When hot, the fan runs at" choices (index 1 = full speed). */
    static final String[] SPEED_CHOICES = {"Auto", "Full speed (" + FanSpeed.FULL + "%)"};

    static boolean full(Context context) {
        return store(context).getBoolean(FULL, false);
    }

    static boolean saveFull(Context context, boolean full) {
        return store(context).edit().putBoolean(FULL, full).commit();
    }

    static int on(Context context) {
        int value = store(context).getInt(ON, 0);
        return validOn(value) ? value : 0;
    }

    /** The level it goes back at: the saved one when it is below ON, else the next level below. */
    static int cool(Context context) {
        int on = on(context);
        if (on == 0) return 0;
        int value = store(context).getInt(COOL, 0);
        return validCool(on, value) ? value : below(on);
    }

    static boolean save(Context context, int on, int cool) {
        if (on != 0 && !validOn(on)) return false;
        if (on != 0 && !validCool(on, cool)) cool = below(on);
        return store(context).edit().putInt(ON, on).putInt(COOL, on == 0 ? 0 : cool).commit();
    }

    static boolean validOn(int value) {
        for (int level : ON_LEVELS) if (level == value) return true;
        return false;
    }

    static boolean validCool(int on, int value) {
        for (int level : LEVELS) if (level == value) return value < on;
        return false;
    }

    /** The next named level below {@code level} (Cool below Warm). Pure. */
    static int below(int level) {
        int best = COOL_LEVEL;
        for (int candidate : LEVELS) if (candidate < level) best = candidate;
        return best;
    }

    /** The levels the rule may go back at for this ON level: every named level below it. Pure. */
    static int[] coolLevels(int on) {
        return java.util.Arrays.stream(LEVELS).filter(level -> level < on).toArray();
    }

    /**
     * Whether the Pod counts as hot after this reading (tenths of °C): it becomes hot at ON and stays hot until it
     * cools to COOL, so the fan doesn't flick on and off around one value. An unknown reading keeps the state. Pure.
     */
    static boolean nextHot(boolean hot, int tenths, int on, int cool) {
        if (on <= 0 || tenths == Integer.MIN_VALUE) return on > 0 && hot;
        return hot ? tenths > cool * 10 : tenths >= on * 10;
    }

    /** Readings averaged (one every 5 seconds, so about 30 seconds): an app starting spikes one core for a moment. */
    static final int AVERAGED = 6;

    /** The average of the last {@link #AVERAGED} known readings (tenths of °C); unknown readings are skipped. */
    static final class Average {
        private final int[] recent = new int[AVERAGED];
        private int count, next;

        /** Adds a reading and returns the average so far, or Integer.MIN_VALUE with no known reading yet. */
        int add(int tenths) {
            if (tenths != Integer.MIN_VALUE) {
                recent[next] = tenths;
                next = (next + 1) % AVERAGED;
                if (count < AVERAGED) count++;
            }
            if (count == 0) return Integer.MIN_VALUE;
            long sum = 0;
            for (int i = 0; i < count; i++) sum += recent[i];
            return (int) Math.round(sum / (double) count);
        }

        void clear() { count = next = 0; }
    }

    /** Android's temperature unit is Fahrenheit (the region's default, or Regional preferences). */
    static boolean fahrenheit() {
        try {
            return androidx.core.text.util.LocalePreferences.TemperatureUnit.FAHRENHEIT
                    .equals(androidx.core.text.util.LocalePreferences.getTemperatureUnit());
        } catch (RuntimeException | LinkageError unavailable) { return false; }
    }

    /** "60 °C" or, in Fahrenheit, the exact conversion "140 °F". Pure apart from the unit. */
    static String degrees(int celsius, boolean fahrenheit) {
        if (!fahrenheit) return celsius + " °C";
        return Math.round(celsius * 9 / 5f + 32) + " °F";
    }

    /** A reading in tenths of °C, rounded to whole degrees in the unit shown. */
    static String reading(int tenths, boolean fahrenheit) {
        float celsius = tenths / 10f;
        return Math.round(fahrenheit ? celsius * 9 / 5f + 32 : celsius) + (fahrenheit ? " °F" : " °C");
    }

    /** "Hot (60 °C)". */
    static String label(int level, boolean fahrenheit) {
        for (int i = 0; i < LEVELS.length; i++)
            if (LEVELS[i] == level) return NAMES[i] + " (" + degrees(level, fahrenheit) + ")";
        return degrees(level, fahrenheit);
    }

    private static SharedPreferences store(Context context) {
        return context.getSharedPreferences(STORE, Context.MODE_PRIVATE);
    }
}
