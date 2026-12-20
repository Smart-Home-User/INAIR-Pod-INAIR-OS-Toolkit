package app.inairos.toolkit;

/** Presentation-only monotonic timer, shared across recreated bitmap renderers. */
final class LevelPlacementReminder {
    static final long DURATION_MS=4000L;
    static final String MESSAGE="Use the side opposite the Volume buttons.";
    private boolean wasUpright;
    private long enteredAt=-1L;

    boolean visible(boolean shown,int geometry,boolean fresh,long now) {
        if(!shown||now<0){reset();return false;}
        // A temporary missing sample hides the reminder but does not rearm it.
        if(!fresh)return false;
        if(!LevelReadoutOrientation.upright(geometry)){reset();return false;}
        if(!wasUpright){wasUpright=true;enteredAt=now;}
        return now>=enteredAt&&now-enteredAt<DURATION_MS;
    }
    void reset(){wasUpright=false;enteredAt=-1L;}
}
