package app.inairos.toolkit;

/** Launch-only state: an accepted request or manual change is terminal. */
final class LaunchLayoutState {
    final long deadline;
    int initialLayout = -1;
    int attempts;
    boolean pending;
    volatile boolean finished;
    /** The app's own rule result for this window has been recorded (once per window). */
    boolean resultRecorded;
    LaunchLayoutState(long now) { deadline = now + 6000L; }
    boolean ready(int layout, long now) {
        if (initialLayout < 0) initialLayout = layout;
        if (now >= deadline || layout != initialLayout || attempts >= 3) finished = true;
        return !finished && !pending;
    }
}
