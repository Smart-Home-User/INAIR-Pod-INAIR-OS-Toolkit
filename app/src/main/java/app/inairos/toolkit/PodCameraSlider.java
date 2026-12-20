package app.inairos.toolkit;

import java.util.function.IntConsumer;
import java.util.function.LongSupplier;

/**
 * The USB Camera picture bar follows a finger the way the Pod brightness slider does. A
 * finger that lands on the bar owns the contact through its release: the value goes to where it
 * touched, follows while the finger stays near the bar (further away it holds, back on it resumes),
 * live values go out at most every {@link PodBrightnessPolicy#LIVE_INTERVAL_MS}, and the value at
 * release always goes out. A second finger, a cancelled touch or the panel closing ends it without
 * sending more. Events are MotionEvent action codes (0 down, 1 up, 2 move, 3 cancel, 5/6 pointer).
 */
final class PodCameraSlider {
    private final LongSupplier clock;
    private boolean owned, cancelled;
    private int preview = -1, sent = -1;
    private long sentAt;

    PodCameraSlider() { this(() -> System.nanoTime() / 1_000_000L); }
    PodCameraSlider(LongSupplier clock) { this.clock = clock; }

    /** A finger holds the bar and still moves it. */
    boolean active() { return owned && !cancelled; }
    /** The value the finger points at, 0..1000, or -1 when the bar isn't held. */
    int preview() { return active() ? preview : -1; }

    void cancel() { owned = false; cancelled = false; preview = -1; sent = -1; }

    /**
     * Handles one event of the current contact; true when the contact belongs to the bar (the
     * caller then keeps it from the page's taps and swipes). {@code send} gets 0..1000.
     */
    boolean event(int event, int[] shape, float x, float y, IntConsumer send) {
        if (event == 0) {
            cancel();
            if (!PodCameraWidget.onBar(shape, x, y)) return false;
            owned = true;
            preview = PodCameraWidget.barPermille(x);
            send(send, true);
            return true;
        }
        if (!owned) return false;
        if (event == 3 || event == 5 || event == 6 || !PodCameraWidget.picture(shape)
                || !Float.isFinite(x) || !Float.isFinite(y)) cancelled = true;
        if (!cancelled && PodCameraWidget.nearBar(y)) preview = PodCameraWidget.barPermille(x);
        if (!cancelled && event == 2) send(send, false);
        if (event == 1) {
            if (!cancelled) send(send, true);
            cancel();
        }
        return true;
    }

    private void send(IntConsumer send, boolean finish) {
        if (send == null || preview < 0 || !finish && preview == sent) return;
        long now = clock.getAsLong();
        if (!finish && sent >= 0 && now - sentAt < PodBrightnessPolicy.LIVE_INTERVAL_MS) return;
        sent = preview;
        sentAt = now;
        send.accept(preview);
    }
}
