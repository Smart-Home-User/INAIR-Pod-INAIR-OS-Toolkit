package app.inairos.toolkit;

/** One startup report, only after UHID opens and Android sees a stable new device. */
final class TrackpadReadyGate {
    private boolean opened, sent;
    private int device = -1;
    private long seenAt;
    boolean update(boolean uhidOpened, int androidDevice, long now) {
        opened |= uhidOpened;
        if (sent) return false;
        if (device != androidDevice) { device = androidDevice; seenAt = now; }
        if (!opened || device < 0 || now - seenAt < 150) return false;
        sent = true;
        return true;
    }
}
