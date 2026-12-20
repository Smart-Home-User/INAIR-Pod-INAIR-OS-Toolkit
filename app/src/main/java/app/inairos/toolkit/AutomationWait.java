package app.inairos.toolkit;

import android.content.SharedPreferences;

import java.util.HashSet;
import java.util.Set;

/**
 * "Wait before running" for automations. The wait came on top of each automation's own short readiness
 * wait. A set wait replaces a step's built-in settle time, which stays the shortest wait ({@link #atLeast});
 * a wait right after a trigger still counts from when the trigger is ready to run. Seconds to minutes only: milliseconds are the built-in waits' job, and after hours the situation
 * would usually have changed.
 * Stored in seconds (0 = Default, today's timing; up to 10 minutes) and set with a time chip that opens a minutes:seconds
 * field and a slider. 936 stored an index into {@link #LEGACY_SECONDS} under other keys; {@link #migrate} converts
 * those, and SettingsBackup converts them in older backups.
 */
final class AutomationWait {
    static final int NONE = 0, MAX_SECONDS = 600;
    /** No wait of your own means today's timing, so the chip says Default rather than None. */
    static final String DEFAULT_LABEL = "Default";
    /** 936's choices: waits it saved (or backed up) are an index into this list. */
    static final int[] LEGACY_SECONDS = {0, 1, 2, 3, 5, 10, 15, 30, 60, 120, 300, 600};
    /** The slider: 1-second steps up to 1 minute on its left half, 15-second steps from 1 to 10 minutes on its right. */
    static final int SLIDER_STEPS = 60 + (MAX_SECONDS - 60) / 15;
    /** The slider's marks: None, 30 s, 1 min, 5 min and 10 min. */
    static final int[] SCALE_SECONDS = {0, 30, 60, 300, 600};
    static final String[] SCALE_LABELS = {DEFAULT_LABEL, "30 s", "1 min", "5 min", "10 min"};
    /** parse(): text that isn't minutes:seconds or seconds, and a time over 10:00. */
    static final int UNREADABLE = -1, TOO_LONG = -2;

    private AutomationWait() {}

    static boolean valid(int seconds) {
        return seconds >= 0 && seconds <= MAX_SECONDS;
    }

    static long millis(int seconds) {
        return valid(seconds) ? seconds * 1000L : 0L;
    }

    /**
     * How long a step waits, in ms. A set wait replaces the step's
     * built-in settle time instead of adding to it; the settle time is the shortest wait (and what no wait gives).
     */
    static long atLeast(long builtInMs, long waitMs) {
        return Math.max(Math.max(0L, builtInMs), waitMs);
    }

    /** A 936 wait (index) in seconds; None for an index it never had. */
    static int fromLegacyIndex(int index) {
        return index >= 0 && index < LEGACY_SECONDS.length ? LEGACY_SECONDS[index] : NONE;
    }

    /** "0:05", "1:30", "10:00"; "Default" for no wait of your own. The chip shows the time with no "+". */
    static String chip(int seconds) {
        return seconds <= 0 ? DEFAULT_LABEL : clock(seconds);
    }

    static String clock(int seconds) {
        int value = Math.max(0, seconds);
        return value / 60 + ":" + (value % 60 < 10 ? "0" : "") + value % 60;
    }

    /** "5 s", "1 min", "1 min 30 s" for card summaries; "" for None. */
    static String shortLabel(int seconds) {
        if (seconds <= 0) return "";
        int minutes = seconds / 60, rest = seconds % 60;
        if (minutes == 0) return rest + " s";
        return rest == 0 ? minutes + " min" : minutes + " min " + rest + " s";
    }

    /** "Default timing", "5 seconds", "1 minute 30 seconds", for screen readers. */
    static String spoken(int seconds) {
        if (seconds <= 0) return "Default timing";
        int minutes = seconds / 60, rest = seconds % 60;
        String min = minutes == 0 ? "" : minutes + (minutes == 1 ? " minute" : " minutes");
        String sec = rest == 0 ? "" : rest + (rest == 1 ? " second" : " seconds");
        return min.isEmpty() ? sec : sec.isEmpty() ? min : min + " " + sec;
    }

    /** The slider position nearest to {@code seconds}. */
    static int sliderPosition(int seconds) {
        int value = Math.max(0, Math.min(MAX_SECONDS, seconds));
        return value <= 60 ? value : 60 + Math.round((value - 60) / 15f);
    }

    static int sliderSeconds(int position) {
        int value = Math.max(0, Math.min(SLIDER_STEPS, position));
        return value <= 60 ? value : 60 + (value - 60) * 15;
    }

    /** Where {@code seconds} sits along the slider, 0 to 1: the first minute fills the left half. */
    static float sliderFraction(int seconds) {
        int value = Math.max(0, Math.min(MAX_SECONDS, seconds));
        return value <= 60 ? value / 120f : 0.5f + (value - 60) / (2f * (MAX_SECONDS - 60));
    }

