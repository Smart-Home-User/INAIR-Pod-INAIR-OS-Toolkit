package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

/**
 * Helper-owned prompt before a shortcut opens an app that Android would block from
 * starting in the background. Same plain view, bitmap-font renderer and popup host as the
 * previous-window prompt. "Always allow" only means "don't ask again": the exemption is still
 * turned on just around each launch. No answer counts as Don't allow.
 */
final class BackgroundStartPrompt extends View {
    static final String ONCE = "once", ALWAYS = "always", DENY = "deny";

    interface Answer { void accept(String choice); }

    private final Answer answer;
    private final java.util.List<String> nameLines;
    private final Bitmap appIcon;
    private final String detail, note;
    private final float detailSize;
    private final RectF iconBox = new RectF(256, 62, 304, 110);
    private final DisplayModePanel renderer;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF card = new RectF(0, 0, 560, 290);
    private final RectF[] boxes = {new RectF(24, 0, 188, 48), new RectF(198, 0, 362, 48),
            new RectF(372, 0, 536, 48)};
    private final String[] labels = {"Allow once", "Always allow", "Don't allow"};
    private final float detailY;
    private float scale = 1, left, top;
    private int hovered = -1, pressed = -1;
    private Runnable redraw;

    BackgroundStartPrompt(Context context, String label, String packageName,
            Answer answer, DisplayModePanel renderer) {
        super(context);
        this.answer = answer;
        this.renderer = renderer;
        nameLines = PromptAppName.lines(label, 488, s -> renderer.measureTextWidth(s, 21, true));
        appIcon = PreviousWindowPrompt.loadAppIcon(context, packageName);
        detail = "Android blocks it from opening while it's not on screen.";
        note = "Allowed only while this shortcut opens it.";
        detailSize = renderer.measureTextWidth(detail, 17, false) <= 512 ? 17 : 15;
        detailY = 140 + (nameLines.size() - 1) * 26 + 33;
        float buttonsY = detailY + 52;
        for (RectF box : boxes) box.offsetTo(box.left, buttonsY);
        card.bottom = buttonsY + 48 + 24;
        setContentDescription("Let " + label + " open from the background? " + detail + " "
                + note + " Allow once, Always allow, or Don't allow. No answer means Don't allow.");
        setClickable(true);
        setBackgroundColor(0x01000000);
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) { layoutPopup(w, h); }

    private void layoutPopup(int w, int h) {
        scale = PreviousWindowPromptLayout.scale(w, h, card.height());
        left = Math.round((w - card.width() * scale) / 2);
        top = Math.round((h - card.height() * scale) / 2);
    }

    @Override protected void onDraw(Canvas c) { drawPopup(c, getWidth(), getHeight()); }

    void drawPopup(Canvas c, int width, int height) {
        layoutPopup(width, height);
        c.save();
        c.translate(left, top);
        c.scale(scale, scale);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFF1B1B1D);
        c.drawRoundRect(card, 24, 24, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1f);
        paint.setColor(0xFF424246);
        c.drawRoundRect(card, 24, 24, paint);
        paint.setStyle(Paint.Style.FILL);
        renderer.drawPromptText(c, paint, "Open from the background?", 280, 45, 24, 0xFFF0F2F7,
                Paint.Align.CENTER, true);
        if (appIcon != null) {
            paint.setColor(0xFFFFFFFF);
            paint.setFilterBitmap(true);
            c.drawBitmap(appIcon, null, iconBox, paint);
        } else {
            paint.setColor(0xFF303032);
            c.drawRoundRect(iconBox, 10, 10, paint);
        }
        for (int i = 0; i < nameLines.size(); i++)
            renderer.drawPromptText(c, paint, nameLines.get(i), 280, 140 + i * 26, 21, 0xFFD5DDE9,
                    Paint.Align.CENTER, true);
        renderer.drawPromptText(c, paint, detail, 280, detailY, detailSize, 0xFFD0D6DF,
                Paint.Align.CENTER, false);
        renderer.drawPromptText(c, paint, note, 280, detailY + 23, 15, 0xFFB0B9C5,
                Paint.Align.CENTER, false);
        for (int i = 0; i < boxes.length; i++) button(c, i);
        c.restore();
    }

    private void button(Canvas c, int index) {
        RectF box = boxes[index];
        boolean highlighted = hovered == index || pressed == index;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(index == 0 ? (highlighted ? 0xFF236ACB : 0xFF185BBE)
                : (highlighted ? 0xFF3A3A3E : 0xFF303032));
        c.drawRoundRect(box, 10, 10, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(index == 0 ? 2f : 1f);
        paint.setColor(index == 0 ? 0xFF66A6FF : highlighted ? 0xFF8A8A92 : 0xFF55555B);
        c.drawRoundRect(box, 10, 10, paint);
        paint.setStyle(Paint.Style.FILL);
        renderer.drawPromptText(c, paint, labels[index], box.centerX(), box.centerY() + 7, 18,
                index == 0 ? 0xFFFFFFFF : 0xFFE3E7EE, Paint.Align.CENTER, index == 0);
    }

    void setRedraw(Runnable value) { redraw = value; }

    boolean containsPointer(float x, float y, int width, int height) {
        layoutPopup(width, height);
        return Float.isFinite(x) && Float.isFinite(y)
                && card.contains((x - left) / scale, (y - top) / scale);
    }

    @Override public void invalidate() {
        super.invalidate();
        if (redraw != null) redraw.run();
    }

    boolean pointer(MotionEvent event, int width, int height) {
        layoutPopup(width, height);
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_HOVER_ENTER || action == MotionEvent.ACTION_HOVER_MOVE
                || action == MotionEvent.ACTION_HOVER_EXIT) return onHoverEvent(event);
        if (action == MotionEvent.ACTION_BUTTON_PRESS || action == MotionEvent.ACTION_BUTTON_RELEASE) {
            MotionEvent normalized = MotionEvent.obtain(event);
            try {
                normalized.setAction(action == MotionEvent.ACTION_BUTTON_PRESS
                        ? MotionEvent.ACTION_DOWN : MotionEvent.ACTION_UP);
                return onTouchEvent(normalized);
            } finally { normalized.recycle(); }
        }
        return onTouchEvent(event);
    }

    void cancelContact() { hovered = -1; pressed = -1; }

    void release() {
        redraw = null;
        cancelContact();
        if (appIcon != null && !appIcon.isRecycled()) appIcon.recycle();
    }

    private int hit(MotionEvent e) {
        float x = (e.getX() - left) / scale, y = (e.getY() - top) / scale;
        for (int i = 0; i < boxes.length; i++) if (boxes[i].contains(x, y)) return i;
        return card.contains(x, y) ? 3 : 4;
    }

    @Override public boolean onHoverEvent(MotionEvent e) {
        hovered = e.getActionMasked() == MotionEvent.ACTION_HOVER_EXIT ? -1 : hit(e);
        invalidate();
        return true;
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) { pressed = hit(e); invalidate(); return true; }
        if (action == MotionEvent.ACTION_CANCEL) { pressed = -1; invalidate(); return true; }
        if (action == MotionEvent.ACTION_UP) {
            int target = hit(e), start = pressed;
            pressed = -1;
            invalidate();
            if (target == start && target <= 2)
                answer.accept(target == 0 ? ONCE : target == 1 ? ALWAYS : DENY);
        }
        return true;
    }
}
