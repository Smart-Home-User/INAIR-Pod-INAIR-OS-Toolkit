package app.inairos.toolkit;

import java.util.function.BiConsumer;
import java.util.function.LongSupplier;

/** One initiating contact owns a Pod Settings action through its final release. */
final class PodSettingsPress {
    private final LongSupplier clock;
    private boolean owned, cancelled;
    private boolean captureOpen;

    boolean captureOpen() { return captureOpen; }
    void leaveSetup() { captureOpen = false; cancel(); }

    /** After the hub's Screenshot & camera styles card moved to the Widget setup child page. */
    void openCapture() { captureOpen = true; cancel(); }
    private int page, action, preview = -1;
    private int sentPercent = -1;
    private long sentAt;
    private float startX, startY;
    /** How long a released value stays drawn while the confirmed brightness catches up. */
    static final long HOLD_RELEASED_MS = 1500L;
    private int heldPercent = -1;
    private long heldAt;

    PodSettingsPress() { this(() -> System.nanoTime()/1_000_000L); }
    PodSettingsPress(LongSupplier clock) { this.clock=clock; }

    int highlighted() { return owned && !cancelled ? action : 0; }
    int previewPercent() { return owned && !cancelled ? preview : -1; }
    /**
     * The brightness to draw. The live preview while dragging; after a release, the released
     * value until the confirmed one is within a percent of it or HOLD_RELEASED_MS passes, so the
     * thumb does not jump back to the old value first. -1 means draw the confirmed value.
     */
    int displayPercent(int confirmed) {
        int live = previewPercent();
        if (live >= 0) return live;
        if (heldPercent < 0) return -1;
        if (Math.abs(confirmed - heldPercent) <= 1 || clock.getAsLong() - heldAt >= HOLD_RELEASED_MS) {
            heldPercent = -1;
            return -1;
        }
        return heldPercent;
    }
    void cancel() { reset(); heldPercent = -1; }
    private void reset() { owned = false; cancelled = false; action = 0; preview = -1; sentPercent = -1; }

    void updateAvailability(boolean brightnessEnabled, boolean resetEnabled) {
        if (owned && (brightnessAction(action) && !brightnessEnabled
                || action == PodSettingsLayout.RESET_BRIGHTNESS && !resetEnabled
                || action == PodSettingsLayout.LOW_POWER_STANDBY && !standbyEnabled)) cancelled = true;
    }

    /** Whether the Low Power Standby row can be changed (it's grey and ignores taps otherwise). */
    private boolean standbyEnabled = true;

    boolean event(int event, int currentPage, float x, float y, boolean brightnessEnabled,
            boolean resetEnabled, boolean standbyEnabled, BiConsumer<Integer,Integer> result) {
        this.standbyEnabled = standbyEnabled;
        return event(event, currentPage, x, y, brightnessEnabled, resetEnabled, result);
    }

    boolean event(int event, int currentPage, float x, float y, boolean brightnessEnabled,
            boolean resetEnabled,
            BiConsumer<Integer,Integer> result) {
        if (event == 0) {
            cancel();
            int hit = hit(currentPage, x, y);
            if (hit == 0) return false;
            owned = true;
            page = currentPage;
            action = hit;
            startX = x;
            startY = y;
            updateAvailability(brightnessEnabled, resetEnabled);
            if (!cancelled && action == PodSettingsLayout.BRIGHTNESS) {
                preview = PodSettingsLayout.percentAt(x);
                sendBrightness(result, true);
            }
            return true;
        }
        if (!owned) return false;
        if (event == 3 || event == 5 || event == 6 || page != currentPage
                || !Float.isFinite(x) || !Float.isFinite(y)) cancelled = true;
        updateAvailability(brightnessEnabled, resetEnabled);
        if (action == PodSettingsLayout.BRIGHTNESS) {
            // Follow only while the finger stays on the slider; off it the thumb holds, back on resumes.
            if (!cancelled && PodSettingsLayout.onSlider(y)) preview = PodSettingsLayout.percentAt(x);
            if (!cancelled && event == 2) sendBrightness(result, false);
        } else if (Math.hypot(x - startX, y - startY) > 12f || hit(page, x, y) != action) {
            cancelled = true;
        }
        if (event == 1) {
            if (action == PodSettingsLayout.BRIGHTNESS) {
                if (!cancelled) {
                    sendBrightness(result, true);
                    heldPercent = preview; heldAt = clock.getAsLong();
                }
                reset();
                return true;
            }
            int accepted = cancelled ? 0 : action;
            int value = action == PodSettingsLayout.BRIGHTNESS ? preview : 0;
            reset();
            if (accepted != 0 && result != null) result.accept(accepted, value);
        }
        return true;
    }

    private static boolean brightnessAction(int action) {
        return action == PodSettingsLayout.BRIGHTNESS || action == PodSettingsLayout.RESET_BRIGHTNESS;
    }

    private void sendBrightness(BiConsumer<Integer,Integer> result, boolean finish) {
        if (result == null || preview < 0 || !finish && preview == sentPercent) return;
        long now=clock.getAsLong();
        if (!finish && sentPercent>=0 && now-sentAt<PodBrightnessPolicy.LIVE_INTERVAL_MS) return;
        sentPercent=preview;sentAt=now;
        result.accept(PodSettingsLayout.BRIGHTNESS,preview);
    }

    private int hit(int page, float x, float y) {
        if (!Float.isFinite(x) || !Float.isFinite(y)) return 0;
        if (page == WidgetPages.POD_SETTINGS) return PodSettingsLayout.actionAt(x, y);
        // Widget setup page: its back chevron, then its rows and choices.
        if (page == WidgetPages.WIDGET_SETUP)
            return PodSettingsLayout.backAt(x, y) ? PodSettingsLayout.BACK : captureOpen
                    ? PodWidgetSetupLayout.captureActionAt(x, y) : PodWidgetSetupLayout.actionAt(x, y);
        if (page != WidgetPages.DEBUGGING && page != WidgetPages.CONTROLS) return 0;
        return PodSettingsLayout.backAt(x,y) ? PodSettingsLayout.BACK : 0;
    }
}