    /**
     * Minutes:seconds ("1:30", "01:30") or plain seconds ("90"); empty is None. Returns the seconds, or
     * {@link #UNREADABLE} or {@link #TOO_LONG}. Empty (or 0:00) is Default.
     */
    static int parse(String text) {
        String value = text == null ? "" : text.trim();
        if (value.isEmpty()) return NONE;
        int colon = value.indexOf(':');
        try {
            int seconds;
            if (colon < 0) {
                if (value.length() > 4 || !digits(value)) return UNREADABLE;
                seconds = Integer.parseInt(value);
            } else {
                String minutes = value.substring(0, colon), rest = value.substring(colon + 1);
                if (minutes.length() > 2 || rest.isEmpty() || rest.length() > 2
                        || !minutes.isEmpty() && !digits(minutes) || !digits(rest)) return UNREADABLE;
                int sec = Integer.parseInt(rest);
                if (sec > 59) return UNREADABLE;
                seconds = (minutes.isEmpty() ? 0 : Integer.parseInt(minutes)) * 60 + sec;
            }
            return seconds > MAX_SECONDS ? TOO_LONG : seconds;
        } catch (NumberFormatException bad) {
            return UNREADABLE;
        }
    }

    private static boolean digits(String text) {
        for (int i = 0; i < text.length(); i++) if (text.charAt(i) < '0' || text.charAt(i) > '9') return false;
        return !text.isEmpty();
    }

    // ---- 936's saved waits ----

    /** 936's keys (index values) and the 937 keys (seconds) that replace them. */
    static final String[][] LEGACY_TRIGGER_KEYS = {
            {ConnectAutomation.LEGACY_K_WAIT, ConnectAutomation.K_WAIT},
            {ConnectAutomation.LEGACY_K_WAIT_GESTURE, ConnectAutomation.K_WAIT_GESTURE},
            {ConnectAutomation.LEGACY_K_WAIT_APP, ConnectAutomation.K_WAIT_APP}};
    /** Where 936's one per-app wait goes: it delayed both of these. */
    static final String[] LEGACY_APP_WAIT_TARGETS = {PerAppAutomationSettings.WAIT_GESTURE, PerAppAutomationSettings.WAIT_OPEN};
    /** 931/936's Pause media on disconnect and its wait, removed in 937 (INAIR already pauses). */
    static final String[] RETIRED_KEYS = {ConnectAutomation.RETIRED_PAUSE, ConnectAutomation.RETIRED_PAUSE_WAIT};

    /**
     * Converts 936's saved waits to seconds (a value already saved in seconds wins) and removes them with the retired
     * Pause media settings. Cheap when there is nothing to convert. Returns false only when a needed write failed.
     */
    static synchronized boolean migrate(SharedPreferences prefs) {
        if (!hasLegacy(prefs)) return true;
        SharedPreferences.Editor edit = prefs.edit();
        try {
            for (ConnectAutomation.Trigger trigger : ConnectAutomation.Trigger.values()) {
                for (String[] pair : LEGACY_TRIGGER_KEYS) {
                    String old = trigger.key(pair[0]), next = trigger.key(pair[1]);
                    if (!prefs.contains(old)) continue;
                    if (!prefs.contains(next)) {
                        int seconds = fromLegacyIndex(intOr(prefs, old));
                        if (seconds > 0) edit.putInt(next, seconds);
                    }
                    edit.remove(old);
                }
            }
            if (prefs.contains(PerAppAutomationSettings.LEGACY_WAIT)) {
                // 936's one wait delayed both gesture mode and the "when it opens" actions; each now has its own.
                Set<String> converted = convertLegacyAppWaits(prefs.getStringSet(PerAppAutomationSettings.LEGACY_WAIT, null));
                for (String key : LEGACY_APP_WAIT_TARGETS) {
                    if (!prefs.contains(key) && converted != null && !converted.isEmpty()) edit.putStringSet(key, converted);
                }
                edit.remove(PerAppAutomationSettings.LEGACY_WAIT);
            }
        } catch (RuntimeException damaged) {
            // A damaged old value is dropped rather than converted.
        }
        for (String key : RETIRED_KEYS) edit.remove(key);
        for (ConnectAutomation.Trigger trigger : ConnectAutomation.Trigger.values())
            for (String[] pair : LEGACY_TRIGGER_KEYS) edit.remove(trigger.key(pair[0]));
        edit.remove(PerAppAutomationSettings.LEGACY_WAIT);
        return edit.commit();
    }

    private static boolean hasLegacy(SharedPreferences prefs) {
        for (String key : RETIRED_KEYS) if (prefs.contains(key)) return true;
        if (prefs.contains(PerAppAutomationSettings.LEGACY_WAIT)) return true;
        for (ConnectAutomation.Trigger trigger : ConnectAutomation.Trigger.values())
            for (String[] pair : LEGACY_TRIGGER_KEYS) if (prefs.contains(trigger.key(pair[0]))) return true;
        return false;
    }

    private static int intOr(SharedPreferences prefs, String key) {
        try {
            return prefs.getInt(key, NONE);
        } catch (ClassCastException wrongType) {
            return NONE;
        }
    }

    /**
     * 936's per-app waits ("package, unit separator, index digit") as 937's ("package, unit separator, seconds");
     * null when an entry is malformed. Entries for no wait are left out.
     */
    static Set<String> convertLegacyAppWaits(Set<?> legacy) {
        if (legacy == null) return new HashSet<>();
        if (legacy.size() > WindowPositionRules.MAX_RULES) return null;
        Set<String> result = new HashSet<>();
        for (Object item : legacy) {
            if (!(item instanceof String entry)) return null;
            String[] pair = entry.split("\u001f", -1);
            if (pair.length != 2 || !Ai3dRules.packageName(pair[0]) || pair[1].length() != 1) return null;
            int seconds = fromLegacyIndex(pair[1].charAt(0) - '0');
            if (seconds > 0) result.add(pair[0] + '\u001f' + seconds);
        }
        return result;
    }
}
