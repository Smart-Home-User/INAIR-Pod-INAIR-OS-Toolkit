package app.inairos.toolkit;

import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;

/** Reuses one result of a slow check for a short time within a single operation. */
final class RecentCheck implements BooleanSupplier {
    private final BooleanSupplier check;
    private final LongSupplier clock;
    private final long maxAgeMs;
    private boolean checked, value;
    private long checkedAt;

    RecentCheck(BooleanSupplier check, LongSupplier clock, long maxAgeMs) {
        this.check = check;
        this.clock = clock;
        this.maxAgeMs = maxAgeMs;
    }

    @Override public synchronized boolean getAsBoolean() {
        long now = clock.getAsLong();
        // A clock that moved backwards or an expired reading checks again.
        if (!checked || now < checkedAt || now - checkedAt >= maxAgeMs) {
            value = check.getAsBoolean();
            checkedAt = now;
            checked = true;
        }
        return value;
    }
}
