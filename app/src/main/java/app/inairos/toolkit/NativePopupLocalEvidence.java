package app.inairos.toolkit;

/** Local input facts for diagnostics and a bounded hover recheck; never an action grant. */
final class NativePopupLocalEvidence {
    enum Kind { NONE, HOVER, MOVE, TOUCH_DOWN, TOUCH_UP, BUTTON_DOWN, BUTTON_UP, CANCEL, OTHER }
    enum Origin { NONE, CARD, SOURCE_SHIELD }
    enum Age { NOT_OBSERVED, WITHIN_250_MS, WITHIN_1_S, WITHIN_3_S, OLDER, CLOCK_UNAVAILABLE }
    record Snapshot(Kind last, Origin origin, Age age, Kind contact,
            Origin contactOrigin, Age contactAge) {
        String fixedText() {
            return "last=" + last + " age=" + age + " origin=" + origin
                    + " contact=" + contact + " contactAge=" + contactAge
                    + " contactOrigin=" + contactOrigin;
        }
    }

    private Kind last = Kind.NONE, contact = Kind.NONE;
    private Origin origin = Origin.NONE, contactOrigin = Origin.NONE;
    private long lastAt = -1, contactAt = -1;
    private boolean touchDown, buttonDown;

    void observe(Kind kind, Origin from, long receivedAt) {
        if (kind == null || from == null || kind == Kind.NONE || from == Origin.NONE
                || receivedAt < 0) return;
        if (lastAt > receivedAt) clear();
        last = kind; origin = from; lastAt = receivedAt;
        if (kind == Kind.TOUCH_DOWN) touchDown = true;
        if (kind == Kind.BUTTON_DOWN) buttonDown = true;
        if (kind == Kind.TOUCH_UP || kind == Kind.CANCEL) touchDown = false;
        if (kind == Kind.BUTTON_UP || kind == Kind.CANCEL) buttonDown = false;
        if (kind == Kind.TOUCH_DOWN || kind == Kind.TOUCH_UP
                || kind == Kind.BUTTON_DOWN || kind == Kind.BUTTON_UP) {
            contact = kind; contactOrigin = from; contactAt = receivedAt;
        }
    }

    boolean recentOwnedHoverWithoutContact(long now, long maxAgeMs) {
        // The source-display shield is ours too. INAIR can move virtual focus
        // there as the cursor crosses the card edge without a click or task switch.
        return !touchDown && !buttonDown && last == Kind.HOVER
                && (origin == Origin.CARD || origin == Origin.SOURCE_SHIELD)
                && lastAt >= 0 && now >= lastAt && now - lastAt <= maxAgeMs;
    }

    Snapshot snapshot(long now) {
        return new Snapshot(last, origin, age(lastAt, now), contact,
                contactOrigin, age(contactAt, now));
    }

    private static Age age(long at, long now) {
        if (at < 0) return Age.NOT_OBSERVED;
        if (now < at) return Age.CLOCK_UNAVAILABLE;
        long elapsed = now - at;
        if (elapsed <= 250) return Age.WITHIN_250_MS;
        if (elapsed <= 1000) return Age.WITHIN_1_S;
        if (elapsed <= 3000) return Age.WITHIN_3_S;
        return Age.OLDER;
    }

    void clear() {
        last = contact = Kind.NONE;
        origin = contactOrigin = Origin.NONE;
        lastAt = contactAt = -1;
        touchDown = buttonDown = false;
    }
}
