package app.inairos.toolkit;

/**
 * A tap on the Cancel place of the Pod's Android Widget or Wallpaper page, judged by the setup request the page showed
 * when the finger went down ({@code shown}; 0 when it showed no wait) against the one waiting now ({@code waiting};
 * 0 when none waits for a display). Cancel only ever ends the request it was drawn for; the page's own note (no wait
 * shown) starts setup as a tap anywhere on that page does.
 */
final class SetupCancelPolicy {
    static final int IGNORE = 0, START = 1, CANCEL = 2;

    private SetupCancelPolicy() { }

    static int decide(long shown, long waiting) {
        if (shown == 0L) return waiting == 0L ? START : IGNORE;  // A wait began after that picture: its Cancel wasn't shown
        return shown == waiting ? CANCEL : IGNORE;  // A request that ended or was replaced: nothing to cancel or start
    }
}
