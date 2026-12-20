package app.inairos.toolkit;

/**
 * The Shizuku setup guide's steps (1 Install, 2 Pair, 3 Start) as states for the step circles
 * ({@link RecorderSteps#TODO}, {@link RecorderSteps#CURRENT}, {@link RecorderSteps#DONE}). Pure.
 */
final class ShizukuSetupSteps {
    private ShizukuSetupSteps() {}

    /** The three steps' states for what is installed, paired and running. */
    static int[] states(boolean installed, boolean paired, boolean running) {
        if (running) return new int[]{RecorderSteps.DONE, RecorderSteps.DONE, RecorderSteps.DONE};
        if (!installed) return new int[]{RecorderSteps.CURRENT, RecorderSteps.TODO, RecorderSteps.TODO};
        if (!paired) return new int[]{RecorderSteps.DONE, RecorderSteps.CURRENT, RecorderSteps.TODO};
        return new int[]{RecorderSteps.DONE, RecorderSteps.DONE, RecorderSteps.CURRENT};
    }

    /** The step to work on: the first not done; the last when all are done. */
    static int currentStep(int[] states) {
        for (int i = 0; i < states.length; i++) if (states[i] != RecorderSteps.DONE) return i;
        return states.length - 1;
    }

    static boolean canShow(int step, int[] states) {
        return step >= 0 && step <= currentStep(states);
    }

    // ---- Shizuku's own Start on boot ----------------------------------------------------------------------
    // After a Pod restart (2026-11-17) Shizuku-Next didn't start: its boot receiver was off (a reinstall resets the
    // setting). Shizuku-Next and thedjchi start on boot without Root; RikkaApps only with Root, so no hint for it.
    static final int BOOT_UNKNOWN = -1, BOOT_OFF = 0, BOOT_ON = 1;

    /**
     * Shizuku's Start on boot from Android's state of its boot receiver (PackageManager.COMPONENT_ENABLED_STATE_*):
     * 1 enabled = on; 2, 3 or 4 (disabled, disabled by the user, until used) = off; 0 default = what its manifest says
     * (Shizuku-Next declares it off and switches it on with the setting).
     */
    static int bootStart(int componentState, boolean manifestEnabled) {
        switch (componentState) {
            case 0: return manifestEnabled ? BOOT_ON : BOOT_OFF;
            case 1: return BOOT_ON;
            case 2: case 3: case 4: return BOOT_OFF;
            default: return BOOT_UNKNOWN;
        }
    }

    /** Shizuku-Next and thedjchi start on boot without Root (their own Start on boot setting). */
    static boolean bootWithoutRoot(String buildId) { return "next".equals(buildId) || "thedjchi".equals(buildId); }

    /** Guide step 3's line when it's on. */
    static final String BOOT_ON_LINE = "Start on boot is on. Wireless startup may take a few minutes after Wi-Fi connects.";

    /** The hint when the installed build can start on boot without Root and its Start on boot is off; else null. */
    static String bootHint(String buildId, String buildName, int boot) {
        if (boot != BOOT_OFF || !bootWithoutRoot(buildId)) return null;
        return "Start Shizuku after a restart, or turn on Start on boot in " + buildName
                + " settings. Wireless startup needs Wi-Fi.";
    }

    /** The hint's title. */
    static final String BOOT_HINT_TITLE = "Start on boot is off";

    /**
     * The short "Start Shizuku" card instead of the steps: Shizuku has run here before (so it is paired), is installed
     * and stopped, "Pair again" wasn't tapped and Shizuku isn't asking for a pairing code.
     */
    static boolean shortCard(boolean ranBefore, boolean installed, boolean running, boolean pairAgainOpen,
            boolean shizukuAsking) {
        return ranBefore && installed && !running && !pairAgainOpen && !shizukuAsking;
    }

    /**
     * Shizuku's pairing lives in Shizuku's own app data, so uninstalling Shizuku loses it. Toolkit notes
     * Shizuku's first-install time when it sees Shizuku running; a different time later means Shizuku was reinstalled
     * (or another build installed) and must pair again. Updates keep that time and the pairing. A missing or unreadable
     * time (0 or less, e.g. a flag saved by 860) counts as not paired: the full guide still lets the user go to Start.
     */
    static boolean stillPaired(boolean ran, long ranInstallTime, long installTime) {
        return ran && ranInstallTime > 0 && ranInstallTime == installTime;
    }

