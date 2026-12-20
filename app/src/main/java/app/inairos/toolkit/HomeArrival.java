package app.inairos.toolkit;

/** Bounded settling after an app closes or INAIR Home gains focus in a custom mode. */
final class HomeArrival {
    /** Let INAIR finish closing windows and drawing Home before deciding. */
    static final long SETTLE_MS = 600L;
    /** A touch or held key delays the switch; give up after this many 250 ms waits. */
    static final int MAX_WAITS = 32;

    private int lastWindows = -1;
    private boolean pending;
    private boolean keepWithOpenWindows;
    private int waits;
    private int manualHome = -1;

    /** Only a completed manual selection on a verified launcher owns this visit. */
    void selectedOnHome(int homeDisplay) {
        manualHome = homeDisplay;
        if (manualHome >= 0) done();
    }

    boolean manual() { return manualHome >= 0; }
    void leaveHome() { manualHome = -1; }
    void displayRemoved(int id) { if (manualHome == id) leaveHome(); }

    /** Ignore transient unknown focus. A different launcher or a focused app ends the choice. */
    boolean keepSelection(int homeDisplay, boolean focusedApp) {
        if (!manual()) return false;
        if (focusedApp || homeDisplay >= 0 && homeDisplay != manualHome) {
            leaveHome();
            return false;
        }
        if (homeDisplay < 0) return false;
        done();
        return true;
    }

    void appDisplayClosed() {
        keepWithOpenWindows = true;
        pending = true;
        waits = 0;
    }

    /** A fresh count of open app windows; true when the last one just closed. */
    boolean observe(int windows) {
        boolean closedLast = lastWindows > 0 && windows == 0;
        if (windows >= 0) lastWindows = windows;
        if (closedLast) { pending = true; waits = 0; }
        if (windows > 0 && !keepWithOpenWindows) done();
        return closedLast;
    }

    /** Home can gain focus without closing the last app. Preserve an existing retry budget. */
    void focusedHome() {
        keepWithOpenWindows = true;
        if (!pending) {
            pending = true;
            waits = 0;
        }
    }

    static boolean skipsGesture(boolean home, int gesture) {
        return home && gesture != GestureModeOrder.NATIVE;
    }

    boolean pending() { return pending; }

    /** The launcher may appear after the window goes away. Keep that transition until it settles. */
    boolean ready(boolean homeShowing, boolean customActive, boolean awake) {
        if (!pending) return false;
        if (!customActive || !awake) { done(); return false; }
        return homeShowing;
    }

    /** The switch couldn't happen yet (touch, held key, popup): true to try again in 250 ms. */
    boolean waitAgain() {
        if (!pending) return false;
        if (++waits > MAX_WAITS) { done(); return false; }
        return true;
    }

    void done() { pending = false; keepWithOpenWindows = false; waits = 0; }

    void reset() { lastWindows = -1; leaveHome(); done(); }
}
