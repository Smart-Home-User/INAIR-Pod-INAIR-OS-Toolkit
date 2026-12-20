package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;

import java.io.ByteArrayOutputStream;

/** Single-row 800x110 gesture notice: icon, accent title and one short hint. */
final class CompactGestureNoticeRenderer {
    static final int WIDTH = 800;
    static final int HEIGHT = 110;

    private static final int MAX_INPUT_CHARS = 200;
    private static final float INSET = 4f;
    private static final float RADIUS = 22f;
    private static final float STROKE = 2f;
    private static final float ICON_CENTER_X = 66f;
    private static final float ICON_UNIT = 2f;
    private static final float DIVIDER_X = 112f;
    private static final float TEXT_LEFT = 134f;
    private static final float TEXT_RIGHT = WIDTH - 40f;
    private static final float TITLE_SIZE = 32f;
    private static final float HINT_SIZE = 23f;
    private static final int CARD = 0xF21A2028;
    private static final int HINT_COLOR = 0xFFC3CCD6;

    private CompactGestureNoticeRenderer() {}

    static byte[] render(Context context, String title, String hint,
            GestureIconRenderer.Type icon, int accent) {
        if (context == null) throw new IllegalArgumentException("context");
        if (icon == null) throw new IllegalArgumentException("icon");
        String safeTitle = SafeBitmapText.normalize(title).trim();
        String safeHint = SafeBitmapText.normalize(hint).trim();
        if (safeTitle.isEmpty() || safeTitle.length() > MAX_INPUT_CHARS
                || safeHint.length() > MAX_INPUT_CHARS) {
            throw new IllegalArgumentException("text");
        }
        int color = accent | 0xFF000000;
        int titleColor = blend(color, PodUi.TEXT, .2f);
        SafeBitmapText text = SafeBitmapText.get(context);
        if (!text.available()) throw new IllegalStateException("Font atlas unavailable");
        float textWidth = TEXT_RIGHT - TEXT_LEFT;
        String fittedTitle = text.ellipsize(safeTitle, textWidth, TITLE_SIZE, true);
        String fittedHint = text.ellipsize(safeHint, textWidth, HINT_SIZE, false);

        Bitmap bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888);
        try {
            Canvas canvas = new Canvas(bitmap);
            RectF card = new RectF(INSET + STROKE / 2f, INSET + STROKE / 2f,
                    WIDTH - INSET - STROKE / 2f, HEIGHT - INSET - STROKE / 2f);

            Paint shape = new Paint(Paint.ANTI_ALIAS_FLAG);
            shape.setStyle(Paint.Style.FILL);
            shape.setColor(CARD);
            canvas.drawRoundRect(card, RADIUS, RADIUS, shape);
            shape.setStyle(Paint.Style.STROKE);
            shape.setStrokeWidth(STROKE);
            shape.setColor((color & 0x00FFFFFF) | 0x80000000);
            canvas.drawRoundRect(card, RADIUS, RADIUS, shape);

            shape.setStrokeWidth(1f);
            shape.setStrokeCap(Paint.Cap.BUTT);
            shape.setColor(0x33FFFFFF);
            canvas.drawLine(DIVIDER_X, 28f, DIVIDER_X, HEIGHT - 28f, shape);

            Paint iconPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            GestureIconRenderer.draw(canvas, iconPaint, new Path(), icon,
                    ICON_CENTER_X, HEIGHT / 2f, color, ICON_UNIT);

            // Glyph ink spans roughly baseline-0.9*size to baseline-0.15*size, so these
            // baselines center the title+hint block (or the lone title) on the card.
            Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            boolean hasHint = !fittedHint.isEmpty();
            text.draw(canvas, textPaint, fittedTitle, TEXT_LEFT, hasHint ? 57f : 66f,
                    TITLE_SIZE, titleColor, Paint.Align.LEFT, true);
            if (hasHint) {
                text.draw(canvas, textPaint, fittedHint, TEXT_LEFT, 85f,
                        HINT_SIZE, HINT_COLOR, Paint.Align.LEFT, false);
            }

            ByteArrayOutputStream output = new ByteArrayOutputStream();
            if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) {
                throw new IllegalStateException("PNG compression failed");
            }
            return output.toByteArray();
        } finally {
            bitmap.recycle();
        }
    }

    private static int blend(int base, int tint, float amount) {
        float keep = 1f - amount;
        int r = Math.round(((base >> 16) & 0xFF) * keep + ((tint >> 16) & 0xFF) * amount);
        int g = Math.round(((base >> 8) & 0xFF) * keep + ((tint >> 8) & 0xFF) * amount);
        int b = Math.round((base & 0xFF) * keep + (tint & 0xFF) * amount);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }
}
