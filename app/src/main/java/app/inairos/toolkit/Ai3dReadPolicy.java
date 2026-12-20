package app.inairos.toolkit;

/** Readback only. An observed flag is not proof that a stereoscopic frame was rendered. */
final class Ai3dReadPolicy {
    static final int UNKNOWN = -1, UNAVAILABLE = -2, UNSUPPORTED = -3;
    static final int TARGET_CHANGED = -4, BUSY = -5, DENIED = -6;
    static final int REQUIRES_3D = -7;
    static final int WINDOW_MODE_NOT_SELECTED = -8;
    static final int OFF = 0, ON = 1;

    static boolean validTarget(int display, int task, String pkg) {
        return display > 2 && task >= 0 && pkg != null && pkg.length() <= 255
                && pkg.matches("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+");
    }

    static int result(boolean current, boolean dispatched, boolean removed,
            int replies, Boolean observed) {
        if (!current) return TARGET_CHANGED;
        return dispatched && removed && replies == 1 && observed != null
                ? (observed ? ON : OFF) : UNKNOWN;
    }

    /**
     * A shortcut with no app window it may change (none focused, or Toolkit / INAIR's own apps / Settings)
     * names a confirmed 2D display first (the mode to switch), otherwise the app window.
     */
    static int withoutAppWindow(boolean confirmed2d) { return confirmed2d ? REQUIRES_3D : DENIED; }

    /** Once a mutation was sent, lack of readback cannot mean nothing happened. */
    static int afterMutation(int observed) {
        return observed == ON || observed == OFF ? observed : UNKNOWN;
    }

    private Ai3dReadPolicy() {}
}
