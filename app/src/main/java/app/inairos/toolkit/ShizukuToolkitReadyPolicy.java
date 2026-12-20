package app.inairos.toolkit;

/** Confirms Toolkit readiness separately from server startup; no side effects. */
final class ShizukuToolkitReadyPolicy {
    enum Decision { WAIT, READY, SERVER_CHANGED, MODE_CHANGED, TIMED_OUT }
    private final Object server;private final long began;
    ShizukuToolkitReadyPolicy(Object server,long now){if(server==null||now<0)throw new IllegalArgumentException();this.server=server;began=now;}
    Decision next(long now,Object current,boolean selected,boolean helperReady){
        if(!selected)return Decision.MODE_CHANGED;
        if(current!=server)return Decision.SERVER_CHANGED;
        if(now<began||now-began>=ShizukuHelperPolicy.ATTEMPT_TIMEOUT_MS)return Decision.TIMED_OUT;
        return helperReady?Decision.READY:Decision.WAIT;
    }
}
