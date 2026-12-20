package app.inairos.toolkit;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Hidden build number in GitHub release notes, so a newer build can be detected while the
 * visible version stays the same. The publisher adds {@code <!-- toolkit-build: 609 -->} to the
 * notes; GitHub renders it as nothing, and the app removes it before showing the notes.
 */
final class ReleaseBuildMarker {
    private static final Pattern MARKER = Pattern.compile(
            "<!--\\s*toolkit-build\\s*:\\s*(\\d{1,9})\\s*-->", Pattern.CASE_INSENSITIVE);

    private ReleaseBuildMarker() {}

    /** The release's build number, or -1 when there is no marker or markers disagree. */
    static int build(String notes) {
        if (notes == null) return -1;
        Matcher matcher = MARKER.matcher(notes);
        int found = -1;
        while (matcher.find()) {
            int value = Integer.parseInt(matcher.group(1));
            if (found >= 0 && found != value) return -1;
            found = value;
        }
        return found;
    }

    /** Release notes as shown in the app: markers removed, no extra blank lines left behind. */
    static String visibleNotes(String notes) {
        if (notes == null) return "";
        return MARKER.matcher(notes).replaceAll("").replaceAll("(\\r?\\n){3,}", "\n\n").trim();
    }

    /**
     * True when the release is a newer build of the same version: versions compare equal and the
     * hidden build number is above the installed one. Without a marker this is always false, so a
     * missing line never reports an update.
     */
    static boolean newerBuild(int versionOrder, int releaseBuild, int installedBuild) {
        return versionOrder == 0 && releaseBuild > installedBuild;
    }
}
