package app.inairos.toolkit;

/**
 * While a voice question is on screen, the Pod's Volume buttons answer it: Volume + is Yes, Volume − is No. Only a
 * plain press counts: no finger on the Pod (with one, the button keeps its usual meaning, so center touch + Volume
 * mappings and the Stop-service hold still work), pressed after the question appeared (not one already held), one
 * button alone, released within a second. Anything else answers nothing. Pure, unit tested.
 */
final class VoiceQuestionKeys {
    /** A press that starts this soon after the question appeared answers nothing (it may be meant for the volume). */
    static final long SETTLE_MS = 300L;
    /** A press held longer answers nothing (someone holding Volume to change it). */
    static final long MAX_PRESS_MS = 1_000L;

    private VoiceQuestionKeys() { }

    /** A Volume press may be taken for the question (else it keeps its usual meaning). */
    static boolean takes(boolean wanted, boolean owned, int fingers, boolean centerChord, boolean otherHeldBefore) {
        return wanted && owned && fingers == 0 && !centerChord && !otherHeldBefore;
    }

    /** The released press answers the question. Times are one clock (uptime). */
    static boolean answers(boolean wanted, long shownAt, long downAt, long upAt, boolean bothPressed) {
        return wanted && !bothPressed && downAt - shownAt >= SETTLE_MS && upAt >= downAt
                && upAt - downAt <= MAX_PRESS_MS;
    }
}
