package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.hardware.display.DisplayManager;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.Display;
import android.view.View;

/**
 * The fan's live reading: INAIR's fan temperature and how fast the fan turns, as a panel under the Custom fan speed
 * popup's title and a grey "Now:" line on the INAIR settings card. INAIR runs its fan only while an external display
 * is connected, and the first reading after it starts is still 0 rpm, so a stopped fan gets words that say why.
 */
final class FanLive {
    private FanLive() {}

    /** How often the popup and the card read again while they're on screen. */
    static final long POLL_MS = 3000;
    /** A fan that should turn but still reads 0 rpm after this long is "not spinning" rather than "starting". */
    static final long STARTING_MS = 10_000;

    static final int RUNNING = 0, STARTING = 1, NOT_SPINNING = 2, OFF = 3, OFF_NO_DISPLAY = 4, UNKNOWN = 5;

    static final String STARTING_WORDS = "Fan starting…", NOT_SPINNING_WORDS = "Fan not spinning",
            OFF_WORDS = "Fan off", NO_DISPLAY_WORDS = "Fan off · runs only with a display",
            UNKNOWN_WORDS = "Fan speed unknown";

    /**
     * What the fan is doing. Pure.
     *
     * @param duty     INAIR's fan gear in percent (it keeps the last one while the fan is stopped), or -1
     * @param rpm      the measured speed, or -1
     * @param display  an external display is connected (INAIR runs its fan only then)
     * @param zeroMs   how long the fan has read 0 rpm with a display connected and a gear set
     */
    static int state(int duty, int rpm, boolean display, long zeroMs) {
        if (rpm > 0) return RUNNING;
        if (rpm < 0) return UNKNOWN;
        if (!display) return OFF_NO_DISPLAY;
        if (duty < 0) return UNKNOWN;
        if (duty == 0) return OFF;
        return zeroMs >= STARTING_MS ? NOT_SPINNING : STARTING;
    }

    /** The fan's words after its icon: "30% · 21,000 rpm", "Fan starting…", "Fan off · runs only with a display"… */
    static String fanWords(int state, int duty, int rpm) {
        return switch (state) {
            case RUNNING -> duty > 0 ? duty + "% · " + FanSpeed.rpm(rpm) : FanSpeed.rpm(rpm);
            case STARTING -> STARTING_WORDS;
            case NOT_SPINNING -> NOT_SPINNING_WORDS;
            case OFF -> OFF_WORDS;
            case OFF_NO_DISPLAY -> NO_DISPLAY_WORDS;
            default -> UNKNOWN_WORDS;
        };
    }

    /** The fan words' colour: amber while it should turn but doesn't yet, grey while it's off or unknown. */
    static int fanColor(int state) {
        return state == RUNNING ? PodUi.TEXT : state == STARTING || state == NOT_SPINNING ? PodUi.WARNING
                : PodUi.SECONDARY;
    }

    /** "52 °C", or "" when the temperature isn't known. */
    static String temperature(int tenths, boolean fahrenheit) {
        return tenths == Integer.MIN_VALUE ? "" : FanHeatRule.reading(tenths, fahrenheit);
    }

    /** The panel's words in one line: "52 °C · 30% · 21,000 rpm". */
    static String line(String temperature, int state, int duty, int rpm) {
        String fan = fanWords(state, duty, rpm);
        return temperature.isEmpty() ? fan : temperature + " · " + fan;
    }

    /** The card's line: "Now: 52 °C · Fan 30% · 21,000 rpm", "Now: 52 °C · Fan off · runs only with a display". */
    static String cardLine(String temperature, int state, int duty, int rpm) {
        if (state == UNKNOWN && temperature.isEmpty()) return "Now: unknown";
        String fan = state == RUNNING ? "Fan " + fanWords(state, duty, rpm) : fanWords(state, duty, rpm);
        if (state == UNKNOWN) return "Now: " + temperature;
        return "Now: " + (temperature.isEmpty() ? "" : temperature + " · ") + fan;
    }

