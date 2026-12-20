package app.inairos.toolkit;

/**
 * Window Controls opened from a custom gesture mode pauses that mode. When the popup closes with INAIR Home in
 * front and no app windows open, the Pod stays in Native Air Mouse instead of bringing the paused mode back,
 * like closing the last app window to INAIR Home. With an app window open the paused mode comes back.
 */
final class PopupHomeNative {
    private PopupHomeNative() { }

    /**
     * @param launcherShowing INAIR's Home display is on
     * @param appWindows visible app windows, or -1 when the list couldn't be read (the paused mode comes back)
     */
    static boolean stayNative(boolean launcherShowing, int appWindows) {
        return launcherShowing && appWindows == 0;
    }
}
