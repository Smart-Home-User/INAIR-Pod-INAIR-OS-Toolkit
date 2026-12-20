package app.inairos.toolkit;

/** Bounded diagnostic output only. This state never grants input or popup ownership. */
final class NativePopupInputTrace {
    // Allow a several-minute hover/click workflow while keeping fixed row budgets.
    private static final long WINDOW_MS = 600_000L;
    private static final int COUNT_LIMIT = 65_535;
    private final boolean enabled;
    private final long openedAt;
    private final int opening, sourceDisplay, hostDisplay;
    private final int[][] counts = new int[NativePopupLocalEvidence.Origin.values().length]
            [NativePopupLocalEvidence.Kind.values().length];
    private long lastAt;
    private int events, eventRows, cursorRows;
    private boolean begun, closed;

    NativePopupInputTrace(boolean enabled, long openedAt, int opening,
            int sourceDisplay, int hostDisplay) {
        this.enabled = enabled && openedAt >= 0 && opening > 0
                && sourceDisplay > 2 && hostDisplay > 2 && sourceDisplay != hostDisplay;
        this.openedAt = openedAt;
        this.lastAt = openedAt;
        this.opening = opening;
        this.sourceDisplay = sourceDisplay;
        this.hostDisplay = hostDisplay;
    }

    synchronized String begin() {
        if (!enabled || closed || begun) return null;
        begun = true;
        return "inputTrace=BEGIN opening=" + opening + " source=" + sourceDisplay
                + " host=" + hostDisplay + " windowMs=" + WINDOW_MS;
    }

    synchronized String observe(NativePopupLocalEvidence.Kind kind, NativePopupLocalEvidence.Origin origin,
            long now) {
        if (kind == null || origin == null || kind == NativePopupLocalEvidence.Kind.NONE
                || origin == NativePopupLocalEvidence.Origin.NONE || !withinWindow(now)) return null;
        lastAt = now;
        int previous = counts[origin.ordinal()][kind.ordinal()];
        counts[origin.ordinal()][kind.ordinal()] = Math.min(COUNT_LIMIT, previous + 1);
        events = Math.min(COUNT_LIMIT, events + 1);
        if (previous != 0 || eventRows >= 16) return null;
        eventRows++;
        return "inputTrace=EVENT opening=" + opening + " elapsedMs=" + (now - openedAt)
                + " origin=" + origin + " kind=" + kind;
    }

    synchronized String cursor(long now, boolean requested, int transition, boolean sent,
            boolean accepted, boolean showAccepted, boolean hideAccepted, int manualChoice) {
        if ((transition != 0 && transition != 1 && transition != 3)
                || manualChoice < -1 || manualChoice > 1 || !withinWindow(now)) return null;
        lastAt = now;
        if (cursorRows >= 4) return null;
        cursorRows++;
        return "inputTrace=CURSOR opening=" + opening + " elapsedMs=" + (now - openedAt)
                + " requested=" + requested + " transition=" + transition + " sent=" + sent
                + " accepted=" + accepted + " showAccepted=" + showAccepted
                + " hideAccepted=" + hideAccepted + " manualChoice=" + manualChoice;
    }

    synchronized String close(long now) {
        if (!validTime(now)) return null;
        lastAt = now;
        closed = true;
        StringBuilder line = new StringBuilder("inputTrace=CLOSE opening=").append(opening)
                .append(" elapsedMs=").append(now - openedAt).append(" events=").append(events)
                .append(" eventRows=").append(eventRows).append(" cursorRows=").append(cursorRows);
        for (NativePopupLocalEvidence.Origin origin : NativePopupLocalEvidence.Origin.values()) {
            if (origin == NativePopupLocalEvidence.Origin.NONE) continue;
            for (NativePopupLocalEvidence.Kind kind : NativePopupLocalEvidence.Kind.values()) {
                if (kind == NativePopupLocalEvidence.Kind.NONE) continue;
                line.append(' ').append(origin).append('_').append(kind).append('=')
                        .append(counts[origin.ordinal()][kind.ordinal()]);
            }
        }
        return line.toString();
    }

    /** The event/cursor window includes exactly ten minutes. Close may summarize later. */
    private boolean withinWindow(long now) {
        return validTime(now) && now - openedAt <= WINDOW_MS;
    }

    private boolean validTime(long now) {
        return enabled && !closed && now >= openedAt && now >= lastAt;
    }
}
