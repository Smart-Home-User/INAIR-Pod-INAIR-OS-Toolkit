package app.inairos.toolkit;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;

/**
 * Other apps' Accessibility services and Notification access, read and switched in the selected Shizuku or Root
 * UserService with fixed, bounded {@code cmd settings} / {@code cmd notification} calls (INAIR's settings cannot open a
 * single service's page for Toolkit, and their Accessibility page warns "restricted" without a way to allow).
 *
 * <p>Only components that an installed user app (not system, not Toolkit) declares as that kind of service can be
 * switched. Turning one on or off changes only that entry: every other enabled service (INAIR's own included) stays.
 * Each change is read back before it is reported.
 */
final class AccessibilityAccessCommand {
    static final String ENABLED_SERVICES = "enabled_accessibility_services";
    static final String ACCESSIBILITY_ENABLED = "accessibility_enabled";
    static final String ENABLED_LISTENERS = "enabled_notification_listeners";
    static final String ON = "on", OFF = "off", UNAVAILABLE = "unavailable", UNKNOWN = "unknown", RESTRICTED = "restricted";
    private static final String BIND_ACCESSIBILITY = "android.permission.BIND_ACCESSIBILITY_SERVICE";
    private static final String BIND_LISTENER = "android.permission.BIND_NOTIFICATION_LISTENER_SERVICE";

    private AccessibilityAccessCommand() {}

    /** "A TAB list" and "N TAB list" lines (the raw colon lists), or "unknown". */
    static String states() {
        String services = read(ENABLED_SERVICES), listeners = read(ENABLED_LISTENERS);
        if (services == null || listeners == null) return UNKNOWN;
        return "A\t" + services + "\nN\t" + listeners + "\n";
    }

    /** Direct Settings provider access for the service list (one process-free call); null = use `cmd`. */
    private static final AccessibilitySettingsAccess DIRECT = new AccessibilitySettingsAccess();

    private static String read(String key) {
        if (ENABLED_SERVICES.equals(key)) {
            try {
                String direct = DIRECT.readServices();
                if (direct != null) return direct;
            } catch (Exception fallback) {
                // fall back to cmd below
            }
        }
        String value = BatteryAppCommand.run("settings", "get", "secure", key);
        if (value == null) return null;
        return "null".equals(value.trim()) ? "" : value.trim();
    }

    /** Turns on the accessibility master switch (needed for any service to run). */
    private static boolean enableMaster() {
        try {
            DIRECT.enableMaster();
            return true;
        } catch (Exception fallback) {
            return BatteryAppCommand.run("settings", "put", "secure", ACCESSIBILITY_ENABLED, "1") != null;
        }
    }

    /**
     * Turning on is for apps Android doesn't restrict: while an app's restricted setting is deny / ignore, Android's
     * settings refuse its services until Allow, and so does Toolkit ("restricted"; "unknown" when the mode can't be read).
     * Turning off is always allowed. Null when turning on may go ahead.
     */
    static String blocked(String component) {
        String normal = AccessServiceList.normalize(component);
        if (normal == null) return UNAVAILABLE;
        String mode = RestrictedSettingsCommand.mode(normal.substring(0, normal.indexOf('/')));
        if (!RestrictedSettingsCommand.knownMode(mode)) return UNKNOWN;
        return RestrictedSettingsCommand.restricted(mode) ? RESTRICTED : null;
    }

    /** Turns an eligible app's accessibility service on or off; "on" / "off" when verified. */
    static String setAccessibility(Context context, String component, boolean on) {
        if (!declared(context, component, RestrictedSettingsCommand.ACCESSIBILITY_SERVICE, BIND_ACCESSIBILITY)) return UNAVAILABLE;
        String before = read(ENABLED_SERVICES);
        if (before == null) return UNKNOWN;
        if (AccessServiceList.contains(before, component) == on) return on ? ON : OFF;
        if (on) { String refused = blocked(component); if (refused != null) return refused; }
        if (!write(before, component, on)) return UNKNOWN;
        if (on && !enableMaster()) return UNKNOWN;
        String after = read(ENABLED_SERVICES);
        return after != null && AccessServiceList.contains(after, component) == on ? (on ? ON : OFF) : UNKNOWN;
    }

    /** Keep running: switches a stopped service off and on again, so Android connects to it again. */
    static String restartAccessibility(Context context, String component) {
        if (!declared(context, component, RestrictedSettingsCommand.ACCESSIBILITY_SERVICE, BIND_ACCESSIBILITY)) return UNAVAILABLE;
        String refused = blocked(component); // Checked first: a restricted service is never switched off to turn back on
        if (refused != null) return refused;
        String before = read(ENABLED_SERVICES);
        if (before == null) return UNKNOWN;
        if (AccessServiceList.contains(before, component)) {
            if (!write(before, component, false)) return UNKNOWN;
            before = read(ENABLED_SERVICES);
            if (before == null) return UNKNOWN;
        }
        return setAccessibility(context, component, true);
    }

    private static boolean write(String before, String component, boolean on) {
        String next = AccessServiceList.with(before, component, on);
        if (next == null) return false;
        if (!next.isEmpty()) {
            try {
                DIRECT.writeServices(next); // Direct; an empty list still goes through cmd (delete)
                return true;
            } catch (Exception fallback) {
                // fall back to cmd below
            }
        }
        return next.isEmpty() ? BatteryAppCommand.run("settings", "delete", "secure", ENABLED_SERVICES) != null
                : BatteryAppCommand.run("settings", "put", "secure", ENABLED_SERVICES, next) != null;
    }

    /** Gives or takes an eligible app's notification access; "on" / "off" when verified. */
    static String setListener(Context context, String component, boolean on) {
        if (!declared(context, component, RestrictedSettingsCommand.NOTIFICATION_LISTENER, BIND_LISTENER)) return UNAVAILABLE;
        String before = read(ENABLED_LISTENERS);
        if (before == null) return UNKNOWN;
        if (AccessServiceList.contains(before, component) == on) return on ? ON : OFF;
        if (on) { String refused = blocked(component); if (refused != null) return refused; }
        String normal = AccessServiceList.normalize(component);
        if (BatteryAppCommand.run("notification", on ? "allow_listener" : "disallow_listener", normal) == null) return UNKNOWN;
        String after = read(ENABLED_LISTENERS);
        return after != null && AccessServiceList.contains(after, component) == on ? (on ? ON : OFF) : UNKNOWN;
    }

    /** The component is a service of that kind, protected by its bind permission, in an eligible user app. */
    static boolean declared(Context context, String component, String action, String permission) {
        String normal = AccessServiceList.normalize(component);
        if (normal == null || context == null) return false;
        String pkg = normal.substring(0, normal.indexOf('/'));
        if (!RestrictedSettingsCommand.eligible(context, pkg)) return false;
        try {
            ComponentName name = ComponentName.unflattenFromString(normal);
            if (name == null) return false;
            for (ResolveInfo info : context.getPackageManager().queryIntentServices(
                    new Intent(action).setComponent(name), PackageManager.MATCH_ALL)) {
                if (info.serviceInfo != null && permission.equals(info.serviceInfo.permission)
                        && name.getClassName().equals(info.serviceInfo.name)) return true;
            }
        } catch (Exception unavailable) {
            return false;
        }
        return false;
    }
}
