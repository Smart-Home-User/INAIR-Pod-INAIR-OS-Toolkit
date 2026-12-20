package app.inairos.toolkit;

/** A single visible-deck loss can request recovery; never a boot/Stop retry loop. */
final class PodAccessRecoveryPolicy {
    private boolean pending;
    private long lostAt=-1;
    boolean lost(boolean deckVisible,boolean external,boolean requested,long now){
        if(pending||!deckVisible||external||!requested||now<0)return false;
        pending=true;lostAt=now;return true;
    }
    boolean shouldOpen(boolean connected,boolean external,boolean requested,boolean awakeUnlocked,long now){
        boolean result=pending&&lostAt>=0&&now>=lostAt+1000&&now<=lostAt+5000&&!connected&&!external&&requested&&awakeUnlocked;
        pending=false;lostAt=-1;return result;
    }
    void cancel(){pending=false;lostAt=-1;}
}
