package app.inairos.toolkit;

/** One explicit Pair & switch submission. No code, notification text or durable switch intent. */
final class PairSwitch {
    enum Step { WAIT, REQUEST, ATTACH, CANCEL }
    final int generation, uid, request;
    final long deadline;
    boolean result, requested, attaching;
    int attempts;
    PairSwitch(int generation, int uid, int request, long now) {
        this.generation = generation;
        this.uid = uid;
        this.request = request;
        deadline = now + 60_000L;
    }
    boolean current(long now, int period, boolean root, boolean available) {
        return now < deadline && generation == period && root && available;
    }
    Step next(boolean current, boolean live, boolean permission, boolean foreground) {
        if (!current) return Step.CANCEL;
        if (!result) return Step.WAIT;
        if (!live) return attaching || requested ? Step.CANCEL : Step.WAIT;
        if (!permission) {
            if (attaching) return Step.CANCEL;
            if (requested || !foreground) return Step.WAIT;
            requested = true;
            return Step.REQUEST;
        }
        if (attaching) return Step.WAIT;
        if (attempts >= 2) return Step.CANCEL;
        attaching = true;
        attempts++;
        return Step.ATTACH;
    }
    boolean canCommit(boolean current, boolean sameServer, boolean granted, boolean helperReady) {
        return result && attaching && current && sameServer && granted && helperReady;
    }
}
