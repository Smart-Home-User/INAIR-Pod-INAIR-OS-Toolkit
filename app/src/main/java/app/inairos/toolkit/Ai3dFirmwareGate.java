package app.inairos.toolkit;

/** Cache definite results only; a failed read is not evidence of different firmware. */
final class Ai3dFirmwareGate {
    static final int MATCH=1, MISMATCH=0, UNAVAILABLE=-1;
    interface Reader { int read(); }
    private Integer known;
    private long retryAt;
    int check(long now, Reader reader) {
        if (known!=null) return known;
        if (now<retryAt) return UNAVAILABLE;
        int result=reader.read();
        if(result==MATCH || result==MISMATCH) known=result;
        else retryAt=now+5000L;
        return result;
    }
}
