package app.inairos.toolkit;

import java.util.List;

/** Pure selection policy. Discovery/authentication and commands remain with their owners. */
final class MediaAutoPolicy {
    static final long CONFIRM_MS = 2000, MAX_AGE_MS = 6000;
    enum Presence { ABSENT, PRESENT, UNKNOWN }
    static final class Observation {
        final String key, identity;
        final long sequence, observedAt;
        final boolean playing;
        Observation(String key, String identity, long sequence, long observedAt, boolean playing) {
            this.key = key; this.identity = identity; this.sequence = sequence;
            this.observedAt = observedAt; this.playing = playing;
        }
    }
    private String pendingKey = "", pendingIdentity = "";
    private long firstAt, lastAt, lastSequence;

    void reset() { pendingKey = ""; pendingIdentity = ""; firstAt = lastAt = lastSequence = 0; }
    void invalidate(String key) { if (key != null && key.equals(pendingKey)) reset(); }
    private static boolean eligible(Observation value, long now) {
        return value != null && value.playing && value.key != null && !value.key.isEmpty()
                && value.identity != null && !value.identity.isEmpty() && value.sequence > 0
                && value.observedAt >= 0 && value.observedAt <= now
                && now - value.observedAt <= MAX_AGE_MS;
    }
    String choose(boolean enabled, boolean visible, boolean pickerOpen, Presence current,
                  List<Observation> candidates, long now) {
        if (!enabled || !visible || pickerOpen || current != Presence.ABSENT || candidates == null) {
            reset(); return "";
        }
        Observation chosen = null, pending = null;
        for (Observation value : candidates) {
            if (!eligible(value, now)) continue;
            if (value.key.equals(pendingKey) && value.identity.equals(pendingIdentity)) pending = value;
            if (chosen == null || value.key.compareTo(chosen.key) < 0) chosen = value;
        }
        // Once confirmation starts, another player does not repeatedly displace the candidate.
        if (pending != null) chosen = pending;
        if (chosen == null) { reset(); return ""; }
        if (!chosen.key.equals(pendingKey) || !chosen.identity.equals(pendingIdentity)
                || chosen.sequence < lastSequence || chosen.observedAt < lastAt
                || now-lastAt>MAX_AGE_MS) {
            pendingKey = chosen.key; pendingIdentity = chosen.identity;
            firstAt = now; lastAt = chosen.observedAt; lastSequence = chosen.sequence;
            return "";
        }
        if (chosen.sequence == lastSequence) return ""; // A timer/cache reread is not fresh evidence.
        lastSequence = chosen.sequence; lastAt = chosen.observedAt;
        if (chosen.observedAt - firstAt < CONFIRM_MS) return "";
        String result = chosen.key; reset(); return result;
    }
}
