package app.inairos.toolkit;
import android.content.Context;
final class StandbyShortcutSettings {
    static boolean enabled(Context c) {
        return c.getSharedPreferences("toolkit_shortcut", Context.MODE_PRIVATE).getBoolean("standby", true);
    }
    static void save(Context c, boolean enabled) {
        c.getSharedPreferences("toolkit_shortcut", Context.MODE_PRIVATE).edit().putBoolean("standby", enabled).apply();
    }
}
