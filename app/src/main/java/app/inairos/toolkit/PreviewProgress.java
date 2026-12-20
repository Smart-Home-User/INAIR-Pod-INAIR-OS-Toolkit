package app.inairos.toolkit;

/** One USB worker, one monotonic clock. No frame, device or connection survives the attempt. */
final class PreviewProgress {
    static final long STALL_MS = 2500, GRACE_MS = 1250;
    private static final long HEALTHY_MS = 10_000;
    private long stableFrom = -1;
    long usb = -1, jpeg = -1, decode = -1, shown = -1;
    private long first = -1;
    private int frames;
    private boolean grace, recovered;
    private String interruption = "";

    void complete(long at) {
        if (frames++ == 0) first = at;
        jpeg = at;
    }

    void displayed(long at) {
        // A lone frame or a flickering stream cannot keep extending a stall.
        // A later, independent gap can qualify after steady displayed frames.
        if (grace && at > shown) {
            recovered = true;
            if (stableFrom < 0 || at - shown > 1000) stableFrom = at;
            else if (at - stableFrom >= HEALTHY_MS) grace = false;
        }
        shown = at;
    }

    // Only an established, acknowledged foreground stream gets one short extra wait.
    // Reuse its existing read, never send another START, reset, or lens command.
    boolean extend(long now, long deadline, boolean ordinary, boolean switching) {
        if (grace || !ordinary || switching || shown < 0 || now < deadline
                || now - deadline >= GRACE_MS || now - shown < STALL_MS) return false;
        grace = true;
        stableFrom = -1;
        return true;
    }

    private static boolean fresh(long at, long now) {
        return at >= 0 && now >= at && now - at <= 1000;
    }

    boolean liveImage(long now) {
        return fresh(usb, now) && fresh(jpeg, now) && fresh(decode, now);
    }

    void stalled(long now) {
        interruption = !fresh(usb, now) ? "USB data gap" : !fresh(jpeg, now) ? "JPEG gap"
                : !fresh(decode, now) ? "Decode gap" : "Display gap";
    }

    private static String age(long at, long now) {
        return at >= 0 && now >= at ? Long.toString(now - at) : "–";
    }

    String details(long end) {
        if (usb < 0) return "";
        String rate = frames > 1 && jpeg > first ? String.format(java.util.Locale.ROOT,
                " | Average %.1f fps (complete JPEGs)", (frames - 1L) * 1000.0 / (jpeg - first)) : "";
        return rate + " | Last activity before end (ms) · USB " + age(usb, end) + " · JPEG " + age(jpeg, end)
                + " · Decoded " + age(decode, end) + " · Shown " + age(shown, end)
                + (recovered ? " | Video resumed during extra wait" : "")
                + (grace && stableFrom < 0 ? " | Extra wait used" : "")
                + (interruption.isEmpty() ? "" : " · " + interruption);
    }
}
