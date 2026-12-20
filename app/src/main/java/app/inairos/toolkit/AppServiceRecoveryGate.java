package app.inairos.toolkit;

/** Proven host/output loss can use existing recovery; a live owner keeps heartbeat timing. */
final class AppServiceRecoveryGate {
    static boolean waitingForHeartbeat(boolean callbackLost,boolean callbackAlive,long silence,long timeout){
        return (!callbackLost||callbackAlive)&&silence<timeout;
    }
    static boolean retryFrozen(int attempt, String result) {
        return attempt == 1 && result != null
                && result.contains("Package app.inairos.toolkit is currently frozen");
    }
    private AppServiceRecoveryGate(){}
}
