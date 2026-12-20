package app.inairos.toolkit;

/** Display-only policy. A dispatched broadcast is not proof of startup or an OS denial. */
final class ShizukuControlStatus {
    static final String START_SENT = "Shizuku startup requested · waiting for connection…";
    /** Start opens Shizuku first; closing its window on INAIR force-stops it and ends the start. */
    static final String START_KEEP_OPEN = "Starting Shizuku · keep its window open until it says running";
    static final String START_KEEP_OPEN_TOAST = "Starting Shizuku. Keep its window open until it says running.";
    /** Shizuku opens only after the background request got no server within 5 s. */
    static final String START_OPENED_TOAST =
            "Shizuku didn't start in the background, so Toolkit opened it. Keep its window open until it says running.";
    /** Shown about 10 s after Shizuku opened without a server; tapping Start there was the fast path. */
    static String startTapHint() {
        return "Not running yet · tap Start in " + ShizukuApp.name();
    }
    static String startTapHintToast() {
        return "Shizuku isn't running yet. Tap Start in " + ShizukuApp.name() + " and keep its window open.";
    }
    static final String START_NOT_CONFIRMED =
            "Toolkit stopped waiting · Shizuku may still be retrying";
    static final String START_FAILURE_TOAST =
            "Toolkit stopped waiting for Shizuku. Its startup retries may continue.";
    static final String START_INTERRUPTED_WAIT =
            "Wireless debugging turned off · Shizuku retry pending…";
    static final String START_WIRELESS_OFF_WAIT =
            "Wireless debugging is off · waiting for Shizuku connection…";
    static final String START_INTERRUPTED_NOT_CONFIRMED =
            "Toolkit wait ended after debugging interruption · Shizuku may still retry";
    static final String START_WIRELESS_OFF_NOT_CONFIRMED =
            "Toolkit wait ended · wireless debugging is off · Shizuku may still retry";
    static final String START_RETRY_HELP =
            "Shizuku may keep retrying after Toolkit stops waiting. "
                    + "Use Cancel in Shizuku's startup notification to cancel those retries.";
    static final String START_INTERRUPTED_HELP =
            "Wireless debugging turned off during startup. Toolkit does not change debugging settings. "
                    + START_RETRY_HELP;
    static final String START_WIRELESS_OFF_HELP =
            "Wireless debugging is off. Shizuku may use another available ADB connection. "
                    + "Toolkit does not change debugging settings. "
                    + START_RETRY_HELP;
    static String keyHint() {
        return "Check that Toolkit's auth option matches Intents or Automation in " + ShizukuApp.theApp()
                + ". If you use an auth key, copy the current token and save it in Toolkit.";
    }
    static String startHelp() {
        return ShizukuApp.open() + " to check or start its service. " + START_RETRY_HELP + " " + keyHint();
    }
    static final String STOP_SENT = "Stop Shizuku requested · waiting for confirmation…";
    static final String STOP_NOT_CONFIRMED =
            "Stop not confirmed · check Shizuku";
    // Shizuku answered with an auth error. Keyless: it asks for a key although Toolkit was told it needs none.
    static final String NOT_STARTED = "Not started · ", NOT_STOPPED = "Not stopped · ";
    static final String KEY_REJECTED = "Shizuku rejected the saved auth key", KEY_WANTED = "Shizuku asks for an auth key";
    private static String keyProblem(android.content.Context context) {
        return AppPreferences.getShizukuKeylessInstall(context) > 0L ? KEY_WANTED : KEY_REJECTED;
    }
    static String startRejected(android.content.Context context) { return NOT_STARTED + keyProblem(context); }
    static String stopRejected(android.content.Context context) { return NOT_STOPPED + keyProblem(context); }
    static boolean isKeyProblem(String status) { return status.endsWith(KEY_REJECTED) || status.endsWith(KEY_WANTED); }
    static String keyProblemToast(String status) {
        return status.replace(" · ", ". ") + (status.endsWith(KEY_WANTED) ? ". Save one in Manage Shizuku."
                : ". Replace it in Manage Shizuku.");
    }
    static String keyProblemHelp() {
        return "Open Authentication key below, copy the current auth token from " + ShizukuApp.theApp() + " and save it.";
    }
    static String stopFailureToast() {
        return "Stop not confirmed. Check the service and your automation settings in " + ShizukuApp.name() + ".";
    }
    static String stopHelp() {
        return ShizukuApp.open() + " to check its service and stop it there if needed. "
                + "Toolkit will not restart Shizuku until the stop is confirmed. "
                + "Stopping a running service does not cancel queued startup retries in Shizuku. " + keyHint();
    }
    static String providerWaiting() {
        return "Running · " + ShizukuApp.open() + " to reconnect Toolkit";
    }
    static String providerHelp() {
        return "Shizuku is running, but its background connection is unavailable. " + ShizukuApp.open()
                + ", then return here. Toolkit will retry the connection; you do not need to save the key again.";
    }

