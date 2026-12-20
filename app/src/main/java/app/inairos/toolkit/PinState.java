package app.inairos.toolkit;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Which app window INAIR has pinned at the top center right now, for the App windows list's green "Now".
 * INAIR keeps one pinned window at a time and logs every pin: pins sent through its channel (Toolkit's Top center,
 * Bottom center's first step) as {@code onWindowSetup displayId = N,isSetup = True/False}, and its own Top button /
 * window bar as a usage event {@code "eventName":"toggle_pin_window", ... "isPinned":true, ... "packageName":"x"}.
 * The first names a display, the second a package; whichever came last is the pinned window. Bottom center, Center
 * and hand drags are one-off moves INAIR doesn't report as a state, so they stay "last known". Known only while the
 * helper's log stream runs (it reads the current boot's history when it starts). Thread-safe; pure.
 */
final class PinState {
    private static final Pattern SETUP = Pattern.compile("onWindowSetup displayId = (\\d{1,9}),isSetup = (True|False)");
    private static final Pattern PINNED = Pattern.compile("isPinned\\W{1,4}(true|false)");
    private static final Pattern PACKAGE = Pattern.compile("packageName\\W{1,6}([A-Za-z][A-Za-z0-9_]*(?:\\.[A-Za-z0-9_]+)+)");

    private int display = -1;
    private String pkg;
    /** At least one pin line was read, so "not pinned" is INAIR's word, not just no news. */
    private boolean heard;
    /** INAIR's Top button unpinned this package while the pin was known only by its display. */
    private String unpinnedPackage;

    /** Lines worth sending here (cheap check, before any parsing). */
    static boolean relevant(String line) {
        return line != null && line.length() <= 2048 && (line.contains("onWindowSetup displayId")
                || line.contains("toggle_pin_window") && line.contains("isPinned"));
    }

    /** Reads one log line; true when the pinned window changed. */
    synchronized boolean accept(String line) {
        if (!relevant(line)) return false;
        Matcher setup = SETUP.matcher(line);
        if (setup.find()) {
            int id = parse(setup.group(1));
            if (id < 0) return false;
            heard = true;
            if ("True".equals(setup.group(2))) return set(id, null);
            return display == id && set(-1, null);
        }
        Matcher pinned = PINNED.matcher(line), name = PACKAGE.matcher(line);
        if (!pinned.find() || !name.find()) return false;
        heard = true;
        String packageName = name.group(1);
        if ("true".equals(pinned.group(1))) return set(-1, packageName);
        if (packageName.equals(pkg)) return set(-1, null);
        if (display >= 0 && !packageName.equals(unpinnedPackage)) {
            unpinnedPackage = packageName;
            return true;
        }
        return false;
    }

    /** Whether the window on this display, of this app, is the one INAIR has pinned now. */
    synchronized boolean pinned(int displayId, String packageName) {
        String app = packageName == null ? "" : packageName;
        if (pkg != null) return pkg.equals(app);
        return display >= 0 && displayId == display && !app.equals(unpinnedPackage);
    }

    synchronized boolean heard() { return heard; }

    private boolean set(int newDisplay, String newPackage) {
        boolean changed = display != newDisplay || !java.util.Objects.equals(pkg, newPackage) || unpinnedPackage != null;
        display = newDisplay;
        pkg = newPackage;
        unpinnedPackage = null;
        return changed;
    }

    private static int parse(String digits) {
        try {
            return Integer.parseInt(digits);
        } catch (NumberFormatException invalid) {
            return -1;
        }
    }
}
