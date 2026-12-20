package app.inairos.toolkit;

import android.content.Context;
import java.util.Collections;
import java.util.Map;

final class WindowPositionSettings {
    static final String STORE = "toolkit_window_position", KEY = "rules";

    static Map<String,Integer> load(Context context) {
        try { return WindowPositionRules.decode(context.getSharedPreferences(STORE, Context.MODE_PRIVATE)
                .getStringSet(KEY, Collections.emptySet())); }
        catch (RuntimeException invalid) { return Collections.emptyMap(); }
    }

    static boolean save(Context context, Map<String,Integer> rules) {
        return context.getSharedPreferences(STORE, Context.MODE_PRIVATE).edit()
                .putStringSet(KEY, WindowPositionRules.encode(rules)).commit();
    }

    static void push(Context context) {
        // The merged rules (turned-off ones out, each app's group's in).
        PrivilegeBridge.get(context).setWindowPositionRules(
                AutomationGroups.effectiveValues(AutomationGroups.effective(context), AutomationGroups.POSITION));
    }

    private WindowPositionSettings() {}
}
