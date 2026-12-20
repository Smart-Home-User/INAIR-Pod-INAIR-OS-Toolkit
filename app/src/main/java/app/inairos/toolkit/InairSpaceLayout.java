package app.inairos.toolkit;

/**
 * INAIR Space's PC-stream window has its own two layouts, Widescreen (its single screen) and Ultrawide, chosen in
 * its own in-stream menu (INAIR rejects Portrait and Landscape for it). A saved app rule asks for
 * one of them once when a stream starts; nothing here touches Android or INAIR.
 */
final class InairSpaceLayout {
    static final String PACKAGE = "com.duoping.light";
    /** DisplayModePanel.LAYOUT_WIDE / LAYOUT_ULTRAWIDE. */
    static final int SINGLE = 2, ULTRAWIDE = 3;
    static final String SINGLE_ROW_ID = PACKAGE + ":id/single_screen_linear_layout";
    static final String ULTRAWIDE_ROW_ID = PACKAGE + ":id/ultrawide_screen_linear_layout";
    /** After the stream window appears INAIR Space connects to the PC (about 2.5 s here); its
     *  menu is only useful once the stream runs. */
    static final long SETTLE_MS = 4_000L;
    /** A menu that didn't show (still connecting) is tried again, a few times. */
    static final long RETRY_MS = 2_500L;
    static final int MAX_ATTEMPTS = 3;
    /** Never start a request this long after the stream appeared. */
    static final long GIVE_UP_MS = 25_000L;

    static boolean isSpace(String packageName) { return PACKAGE.equals(packageName); }

    /** The stream layout a rule asks for (the app rule, or the Toolkit default when it has none),
     *  or -1: INAIR default, Portrait and Landscape leave INAIR Space alone. */
    static int desired(Integer appRule, int defaultLayout) {
        int rule = appRule == null ? defaultLayout : appRule;
        return rule == SINGLE || rule == ULTRAWIDE ? rule : -1;
    }

    /** One automatic request per stream session; the user's own changes afterwards are kept. */
    static final class Session {
        static final int APPLIED = 0, MISSED = 1, STOPPED = 2;
        private int task = -1, display = -1;
        private long seenAt, nextAt;
        private int attempts, session;
        private boolean done, pending;

        /**
         * Returns -1 when there is nothing to do, 0 to request now, or how long to wait.
         * {@code streaming} is false whenever INAIR Space's stream window isn't open, which
         * ends the session: the next stream window starts a new one.
         */
        long step(boolean streaming, int task, int display, int layout, int desired, long now) {
            if (!streaming) { reset(); return -1; }
            if (seenAt == 0 || task != this.task || display != this.display) {
                reset();
                this.task = task;
                this.display = display;
                seenAt = now;
                nextAt = now + SETTLE_MS;
            }
            if (done || pending) return -1;
            if (desired < 0 || layout == desired || attempts >= MAX_ATTEMPTS
                    || now - seenAt > GIVE_UP_MS) {
                done = true;
                return -1;
            }
            return now < nextAt ? nextAt - now : 0;
        }

        /** The request is starting (off the main thread); pass the token to {@link #finished}. */
        int started() { pending = true; attempts++; return session; }

        /** {@link #APPLIED}: the row was pressed; MISSED: its menu didn't show, try again later;
         *  STOPPED: conditions changed, don't try again this session. A result from an earlier
         *  session is ignored. */
        void finished(int token, int outcome, long now) {
            if (token != session) return;
            pending = false;
            if (outcome == MISSED && attempts < MAX_ATTEMPTS) nextAt = now + RETRY_MS;
            else done = true;
        }

        private void reset() {
            session++;
            task = display = -1;
            seenAt = nextAt = 0;
            attempts = 0;
            done = pending = false;
        }
    }

    private InairSpaceLayout() { }
}
