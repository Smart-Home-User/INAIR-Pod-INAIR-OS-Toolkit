package app.inairos.toolkit;

/**
 * With Root selected, a tap on Shizuku while Shizuku isn't
 * running kept Root and only changed the Shizuku button's small line ("Start Shizuku first · current mode kept").
 * Now a popup offers to start (or open) Shizuku, and Toolkit switches once Shizuku runs, within a few minutes.
 * Switching itself is unchanged: the old helper is stopped and the controller service carries on with the new one.
 */
final class BackendSwitch {
    static final String OFFER_TITLE = "Shizuku isn't running";
    /** How long a Start/Open from the popup still switches Toolkit when Shizuku comes up. */
    static final long PENDING_MS = 3L * 60L * 1000L;

    enum Pending { WAIT, SWITCH, DROP }

    private BackendSwitch() {}

    /** Root is in use, Shizuku was tapped and it isn't running: offer to start it instead of doing nothing. */
    static boolean offerStart(AppPreferences.PrivilegeMode current, AppPreferences.PrivilegeMode wanted,
            boolean shizukuRunning) {
        return current == AppPreferences.PrivilegeMode.ROOT && wanted == AppPreferences.PrivilegeMode.SHIZUKU
                && !shizukuRunning;
    }

    /** A past launch or a saved automation key does not establish current wireless pairing. */
    static boolean canPair(boolean rootSelected, boolean installed, boolean running, boolean sui, boolean busy) {
        return rootSelected && installed && !running && !sui && !busy;
    }

    static String offerMessage(boolean canStart, boolean canPair) {
        if (!canPair) return offerMessage(canStart);
        return (canStart ? "Start Shizuku to switch from Root when it runs."
                : ShizukuApp.open() + " and tap Start to switch from Root when it runs.")
                + "\n\nLost the wireless pairing? Choose Pair Shizuku, then Pair & switch. Root stays active until Toolkit connects.";
    }

    static String offerMessage(boolean canStart) {
        return canStart
                ? "Toolkit stays on Root until Shizuku runs. Start Shizuku now, and Toolkit switches to it once it's "
                        + "running. Toolkit controls keep working throughout."
                : "Toolkit stays on Root until Shizuku runs. " + ShizukuApp.open() + " and tap Start; Toolkit switches to it once "
                        + "it's running.";
    }

    /** A popup Start/Open is waiting: switch when Shizuku runs, drop it once it's late or Shizuku was chosen. */
    static Pending pending(long now, long until, boolean shizukuRunning, AppPreferences.PrivilegeMode current) {
        if (until == 0L || now > until || current == AppPreferences.PrivilegeMode.SHIZUKU) return Pending.DROP;
        if (current != AppPreferences.PrivilegeMode.ROOT) return Pending.DROP;
        return shizukuRunning ? Pending.SWITCH : Pending.WAIT;
    }
}
