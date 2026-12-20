package app.inairos.toolkit;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.MotionEvent;
import java.util.List;
import java.util.function.Consumer;

/**
 * A voice command's yes/no question on the external display, drawn in the helper with its own font like the "Close
 * previous window?" prompt. Normally a card without buttons on the glasses' own picture (it stays in view wherever you
 * look, like gesture popups), answered by voice or the Volume buttons (up Yes, down No); if that can't be shown, a
 * centered popup with No and Yes buttons hosted like the prompt. A click outside the popup changes nothing. Main thread.
 */
final class VoiceQuestionPrompt {
    static final String HINT = "Or press Volume up for Yes, Volume down for No";
    /** The card without buttons: what else answers it. */
    static final String CARD_HINT = "Volume up for Yes, Volume down for No";
    /** False: the card on the glasses' own picture (no buttons, no input). */
    private final boolean buttons;
    private final DisplayModePanel renderer;
    private final Consumer<Boolean> answer;
    private final List<String> titleLines;
    private final String yesLabel;
    private final boolean danger;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF card = new RectF(0, 0, 560, 0), noBox = new RectF(), yesBox = new RectF();
    private final Shader background;
    private final float micY, barY, hintY;
    private float scale = 1, left, top;
    private int hovered = -1, pressed = -1;
    /** The microphone listens from micFrom until micUntil (uptime ms); off once it stopped. */
    private long micFrom, micUntil;
    private boolean micOn;
    private Runnable redraw;

    /** {@code yesLabel}: "Yes" or a longer one ("Yes, close Settings"); it falls back to "Yes" if it doesn't fit. */
    VoiceQuestionPrompt(DisplayModePanel renderer, String title, String yesLabel, boolean danger, long micMs,
            Consumer<Boolean> answer) {
        this(renderer, title, yesLabel, danger, micMs, answer, true);
    }

    /** {@code buttons} false: the card for the glasses' own picture, answered without clicks. */
    VoiceQuestionPrompt(DisplayModePanel renderer, String title, String yesLabel, boolean danger, long micMs,
            Consumer<Boolean> answer, boolean buttons) {
        this.buttons = buttons;
        this.renderer = renderer;
        this.answer = answer;
        this.danger = danger;
        String text = plain(title == null || title.isBlank() ? "Are you sure?" : title);
        titleLines = PromptAppName.lines(text, card.right - 64, s -> renderer.measureTextWidth(s, 24, true));
        int extra = Math.min(2, titleLines.size()) - 1;
        micY = 48 + extra * 30 + 44;
        barY = micY + 18;
        hintY = micY + 53;
        float buttonsTop = hintY + 28;
        noBox.set(24, buttonsTop, 274, buttonsTop + 52);
        yesBox.set(286, buttonsTop, 536, buttonsTop + 52);
        String wanted = plain(yesLabel == null || yesLabel.isBlank() ? "Yes" : yesLabel);
        this.yesLabel = width(wanted, 19, true) <= yesBox.width() - 28 ? wanted : "Yes";
        card.bottom = buttons ? yesBox.bottom + 24 : hintY + 24;
        background = WindowPromptStyle.background(card.top, card.bottom);
        micFrom = SystemClock.uptimeMillis();
        micUntil = micFrom + Math.max(0L, micMs);
        micOn = micMs > 0;
    }

    /**
     * Text in the helper's font. Its comma sits too high, so text with commas is drawn in pieces with a comma drawn
     * here, on the baseline.
     */
    private void text(Canvas c, String text, float x, float y, float size, int color, Paint.Align align, boolean bold) {
        if (text.indexOf(',') < 0) {
            renderer.drawPromptText(c, paint, text, x, y, size, color, align, bold);
            return;
        }
        float start = align == Paint.Align.CENTER ? x - width(text, size, bold) / 2f
                : align == Paint.Align.RIGHT ? x - width(text, size, bold) : x;
        String[] parts = text.split(",", -1);
        for (int i = 0; i < parts.length; i++) {
            renderer.drawPromptText(c, paint, parts[i], start, y, size, color, Paint.Align.LEFT, bold);
            start += renderer.measureTextWidth(parts[i], size, bold);
            if (i == parts.length - 1) break;
            paint.setColor(color);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeWidth(size * (bold ? .14f : .11f));
            float cx = start + size * .11f;
            c.drawLine(cx, y - size * .08f, cx - size * .05f, y + size * .1f, paint);
            paint.setStrokeCap(Paint.Cap.BUTT);
            paint.setStyle(Paint.Style.FILL);
            start += COMMA_WIDTH * size;
        }
    }

    private static final float COMMA_WIDTH = .3f;

    /** How wide {@link #text} draws it. */
    float width(String text, float size, boolean bold) {
        String[] parts = text.split(",", -1);
        float total = (parts.length - 1) * COMMA_WIDTH * size;
        for (String part : parts) total += renderer.measureTextWidth(part, size, bold);
        return total;
    }

    /** The helper's font has straight quotes only. */
    private static String plain(String text) {
        return text.replace('“', '"').replace('”', '"').replace('’', '\'').replace('‘', '\'');
    }