    static String manualStart() {
        return "Shizuku didn’t connect. " + ShizukuApp.open() + ", tap Start and keep it open until it’s running.";
    }
    static boolean needsManualStart(boolean paused, String startup) {
        return paused && (startup.isEmpty() || NO_CONNECTION_START.equals(startup)
                || noConnectionNoKey().equals(startup) || START_NOT_CONFIRMED.equals(startup));
    }

    static final String AUTHORIZATION_REQUIRED = "Running · Authorization required";

    enum Tone { SUCCESS, WARNING, ERROR }

    static final class Status {
        final String text;
        final Tone tone;

        Status(String text, Tone tone) {
            this.text = text;
            this.tone = tone;
        }
    }

    private ShizukuControlStatus() { }

    static boolean wasConfirmed(long startedAt, long confirmedAt) {
        return startedAt >= 0L && confirmedAt >= startedAt;
    }

    /** Short label for the main page's fixed two-line mode button. */
    static String compactStartup(String status) {
        if (status.isEmpty()) return "";
        if (START_SENT.equals(status)) return "Startup requested…";
        if (isKeyProblem(status)) return status.endsWith(KEY_WANTED) ? "Auth key needed" : "Auth key rejected";
        if (isStartupUnconfirmed(status)) return "Wait ended · check Shizuku";
        if (status.startsWith("Could not request")) return "Startup request failed";
        if (status.startsWith("Waiting")) return "Awaiting connection…";
        return "No service connection";
    }

    static boolean isStartupUnconfirmed(String status) {
        return START_NOT_CONFIRMED.equals(status)
                || START_INTERRUPTED_NOT_CONFIRMED.equals(status)
                || START_WIRELESS_OFF_NOT_CONFIRMED.equals(status);
    }

    static String resolveStartupFailure(String failure, boolean running) {
        return running && (isStartupUnconfirmed(failure) || failure.startsWith(NOT_STARTED)) ? "" : failure;
    }

    static String startupFailureToast(String status) {
        if (START_INTERRUPTED_NOT_CONFIRMED.equals(status))
            return "Toolkit's wait ended after a debugging interruption. Shizuku may still retry.";
        if (START_WIRELESS_OFF_NOT_CONFIRMED.equals(status))
            return "Toolkit's wait ended with wireless debugging off. Shizuku may still retry.";
        return START_FAILURE_TOAST;
    }

    // Deliberately no Manager-process/window input: its absence does not mean server loss.
    static Status describe(boolean installed, boolean running, boolean authorized,
            boolean connected, boolean actionPending, String actionMessage,
            boolean retryPaused, String failure, String startup, boolean hasKey) {
        return describe(installed, running, authorized, connected, actionPending, actionMessage,
                retryPaused, failure, startup, hasKey, false);
    }

