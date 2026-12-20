package app.inairos.toolkit;

/** Exact same-UID identity checks for an attached helper's upgrade/restart handoff. */
final class HelperHandoffPolicy {
    private HelperHandoffPolicy() { }

    static boolean mayRetire(int pid, int uid, String name, int currentPid, int currentUid,
            String packageName, int currentVersion) {
        if (pid <= 1 || pid == currentPid || uid < 0 || currentUid < 0 || uid != currentUid || name == null
                || packageName == null || packageName.isEmpty() || currentVersion <= 0) return false;
        String prefix = packageName + ":privileged_v";
        if (!name.startsWith(prefix)) return false;
        String versionText = name.substring(prefix.length());
        if (versionText.isEmpty()) return false;
        for (int index = 0; index < versionText.length(); index++) {
            char digit = versionText.charAt(index);
            if (digit < '0' || digit > '9') return false;
        }
        try {
            int version = Integer.parseInt(versionText);
            // A Shizuku restart can leave a detached daemon from this same APK.
            // The first newly attached candidate owns the handoff; a previously
            // attached helper never repeats retirement on later app reconnections.
            return version > 0 && version <= currentVersion;
        } catch (NumberFormatException invalid) {
            return false;
        }
    }
}