    void setRedraw(Runnable value) { redraw = value; }

    /** The microphone's time starts when the popup is on the screen (uptime ms). */
    void startMic(long from, long until) {
        micFrom = from;
        micUntil = until;
        micOn = until > from;
        invalidate();
    }

    /** The microphone stopped (or the answer is being decided): tapping is the way to answer now. */
    void micOff() {
        if (!micOn) return;
        micOn = false;
        invalidate();
    }

    boolean micOn() { return micOn && SystemClock.uptimeMillis() < micUntil; }

    private void invalidate() { if (redraw != null) redraw.run(); }

    private void layout(int width, int height) {
        scale = PreviousWindowPromptLayout.scale(width, height, card.height());
        left = Math.round((width - card.width() * scale) / 2);
        top = Math.round((height - card.height() * scale) / 2);
    }

    /** The card without buttons as a picture {@code factor} times its size (null if it can't be made). */
    android.graphics.Bitmap renderCard(float factor) {
        int w = Math.round(card.width() * factor), h = Math.round(card.height() * factor);
        android.graphics.Bitmap image;
        try { image = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888); }
        catch (RuntimeException | OutOfMemoryError unavailable) { return null; }
        scale = factor;
        left = top = 0;
        drawCard(new Canvas(image));
        return image;
    }

    void draw(Canvas c, int width, int height) {
        layout(width, height);
        drawCard(c);
    }

    private void drawCard(Canvas c) {
        c.save(); c.translate(left, top); c.scale(scale, scale);
        paint.setStyle(Paint.Style.FILL); paint.setColor(0xFFFFFFFF); paint.setShader(background);
        c.drawRoundRect(card, 22, 22, paint); paint.setShader(null);
        paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(1f); paint.setColor(WindowPromptStyle.PANEL_BORDER);
        c.drawRoundRect(card, 22, 22, paint); paint.setStyle(Paint.Style.FILL);
        for (int i = 0; i < Math.min(2, titleLines.size()); i++)
            text(c, titleLines.get(i), 32, 48 + i * 30, 24, PodUi.TEXT, Paint.Align.LEFT, true);
        boolean listening = micOn();
        VoiceMicGlyph.draw(c, paint, 44, micY - 7, 1f, listening ? PodUi.CYAN : PodUi.DISABLED_TEXT, !listening);
        if (listening) {
            text(c, buttons ? "Say yes or no, or tap a button" : "Say yes or no", 66, micY, 19, PodUi.TEXT,
                    Paint.Align.LEFT, true);
            paint.setColor(0xFF26324A);
            c.drawRoundRect(new RectF(32, barY, 528, barY + 4), 2, 2, paint);
            float remaining = VoiceQuestionLayout.barLeft(SystemClock.uptimeMillis(), micFrom, micUntil);
            if (remaining > 0f) {
                paint.setColor(PodUi.CYAN);
                c.drawRoundRect(new RectF(32, barY, 32 + 496 * remaining, barY + 4), 2, 2, paint);
            }
        } else {
            text(c, buttons ? "Tap Yes or No" : "Microphone off", 66, micY, 19, PodUi.SECONDARY, Paint.Align.LEFT, false);
        }
        text(c, buttons ? HINT : CARD_HINT, 32, hintY, 15, PodUi.SECONDARY, Paint.Align.LEFT, false);
        if (!buttons) { c.restore(); return; }
        // The safe answer is the default (No when Yes closes or turns something off).
        button(c, noBox, "No", 0, danger, false);
        button(c, yesBox, yesLabel, 1, !danger, danger);
        c.restore();
    }

    private void button(Canvas c, RectF box, String text, int index, boolean main, boolean red) {
        boolean highlighted = hovered == index || pressed == index;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(red ? (highlighted ? WindowPromptStyle.CLOSE_ACTIVE : WindowPromptStyle.CLOSE)
                : main ? (highlighted ? 0xff2e4b6c : WindowPromptStyle.ACTIVE)
                : highlighted ? WindowPromptStyle.ACTIVE : WindowPromptStyle.BUTTON);
        c.drawRoundRect(box, 14, 14, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(highlighted || main ? 2f : 1f);
        paint.setColor(highlighted || main ? WindowPromptStyle.FOCUS
                : red ? WindowPromptStyle.CLOSE_BORDER : WindowPromptStyle.BUTTON_BORDER);
        c.drawRoundRect(box, 14, 14, paint);
        paint.setStyle(Paint.Style.FILL);
        text(c, text, box.centerX(), box.centerY() + 7, 19,
                red ? WindowPromptStyle.CLOSE_TEXT : WindowPromptStyle.BUTTON_TEXT, Paint.Align.CENTER, true);
    }

    boolean containsPointer(float x, float y, int width, int height) {
        layout(width, height);
        return Float.isFinite(x) && Float.isFinite(y) && card.contains((x - left) / scale, (y - top) / scale);
    }

    /** 0 No, 1 Yes, 2 the card, 3 outside. */
    int hit(float x, float y) {
        float cx = (x - left) / scale, cy = (y - top) / scale;
        return noBox.contains(cx, cy) ? 0 : yesBox.contains(cx, cy) ? 1 : card.contains(cx, cy) ? 2 : 3;
    }

    /** A click answers only if it's short and stays on its button (a hold, or a drag off and back, doesn't). */
    static final long MAX_CLICK_MS = 1_000L;
    /** Card units. */
    static final float MAX_CLICK_MOVE = 24f;
    /** A release this soon after the last one is the same click (INAIR can send UP and BUTTON_RELEASE). */
    private static final long SAME_CLICK_MS = 250L;
    /** A press is down; it was spoiled (moved off its button, too long, cancelled or not the main button). */
    private boolean pressActive, pressSpoiled;
    private long pressedAt, lastReleaseAt = Long.MIN_VALUE / 2;
    private float pressX, pressY;

    /**
     * Hover lights a button; a click answers. Clicks at 0,0 never get here: the popup host treats them as beside the
     * popup (as for the window prompt), so only a click on a button's own position answers.
     */
    boolean pointer(MotionEvent event, int width, int height) {
        layout(width, height);
        int action = event.getActionMasked();
        long time = event.getEventTime();
        switch (action) {
            case MotionEvent.ACTION_HOVER_ENTER, MotionEvent.ACTION_HOVER_MOVE -> {
                hovered = hit(event.getX(), event.getY());
                invalidate();
            }
            case MotionEvent.ACTION_HOVER_EXIT -> { hovered = -1; invalidate(); }
            case MotionEvent.ACTION_DOWN, MotionEvent.ACTION_BUTTON_PRESS -> {
                if (otherButton(event)) {
                    // A right or middle click: its release answers nothing.
                    pressSpoiled = true;
                    pressActive = false;
                    pressed = -1;
                    invalidate();
                    return true;
                }
                // One physical press can arrive as DOWN and BUTTON_PRESS: the first one counts.
                if (pressActive && time - pressedAt < MAX_CLICK_MS) return true;
                pressActive = true;
                pressSpoiled = false;
                pressedAt = time;
                pressX = event.getX();
                pressY = event.getY();
                pressed = hit(pressX, pressY);
                invalidate();
            }
            case MotionEvent.ACTION_MOVE -> {
                if (!pressActive || pressSpoiled) return true;
                // Every sample, also the ones batched into this event: leaving the button and coming back spoils it.
                boolean left = false;
                for (int i = 0; i < event.getHistorySize() && !left; i++)
                    left = offButton(event.getHistoricalX(i), event.getHistoricalY(i));
                if (left || offButton(event.getX(), event.getY())) {
                    pressSpoiled = true;
                    pressed = -1;
                    invalidate();
                }
            }
            case MotionEvent.ACTION_CANCEL -> {
                pressSpoiled |= pressActive;
                pressActive = false;
                pressed = -1;
                invalidate();
            }
            case MotionEvent.ACTION_UP, MotionEvent.ACTION_BUTTON_RELEASE -> {
                int target = hit(event.getX(), event.getY()), start = pressed;
                boolean active = pressActive, spoiled = pressSpoiled || otherButton(event);
                boolean stayed = active && !offButton(event.getX(), event.getY());  // Before the press is cleared
                boolean sameClick = time - lastReleaseAt < SAME_CLICK_MS;
                lastReleaseAt = time;
                pressActive = pressSpoiled = false;
                pressed = -1;
                invalidate();
                if (target != 0 && target != 1) return true;
                if (active) {
                    // A short click that began and ended on this button.
                    if (!spoiled && stayed && target == start && time - pressedAt <= MAX_CLICK_MS)
                        answer.accept(target == 1);
                } else if (!spoiled && !sameClick) {
                    // Some INAIR input paths deliver a release without its press (as Window controls takes them).
                    // The popup host keeps a press that began beside the popup, both of its releases included.
                    answer.accept(target == 1);
                }
            }
            default -> { }
        }
        return true;
    }

    /** A mouse button other than the main one (a right or middle click); touches and INAIR's clicks report none. */
    private static boolean otherButton(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_BUTTON_PRESS || action == MotionEvent.ACTION_BUTTON_RELEASE) {
            int button = event.getActionButton();
            return button != 0 && button != MotionEvent.BUTTON_PRIMARY;
        }
        if (action == MotionEvent.ACTION_DOWN) {
            int state = event.getButtonState();
            return state != 0 && (state & MotionEvent.BUTTON_PRIMARY) == 0;
        }
        return false;
    }

    /** Off the pressed button, or moved too far on it. */
    private boolean offButton(float x, float y) {
        float dx = (x - pressX) / scale, dy = (y - pressY) / scale;
        return hit(x, y) != pressed || dx * dx + dy * dy > MAX_CLICK_MOVE * MAX_CLICK_MOVE;
    }
    /** The popup lost its contact: a press in progress can't answer when its release comes. */
    void cancelContact() {
        hovered = -1;
        pressed = -1;
        pressSpoiled |= pressActive;
        pressActive = false;
    }

    void release() { redraw = null; cancelContact(); }
}
