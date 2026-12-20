package app.inairos.toolkit;

/** Expected visibility, not proof of a rendered cursor. */
final class CursorVisibilityPolicy {
    private Boolean manual, expected, savedManual, savedExpected;
    private boolean popup;
    synchronized void boundary() { manual = null; }
    synchronized void requested(boolean visible) { expected = visible; }
    synchronized void manual(boolean visible) { manual = visible; expected = visible; }
    synchronized Boolean manualChoice() { return manual; }
    synchronized void unknown() { expected = null; }
    synchronized Boolean expected() { return expected; }
    synchronized void openPopup() {
        if (popup) return;
        popup = true; savedManual = manual; savedExpected = expected; manual = null;
    }
    synchronized Boolean closePopup(boolean modeChanged) {
        if (!popup) return null;
        popup = false;
        manual = modeChanged ? null : savedManual;
        Boolean restore = modeChanged ? null : savedExpected;
        savedManual = null; savedExpected = null;
        return restore;
    }
    static int parseManualEvent(String line, long sinceMillis) {
        String marker = "#### onVoiceTapEvent: ";
        if (!line.contains("WindowManager") || !line.contains(marker)) return 0;
        try {
            double seconds = Double.parseDouble(line.trim().split("\\s+", 2)[0]);
            if (seconds * 1000 < sinceMillis) return 0;
            String value = line.substring(line.indexOf(marker) + marker.length()).trim();
            return "1".equals(value) ? 1 : "3".equals(value) ? 3 : 0;
        } catch (RuntimeException invalid) { return 0; }
    }
}
