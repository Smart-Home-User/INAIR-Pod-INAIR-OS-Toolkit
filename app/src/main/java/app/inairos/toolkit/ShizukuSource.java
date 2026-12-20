package app.inairos.toolkit;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Which Shizuku interface Toolkit uses when both the Sui module and the Shizuku app are on the Pod. Sui hands its
 * interface over only at app start (Sui.init), and once it has, the Shizuku app's is ignored, so a change applies the
 * next time Toolkit starts. The Shizuku provider would otherwise take Sui by itself before the app's onCreate, so
 * ToolkitApplication turns that off ({@link #beforeProviders}) and {@link #init} asks Sui exactly once, by the choice.
 * Device-only: not in settings backups (SettingsBackup exports an explicit list).
 */
final class ShizukuSource {
    private ShizukuSource() {}

    private static final String STORE = "toolkit_shizuku_source";
    private static final String USE_APP = "use_shizuku_app", SUI_SEEN = "sui_seen";
    /** Whether Sui's interface was taken at this process's start, and whether this start asked Sui at all. */
    private static volatile boolean suiThisProcess, triedThisProcess;

    /** Before content providers start (Application.attachBaseContext): the provider must not take Sui by itself. */
    static void beforeProviders() {
        try { rikka.shizuku.ShizukuProvider.disableAutomaticSuiInitialization(); }
        catch (RuntimeException | LinkageError unavailable) { /* An older provider without the switch */ }
    }

    private static SharedPreferences store(Context context) {
        return context.getApplicationContext().getSharedPreferences(STORE, Context.MODE_PRIVATE);
    }

    /** At app start (main process): asks Sui for its interface unless the Shizuku app was chosen. */
    static void init(Context context) {
        if (useApp(context)) return;
        boolean sui;
        try { sui = rikka.sui.Sui.init(context.getPackageName()); }
        catch (RuntimeException | LinkageError unavailable) { sui = false; }  // No Sui: the Shizuku app as before
        triedThisProcess = true;
        suiThisProcess = sui;
        // Asked and not found: Sui was removed or turned off, so it is no longer offered (or waiting for a restart).
        if (sui != store(context).getBoolean(SUI_SEEN, false)) store(context).edit().putBoolean(SUI_SEEN, sui).apply();
    }

    static boolean useApp(Context context) { return store(context).getBoolean(USE_APP, false); }

    /** Sui has been found on this Pod (this start or an earlier one, before the Shizuku app was chosen). */
    static boolean suiSeen(Context context) { return suiThisProcess || store(context).getBoolean(SUI_SEEN, false); }

    /** The Use row is offered: Sui was found and the Shizuku app is installed. */
    static boolean offer(Context context, boolean appInstalled) { return appInstalled && suiSeen(context); }

    /** The choice differs from what this process uses: it applies after Toolkit restarts. */
    static boolean pending(Context context) {
        return pending(useApp(context), suiThisProcess, suiSeen(context) && !triedThisProcess);
    }

    /** Saves the choice ({@code app}: the Shizuku app; false: Sui). */
    static void choose(Context context, boolean app) { store(context).edit().putBoolean(USE_APP, app).apply(); }

    /** Pure: what {@link #pending} answers ({@code suiSeen}: found before and not tried by this process). */
    static boolean pending(boolean useApp, boolean suiThisProcess, boolean suiSeen) {
        return useApp ? suiThisProcess : suiSeen && !suiThisProcess;
    }
}
