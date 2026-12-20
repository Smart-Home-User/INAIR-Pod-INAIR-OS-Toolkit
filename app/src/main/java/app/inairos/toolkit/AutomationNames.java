package app.inairos.toolkit;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * An optional name for each automation ("Movie setup"). The card keeps its title (the trigger, or the app)
 * and shows the name in place of its action list; Recent runs, the "automation ran" popup, the Run automation picker
 * and the Automations search use it too. Portable settings in the Automations store: a display trigger's name under
 * {@code <prefix>name}, app rules' names in one set of "package\u001fname" entries.
 */
final class AutomationNames {
    /** A name is one line of at most this many characters. */
    static final int MAX_LENGTH = 40;
    static final String K_NAME = "name";
    static final String APP_NAMES = "app_names";

    /** One line: control characters and runs of spaces become single spaces, trimmed, cut to {@link #MAX_LENGTH}. */
    static String clean(String raw) {
        if (raw == null) return "";
        StringBuilder out = new StringBuilder();
        boolean space = false;
        for (int i = 0; i < raw.length(); ) {
            int c = raw.codePointAt(i);
            i += Character.charCount(c);
            if (Character.isWhitespace(c) || Character.isISOControl(c) || Character.getType(c) == Character.FORMAT
                    || c == '\u00a0' || c == '\u2028' || c == '\u2029') {
                space = out.length() > 0;
                continue;
            }
            if (space) out.append(' ');
            space = false;
            out.appendCodePoint(c);
        }
        String text = out.toString();
        if (text.codePointCount(0, text.length()) > MAX_LENGTH)
            text = text.substring(0, text.offsetByCodePoints(0, MAX_LENGTH)).trim();
        return text;
    }

    /** A stored name: non-empty and already {@link #clean} (so it can't hold a separator or a line break). */
    static boolean valid(String name) {
        return name != null && !name.isEmpty() && name.equals(clean(name));
    }

    static boolean validAppNames(Set<?> values) {
        if (values == null || values.size() > WindowPositionRules.MAX_RULES) return false;
        Set<String> seen = new HashSet<>();
        for (Object value : values) {
            if (!(value instanceof String entry)) return false;
            int split = entry.indexOf('\u001f');
            if (split <= 0) return false;
            String pkg = entry.substring(0, split);
            if (!Ai3dRules.packageName(pkg) || !valid(entry.substring(split + 1)) || !seen.add(pkg)) return false;
        }
        return true;
    }

    /** App rules' names by package (damaged entries are skipped). */
    static Map<String, String> apps(Context context) {
        Map<String, String> names = new HashMap<>();
        Set<String> stored;
        try { stored = preferences(context).getStringSet(APP_NAMES, Collections.emptySet()); }
        catch (RuntimeException damaged) { return names; }
        for (String entry : stored) {
            int split = entry == null ? -1 : entry.indexOf('\u001f');
            if (split <= 0) continue;
            String pkg = entry.substring(0, split), name = entry.substring(split + 1);
            if (Ai3dRules.packageName(pkg) && valid(name)) names.put(pkg, name);
        }
        return names;
    }

    /** The name for an automation key (an app's package or a display trigger's result key); "" when none. */
    static String get(Context context, String key) {
        if (key == null || key.isEmpty()) return "";
        ConnectAutomation.Trigger trigger = ConnectAutomation.Trigger.forResultKey(key);
        if (trigger != null) {
            try {
                String name = preferences(context).getString(trigger.key(K_NAME), "");
                return valid(name) ? name : "";
            } catch (RuntimeException damaged) {
                return "";
            }
        }
        return apps(context).getOrDefault(key, "");
    }

    /** The name, or {@code fallback} when the automation has none. */
    static String orElse(Context context, String key, String fallback) {
        String name = get(context, key);
        return name.isEmpty() ? fallback : name;
    }

    /** Saves a cleaned name; an empty one removes it. False for an unknown key or a failed write. */
    static synchronized boolean set(Context context, String key, String raw) {
        String name = clean(raw);
        ConnectAutomation.Trigger trigger = ConnectAutomation.Trigger.forResultKey(key);
        SharedPreferences.Editor edit = preferences(context).edit();
        if (trigger != null) {
            if (name.isEmpty()) edit.remove(trigger.key(K_NAME));
            else edit.putString(trigger.key(K_NAME), name);
            return edit.commit();
        }
        if (!Ai3dRules.packageName(key)) return false;
        Map<String, String> names = apps(context);
        if (name.isEmpty() ? names.remove(key) == null : name.equals(names.put(key, name))) return true;
        if (names.size() > WindowPositionRules.MAX_RULES) return false;
        return edit.putStringSet(APP_NAMES, encode(names)).commit();
    }

    /** A display trigger's cleaned name into {@code edit} (an empty one removes it), for a write with its card. */
    static void put(SharedPreferences.Editor edit, ConnectAutomation.Trigger trigger, String raw) {
        String name = clean(raw);
        if (name.isEmpty()) edit.remove(trigger.key(K_NAME));
        else edit.putString(trigger.key(K_NAME), name);
    }

    /** Removes every name (Remove all automations). */
    static boolean removeAll(Context context) {
        SharedPreferences.Editor edit = preferences(context).edit().remove(APP_NAMES);
        for (ConnectAutomation.Trigger trigger : ConnectAutomation.Trigger.values()) edit.remove(trigger.key(K_NAME));
        return edit.commit();
    }

    static Set<String> encode(Map<String, String> names) {
        Set<String> values = new HashSet<>();
        names.forEach((pkg, name) -> values.add(pkg + '\u001f' + name));
        return values;
    }

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences(PerAppAutomationSettings.STORE, Context.MODE_PRIVATE);
    }

    private AutomationNames() {}
}
