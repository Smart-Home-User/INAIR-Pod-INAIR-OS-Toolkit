package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

/**
 * The round microphone in Test a command: grey at rest, blue while listening with a soft ring that grows with the
 * voice. Tap to listen, tap again to stop. Blue outline on hover, press or focus (no box).
 */
@android.annotation.SuppressLint("ViewConstructor")  // made in code, never from XML
final class VoiceTestMic extends View {
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), ring = new Paint(Paint.ANTI_ALIAS_FLAG),
            glyph = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private boolean listening;
    private float level;  // 0..1, smoothed

    VoiceTestMic(Context context) {
        super(context);
        setClickable(true);
        setFocusable(true);
        setDefaultFocusHighlightEnabled(false);
        setContentDescription("Microphone: tap to say a command");
        ring.setStyle(Paint.Style.STROKE);
    }

    void setListening(boolean on) {
        if (listening == on) return;
        listening = on;
        level = 0f;
        setContentDescription(on ? "Listening: tap to stop" : "Microphone: tap to say a command");
        invalidate();
    }

    boolean listening() { return listening; }

    /** The recognizer's sound level (about -2 to 10 dB). */
    void setLevel(float rmsDb) {
        float target = Math.max(0f, Math.min(1f, (rmsDb + 2f) / 12f));
        level = level * 0.6f + target * 0.4f;
        if (listening) invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        float cx = getWidth() / 2f, cy = getHeight() / 2f, unit = PodUi.dp(getContext(), 1);
        float radius = Math.min(cx, cy) - 10f * unit;
        boolean active = isPressed() || isHovered() || isFocused();
        if (listening) {
            // The voice ring, around the button.
            fill.setColor(Color.argb((int) (40 + 60 * level), Color.red(PodUi.ACTIVE), Color.green(PodUi.ACTIVE),
                    Color.blue(PodUi.ACTIVE)));
            canvas.drawCircle(cx, cy, radius + (3f + 7f * level) * unit, fill);
        }
        fill.setColor(listening ? Color.argb(64, Color.red(PodUi.ACTIVE), Color.green(PodUi.ACTIVE), Color.blue(PodUi.ACTIVE))
                : isEnabled() ? PodUi.CONTROL_FILL : PodUi.SURFACE_RAISED);
        canvas.drawCircle(cx, cy, radius, fill);
        ring.setStrokeWidth(2f * unit);
        ring.setColor(active ? PodUi.BLUE : listening ? PodUi.ACTIVE : PodUi.CONTROL_BORDER);
        canvas.drawCircle(cx, cy, radius - unit, ring);
        int color = !isEnabled() ? PodUi.DISABLED_TEXT : listening ? PodUi.ACTIVE : active ? PodUi.BLUE : PodUi.TEXT;
        GestureIconRenderer.draw(canvas, glyph, path, GestureIconRenderer.Type.VOICE, cx, cy, color, radius / 16f);
    }

    @Override protected void drawableStateChanged() {
        super.drawableStateChanged();
        invalidate();
    }
}
