package app.inairos.toolkit;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What an automation's gesture mode does when you leave the app, for each window mode. It applies only
 * when you land somewhere without its own gesture rule (another app with a rule always uses its own mode). Go back to
 * the earlier mode is the default and is never stored. Stored per app (its own gesture mode) or per App group (the
 * group's gesture mode), in the per-app automation store. Portable.
 */
final class GestureLeave {
    static final int EARLIER = 0, NATIVE = 1, KEEP = 2;
    static final String SINGLE_KEY = "gesture_leave", MULTI_KEY = "gesture_leave_multi";
    static final String CONDITION = "When you leave the app";
    static final String[] LABELS = {"Go back to the earlier mode", "Switch to Native Air Mouse", "Keep this mode"};
    static final String[] HINTS = {
            "The mode from before you opened the app comes back.",
            "Native Air Mouse comes back, whatever mode was on before.",
            "This mode stays on. It becomes the earlier mode for the next app."};
    /** The card's short form after the mode ("Gesture: Media, then Native Air Mouse"); none for the default. */
    static final String[] SHORT = {"", "then Native Air Mouse", "kept after"};
    private static final String F = "\u001f";

    private GestureLeave() {}

    static boolean validCode(int code) { return code == EARLIER || code == NATIVE || code == KEEP; }

    static String key(int mode) { return mode == PerAppAutomationSettings.MULTI ? MULTI_KEY : SINGLE_KEY; }

    /** An app's package or an App group's id. */
    static boolean validSubject(String subject) {
        return subject != null && (Ai3dRules.packageName(subject) || AutomationGroups.validId(subject));
    }

    static boolean valid(Set<?> encoded) {
        if (encoded == null || encoded.size() > WindowPositionRules.MAX_RULES + AutomationGroups.MAX_GROUPS)
            return false;
        Set<String> seen = new HashSet<>();
        for (Object item : encoded) {
            if (!(item instanceof String text)) return false;
            String[] pair = text.split(F, -1);
            if (pair.length != 2 || !validSubject(pair[0]) || !seen.add(pair[0])) return false;
            if (!"1".equals(pair[1]) && !"2".equals(pair[1])) return false;
        }
        return true;
    }

    static Map<String, Integer> decode(Set<?> encoded) {
        Map<String, Integer> out = new HashMap<>();
        if (!valid(encoded)) return out;
        for (Object item : encoded) {
            String[] pair = ((String) item).split(F, -1);
            out.put(pair[0], Integer.parseInt(pair[1]));
        }
        return out;
    }

    static Set<String> encode(Map<String, Integer> choices) {
        Set<String> out = new HashSet<>();
        for (Map.Entry<String, Integer> choice : choices.entrySet())
            if (choice.getValue() != EARLIER) out.add(choice.getKey() + F + choice.getValue());
        return out;
    }

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences(PerAppAutomationSettings.STORE, Context.MODE_PRIVATE);
    }

    static Map<String, Integer> load(Context context, int mode) {
        try {
            return decode(preferences(context).getStringSet(key(mode), Collections.emptySet()));
        } catch (RuntimeException unavailable) {
            return new HashMap<>();
        }
    }

    /** {Single-window, Multi-window} for an app or a group. */
    static int[] get(Context context, String subject) {
        if (subject == null) return new int[]{EARLIER, EARLIER};
        return new int[]{load(context, PerAppAutomationSettings.SINGLE).getOrDefault(subject, EARLIER),
                load(context, PerAppAutomationSettings.MULTI).getOrDefault(subject, EARLIER)};
    }

    /** Sets both window modes' choices for one app or group (the default removes its entry). */
    static synchronized boolean set(Context context, String subject, int single, int multi) {
        if (!validSubject(subject) || !validCode(single) || !validCode(multi)) return false;
        Map<String, Integer> singles = load(context, PerAppAutomationSettings.SINGLE);
        Map<String, Integer> multis = load(context, PerAppAutomationSettings.MULTI);
        if (singles.getOrDefault(subject, EARLIER) == single && multis.getOrDefault(subject, EARLIER) == multi)
            return true;
        if (single == EARLIER) singles.remove(subject); else singles.put(subject, single);
        if (multi == EARLIER) multis.remove(subject); else multis.put(subject, multi);
        Set<String> s = encode(singles), m = encode(multis);
        return valid(s) && valid(m) && preferences(context).edit().putStringSet(SINGLE_KEY, s)
                .putStringSet(MULTI_KEY, m).commit();
    }

    static boolean remove(Context context, String subject) {
        return set(context, subject, EARLIER, EARLIER);
    }

    /** Manage defaults' Clear gesture mode rules and Remove all automations: the apps' choices (groups keep theirs). */
    static synchronized boolean clearApps(Context context) {
        Map<String, Integer> singles = load(context, PerAppAutomationSettings.SINGLE);
        Map<String, Integer> multis = load(context, PerAppAutomationSettings.MULTI);
        singles.keySet().removeIf(subject -> !AutomationGroups.validId(subject));
        multis.keySet().removeIf(subject -> !AutomationGroups.validId(subject));
        return preferences(context).edit().putStringSet(SINGLE_KEY, encode(singles))
                .putStringSet(MULTI_KEY, encode(multis)).commit();
    }

    /** Every group's choice (Remove all automations removes the groups). */
    static synchronized boolean clearGroups(Context context) {
        Map<String, Integer> singles = load(context, PerAppAutomationSettings.SINGLE);
        Map<String, Integer> multis = load(context, PerAppAutomationSettings.MULTI);
        singles.keySet().removeIf(AutomationGroups::validId);
        multis.keySet().removeIf(AutomationGroups::validId);
        return preferences(context).edit().putStringSet(SINGLE_KEY, encode(singles))
                .putStringSet(MULTI_KEY, encode(multis)).commit();
    }

    /** A choice only means something while that window mode's gesture mode is set. */
    static int[] effective(PerAppAutomationSettings.Rule rule, int[] choices) {
        int unchanged = PerAppAutomationSettings.UNCHANGED;
        return new int[]{rule.gesture(PerAppAutomationSettings.SINGLE) == unchanged ? EARLIER : choices[0],
                rule.gesture(PerAppAutomationSettings.MULTI) == unchanged ? EARLIER : choices[1]};
    }

    /**
     * What the helper gets: {Single-window, Multi-window} per app, from whoever sets that window mode's gesture mode
     * (the app itself, else its group; a turned-off app follows its group, as AutomationGroups.effective does). Apps
     * with only the default left out.
     */
    static Map<String, int[]> forHelper(Context context) {
        Map<String, PerAppAutomationSettings.Rule> own =
                PerAppAutomationSettings.withoutTurnedOff(context, PerAppAutomationSettings.load(context));
        Map<String, Integer> singles = load(context, PerAppAutomationSettings.SINGLE);
        Map<String, Integer> multis = load(context, PerAppAutomationSettings.MULTI);
        List<AutomationGroups.Group> groups = new java.util.ArrayList<>();
        for (AutomationGroups.Group group : AutomationGroups.load(context))
            if (group.on() && group.rule().configured()) groups.add(group);
        Map<String, String> members = groups.isEmpty() ? Map.of() : AutomationGroups.members(context, groups);
        Map<String, Set<String>> skips = groups.isEmpty() ? Map.of() : AutomationGroups.skips(context);
        Set<String> packages = new HashSet<>(own.keySet());
        packages.addAll(members.keySet());
        packages.remove(context.getPackageName());  // Toolkit itself takes no gesture mode
        Map<String, int[]> out = new LinkedHashMap<>();
        for (String pkg : packages) {
            PerAppAutomationSettings.Rule mine = own.getOrDefault(pkg, PerAppAutomationSettings.DEFAULT);
            AutomationGroups.Group group = members.containsKey(pkg)
                    ? AutomationGroups.find(groups, members.get(pkg)) : null;
            Set<String> skip = skips.getOrDefault(pkg, Collections.emptySet());
            int[] row = new int[2];
            for (int m = 0; m < 2; m++) {
                String field = m == 0 ? AutomationGroups.GESTURE : AutomationGroups.GESTURE_MULTI;
                AutomationGroups.Source source = AutomationGroups.source(mine, group == null ? null : group.rule(),
                        skip, field);
                String subject = source == AutomationGroups.Source.OWN ? pkg
                        : source == AutomationGroups.Source.GROUP ? group.id() : null;
                row[m] = subject == null ? EARLIER : (m == 0 ? singles : multis).getOrDefault(subject, EARLIER);
            }
            if (row[0] != EARLIER || row[1] != EARLIER) out.put(pkg, row);
        }
        return out;
    }
}
