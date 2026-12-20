package app.inairos.toolkit;

import android.os.Handler;
import android.view.MotionEvent;
import java.util.function.BooleanSupplier;

/** Per-lease input fence shared by the card and its source shield. */
final class NativePopupOutsideInput {
    private final PopupOutsidePress press = new PopupOutsidePress();
    private final Handler main;
    private final NativePopupSurface.Content content;
    private final BooleanSupplier owned, allowed;
    private final float slop;
    private boolean queued, closed;
    private final Runnable request;

    NativePopupOutsideInput(Handler main, NativePopupSurface.Content content,
            BooleanSupplier owned, BooleanSupplier allowed, float slop) {
        this.main = main; this.content = content; this.owned = owned;
        this.allowed = allowed; this.slop = Math.max(1, slop);
        request = () -> {
            queued = false;
            if (!closed && this.owned.getAsBoolean() && this.allowed.getAsBoolean()) {
                android.util.Log.i("INAIRNativePopup", "Popup outside click consumed; dismissal requested");
                this.content.outsideClick();
            }
        };
    }

    boolean pointer(MotionEvent event, boolean outside, int origin) {
        if (closed || !owned.getAsBoolean()) return true;
        int masked = event.getActionMasked();
        PopupOutsidePress.Action action = switch (masked) {
            case MotionEvent.ACTION_DOWN -> PopupOutsidePress.Action.PRESS;
            case MotionEvent.ACTION_UP -> PopupOutsidePress.Action.RELEASE;
            case MotionEvent.ACTION_BUTTON_PRESS -> event.getActionButton() == MotionEvent.BUTTON_PRIMARY
                    ? PopupOutsidePress.Action.PRESS : PopupOutsidePress.Action.OTHER;
            case MotionEvent.ACTION_BUTTON_RELEASE -> event.getActionButton() == MotionEvent.BUTTON_PRIMARY
                    ? PopupOutsidePress.Action.RELEASE : PopupOutsidePress.Action.OTHER;
            case MotionEvent.ACTION_MOVE -> PopupOutsidePress.Action.MOVE;
            case MotionEvent.ACTION_HOVER_ENTER, MotionEvent.ACTION_HOVER_MOVE,
                    MotionEvent.ACTION_HOVER_EXIT -> PopupOutsidePress.Action.HOVER;
            case MotionEvent.ACTION_CANCEL -> PopupOutsidePress.Action.CANCEL;
            default -> PopupOutsidePress.Action.OTHER;
        };
        var result = press.event(action, outside, origin, event.getX(), event.getY(),
                event.getPointerCount(), slop, event.getEventTime());
        if (result.consume()) content.cancelContact();
        if (result.dismiss() && !queued) {
            queued = true;
            // Finish consuming UP before removing a shield; never replay the first click.
            main.post(request);
        }
        return result.consume();
    }

    void cancel() { press.cancel(); }
    void resetForTransfer() { queued = false; press.cancel(); main.removeCallbacks(request); }
    void close() { closed = true; queued = false; press.cancel(); main.removeCallbacks(request); }
}
