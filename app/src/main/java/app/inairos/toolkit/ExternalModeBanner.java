package app.inairos.toolkit;

import android.content.Context;
import android.hardware.display.DisplayManager;
import android.os.Handler;
import android.os.Looper;
import android.view.Display;

final class ExternalModeBanner {
    private static final long UPDATE_COALESCE_MS = 45L;

    private final Context context;
    private final PrivilegeBridge privilege;
    private final Handler main = new Handler(Looper.getMainLooper());
    private String pendingTitle;
    private String pendingHint;
    private int pendingAccent;
    private int pendingDisplayId;
    private long pendingDurationOverrideMs = -1L;
    private int requestGeneration;
    private final Runnable renderAction = this::renderPending;

    ExternalModeBanner(Context context) {
        this.context = context.getApplicationContext();
        privilege = PrivilegeBridge.get(this.context);
    }

    void showMode(String mode, String hint, int preferredDisplayId) {
        show("CUSTOM GESTURES ON · " + mode, hint, modeColor(mode), preferredDisplayId);
    }

    void showNative(int preferredDisplayId) {
        show("CUSTOM GESTURES OFF · NATIVE AIR MOUSE",
                "If air movement doesn’t respond, tap the Pod screen once.\nHold center + tap Volume Up/Down to activate gestures",
                PodUi.WARNING, preferredDisplayId);
    }

    void showNativeProtected(String message, int preferredDisplayId) {
        show("CUSTOM GESTURES OFF · NATIVE CONTROLS",
                message, PodUi.WARNING, preferredDisplayId);
    }

    void showActivated(String mode, String hint, int preferredDisplayId) {
        show("CUSTOM GESTURES ON · " + mode,
                hint + " · Center + hold Volume 2s stops service",
                modeColor(mode), preferredDisplayId);
    }

    void showUnavailable(String message, int preferredDisplayId) {
        show("GESTURES UNAVAILABLE", message, PodUi.ERROR, preferredDisplayId);
    }

    void showDisplayModeHelp(int preferredDisplayId, boolean dpadEnabled) {
        show(dpadEnabled
                        ? "WINDOW CONTROLS · POD TOUCHSCREEN IS A D-PAD"
                        : "WINDOW CONTROLS · NATIVE AIR MOUSE",
                dpadEnabled
                        ? "Swipe to move · double-tap center for OK"
                        : "Move the cursor and click the popup normally",
                PodUi.ACTIVE, preferredDisplayId);
    }

    void showDisplayModeResult(String title, String detail, int preferredDisplayId) {
        show(title == null || title.isBlank() ? "DISPLAY SETTINGS APPLIED" : title,
                detail == null ? "" : detail,
                "WINDOW CONTROLS UNAVAILABLE".equals(title)
                        || "3DoF not confirmed".equals(title) ? PodUi.WARNING
                        : "3DoF requested".equals(title) ? PodUi.ACTIVE : PodUi.SUCCESS,
                preferredDisplayId);
    }

    void showDpadSelectArmed(int preferredDisplayId) {
        showTransient("D-PAD · OK ARMED", "Tap center again for OK",
                PodUi.WARNING, preferredDisplayId, 900L);
    }

    void showHomeAction(String title, String hint, int preferredDisplayId,
            boolean warning) {
        show(title, hint, warning ? PodUi.WARNING : PodUi.ERROR, preferredDisplayId);
    }

    /** An automation ran (green) or couldn't run (amber); a short popup. */
    void showAutomation(String title, String hint, boolean warning) {
        showTransient(title, hint, warning ? PodUi.WARNING : PodUi.SUCCESS, -1, 3000L);
    }

    void hide() {
        main.post(this::hideOnMain);
    }

    private void hideOnMain() {
        requestGeneration++;
        main.removeCallbacks(renderAction);
        privilege.hideModeChip();
    }

    private void show(String title, String hint, int accent, int preferredDisplayId) {
        main.post(() -> {
            pendingTitle = title;
            pendingHint = hint;
            pendingAccent = accent;
            pendingDisplayId = preferredDisplayId;
            pendingDurationOverrideMs = -1L;
            main.removeCallbacks(renderAction);
            main.postDelayed(renderAction, UPDATE_COALESCE_MS);
        });
    }

    private void showTransient(String title, String hint, int accent,
            int preferredDisplayId, long durationMs) {
        main.post(() -> {
            pendingTitle = title;
            pendingHint = hint;
            pendingAccent = accent;
            pendingDisplayId = preferredDisplayId;
            pendingDurationOverrideMs = durationMs;
            main.removeCallbacks(renderAction);
            main.postDelayed(renderAction, UPDATE_COALESCE_MS);
        });
    }

    private void renderPending() {
        AppPreferences.PopupDuration duration = AppPreferences.getPopupDuration(context);
        if (duration == AppPreferences.PopupDuration.OFF) {
            hideOnMain();
            return;
        }
        final int generation = ++requestGeneration;
        final String title = pendingTitle;
        final String hint = pendingHint;
        final int displayId = pendingDisplayId;
        final long durationMs = pendingDurationOverrideMs > 0L
                ? pendingDurationOverrideMs : duration.milliseconds;
        Display display = targetDisplay(displayId);
        Context renderContext = display == null ? context : context.createDisplayContext(display);
        byte[] image = ModeChipRenderer.render(renderContext, title, hint, pendingAccent);
        privilege.showModeChip(image, durationMs, shown -> {
            if (generation != requestGeneration) return;
            if (!shown) android.util.Log.w("INAIRPopupFeedback",
                    "Centered feedback unavailable; app-window toast fallback disabled");
        });
    }

    private Display targetDisplay(int preferredDisplayId) {
        DisplayManager manager = context.getSystemService(DisplayManager.class);
        Display preferred = manager == null ? null : manager.getDisplay(preferredDisplayId);
        if (preferred != null && preferred.getDisplayId() != Display.DEFAULT_DISPLAY
                && preferred.getDisplayId() != 2 && preferred.getState() == Display.STATE_ON) {
            return preferred;
        }
        Display best = null;
        long bestArea = 0L;
        if (manager != null) {
            for (Display display : manager.getDisplays()) {
                if (display.getDisplayId() == Display.DEFAULT_DISPLAY
                        || display.getDisplayId() == 2
                        || display.getState() != Display.STATE_ON) continue;
                android.graphics.Point size = new android.graphics.Point();
                display.getRealSize(size);
                long area = (long) size.x * size.y;
                if (area > bestArea) {
                    best = display;
                    bestArea = area;
                }
            }
        }
        return best;
    }

    private static int modeColor(String mode) {
        if (mode == null) return PodUi.CYAN;
        return switch (mode) {
            case "SCROLL" -> PodUi.SUCCESS;
            case "MEDIA" -> PodUi.VIOLET;
            case "VOLUME" -> PodUi.WARNING;
            case "SWIPE" -> 0xFFFF8FD1;
            case "READER" -> ControllerFeedbackAssets.READER_ACCENT;
            case "DRAW" -> ControllerFeedbackAssets.DRAW_ACCENT;
            default -> PodUi.CYAN;
        };
    }
}