    /** Whether an external display is connected now, by the rule the controls use (INAIR's own surfaces don't count). */
    static boolean displayConnected(Context context) {
        DisplayManager displays = context.getSystemService(DisplayManager.class);
        if (displays == null) return false;
        for (Display display : displays.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION)) {
            if (ExternalDisplayMonitor.isUsableExternalDisplay(display)) return true;
        }
        return false;
    }

    /** Turns readings into a state, remembering since when a fan that should turn has read 0 rpm. */
    static final class Tracker {
        private long zeroSince = -1;

        int state(int duty, int rpm, boolean display, long now) {
            boolean waiting = rpm == 0 && display && duty > 0;
            if (!waiting) zeroSince = -1;
            else if (zeroSince < 0) zeroSince = now;
            return FanLive.state(duty, rpm, display, waiting ? now - zeroSince : 0);
        }
    }

    /**
     * The popup's panel: [thermometer] temperature | [fan] fan words, centred on a quiet rounded band. Each icon sits
     * two spaces (of the reading's own font) from its words, measured from the icon's drawn edge.
     */
    static final class Panel extends View {
        static final int FILL = Color.rgb(37, 40, 47), EDGE = Color.rgb(53, 57, 65), ICON = Color.rgb(140, 151, 163);
        private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final RectF box = new RectF();
        private final Rect bounds = new Rect();
        private final float scale, fullSize;
        private String temperature = "", fan = "";
        private int fanColor = PodUi.TEXT;

        Panel(Context context) {
            super(context);
            scale = PodUi.scale(context);
            fullSize = 14f * scale;
            text.setTypeface(Typeface.DEFAULT);
            text.setTextSize(fullSize);
            setMinimumHeight(PodUi.dp(context, 32));
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        }

        /** Shows a reading. */
        void set(String temperature, int state, int duty, int rpm) {
            String fan = fanWords(state, duty, rpm);
            int color = fanColor(state);
            if (temperature.equals(this.temperature) && fan.equals(this.fan) && color == fanColor) return;
            this.temperature = temperature;
            this.fan = fan;
            fanColor = color;
            setContentDescription((temperature.isEmpty() ? "" : "Pod temperature " + temperature + ". ")
                    + (state == RUNNING ? "Fan " + fan.replace(" · ", ", ") : fan.replace(" · ", ", ")));
            invalidate();
        }

        /** The words shown, in one line: "52 °C · 30% · 21,000 rpm". */
        String line() {
            return temperature.isEmpty() ? fan : temperature + " · " + fan;
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            setMeasuredDimension(MeasureSpec.getSize(widthSpec),
                    resolveSize(Math.round(32 * scale), heightSpec));
        }

        @Override protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight(), cy = h / 2f;
            float r = 8 * scale, stroke = Math.max(1f, scale * 0.7f);
            box.set(stroke / 2, stroke / 2, w - stroke / 2, h - stroke / 2);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(FILL);
            canvas.drawRoundRect(box, r, r, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(stroke);
            paint.setColor(EDGE);
            canvas.drawRoundRect(box, r, r, paint);

            float thermW = 6.7f * scale, fanW = 12.7f * scale, sep = 22.7f * scale, room = w - 16 * scale;
            boolean both = !temperature.isEmpty();
            // Shrink the words a little when they don't fit, then cut the fan words short.
            text.setTextSize(fullSize);
            for (float size = fullSize; size >= 11.5f * scale; size -= 0.5f * scale) {
                text.setTextSize(size);
                if (total(both, thermW, fanW, sep, fan) <= room) break;
            }
            String shown = fan;
            if (total(both, thermW, fanW, sep, shown) > room) {
                float fixed = total(both, thermW, fanW, sep, "");
                shown = TextUtils.ellipsize(fan, text, Math.max(0, room - fixed), TextUtils.TruncateAt.END).toString();
            }
            float gap = text.measureText("  ");
            text.getTextBounds("H", 0, 1, bounds);
            float baseline = cy + bounds.height() / 2f;
            float x = (w - total(both, thermW, fanW, sep, shown)) / 2f;
            if (both) {
                thermometer(canvas, x + thermW / 2f, cy, ICON);
                x += thermW + gap;
                text.setColor(PodUi.TEXT);
                canvas.drawText(temperature, x, baseline, text);
                x += text.measureText(temperature);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(Math.max(1f, 0.8f * scale));
                paint.setColor(EDGE);
                canvas.drawLine(x + sep / 2f, cy - 7.3f * scale, x + sep / 2f, cy + 7.3f * scale, paint);
                x += sep;
            }
            fan(canvas, x + fanW / 2f, cy + 1.7f * scale, fanColor == PodUi.TEXT ? ICON : fanColor);
            x += fanW + gap;
            text.setColor(fanColor);
            canvas.drawText(shown, x, baseline, text);
        }

        private float total(boolean both, float thermW, float fanW, float sep, String fanText) {
            float gap = text.measureText("  ");
            float width = fanW + gap + text.measureText(fanText);
            return both ? thermW + gap + text.measureText(temperature) + sep + width : width;
        }

        /** A thermometer: an outlined stem, a filled bulb and a little mercury. */
        private void thermometer(Canvas canvas, float cx, float cy, int color) {
            float s = scale;
            paint.setColor(color);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1.13f * s);
            box.set(cx - 2.13f * s, cy - 6.67f * s, cx + 2.13f * s, cy + 2.67f * s);
            canvas.drawRoundRect(box, 2.13f * s, 2.13f * s, paint);
            paint.setStyle(Paint.Style.FILL);
            canvas.drawCircle(cx, cy + 4.33f * s, 3.33f * s, paint);
            canvas.drawRect(cx - 0.73f * s, cy - 2.67f * s, cx + 0.73f * s, cy + 2f * s, paint);
        }

        /** A three-bladed fan around a small hub. */
        private void fan(Canvas canvas, float cx, float cy, int color) {
            float s = scale;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(color);
            for (int angle = 0; angle < 360; angle += 120) {
                canvas.save();
                canvas.rotate(angle, cx, cy);
                box.set(cx - 1.73f * s, cy - 6.67f * s, cx + 2.53f * s, cy - 0.53f * s);
                path.reset();
                path.addOval(box, Path.Direction.CW);
                canvas.drawPath(path, paint);
                canvas.restore();
            }
            paint.setColor(FILL);
            canvas.drawCircle(cx, cy, 1.73f * s, paint);
            paint.setColor(color);
            canvas.drawCircle(cx, cy, 0.93f * s, paint);
        }
    }
}
