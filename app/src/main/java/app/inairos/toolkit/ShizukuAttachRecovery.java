package app.inairos.toolkit;

/**
 * Foreground-only Manager openings for an explicit helper reconnect, not server START. Shizuku's own server can
 * close its app again while handing it its connection ("the manager did not take the binder: retrying, which force
 * stops it first"); Toolkit is then in front again, so the Manager is opened again, at most {@link #MAX_OPENS} times.
 */
final class ShizukuAttachRecovery {
    static final long OPEN_AFTER_MS=3_000L, REOPEN_AFTER_MS=2_500L, DEADLINE_MS=45_000L;
    static final int MAX_OPENS=3;
    enum Action { DONE, WAIT, OPEN, RETURN }
    private long began=-1, lastOpen=-1;
    private int opens;
    void begin(long now) { began=now; lastOpen=-1; opens=0; }
    void cancel() { began=-1; lastOpen=-1; opens=0; }
    /** How many times this reconnect has opened the Manager. */
    int opens() { return opens; }
    Action next(long now,boolean selected,boolean running,boolean authorized,
            boolean connected,boolean providerWaiting,boolean foreground,boolean busy) {
        if(began<0)return Action.DONE;
        if(now<began||now-began>=DEADLINE_MS||!selected||!running||!authorized||busy) {
            cancel();return Action.DONE;
        }
        if(connected) { boolean returning=opens>0;cancel();return returning?Action.RETURN:Action.DONE; }
        if(opens==0&&!foreground) {cancel();return Action.DONE;}
        if(!providerWaiting)return Action.WAIT;
        if(opens==0&&now-began>=OPEN_AFTER_MS) { opens=1;lastOpen=now;return Action.OPEN; }
        // Back in front with the Manager still unreachable: Shizuku's server closed its app during the handoff.
        if(opens>0&&opens<MAX_OPENS&&foreground&&now-lastOpen>=REOPEN_AFTER_MS) {
            opens++;lastOpen=now;return Action.OPEN;
        }
        return Action.WAIT;
    }
}
