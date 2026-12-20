package app.inairos.toolkit;

/** Only a fresh app-observed connection edge can authorize a transient handoff. */
final class WidgetDisconnectPolicy {
    static final long WINDOW_MS=4000,SETTLE_MS=750;
    // The display listener already waits 300 ms. Glasses can disappear for 1.8 s
    // during 2D / SBS changes. Only removal of a positively identified monitor skips this guard.
    static final long DROP_MS=2500;
    static boolean fastRemoval(int knownId, int removedId, boolean gone, boolean onlyOutput, boolean modeSafe) {
        return knownId > 0 && knownId == removedId && gone && onlyOutput && modeSafe;
    }
    static long delay(boolean monitorRemoved) { return monitorRemoved ? 0 : DROP_MS; }

    static boolean dropLasted(long disconnectedAt,long now,boolean connected){
        return !connected&&disconnectedAt>=0&&now>=disconnectedAt&&now-disconnectedAt>=DROP_MS;
    }
    /** The original drop owns one handoff. A late helper can use only the time still left. */
    static long relayDeadline(long dropped, long now, boolean connected) {
        return relayDeadline(dropped, now, connected, false);
    }
    static long relayDeadline(long dropped, long now, boolean connected, boolean monitorRemoved) {
        if (connected || dropped < 0 || now < dropped || now - dropped < delay(monitorRemoved)) return 0;
        long until = dropped + delay(monitorRemoved) + WINDOW_MS;
        return until - now > SETTLE_MS ? until : 0;
    }
    static boolean fresh(long observed,long now){return observed>=0&&now>=observed&&now-observed<WINDOW_MS;}
    static boolean deadline(long observed,long until,long now){return fresh(observed,now)&&until>now&&until>observed&&until-observed<=WINDOW_MS;}
}
