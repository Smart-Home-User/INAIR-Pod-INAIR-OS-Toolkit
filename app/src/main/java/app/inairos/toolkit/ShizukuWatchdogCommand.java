package app.inairos.toolkit;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Shizuku's watchdog through Toolkit's helper. On INAIR OS a broadcast from Toolkit can't start Shizuku's app
 * once INAIR has force-stopped it (it does that whenever Shizuku's window closes; Pod log 2026-11-17). The helper sends
 * the same fixed broadcasts with `am broadcast` as shell (or root) instead, including stopped packages (-f 32). Only
 * the three fixed actions are ever sent; nothing from the caller reaches the command line. Runs in the helper.
 */
final class ShizukuWatchdogCommand {
    private ShizukuWatchdogCommand() {}

    static final int STATUS = 0, TURN_ON = 1, TURN_OFF = 2;
    static final int ON = 1, OFF = 0, NO_ANSWER = -1, FAILED = -2, UNAVAILABLE = -3;
    private static final Pattern DATA = Pattern.compile("data=\"([01])\"");

    /** The broadcast for a command, or null for anything else. Pure. */
    static String actionFor(int command) {
        switch (command) {
            case STATUS: return ShizukuIntents.WATCHDOG_STATUS;
            case TURN_ON: return ShizukuIntents.WATCHDOG_ON;
            case TURN_OFF: return ShizukuIntents.WATCHDOG_OFF;
            default: return null;
        }
    }

    /** `am broadcast` output for WATCHDOG_STATUS as ON, OFF or NO_ANSWER ('Broadcast completed: result=0, data="1"'). */
    static int parseStatus(String output) {
        if (output == null) return NO_ANSWER;
        Matcher m = DATA.matcher(output);
        return m.find() ? ("1".equals(m.group(1)) ? ON : OFF) : NO_ANSWER;
    }

    /**
     * Sends the command's broadcast to the caller's Android user; turning on/off then asks the state again, so the
     * answer is Shizuku's own. `am broadcast` would otherwise go to the foreground user.
     */
    static int run(int command, int userId) {
        String action = actionFor(command);
        if (action == null || userId < 0) return FAILED;
        String output = broadcast(action, userId);
        if (output == null) return FAILED;
        if (command == STATUS) return parseStatus(output);
        if (!output.contains("Broadcast completed")) return FAILED;
        String status = broadcast(ShizukuIntents.WATCHDOG_STATUS, userId);
        return status == null ? NO_ANSWER : parseStatus(status);
    }

    /** The fixed command line for one broadcast. Pure. */
    static String[] commandFor(String action, int userId) {
        return new String[]{"/system/bin/am", "broadcast", "--user", String.valueOf(userId), "-f", "32", "-a", action,
                "-p", ShizukuIntents.PACKAGE};
    }

    private static String broadcast(String action, int userId) {
        return BoundedCommand.run(TIMEOUT_MS, commandFor(action, userId));
    }

    static final long TIMEOUT_MS = 8_000L;
}
