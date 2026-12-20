package app.inairos.toolkit;

/** Message selection and flood protection for explicit unavailable-control requests. */
final class StartupFeedbackPolicy {
    enum Backend { NONE, SHIZUKU, ROOT }
    static String message(Backend backend,boolean helperConnected,boolean startupGrace,
            boolean shizukuRunning,boolean shizukuAuthorized) {
        if(helperConnected)return "Controls are still starting. Try again shortly.";
        if(backend==Backend.ROOT)
            return "Root isn't connected. Open Manage root access in Toolkit to reconnect.";
        if(backend==Backend.NONE)
            return "Choose Shizuku or Root in Toolkit to enable these controls.";
        if(startupGrace)return "Waiting for Shizuku. Try again shortly.";
        if(shizukuRunning&&!shizukuAuthorized)
            return "Shizuku needs authorization. Open Manage Shizuku in Toolkit.";
        if(shizukuRunning)
            return "Shizuku is running. Reconnect it in Manage Shizuku in Toolkit.";
        return "Shizuku isn't connected. " + ShizukuApp.open() + " and reconnect Toolkit.";
    }

    static final class Throttle {
        private static final long MIN_INTERVAL_MS=1_000L, REPEAT_INTERVAL_MS=4_000L;
        private long lastAt=-1;
        private String lastMessage;
        boolean allow(String message,long now) {
            if(message==null||message.isEmpty()||now<0)return false;
            if(lastAt>=0&&now>=lastAt) {
                long elapsed=now-lastAt;
                if(elapsed<MIN_INTERVAL_MS
                        ||message.equals(lastMessage)&&elapsed<REPEAT_INTERVAL_MS)return false;
            }
            lastAt=now; lastMessage=message;
            return true;
        }
    }
}
