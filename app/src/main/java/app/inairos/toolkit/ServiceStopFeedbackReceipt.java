package app.inairos.toolkit;

/** Only an explicit physical Stop creates this short-lived visual receipt. Cleanup cannot extend it. */
final class ServiceStopFeedbackReceipt {
    static final long DURATION_MS=3500L;
    private long until;
    synchronized void requested(long now){until=now+DURATION_MS;}
    synchronized void clear(){until=0;}
    synchronized long remaining(long now,boolean enabled,boolean running,boolean unavailable){
        if(enabled||running||unavailable||now<0||until-now<350||until-now>DURATION_MS)return 0;
        return until-now;
    }
}
