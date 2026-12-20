package app.inairos.toolkit;

/** Read-only evidence rules: a failed radio query is not evidence that Wi-Fi is Off. */
final class WifiStatusPolicy {
    static final int UNKNOWN=0, DISCONNECTED=1, CONNECTED=2, OFF=3;
    static int link(boolean off,boolean changing,boolean on,boolean networkKnown,boolean connected){
        if(off)return OFF;
        if(changing)return UNKNOWN;
        if(networkKnown&&connected)return CONNECTED;
        return on&&networkKnown?DISCONNECTED:UNKNOWN;
    }
}
