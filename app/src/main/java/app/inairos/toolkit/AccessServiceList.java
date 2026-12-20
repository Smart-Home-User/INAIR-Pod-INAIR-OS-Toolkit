package app.inairos.toolkit;

import java.util.ArrayList;
import java.util.List;

/**
 * Pure handling of Android's colon-separated component lists (secure settings enabled_accessibility_services and
 * enabled_notification_listeners). Components are "package/class" or the short "package/.Class"; both compare equal.
 * Changing one component never drops, reorders or rewrites the others.
 */
final class AccessServiceList {
    private AccessServiceList() {}

    static final int MAX_LENGTH = 16 * 1024;

    /** "package/full.Class" for a valid component, or null. */
    static String normalize(String component) {
        if (component == null) return null;
        String value = component.trim();
        int slash = value.indexOf('/');
        if (slash <= 0 || slash != value.lastIndexOf('/') || slash == value.length() - 1) return null;
        String pkg = value.substring(0, slash), cls = value.substring(slash + 1);
        if (cls.startsWith(".")) cls = pkg + cls;
        if (!BatteryAppCommand.validPackage(pkg) || !validClass(cls)) return null;
        return pkg + "/" + cls;
    }

    static String packageOf(String component) {
        String normal = normalize(component);
        return normal == null ? null : normal.substring(0, normal.indexOf('/'));
    }

    private static boolean validClass(String cls) {
        if (cls.isEmpty() || cls.length() > 300 || cls.startsWith(".") || cls.endsWith(".") || cls.contains("..")) return false;
        for (int i = 0; i < cls.length(); i++) {
            char c = cls.charAt(i);
            if (!(Character.isLetterOrDigit(c) || c == '.' || c == '_' || c == '$')) return false;
        }
        return true;
    }

    /** The raw setting split into its entries (empty for null, "" or "null"). */
    static List<String> parse(String raw) {
        List<String> out = new ArrayList<>();
        if (raw == null) return out;
        String value = raw.trim();
        if (value.isEmpty() || "null".equals(value)) return out;
        for (String part : value.split(":")) if (!part.trim().isEmpty()) out.add(part.trim());
        return out;
    }

    static boolean contains(String raw, String component) {
        String wanted = normalize(component);
        if (wanted == null) return false;
        for (String entry : parse(raw)) if (wanted.equals(normalize(entry))) return true;
        return false;
    }

    /** The list with {@code component} added (on, appended once) or removed (off); everything else kept as it was. */
    static String with(String raw, String component, boolean on) {
        String wanted = normalize(component);
        if (wanted == null) return null;
        StringBuilder out = new StringBuilder();
        for (String entry : parse(raw)) {
            if (wanted.equals(normalize(entry))) continue; // re-added once at the end when on
            if (out.length() > 0) out.append(':');
            out.append(entry);
        }
        if (on) {
            if (out.length() > 0) out.append(':');
            out.append(wanted);
        }
        return out.length() > MAX_LENGTH ? null : out.toString();
    }
}
