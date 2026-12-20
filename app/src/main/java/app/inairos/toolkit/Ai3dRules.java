package app.inairos.toolkit;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/** User intent only. Native compatibility is separately verified before any command. */
final class Ai3dRules {
    static final int UNCHANGED = -1, DISABLE = 0, ENABLE = 1;
    static final int MAX_RULES = 512;
    static final String DEPTH_LABEL = "Adjust AI 3D depth:";
    static final String DEPTH_HELP = "Move the pointer to the top edge of the app window to reveal its title bar, "
            + "then hover over AI 3D.";
    static final String DEPTH_SHORT = "Hover at the window's top edge then over AI 3D to adjust depth.";
    // From the hash-pinned renderer; never bypass its own eligibility checks.
    private static final Set<String> EXCLUDED = Set.of(
            "com.android.documentsui", "com.android.gallery3", "com.android.permissioncontroller",
            "com.android.settings", "com.duoping.app.appstore", "com.duoping.dpchatgpt",
            "com.duoping.inairfile", "com.duoping.inairmodel", "com.duoping.intelligence.assistant",
            "com.duoping.interpreter", "com.duoping.light", "com.duoping.update",
            "com.duoping.inairplayer", "com.duoping.launcher", "com.android.inairlauncher3",
            "com.android.dplauncher3", "app.inairos.toolkit");
    static boolean excluded(String pkg) { return EXCLUDED.contains(pkg == null ? "" : pkg); }
    static boolean packageName(String pkg) { return Ai3dReadPolicy.validTarget(3, 0, pkg); }
    static String label(int rule) {
        return rule == ENABLE ? "Enable when opened" : rule == DISABLE ? "Disable when opened" : "Leave unchanged";
    }
    static Map<String,Integer> decode(Set<?> encoded) {
        if (encoded == null || encoded.size() > MAX_RULES) throw new IllegalArgumentException();
        Map<String,Integer> result = new LinkedHashMap<>();
        for (Object item : encoded) {
            if (!(item instanceof String value)) throw new IllegalArgumentException();
            String[] pair = value.split("\u001f", -1);
            if (pair.length != 2 || !packageName(pair[0]) || result.containsKey(pair[0])
                    || !(pair[1].equals("0") || pair[1].equals("1"))) throw new IllegalArgumentException();
            result.put(pair[0], Integer.parseInt(pair[1]));
        }
        return Collections.unmodifiableMap(result);
    }
    static Set<String> encode(Map<String,Integer> rules) {
        Set<String> encoded = new LinkedHashSet<>();
        for (var rule : rules.entrySet()) encoded.add(rule.getKey()+"\u001f"+rule.getValue());
        decode(encoded);
        return encoded;
    }
    static boolean valid(Set<?> rules) {
        try { decode(rules); return true; } catch (RuntimeException invalid) { return false; }
    }
    private Ai3dRules() {}
}
