package app.inairos.toolkit;

import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Paths;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turn off Root for Toolkit, the Magisk part. Apps can't withdraw their own root grant through Android;
 * Magisk keeps grants in its database (one row per app UID in `policies`), and its own `magisk --sqlite` command edits
 * it. Toolkit's Root helper (root) deletes exactly Toolkit's row and checks it's gone; nothing else in Magisk is touched.
 * The `magisk` binary sits outside the Magisk app, so this works when the app is hidden under another name (Pod: Magisk
 * 30.7, /product/bin/su -> ./magisk). Runs in the Root helper; the UID comes from the Binder caller, never a parameter.
 */
final class MagiskGrant {
    private MagiskGrant() {}

    /** Where Magisk puts its binary (as RootBootHelperInstaller looks for it). */
    static final String[] BINARIES = {"/product/bin/magisk", "/system/bin/magisk", "/sbin/magisk", "/debug_ramdisk/magisk"};
    /** android.os.Process.FIRST_APPLICATION_UID: only an app's own row may be removed. */
    static final int FIRST_APPLICATION_UID = 10_000;
    private static final Pattern COUNT = Pattern.compile("(?:^|[|\\s])n=(\\d+)");

    /** The statement removing one app's grant; only app UIDs (a plain number, never text). Null otherwise. Pure. */
    static String deleteStatement(int uid) {
        return uid >= FIRST_APPLICATION_UID ? "DELETE FROM policies WHERE uid=" + uid : null;
    }

    /** The statement counting that app's rows afterwards (Magisk prints "n=0"). Null for a non-app UID. Pure. */
    static String countStatement(int uid) {
        return uid >= FIRST_APPLICATION_UID ? "SELECT COUNT(*) AS n FROM policies WHERE uid=" + uid : null;
    }

    /** "n=<count>" from `magisk --sqlite` output, or -1 when it isn't there. Pure. */
    static int parseCount(String output) {
        if (output == null) return -1;
        String text = output.trim();
        Matcher m = COUNT.matcher(text);
        // Magisk prints rows as "column=value"; a bare number is accepted too (the format isn't documented).
        String digits = m.find() ? m.group(1) : text.matches("\\d{1,6}") ? text : null;
        if (digits == null) return -1;
        try { return Integer.parseInt(digits); } catch (NumberFormatException tooBig) { return -1; }
    }

    /** Android's users are UID / 100000 (UserHandle.PER_USER_RANGE). */
    static final int PER_USER_RANGE = 100_000;

    /**
     * Only Android user 0's grant is removed. Magisk can manage other users' grants by app ID
     * ("owner managed"), where deleting the full-UID row would report success while the grant stays. Pure.
     */
    static boolean supportedUser(int uid) { return uid >= 0 && uid / PER_USER_RANGE == 0; }

    /** revoked, not-magisk, still-listed, failed, other-user or root-required. */
    static String revoke(int uid) {
        if (android.os.Process.myUid() != 0) return "root-required";
        if (!supportedUser(uid)) return "other-user";
        String delete = deleteStatement(uid), count = countStatement(uid);
        if (delete == null) return "failed";
        String magisk = null;
        for (String path : BINARIES) {
            if (Files.isRegularFile(Paths.get(path), LinkOption.NOFOLLOW_LINKS) && Files.isExecutable(Paths.get(path))) {
                magisk = path;
                break;
            }
        }
        if (magisk == null) return "not-magisk";
        if (run(magisk, delete) == null) return "failed";
        int left = parseCount(run(magisk, count));
        return left == 0 ? "revoked" : left > 0 ? "still-listed" : "failed";
    }

    private static String run(String magisk, String statement) {
        return BoundedCommand.run(10_000L, magisk, "--sqlite", statement);
    }
}
