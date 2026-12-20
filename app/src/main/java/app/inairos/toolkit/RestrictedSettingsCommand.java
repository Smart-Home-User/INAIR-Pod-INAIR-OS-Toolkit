package app.inairos.toolkit;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;

/**
 * Android's "restricted settings" switch per app (app op ACCESS_RESTRICTED_SETTINGS), read and changed in the
 * selected Shizuku or Root UserService with fixed, bounded {@code cmd appops} calls.
 *
 * <p>Android sets it to {@code deny} for apps installed from a downloaded or local file; while it is, Android's
 * settings refuse to turn on that app's Accessibility service or Notification access. "Allow" sets {@code allow}
 * (what Android's own "Allow restricted settings" does); "Restrict again" sets {@code deny}. Only installed user apps
 * that offer an Accessibility service or Notification listener can be changed: nothing else, never system apps.
 */
final class RestrictedSettingsCommand {
    static final String OP = "ACCESS_RESTRICTED_SETTINGS";
    static final String ALLOW = "allow", DENY = "deny", IGNORE = "ignore", DEFAULT = "default";
    static final String ACCESSIBILITY_SERVICE = "android.accessibilityservice.AccessibilityService";
    static final String NOTIFICATION_LISTENER = "android.service.notification.NotificationListenerService";
    private static final int MAX_OUTPUT = 64 * 1024;

    private RestrictedSettingsCommand() {}

    /** A mode Toolkit understands (anything else reads as unknown). */
    static boolean knownMode(String value) {
        return ALLOW.equals(value) || DENY.equals(value) || IGNORE.equals(value) || DEFAULT.equals(value);
    }

    /** deny or ignore: Android's settings block this app's Accessibility and Notification access. */
    static boolean restricted(String mode) {
        return DENY.equals(mode) || IGNORE.equals(mode);
    }

    /** Page states (pure): modes unknown, restricted, allowed by the user, or never restricted. */
    static final int STATE_UNKNOWN = 0, STATE_RESTRICTED = 1, STATE_ALLOWED = 2, STATE_NOT_RESTRICTED = 3;

    /** The page state for an app's listed mode (null = not listed = default). */
    static int state(boolean modesKnown, String mode) {
        if (!modesKnown) return STATE_UNKNOWN;
        if (restricted(mode)) return STATE_RESTRICTED;
        if (ALLOW.equals(mode)) return STATE_ALLOWED;
        return STATE_NOT_RESTRICTED;
    }

    /** Lines "mode TAB package" for deny / ignore / allow; packages not listed have the default (not restricted). */
    static String modes() {
        StringBuilder lines = new StringBuilder();
        for (String mode : new String[]{DENY, IGNORE, ALLOW}) {
            String output = BatteryAppCommand.run("appops", "query-op", OP, mode);
            if (output == null) return "unknown";
            for (String line : output.split("\\R")) {
                String name = line.trim();
                if (!BatteryAppCommand.validPackage(name)) continue;
                if (lines.length() + name.length() + mode.length() + 2 > MAX_OUTPUT) return "unknown";
                lines.append(mode).append('\t').append(name).append('\n');
            }
        }
        return lines.toString();
    }

    /** The app's current mode, "default" when never set, or "unknown". */
    static String mode(String name) {
        if (!BatteryAppCommand.validPackage(name)) return "unknown";
        return parseMode(BatteryAppCommand.run("appops", "get", name, OP));
    }

    /** Pure: the mode from {@code cmd appops get <pkg> ACCESS_RESTRICTED_SETTINGS} output ("unknown" if unclear). */
    static String parseMode(String output) {
        if (output == null) return "unknown";
        for (String line : output.split("\\R")) {
            String value = line.trim();
            if (!value.startsWith(OP + ":")) continue;
            value = value.substring(OP.length() + 1).trim();
            int space = value.indexOf(' ');
            if (space >= 0) value = value.substring(0, space);
            if (value.endsWith(";")) value = value.substring(0, value.length() - 1);
            if (knownMode(value)) return value;
        }
        return output.contains("No operations") ? DEFAULT : "unknown";
    }

    /** Only installed user apps (uid >= 10000, not system, not Toolkit) offering one of the two services. */
    static boolean eligible(Context context, String name) {
        if (!BatteryAppCommand.validPackage(name) || context == null) return false;
        if ("app.inairos.toolkit".equals(name)) return false;
        try {
            PackageManager manager = context.getPackageManager();
            ApplicationInfo info = manager.getApplicationInfo(name, 0);
            if (info.uid < 10_000 || (info.flags & (ApplicationInfo.FLAG_SYSTEM
                    | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP | ApplicationInfo.FLAG_PERSISTENT)) != 0) return false;
            return offers(manager, name, ACCESSIBILITY_SERVICE) || offers(manager, name, NOTIFICATION_LISTENER);
        } catch (Exception unavailable) {
            return false;
        }
    }

    private static boolean offers(PackageManager manager, String name, String action) {
        return !manager.queryIntentServices(new Intent(action).setPackage(name), PackageManager.MATCH_ALL).isEmpty();
    }

    /**
     * Sets allow (Allow) or deny (Restrict again) for an eligible app and reads it back: the new mode when verified,
     * "unavailable" for an app that cannot be changed, else "unknown". Allow changes only a restricted app (deny /
     * ignore) and Restrict again only an allowed one; when Android's mode changed since the page read it, nothing is
     * written and the mode as it is now comes back, for the page to show.
     */
    static String setMode(Context context, String name, String wanted) {
        if (!(ALLOW.equals(wanted) || DENY.equals(wanted)) || !eligible(context, name)) return "unavailable";
        String before = mode(name);
        if ("unknown".equals(before)) return "unknown";
        if (wanted.equals(before)) return before;
        if (!changeable(before, wanted)) return before;
        if (BatteryAppCommand.run("appops", "set", name, OP, wanted) == null) return "unknown";
        String after = mode(name);
        return wanted.equals(after) ? after : "unknown";
    }

    /** Pure: Allow only from deny / ignore, Restrict again only from allow. */
    static boolean changeable(String before, String wanted) {
        return ALLOW.equals(wanted) ? restricted(before) : DENY.equals(wanted) && ALLOW.equals(before);
    }
}
