package app.inairos.toolkit;

/**
 * The ADB TCP port left open by Shizuku's TCP mode ("adb tcpip"; the port is chosen in the Shizuku app).
 * While it is open, Start in Shizuku can approve a newly installed Shizuku's key through Android's debugging prompt,
 * without a pairing code (Pod log 2026-11-17). Android closes it when the Pod restarts. Read from the same system
 * properties Shizuku itself reads, in Toolkit's own process: no Shizuku or Root needed. A property Toolkit may not read
 * reads as empty, so "no port" can also mean "not readable" (the note is then just not shown).
 */
final class AdbTcpPort {
    private AdbTcpPort() {}

    /** The port this boot ("adb tcpip"), then one set to survive restarts. */
    private static final String[] KEYS = {"service.adb.tcp.port", "persist.adb.tcp.port"};

    /** The open ADB TCP port, or 0 when none is set (or it can't be read). */
    static int open() { return open(read(KEYS[0]), read(KEYS[1])); }

    /**
     * As Android's ADB service reads them: the port set to survive restarts only counts while this boot has no value of its
     * own. Closing the port leaves "0" there, so a kept port is closed until the next restart. Pure.
     */
    static int open(String boot, String kept) {
        return parse(boot == null || boot.trim().isEmpty() ? kept : boot);
    }

    /** A port is set to open again after every restart (Shizuku-Next's "Keep the ADB port after reboot", with root). */
    static boolean kept() { return parse(read(KEYS[1])) > 0; }

    /** A property value as a port: 1..65535, else 0 (unset, "0", "-1" after "adb usb", or not a number). Pure. */
    static int parse(String value) {
        if (value == null) return 0;
        String text = value.trim();
        if (text.isEmpty() || text.length() > 5) return 0;
        for (int i = 0; i < text.length(); i++) if (text.charAt(i) < '0' || text.charAt(i) > '9') return 0;
        int port = Integer.parseInt(text);
        return port >= 1 && port <= 65535 ? port : 0;
    }

    // The same system properties Shizuku reads; HiddenApiBypass gets past the hidden-API list, and a failure reads as ""
    // (no port, so no note).
    @android.annotation.SuppressLint("PrivateApi")
    private static String read(String key) {
        try {
            return (String) org.lsposed.hiddenapibypass.HiddenApiBypass.invoke(
                    Class.forName("android.os.SystemProperties"), null, "get", key, "");
        } catch (ReflectiveOperationException | RuntimeException unavailable) {
            return "";
        }
    }
}
