package app.inairos.toolkit;

import android.content.Context;
import java.util.Collections;
import java.util.Map;

/**
 * Per-app AI 3D rules. These are Single-window's; Multi-window's are PerAppAutomationSettings.AI3D_MULTI.
 * The window-mode settings before 945 (KEY_WINDOW_SCOPE, KEY_APP_SCOPES) are read once by
 * PerAppAutomationSettings.migrateWindowModes and then removed.
 */
final class Ai3dSettings {
    static final String STORE = "toolkit_ai3d", KEY = "rules", KEY_WINDOW_SCOPE = "window_scope";
    static final String KEY_APP_SCOPES = "app_window_scopes";
    static Map<String,Integer> load(Context context) {
        try { return Ai3dRules.decode(context.getSharedPreferences(STORE, Context.MODE_PRIVATE)
                .getStringSet(KEY, Collections.emptySet())); }
        catch (RuntimeException invalid) { return Collections.emptyMap(); }
    }
    static boolean save(Context context, Map<String,Integer> rules) {
        return context.getSharedPreferences(STORE, Context.MODE_PRIVATE).edit()
                .putStringSet(KEY, Ai3dRules.encode(rules)).commit();
    }
    /** Before 945: "Apply automatic AI 3D rules in" (for the one-time migration). */
    static int loadWindowScope(Context context) {
        try {
            int scope = context.getSharedPreferences(STORE, Context.MODE_PRIVATE)
                    .getInt(KEY_WINDOW_SCOPE, Ai3dWindowScope.SINGLE);
            return Ai3dWindowScope.valid(scope) ? scope : Ai3dWindowScope.SINGLE;
        } catch (RuntimeException invalid) { return Ai3dWindowScope.SINGLE; }
    }
    static void push(Context context) {
        ControlOverlayService.pushWindowLayoutPolicy(context);
    }
    private Ai3dSettings() {}
}
