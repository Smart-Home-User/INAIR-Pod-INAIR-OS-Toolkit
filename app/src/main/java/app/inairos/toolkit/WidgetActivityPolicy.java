package app.inairos.toolkit;

/** Event-only throttling. No timer, wake command, screen-timeout setting or synthetic input. */
final class WidgetActivityPolicy {
    static final long MIN_INTERVAL_MS=250L;
    private long lastAttempt=-1;
    static boolean helperUid(int uid){return uid==0||uid==2000;}
    static boolean eligible(boolean visible,boolean preview,boolean running,boolean callback,boolean destroying){
        return visible&&!preview&&running&&callback&&!destroying;
    }
    boolean allow(long now){return now>=0&&(lastAttempt<0||now>=lastAttempt&&now-lastAttempt>=MIN_INTERVAL_MS);}
    void attempted(long now){lastAttempt=now;}
}
