package app.inairos.toolkit;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

/**
 * What an external-display shortcut opens: an app, one of its activities, or one of its launcher
 * shortcuts. Stored in the existing per-mode "app" preference, so a bare package name is an app
 * exactly as before. Activities are "activity:pkg/Class"; shortcuts are
 * "shortcut:pkg/id/label" with the id and label percent-encoded (ids may contain any character).
 * Everything is validated on parse because backups are a trust boundary.
 */
final class LaunchTarget {
    enum Kind { APP, ACTIVITY, SHORTCUT }

    static final String ACTIVITY_PREFIX = "activity:";
    static final String SHORTCUT_PREFIX = "shortcut:";
    static final int MAX_ENCODED = 1500;
    static final int MAX_SHORTCUT_ID = 200;
    static final int MAX_LABEL = 100;

    final Kind kind;
    final String packageName;
    /** Activity class name or shortcut id; null for an app. */
    final String name;
    /** Shortcut label as shown when it was chosen; empty for apps and activities. */
    final String label;

    private LaunchTarget(Kind kind, String packageName, String name, String label) {
        this.kind = kind;
        this.packageName = packageName;
        this.name = name;
        this.label = label;
    }

    static LaunchTarget app(String packageName) {
        return validPackage(packageName) ? new LaunchTarget(Kind.APP, packageName, null, "") : null;
    }

    static LaunchTarget activity(String packageName, String className) {
        return validPackage(packageName) && validClass(className)
                ? new LaunchTarget(Kind.ACTIVITY, packageName, className, "") : null;
    }

    static LaunchTarget shortcut(String packageName, String id, String label) {
        String clean = cleanLabel(label);
        return validPackage(packageName) && validShortcutId(id)
                ? new LaunchTarget(Kind.SHORTCUT, packageName, id, clean) : null;
    }

    /** The stored value, or null for an empty, malformed or oversized value. */
    static LaunchTarget parse(String stored) {
        if (stored == null || stored.isEmpty() || stored.length() > MAX_ENCODED) return null;
        if (stored.startsWith(ACTIVITY_PREFIX)) {
            String rest = stored.substring(ACTIVITY_PREFIX.length());
            int slash = rest.indexOf('/');
            if (slash <= 0 || rest.indexOf('/', slash + 1) >= 0) return null;
            return activity(rest.substring(0, slash), rest.substring(slash + 1));
        }
        if (stored.startsWith(SHORTCUT_PREFIX)) {
            String[] parts = stored.substring(SHORTCUT_PREFIX.length()).split("/", -1);
            if (parts.length != 3) return null;
            String id = decode(parts[1]);
            String label = decode(parts[2]);
            if (id == null || label == null || label.length() > MAX_LABEL
                    || !label.equals(cleanLabel(label))) return null;
            return shortcut(parts[0], id, label);
        }
        return app(stored);
    }

    String encode() {
        return switch (kind) {
            case APP -> packageName;
            case ACTIVITY -> ACTIVITY_PREFIX + packageName + "/" + name;
            case SHORTCUT -> SHORTCUT_PREFIX + packageName + "/" + encodePart(name) + "/"
                    + encodePart(label);
        };
    }

    /** True for a value Toolkit may keep in an external launch preference ("" means none). */
    static boolean validStored(String stored) {
        return stored != null && (stored.isEmpty() || parse(stored) != null);
    }

    /** Same rule Toolkit already uses for stored packages. */
    static boolean validPackage(String value) {
        return value != null && value.length() <= 250
                && value.matches("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+");
    }

    /** A fully qualified Java class name (nested classes use '$'). */
    static boolean validClass(String value) {
        return value != null && value.length() <= 400
                && value.matches("[A-Za-z_$][A-Za-z0-9_$]*(\\.[A-Za-z_$][A-Za-z0-9_$]*)+");
    }

    /** Any shortcut id an app may publish, minus control characters and broken surrogates. */
    static boolean validShortcutId(String value) {
        if (value == null || value.isEmpty() || value.length() > MAX_SHORTCUT_ID) return false;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (Character.isISOControl(c)) return false;
            if (Character.isHighSurrogate(c)) {
                if (i + 1 >= value.length() || !Character.isLowSurrogate(value.charAt(i + 1)))
                    return false;
                i++;
            } else if (Character.isLowSurrogate(c)) return false;
        }
        return true;
    }

    /** One display line: no control characters, at most MAX_LABEL characters. */
    static String cleanLabel(String value) {
        if (value == null) return "";
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < value.length() && out.length() < MAX_LABEL; i++) {
            char c = value.charAt(i);
            if (Character.isISOControl(c)) {
                if (out.length() > 0 && out.charAt(out.length() - 1) != ' ') out.append(' ');
                continue;
            }
            if (Character.isHighSurrogate(c)) {
                if (i + 1 < value.length() && Character.isLowSurrogate(value.charAt(i + 1))
                        && out.length() + 2 <= MAX_LABEL) {
                    out.append(c).append(value.charAt(++i));
                } else if (i + 1 < value.length() && Character.isLowSurrogate(value.charAt(i + 1))) {
                    break; // A pair that no longer fits; never split it.
                }
                continue;
            }
            if (Character.isLowSurrogate(c)) continue;
            out.append(c);
        }
        return out.toString().trim();
    }

    private static String encodePart(String value) {
        StringBuilder out = new StringBuilder();
        for (byte b : value.getBytes(StandardCharsets.UTF_8)) {
            int c = b & 0xff;
            if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')
                    || c == '.' || c == '_' || c == '~' || c == '-') out.append((char) c);
            else out.append('%').append(Character.toUpperCase(Character.forDigit(c >> 4, 16)))
                    .append(Character.toUpperCase(Character.forDigit(c & 15, 16)));
        }
        return out.toString();
    }

    /** Strict percent-decoding (upper-case hex, valid UTF-8 only); null when malformed. */
    private static String decode(String value) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '%') {
                if (i + 2 >= value.length()) return null;
                int high = hex(value.charAt(i + 1)), low = hex(value.charAt(i + 2));
                if (high < 0 || low < 0) return null;
                bytes.write(high * 16 + low);
                i += 2;
            } else if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')
                    || c == '.' || c == '_' || c == '~' || c == '-') {
                bytes.write(c);
            } else return null;
        }
        byte[] raw = bytes.toByteArray();
        String text = new String(raw, StandardCharsets.UTF_8);
        // Reject anything that didn't round-trip (invalid UTF-8 became U+FFFD).
        return java.util.Arrays.equals(raw, text.getBytes(StandardCharsets.UTF_8)) ? text : null;
    }

    private static int hex(char c) {
        if (c >= '0' && c <= '9') return c - '0';
        if (c >= 'A' && c <= 'F') return c - 'A' + 10;
        return -1;
    }

    @Override public boolean equals(Object other) {
        return other instanceof LaunchTarget that && kind == that.kind
                && packageName.equals(that.packageName)
                && java.util.Objects.equals(name, that.name);
    }

    @Override public int hashCode() { return java.util.Objects.hash(kind, packageName, name); }
}
