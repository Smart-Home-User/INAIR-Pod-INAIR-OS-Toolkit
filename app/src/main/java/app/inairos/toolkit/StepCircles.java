package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

/**
 * One look for step circles everywhere (the Draw gestures recorder since 843, the Shizuku setup guide):
 * done = filled green with a dark check and a deeper green ring (was a white check), current = dark with a blue
 * ring, to do = dark with a grey ring. States are
 * {@link RecorderSteps#TODO}, {@link RecorderSteps#CURRENT} and {@link RecorderSteps#DONE}.
 */
final class StepCircles {
    private StepCircles() {}

    /** The done circle's check (the cards' near-black, as the other circles' fill) and its ring. */
    static final int DONE_CHECK = 0xFF0E1116, DONE_RING = 0xFF2BA877;

    /** Draws one circle of {@code radius} px at (cx, cy). {@code tick} is reused scratch space. */
    static void draw(Canvas canvas, Paint paint, Path tick, float cx, float cy, float radius, int state, float density) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(state == RecorderSteps.DONE ? PodUi.SUCCESS : 0xFF0E1116);
        canvas.drawCircle(cx, cy, radius, paint);
        paint.setStyle(Paint.Style.STROKE);
        if (state != RecorderSteps.DONE) {
            paint.setStrokeWidth((state == RecorderSteps.CURRENT ? 2.5f : 1.5f) * density);
            paint.setColor(state == RecorderSteps.CURRENT ? PodUi.ACTIVE : PodUi.BORDER);
            canvas.drawCircle(cx, cy, radius - paint.getStrokeWidth() / 2f, paint);
        } else {
            // A deeper green ring frames the fill, and the check is the card's near-black (a white check
            // on this light green was barely visible).
            paint.setStrokeWidth(1.5f * density);
            paint.setColor(DONE_RING);
            canvas.drawCircle(cx, cy, radius - paint.getStrokeWidth() / 2f, paint);
            paint.setStrokeWidth(2.4f * density);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setColor(DONE_CHECK);
            tick.reset();
            tick.moveTo(cx - radius * 0.45f, cy + radius * 0.02f);
            tick.lineTo(cx - radius * 0.1f, cy + radius * 0.36f);
            tick.lineTo(cx + radius * 0.48f, cy - radius * 0.32f);
            canvas.drawPath(tick, paint);
        }
        paint.setStyle(Paint.Style.FILL);
    }

    /** A single 24 dp step circle (12 dp radius, as the recorder's), centred in its view. */
    static final class View1 extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path tick = new Path();
        private int state = RecorderSteps.TODO;

        View1(Context context) {
            super(context);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);  // the row says the state in words
        }

        void setState(int value) {
            if (value == state) return;
            state = value;
            invalidate();
        }

        int state() { return state; }

        @Override protected void onDraw(Canvas canvas) {
            float density = getResources().getDisplayMetrics().density;
            StepCircles.draw(canvas, paint, tick, getWidth() / 2f, getHeight() / 2f, 12f * density, state, density);
        }
    }
}
