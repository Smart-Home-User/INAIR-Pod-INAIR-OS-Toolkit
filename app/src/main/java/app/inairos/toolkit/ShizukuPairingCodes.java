package app.inairos.toolkit;

/**
 * The pure rules behind Toolkit's Shizuku pairing-code window (no Android calls, tested on the PC).
 *
 * <p>When a Shizuku build uses notification pairing, the relay handles channel "adb_pairing", id 1: "Searching for
 * pairing service" (Stop, foreground), "Pairing service found" (reply action with RemoteInput "paring_code"),
 * "Pairing in progress" (no actions), "Pairing successful" (opens Shizuku, Start, auto-cancel) and "Pairing failed"
 * (Retry, a reason text). RikkaApps posts its success and failure without actions. Titles are translated (and the
 * builds' resource names are obfuscated), so the state is read from the notification's structure.
 */
final class ShizukuPairingCodes {
    private ShizukuPairingCodes() {}

    static final String CHANNEL = "adb_pairing";
    static final String RESULT_KEY = "paring_code";  // Shizuku's own spelling
    static final int CODE_LENGTH = 6;

    /** FINISHED: a result without actions (RikkaApps posts success and failure alike), shown as Shizuku's own text. */
    enum State { NONE, SEARCHING, WAITING, WORKING, SUCCEEDED, FAILED, FINISHED }

    /** What one Shizuku pairing notification looks like, reduced to the facts that tell its state apart. */
    static State classify(boolean replyInput, int actions, boolean contentIntent, boolean autoCancel,
            boolean foregroundService, boolean hasText, boolean afterSend) {
        if (replyInput) return State.WAITING;                       // "Pairing service found": reply with the code
        // "Pairing in progress" has no actions and no text (the forks detach it from the foreground just before the
        // result); RikkaApps' results also have no actions but carry a text and are posted outside the foreground.
        if (actions == 0) return !foregroundService && hasText ? State.FINISHED : State.WORKING;
        if (contentIntent && autoCancel) return State.SUCCEEDED;     // "Pairing successful": opens Shizuku, Start
        if (foregroundService) return State.SEARCHING;               // "Searching for pairing service": Stop
        // "Pairing failed" (Retry) carries a reason; "Searching" (Stop) has none and is only posted without the
        // foreground flag when Android refuses Shizuku's foreground start.
        return hasText || afterSend ? State.FAILED : State.SEARCHING;
    }

    /**
     * A new waiting period starts only on the change into WAITING: Shizuku (or Android) can post the same
     * notification again, and every post brings new PendingIntent objects for the same request. The window opens
     * by itself once per period.
     */
    static boolean isNewWaitingPeriod(State previous, State next) {
        return next == State.WAITING && previous != State.WAITING;
    }

    /**
     * The 6 digits of a typed pairing code, or null. Spaces, dashes and dots between digits are dropped (Android
     * shows the code as one number; some keyboards add spaces); any other character makes the code invalid.
     * Shizuku itself passes its notification's reply text to the pairing as is.
     */
    static String normalizeCode(CharSequence typed) {
        if (typed == null) return null;
        StringBuilder digits = new StringBuilder(CODE_LENGTH);
        for (int i = 0; i < typed.length(); i++) {
            char c = typed.charAt(i);
            if (c >= '0' && c <= '9') {
                if (digits.length() == CODE_LENGTH) return null;
                digits.append(c);
            } else if (!(Character.isWhitespace(c) || c == '-' || c == '.' || c == '\u00a0')) {
                return null;
            }
        }
        return digits.length() == CODE_LENGTH ? digits.toString() : null;
    }

    // Toolkit's own pairing notification on INAIR OS. INAIR's notification pop-up (its SystemUI) shows one
    // notification at a time, for 5 s unless the notification carries the long extra "show_screenshot_timeout" (ms);
    // a new notification replaces the pop-up on screen, an update to the one on screen only changes its text (same
    // timer), and closing the pop-up removes the notification. Other Android versions ignore the extra.
    static final String INAIR_POPUP_TIME_EXTRA = "show_screenshot_timeout";
    static final long INAIR_POPUP_DEFAULT_MS = 5_000;
    /** Toolkit's notification waits until Shizuku's own pop-up has had its time, so the two don't arrive together. */
    static final long NOTICE_DELAY_MS = INAIR_POPUP_DEFAULT_MS + 1_000;
    static final long NOTICE_WAITING_POPUP_MS = 60_000;
    static final long NOTICE_RESULT_POPUP_MS = 20_000;
    /** While Shizuku still waits (about 3 minutes), an unanswered pop-up comes back this many times after it ends. */
    static final int NOTICE_REMINDERS = 2;
    /** After the pop-up's time, so INAIR has taken it down and shows the reminder as a new pop-up. */
    static final long NOTICE_REMINDER_MS = NOTICE_WAITING_POPUP_MS + 1_500;