    static Status describe(boolean installed, boolean running, boolean authorized,
            boolean connected, boolean actionPending, String actionMessage,
            boolean retryPaused, String failure, String startup, boolean hasKey,
            boolean providerWaiting) {
        if (!installed) return new Status("Not installed", Tone.ERROR);
        if (actionPending) return new Status(actionMessage, Tone.WARNING);
        // A still-running connection must not hide a failed user-requested Stop/Restart.
        if (STOP_NOT_CONFIRMED.equals(failure) || failure.startsWith(NOT_STOPPED)) return new Status(failure, Tone.WARNING);
        if (running && authorized && connected) {
            return new Status("Running locally · Toolkit connected", Tone.SUCCESS);
        }
        if (running && !authorized) {
            return new Status(AUTHORIZATION_REQUIRED, Tone.WARNING);
        }
        if (running) {
            if (providerWaiting) return new Status(providerWaiting(), Tone.WARNING);
            return new Status(retryPaused
                    ? "Running · Toolkit connection timed out · Reconnect Toolkit"
                    : "Running · Ready to reconnect", Tone.WARNING);
        }
        // A live helper while the server Binder is unavailable is not evidence of a stop.
        if (connected) return new Status("Toolkit connected · Checking Shizuku", Tone.WARNING);
        if ((failure.isEmpty() || START_NOT_CONFIRMED.equals(failure)) && needsManualStart(retryPaused, startup))
            return new Status(manualStart(), Tone.WARNING);
        if (!failure.isEmpty()) return new Status(failure, Tone.WARNING);
        // Start Shizuku only shows with a saved key, so don't point to it without one.
        if (!startup.isEmpty()) return new Status(!hasKey && NO_CONNECTION_START.equals(startup)
                ? noConnectionNoKey() : startup, Tone.WARNING);
        return new Status(hasKey ? "No service connection · Ready to start"
                : "No service connection · Save an authentication key", Tone.WARNING);
    }

    /**
     * While Shizuku isn't running, its "No … connection" status leads with when Toolkit saw the server
     * stop ("Stopped at 3:12 AM · Ready to start"). Other statuses and an empty label are left as they are.
     */
    static Status withLastStop(Status status, String stopLabel) {
        if (status == null || stopLabel == null || stopLabel.isEmpty()) return status;
        if (!status.text.startsWith("No service connection") && !status.text.startsWith("No Shizuku connection"))
            return status;
        int split = status.text.indexOf(" · ");
        String rest = split < 0 ? "" : status.text.substring(split);
        return new Status(stopLabel + rest, status.tone);
    }

    /**
     * A build Toolkit can't start needs no key, so its "not connected" status says where to start it
     * instead of asking for one. Other statuses, and builds Toolkit can start, are left as they are. Pure.
     */
    static Status forSupport(Status status, ShizukuStartSupport support) {
        if (status == null || support == null || !support.cannotStart()) return status;
        if (noConnectionNoKey().equals(status.text) || status.text.endsWith("Save an authentication key"))
            return new Status(ShizukuStartSupport.statusStartInApp(), status.tone);
        return status;
    }

    /** The background status after the startup window when nothing asked Shizuku to start. */
    static final String NO_CONNECTION_START = "No Shizuku connection · choose Start Shizuku";
    /** The same without a saved key (Toolkit can't start Shizuku then; Start Shizuku isn't shown). */
    static String noConnectionNoKey() {
        return "No Shizuku connection · start it in " + ShizukuApp.name() + ", or save an authentication key";
    }

    static String background(long startedAt, long sentAt, boolean dispatchFailed, long now) {
        if (startedAt < 0L) return "";
        if (dispatchFailed) return "Could not request Shizuku startup · open Shizuku control";
        if (ShizukuStartupGrace.remainingMs(startedAt, now) > 0L) {
            return sentAt >= 0L ? START_SENT : "Waiting for Shizuku service connection…";
        }
        return sentAt >= 0L ? START_NOT_CONFIRMED : NO_CONNECTION_START;
    }
}