    /**
     * "Pair again" keeps the full guide for PAIR_AGAIN_MS after it was tapped, also when Toolkit rebuilds its
     * main page after a Settings shortcut, recreates it or INAIR closes Toolkit (Pod log 2026-11-17: Wireless debugging and
     * back showed the short Start card again). Saved as the wall-clock time it ends; a clock that jumped back (an end
     * further away than PAIR_AGAIN_MS) ends it too. Pure.
     */
    static final long PAIR_AGAIN_MS = 20 * 60_000L;

    static boolean pairAgainActive(long untilMillis, long nowMillis) {
        return untilMillis > nowMillis && untilMillis - nowMillis <= PAIR_AGAIN_MS;
    }

    /**
     * The pairing checklist's Developer options and Wireless debugging rows, with INAIR OS's own steps
     * while they're off (the serial number taps; Accessibility is unlocked by tapping Android version very fast, about
     * 20 times in the Pod log 2026-11-17, and then shows above Developer options).
     */
    // Each note says what the item is for, then how to turn it on.
    static String developerNote(boolean on) {
        return on ? "On." : "Needed for Wireless debugging. Android Settings → About device → tap the serial number (SN) 7 times.";
    }

    static String wirelessNote(boolean on, boolean developerOn) {
        if (on) return "On.";
        return developerOn ? "In Developer options, turn on USB debugging and Wireless debugging. Tap the Wireless debugging row to open it."
                : "Shizuku pairs and connects through it. Turn on Developer options first.";
    }

    static final String ACCESSIBILITY_HINT = "Accessibility not in Android Settings? In About device, tap Android version quickly, "
            + "about 20 times: it then appears above Developer options.";

    /** "Step 2 of 3" beside the guide's title for the step shown (0..2). */
    static String stepCount(int shown) { return stepCount(shown, 3); }

    static String stepCount(int shown, int total) { return "Step " + (shown + 1) + " of " + total; }

    /**
     * The main page's auth key card is owed when it was noted for the Shizuku install that is still there
     * ({@code owedInstall}, its first-install time) and not finished for it. A reinstall gets a new time, so an older
     * note or an older "finished" no longer counts. Pure.
     */
    static boolean keyCardOwed(long owedInstall, long doneInstall, long installTime) {
        return owedInstall > 0 && owedInstall == installTime && doneInstall != owedInstall;
    }

    /**
     * The card shows while it is owed, Shizuku is the selected mode, running and connected, the installed build accepts
     * Start and Stop, and Toolkit can't start it yet (no key saved, No Auth Key not chosen). Pure.
     */
    static boolean keyCardDue(boolean owed, boolean shizukuSelected, boolean running, boolean ready, boolean canStart,
            boolean startReady) {
        return owed && shizukuSelected && running && ready && canStart && !startReady;
    }

    /**
     * Once Shizuku is connected, an owed card with nothing to offer (a key is saved or No Auth Key is chosen, or the
     * build can't be started from Toolkit) is closed for this install, so it doesn't turn up later. Pure.
     */
    static boolean keyCardMoot(boolean owed, boolean shizukuSelected, boolean running, boolean ready,
            boolean canStart, boolean startReady) {
        return owed && shizukuSelected && running && ready && (!canStart || startReady);
    }

    /**
     * On a rooted Pod the guide offers "Start with root" and leaves out Pair (Install · Start) until wireless
     * debugging is chosen. The step after or before {@code from} ({@code dir} +1 or -1), skipping Pair then. Pure.
     */
    static int neighbour(int from, int dir, boolean skipPair) {
        int step = from + dir;
        return skipPair && step == 1 ? step + dir : step;
    }

    /** "Step 2 of 2" for the Start step while Pair is left out. Pure. */
    static String stepCount(int shown, boolean skipPair) {
        return skipPair ? stepCount(shown == 0 ? 0 : 1, 2) : stepCount(shown);
    }

    /** The step shown: the one tapped (0..2), or the current step when none is ({@code selected} &lt; 0). */
    static int shown(int selected, int[] states) {
        return canShow(selected, states) ? selected : currentStep(states);
    }
}
