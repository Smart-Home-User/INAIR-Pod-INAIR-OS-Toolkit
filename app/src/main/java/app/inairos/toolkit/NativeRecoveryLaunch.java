package app.inairos.toolkit;

/** Only our permission-protected Pod-screen activities (recovery, Pod TV setup) use this INAIR route. */
final class NativeRecoveryLaunch {
    // INAIR's own Pod activities use NEW_TASK | MULTIPLE_TASK | LAUNCHED_FROM_HISTORY.
    // The firmware recognizes this combination and leaves the request on display 0.
    // NO_ANIMATION avoids a visible transition. Never apply it to normal app windows.
    static final String FLAGS = "0x18110000";
    static final String WATCHDOG_COMPONENT = "app.inairos.toolkit/.RecoveryKickActivity";
    static final String BOOT_COMPONENT = "app.inairos.toolkit/.RootBootKickActivity";

    private NativeRecoveryLaunch() {}

    static String[] watchdogCommand() {
        return new String[]{"/system/bin/timeout", "5", "/system/bin/am", "start", "--user", "0", "--display", "0",
                "-f", FLAGS, "-a", "app.inairos.toolkit.RECOVER_FROM_HELPER",
                "-n", WATCHDOG_COMPONENT};
    }
}
