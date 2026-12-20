package app.inairos.toolkit;

/**
 * Home is also the Pod's wake key. Used only with no usable external display (the Pod's own screen is the output):
 * the press that wakes the Pod only wakes it. It doesn't count as Home on the widgets (closing them there would also
 * cancel their reopening on wake).
 */
final class HomeWakePolicy {
    private HomeWakePolicy() {}

    /**
     * @param screenOn      whether the Pod's screen is on and interactive now (at the release)
     * @param asleepAtPress whether it was off when this Home press went down
     */
    static boolean wakePress(boolean screenOn, boolean asleepAtPress) {
        // Toolkit forwards Home on its release, so the wake follows: the screen is off at both. A press that began
        // with the screen on (a second Home right after waking, Home after Power woke the Pod) isn't a wake press.
        return !screenOn || asleepAtPress;
    }
}
