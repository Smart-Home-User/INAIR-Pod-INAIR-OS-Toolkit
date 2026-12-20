package app.inairos.toolkit;

/**
 * What Turn off Root for Toolkit did, in words, from the helper's "boot=<status>;grant=<status>" answer
 * (IPrivilegedService.turnOffRootForToolkit). Toolkit always stops its root helper and leaves Root mode afterwards, so
 * that part is said every time; the grant part says whether Magisk's Superuser list still has Toolkit. Pure.
 */
final class RootTurnOffResult {
    private RootTurnOffResult() {}

    /** The value of {@code key} in "boot=x;grant=y", or "" when missing. */
    static String part(String result, String key) {
        if (result == null) return "";
        for (String item : result.split(";")) {
            int eq = item.indexOf('=');
            if (eq > 0 && item.substring(0, eq).trim().equals(key)) return item.substring(eq + 1).trim();
        }
        return "";
    }

    /** Whether Toolkit's entry is gone from Magisk's Superuser list. */
    static boolean revoked(String result) { return "revoked".equals(part(result, "grant")); }

    static String message(String result) {
        StringBuilder text = new StringBuilder("Toolkit stopped its root helper and no longer uses Root (it uses Shizuku "
                + "when Shizuku is set up).");
        String grant = part(result, "grant");
        if ("revoked".equals(grant)) {
            text.append(" Its entry is gone from Magisk's Superuser list.");
        } else if ("other-user".equals(grant)) {
            // Magisk may manage other Android users' grants by app, so Toolkit doesn't touch them.
            text.append(" Toolkit runs in another Android user, so it left Magisk's Superuser list alone: remove Toolkit"
                    + " there to take its access away.");
        } else if ("not-magisk".equals(grant)) {
            text.append(" Toolkit didn't find Magisk: remove Toolkit from your root manager's Superuser list to take its"
                    + " access away.");
        } else {
            text.append(" Toolkit couldn't remove its entry from Magisk's Superuser list: remove Toolkit there to take"
                    + " its access away.");
        }
        switch (part(result, "boot")) {
            case "removed": text.append(" Its Pod widget startup script was removed."); break;
            case "conflict": text.append(" A different file uses the startup script's name; Toolkit left it alone."); break;
            case "unavailable": case "unknown": text.append(" Toolkit couldn't check its Pod widget startup script."); break;
            default: break;  // missing / unsupported: nothing was installed
        }
        text.append(" To use Root again, open Manage root access and tap Check / Request access.");
        return text.toString();
    }
}
