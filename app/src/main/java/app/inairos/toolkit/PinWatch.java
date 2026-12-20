package app.inairos.toolkit;

import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * INAIR has no bottom center command, so Toolkit's Bottom center pins the window and then unpins it, and
 * INAIR keeps one pinned window at a time: the pin step takes the pin off whatever window was pinned. INAIR's
 * launcher logs it right after our pin: {@code onWindowSetup displayId = N,isSetup = True}, then, only when another
 * window was pinned, a batch of {@code name=<slot>,euler=(x, y, z)} lines in which the window that lost its pin is
 * still tilted up at the top centre (x not 0, y 0); the others sit in the row (x 0). Its slot names are INAIR's app
 * window display names (vitual_display_main ... _sixth), so the slot maps straight to its display. Our own unpin
 * ({@code isSetup = False}) ends the watch: its batch shows our own window tilted. Thread-safe; fed by the helper's
 * filtered log stream (StartupChooserMonitor), read on the window worker.
 */
final class PinWatch {
    private static final Pattern SETUP = Pattern.compile("onWindowSetup displayId = (\\d+),isSetup = (True|False)");
    private static final Pattern EULER =
            Pattern.compile("name=(\\w{1,16}),euler=\\((-?\\d{1,4}(?:\\.\\d{1,4})?), (-?\\d{1,4}(?:\\.\\d{1,4})?), ");
    private static final Pattern EPOCH = Pattern.compile("^\\s*(\\d{1,12})\\.(\\d{1,6})\\s");

    private int display = -1;
    private String ownSlot;
    private long sinceMillis;
    private boolean pinSeen, unpinSeen;
    private final Set<String> tilted = new LinkedHashSet<>();

    /** Lines worth sending here (cheap check, before any parsing). */
    static boolean relevant(String line) {
        return line != null && line.length() <= 512
                && (line.contains("onWindowSetup displayId") || line.contains(",euler=("));
    }

    /** Starts watching our pin of {@code displayId}; lines logged before {@code sinceMillis} (epoch) are ignored. */
    synchronized void begin(int displayId, String ownSlotName, long sinceMillis) {
        display = displayId;
        ownSlot = ownSlotName;
        this.sinceMillis = sinceMillis;
        pinSeen = unpinSeen = false;
        tilted.clear();
    }

    synchronized void end() {
        display = -1;
        ownSlot = null;
        pinSeen = unpinSeen = false;
        tilted.clear();
    }

    synchronized void accept(String line) {
        if (display < 0 || line == null || line.length() > 512) return;
        long at = epochMillis(line);
        if (at >= 0 && at < sinceMillis) return;
        Matcher setup = SETUP.matcher(line);
        if (setup.find()) {
            if (parse(setup.group(1)) != display) return;
            if ("True".equals(setup.group(2))) {
                pinSeen = true;
            } else if (pinSeen) {
                unpinSeen = true;
            }
            return;
        }
        if (!pinSeen || unpinSeen) return;
        Matcher euler = EULER.matcher(line);
        if (!euler.find()) return;
        String slot = euler.group(1).toLowerCase(Locale.ROOT);
        if (slot.equals(ownSlot)) return;
        float x, y;
        try {
            x = Float.parseFloat(euler.group(2));
            y = Float.parseFloat(euler.group(3));
        } catch (NumberFormatException invalid) {
            return;
        }
        if (tiltedAtTopCentre(x, y)) tilted.add(slot);
    }

    /** INAIR logged our pin (the log stream is running and saw it). */
    synchronized boolean pinSeen() { return pinSeen; }

    /** How many other windows lost their pin to ours (0: none was pinned; more than 1: unclear). */
    synchronized int candidates() { return tilted.size(); }

    /** The slot of the one window that lost its pin, or null. */
    synchronized String unpinnedSlot() { return tilted.size() == 1 ? tilted.iterator().next() : null; }

    /** "main" for vitual_display_main (and the corrected spelling), or null for any other display. */
    static String slotOf(String displayName) {
        if (!InairDisplaySurface.isApp(displayName)) return null;
        return InairDisplaySurface.canonicalName(displayName).substring("virtual_display_".length());
    }

    /** Up at the top centre: pitched (x not 0) and straight ahead (y 0). */
    static boolean tiltedAtTopCentre(float x, float y) {
        return !nearZero(x) && nearZero(y);
    }

    private static boolean nearZero(float angle) {
        float a = ((angle % 360f) + 360f) % 360f;
        return a < 0.5f || a > 359.5f;
    }

    private static long epochMillis(String line) {
        Matcher match = EPOCH.matcher(line);
        if (!match.find()) return -1;
        try {
            String fraction = (match.group(2) + "000").substring(0, 3);
            return Long.parseLong(match.group(1)) * 1000L + Long.parseLong(fraction);
        } catch (NumberFormatException invalid) {
            return -1;
        }
    }

    private static int parse(String digits) {
        try {
            return Integer.parseInt(digits);
        } catch (NumberFormatException invalid) {
            return -1;
        }
    }
}
