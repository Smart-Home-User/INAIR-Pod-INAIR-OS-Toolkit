package app.inairos.toolkit;

/** Fixed metadata only: no coordinates, arbitrary key names, text, device IDs or window titles. */
final class PodPowerMenuInputTrace {
    static final int MAX_EVENTS = 12;
    static final long WINDOW_MS = 30000L;
    private long started;
    private boolean active;
    private int count, contacts;
    private int lastPower = -1;
    private long lastPowerAt;
    void notePower(int value, long now) {
        if (value >= 0 && value <= 2) { lastPower = value; lastPowerAt = now; }
    }
    String begin(long now, int heldKeys, int contacts) {
        started = now;
        active = true;
        count = 0;
        this.contacts = Math.max(0, contacts);
        boolean recent = lastPower >= 0 && now >= lastPowerAt && now - lastPowerAt <= 2500L;
        String edge = !recent ? "NONE" : lastPower == 0 ? "UP" : lastPower == 1 ? "DOWN" : "REPEAT";
        return "Power menu input trace started heldMask=" + (heldKeys & 31) + " touchHeld=" + (contacts > 0)
                + " lastPower=" + edge + " powerAgeMs=" + (recent ? now - lastPowerAt : -1L);
    }
    String key(int code, int value, long now) {
        String key = switch (code) {
            case 116 -> "POWER";
            case 115 -> "VOLUME_UP";
            case 114 -> "VOLUME_DOWN";
            case 102, 582 -> "HOME";
            default -> null;
        };
        if (key == null || value < 0 || value > 2) return null;
        return event(key + (value == 0 ? "_UP" : value == 1 ? "_DOWN" : "_REPEAT"), now);
    }
    String touch(int contacts, long now) {
        int previous = this.contacts;
        this.contacts = Math.max(0, contacts);
        if (previous == this.contacts) return null;
        return event(contacts == 0 ? "TOUCH_UP" : previous == 0 ? "TOUCH_DOWN" : "CONTACT_COUNT_CHANGED", now);
    }
    private String event(String label, long now) {
        if (!active || count >= MAX_EVENTS || now < started || now - started > WINDOW_MS) return null;
        count++;
        return "Power menu physical event=" + label + " ageMs=" + (now - started);
    }
    void reset() { active = false; count = contacts = 0; lastPower = -1; lastPowerAt = 0L; }
}
