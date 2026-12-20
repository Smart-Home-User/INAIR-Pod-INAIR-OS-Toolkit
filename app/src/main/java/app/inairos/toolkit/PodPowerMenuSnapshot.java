package app.inairos.toolkit;

/** Only the verified INAIR SystemUI power window on the physical Pod display counts. */
final class PodPowerMenuSnapshot {
    static final int UNKNOWN = -1, ABSENT = 0, PRESENT = 1;
    static final int MAX_BYTES = 131072;

    static int parse(String text, int systemUiUid) {
        if (text == null || text.length() > MAX_BYTES || systemUiUid < 1000
                || !text.startsWith("WINDOW MANAGER WINDOWS")
                || !text.contains("mSystemBooted=true mDisplayEnabled=true")
                || !text.contains("mDisplayFrozen=false")) return UNKNOWN;
        String trimmed = text.trim();
        int boot = text.lastIndexOf("mSystemBooted=true mDisplayEnabled=true");
        int freeze = text.lastIndexOf("mDisplayFrozen=false");
        int windowsEnd = text.lastIndexOf("Window #");
        int endLine = trimmed.lastIndexOf('\n');
        String end = trimmed.substring(endLine + 1).trim();
        // Verified on this firmware: these global fields follow ALL window records,
        // and Animation settings is the final line. Timeouts/changed dumps fail closed.
        if (boot < windowsEnd || freeze < boot
                || java.util.regex.Pattern.compile("(?m)^\\s*(?:\\*\\*\\* )?(?:DUMP TIMEOUT|Permission Denial:|java\\.lang\\.\\S*Exception)").matcher(text).find()
                || !end.matches("Animation settings: disabled=(?:true|false) window=[0-9.]+ transition=[0-9.]+ animator=[0-9.]+")) return UNKNOWN;
        boolean candidate = false, display = false, owner = false, type = false;
        boolean ownerKnown = false, view = false, surface = false, visible = false, uncertain = false, present = false;
        for (String line : text.split("\n")) {
            String row = line.trim();
            if (row.startsWith("Window #")) {
                if (candidate) {
                    if (display && owner && type && view && surface && visible) present = true;
                    else if (!ownerKnown || owner) uncertain = true;
                }
                candidate = row.matches("Window #\\d+ Window\\{[0-9a-fA-F]+ u0 powerDialog\\}:");
                display = owner = type = view = surface = visible = false;
                ownerKnown = false;
            } else if (candidate) {
                if (row.startsWith("mDisplayId=")) display = row.matches("mDisplayId=0(?:\\s.*)?");
                if (row.startsWith("mOwnerUid=")) {
                    ownerKnown = row.matches("mOwnerUid=\\d+ .*\\bpackage=\\S+(?:\\s.*)?");
                    owner = row.startsWith("mOwnerUid=" + systemUiUid + " ")
                            && row.matches(".*\\bpackage=com\\.android\\.systemui(?:\\s.*)?");
                }
                if (row.startsWith("mAttrs=")) type = row.matches(".*\\bty=2099(?:\\s.*)?");
                if (row.startsWith("mViewVisibility=")) view = row.startsWith("mViewVisibility=0x0 ");
                if (row.startsWith("mHasSurface=")) surface = row.startsWith("mHasSurface=true ");
                if (row.startsWith("isVisible=")) visible = row.equals("isVisible=true");
            }
        }
        if (candidate) {
            if (display && owner && type && view && surface && visible) present = true;
            else if (!ownerKnown || owner) uncertain = true;
        }
        // Ignore proven foreign lookalikes, but never infer dismissal from partial SystemUI data.
        return present ? PRESENT : uncertain ? UNKNOWN : ABSENT;
    }

    private PodPowerMenuSnapshot() {}
}
