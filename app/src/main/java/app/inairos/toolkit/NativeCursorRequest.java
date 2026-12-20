package app.inairos.toolkit;

/** Requested state only, never proof of visibility. No retry driven by missing toasts. */
final class NativeCursorRequest {
    private boolean hidden;
    private boolean hideAccepted;
    private boolean showAccepted;
    synchronized void observed(boolean visible) {
        hidden = !visible;
        hideAccepted = !visible;
        showAccepted = visible;
    }
    synchronized int transition(boolean visible) {
        if (!visible && !hidden) { hidden = true; hideAccepted = false; showAccepted = false; return 3; }
        if (visible && hidden) { hidden = false; hideAccepted = false; return 1; }
        return 0;
    }
    /** A return to Native sends the show event even if a manual event already showed it. */
    synchronized void requireShowEvent() {
        hidden = true;
        hideAccepted = false;
        showAccepted = false;
    }
    synchronized void accepted(int event, boolean success) {
        if (event == 3 && hidden) hideAccepted = success;
        if (event == 1 && !hidden) showAccepted = success;
    }
    synchronized boolean nativeHideAccepted() { return hidden && hideAccepted; }
    synchronized boolean nativeShowAccepted() { return !hidden && showAccepted; }
}