    /** How long INAIR shows Toolkit's notification pop-up when this state brings it up. */
    static long noticePopupMillis(State state) {
        return state == State.WAITING ? NOTICE_WAITING_POPUP_MS : NOTICE_RESULT_POPUP_MS;
    }

    /** Shizuku's pairing result (Toolkit's window may open for it; the pairing dialog is done by then). */
    static boolean isResult(State state) {
        return state == State.SUCCEEDED || state == State.FAILED || state == State.FINISHED;
    }

    /**
     * When Toolkit entered the code (typed or automatic entry), it presses Start on Shizuku's own success
     * notification right away: the person wants Shizuku running, and before this it waited for a tap (8 s on the Pod).
     * Only on the change into SUCCEEDED, once per result, and only when Shizuku offers Start (RikkaApps doesn't).
     */
    static boolean autoStart(State previous, State next, boolean sentByToolkit, boolean startOffered) {
        return previous != next && next == State.SUCCEEDED && sentByToolkit && startOffered;
    }

    /**
     * Shizuku takes its success notification down as soon as its Start opens it (27 ms on the Pod). Still there
     * this long after the automatic start means the start didn't go through: Toolkit then shows its Start button.
     */
    static final long AUTO_START_CHECK_MS = 4_000;

    // Once Shizuku runs after Toolkit's start, Toolkit offers to close Shizuku's and Settings' windows.
    /** Shizuku's package (the same in all three builds; ShizukuBuildCatalog.PACKAGE). */
    static final String SHIZUKU_PACKAGE = "moe.shizuku.privileged.api";
    static final String SETTINGS_PACKAGE = "com.android.settings";
    /** Asks only this soon after the start; a later Shizuku start (e.g. from Shizuku controls) isn't this setup. */
    static final long CLOSE_ASK_WINDOW_MS = 120_000;

    /** Whether a Shizuku start Toolkit sent at {@code sentAt} (elapsed time) is recent enough to ask about its windows. */
    static boolean closeAskable(long sentAt, long now) {
        return sentAt >= 0 && now >= sentAt && now - sentAt <= CLOSE_ASK_WINDOW_MS;
    }

    /** The setup apps among the open windows' packages: Shizuku first, then Android Settings, each once. */
    static java.util.List<String> openSetupApps(String[] packages) {
        boolean shizuku = false, settings = false;
        if (packages != null) for (String p : packages) {
            if (SHIZUKU_PACKAGE.equals(p)) shizuku = true;
            else if (SETTINGS_PACKAGE.equals(p)) settings = true;
        }
        java.util.List<String> out = new java.util.ArrayList<>();
        if (shizuku) out.add(SHIZUKU_PACKAGE);
        if (settings) out.add(SETTINGS_PACKAGE);
        return out;
    }

    /**
     * The close question's text (one title line and two text lines fit INAIR's pop-up). Shizuku-Next and thedjchi show
     * the key in Shizuku's own app, so without a saved key it says to copy it first. The caller passes
     * {@code keySaved} true as well when the installed build has no key Toolkit can use (ShizukuStartSupport), so the
     * original Shizuku gets no reminder.
     */
    static String closeText(java.util.List<String> open, boolean keySaved) {
        boolean shizuku = open.contains(SHIZUKU_PACKAGE), settings = open.contains(SETTINGS_PACKAGE);
        String apps = shizuku && settings ? "Shizuku and Android Settings" : shizuku ? "Shizuku" : "Android Settings";
        return "Tap here to close " + apps + (shizuku && !keySaved ? " (copy Shizuku's key first)." : ".");
    }

    /** Whether Toolkit's notification is posted at once for this state (WAITING waits NOTICE_DELAY_MS first). */
    static boolean noticeNow(State state, boolean noticeShowing) {
        switch (state) {
            case NONE: case SEARCHING: case WAITING: return false;
            case WORKING: return noticeShowing;  // keeps a showing notice current; no "Pairing…" pop-up of its own
            default: return true;                // results: Start Shizuku, Try again, or Shizuku's own text
        }
    }

    /** One line of Shizuku's own notification text (its error text can be a stack trace), at most 140 chars. */
    static String shortText(CharSequence text) {
        if (text == null) return "";
        String line = text.toString().trim();
        int newline = line.indexOf('\n');
        if (newline >= 0) line = line.substring(0, newline).trim();
        return line.length() > 140 ? line.substring(0, 139).trim() + "…" : line;
    }
}
