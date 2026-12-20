package app.inairos.toolkit;

/** Presentation only. No stage grants access or authorizes opening a widget surface. */
enum WidgetStartupProgress {
    WAIT_SERVICE("Starting Toolkit widgets...", "Waiting for Toolkit service", "Controls aren't ready yet.", 0, false),
    WAIT_SHIZUKU("Starting Toolkit widgets...", "Waiting for Shizuku", "Controls aren't ready yet.", 0, false),
    WAIT_ROOT("Starting Toolkit widgets...", "Waiting for root access", "Controls aren't ready yet.", 0, false),
    CONNECTING("Starting Toolkit widgets...", "Connecting Toolkit controls", "Access is connected.", 1, false),
    READY("Starting Toolkit widgets...", "Toolkit controls connected", "Waiting to open your widgets.", 2, false),
    OPENING("Starting Toolkit widgets...", "Opening your widgets", "Using your Preferred Widget.", 2, false),
    CHOOSE_ACCESS("Setup needed", "Choose Shizuku or Root in Toolkit.", "Connect a display to open Toolkit.", 0, true),
    AUTOMATIC_START_OFF("Automatic startup is off", "Turn on Start on boot in Toolkit.", "Or close this startup screen.", 0, true),
    SERVICE_OFF("Toolkit service is stopped", "Open Toolkit to start its service.", "No controls have been activated.", 0, true),
    SHIZUKU_PERMISSION("Shizuku access needed", "", "Then reconnect Toolkit.", 0, true),
    SHIZUKU_UNAVAILABLE("Shizuku isn't connected", "", "Then reconnect Toolkit if needed.", 0, true),
    ROOT_DENIED("Root access wasn't granted", "Check Toolkit's root permission.", "Then reconnect Root in Toolkit.", 0, true),
    INPUT_UNAVAILABLE("Toolkit controls aren't ready", "Stop and start Toolkit's service", "to retry the input connection.", 1, true),
    OPEN_FAILED("Widgets couldn't open", "Open Toolkit to try again.", "No automatic reopen will run.", 2, true),
    SERVICE_DELAYED("Startup needs attention", "Toolkit service hasn't connected.", "Open Toolkit to check its controls.", 0, true),
    SHIZUKU_DELAYED("Shizuku is taking longer", "", "This screen can still recover.", 0, true),
    ROOT_DELAYED("Root is taking longer", "Check root access in Toolkit.", "This screen can still recover.", 0, true),
    CONTROLS_DELAYED("Controls are taking longer", "Open Toolkit to check its service.", "This screen can still recover.", 1, true),
    WIDGETS_DELAYED("Widgets haven't opened", "Close and open Toolkit to check.", "The startup guards are still active.", 2, true);

    final String title, line2;
    private final String line1;
    final int completed;
    final boolean attention;
    WidgetStartupProgress(String title, String line1, String line2, int completed, boolean attention) {
        this.title=title; this.line1=line1; this.line2=line2;
        this.completed=completed; this.attention=attention;
    }
    /** The line under the title. Three of them send the user to the Shizuku app by its own name. */
    String line1() {
        return switch (this) {
            case SHIZUKU_PERMISSION -> "Allow Toolkit in " + ShizukuApp.theApp() + ".";
            case SHIZUKU_UNAVAILABLE -> ShizukuApp.open() + " to check its service.";
            case SHIZUKU_DELAYED -> ShizukuApp.open() + " and check its service.";
            default -> line1;
        };
    }
    WidgetStartupProgress afterWait() {
        return switch (this) {
            case WAIT_SERVICE -> SERVICE_DELAYED;
            case WAIT_SHIZUKU -> SHIZUKU_DELAYED;
            case WAIT_ROOT -> ROOT_DELAYED;
            case CONNECTING -> CONTROLS_DELAYED;
            case READY -> WIDGETS_DELAYED;
            default -> this;
        };
    }
    int animatedRow() {
        // READY waits behind existing opening gates; it is not an opening attempt.
        return attention||this==READY?-1:completed;
    }
    static WidgetStartupProgress access(boolean root, boolean connected, boolean denied,
            boolean providerWaiting, boolean retryPaused, boolean inputReady, boolean exhausted) {
        if (!connected) {
            if (denied) return root ? ROOT_DENIED : SHIZUKU_PERMISSION;
            if (!root && (providerWaiting || retryPaused)) return SHIZUKU_UNAVAILABLE;
            return root ? WAIT_ROOT : WAIT_SHIZUKU;
        }
        if (inputReady) return READY;
        return exhausted ? INPUT_UNAVAILABLE : CONNECTING;
    }
}
