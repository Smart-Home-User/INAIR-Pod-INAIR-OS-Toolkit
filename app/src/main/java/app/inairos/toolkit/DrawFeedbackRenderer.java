package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import java.io.ByteArrayOutputStream;
import java.util.List;

/**
 * Glasses pictures for Draw mode, in the compact notice style (CompactGestureNoticeRenderer geometry and font
 * atlas): the result card (stroke thumbnail, action name, gesture line) and the "Your gestures" sheet.
 */
final class DrawFeedbackRenderer {
    static final int WIDTH = 800, CARD_HEIGHT = 110;
    private static final int CARD = 0xF21A2028, HINT = 0xFFC3CCD6, MATCH = 0xFF65E6FF, MISS = 0xFFFFD073;
    private static final float INSET = 4f, RADIUS = 22f, STROKE = 2f, DIVIDER_X = 112f, TEXT_LEFT = 134f;
    private static final int SHEET_COLUMNS = 2, SHEET_ROWS = 4, SHEET_ROW = 96, SHEET_TOP = 76;

    private DrawFeedbackRenderer() { }

    /** Centered advisory; only the saved shape and its provisional label are rendered. */
    static Bitmap possibleMatch(Context context, DrawHintCatalog.Shape shape, int windowMode) {
        return previewCard(context,shape,"Possible match",shape.label(windowMode),MATCH);
    }

    static Bitmap heldMatch(Context context, DrawHintCatalog.Held held) {
        return previewCard(context,held.shape(),held.heading(),held.detail(),held.ready()?MATCH:MISS);
    }

    private static Bitmap previewCard(Context context,DrawHintCatalog.Shape shape,String heading,String detail,int accent) {
        SafeBitmapText text=SafeBitmapText.get(context);
        if (!text.available()) return null;
        String label=SafeBitmapText.normalize(detail).trim();
        int width=420;
        Bitmap bitmap=Bitmap.createBitmap(width,78,Bitmap.Config.ARGB_8888);
        Canvas canvas=new Canvas(bitmap);
        card(canvas,width,78,accent);
        Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
        float left=shape==null?23f:67f;
        if (shape!=null) {
            DrawThumbnail.drawWell(canvas,pen,36f,39f,23f,DrawThumbnail.GLASSES_RING);
            DrawThumbnail.drawGesture(canvas,pen,shape.samples()[0],
                    shape.fingersBySample()==null?null:shape.fingersBySample()[0],shape.fingers(),36f,39f,17f,accent);
        }
        float space=width-left-16f;
        text.draw(canvas,pen,text.ellipsize(SafeBitmapText.normalize(heading),space,16f,false),left,32f,16f,
                accent==MISS?MISS:HINT,Paint.Align.LEFT,false);
        text.draw(canvas,pen,text.ellipsize(label,space,23f,true),left,57f,23f,PodUi.TEXT,Paint.Align.LEFT,true);
        return bitmap;
    }

    /** Result card. {@code title} null means No match. */
    static byte[] result(Context context, float[] stroke, int fingers, String title, String hint) {
        return result(context, stroke, null, fingers, title, hint);
    }

    /** With each finger's own path (raw Pod points; null for one finger) drawn instead of the midpoint path. */
    static byte[] result(Context context, float[] stroke, float[][] fingerPaths, int fingers, String title, String hint) {
        boolean matched = title != null;
        int accent = matched ? MATCH : MISS;
        SafeBitmapText text = SafeBitmapText.get(context);
        if (!text.available()) return null;
        Bitmap bitmap = Bitmap.createBitmap(WIDTH, CARD_HEIGHT, Bitmap.Config.ARGB_8888);
        try {
            Canvas canvas = new Canvas(bitmap);
            card(canvas, CARD_HEIGHT, accent);
            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            DrawThumbnail.drawWell(canvas, paint, 58f, CARD_HEIGHT / 2f, 38f, DrawThumbnail.GLASSES_RING);  // Ring
            float[][] fingerSet = DrawGestureMatcher.fingersFor(fingerPaths, fingers);
            if (fingerSet != null) DrawThumbnail.drawFingers(canvas, paint, fingerSet, 58f, CARD_HEIGHT / 2f, 30f, accent, true);
            else DrawThumbnail.draw(canvas, paint, stroke, fingers, 58f, CARD_HEIGHT / 2f, 30f, accent);
            divider(canvas, CARD_HEIGHT);
            String safeTitle = SafeBitmapText.normalize(matched ? title : "No match").trim();
            String safeHint = SafeBitmapText.normalize(hint == null ? "" : hint).trim();
            float width = WIDTH - 40f - TEXT_LEFT;
            text.draw(canvas, paint, text.ellipsize(safeTitle, width, 32f, true), TEXT_LEFT, 57f, 32f,
                    PodUi.TEXT, Paint.Align.LEFT, true);
            text.draw(canvas, paint, text.ellipsize(safeHint, width, 23f, false), TEXT_LEFT, 85f, 23f,
                    HINT, Paint.Align.LEFT, false);
            return png(bitmap);
        } finally {
            bitmap.recycle();
        }
    }

    /** The full sheet: up to 8 gestures in two columns. Null when there are none. */
    static byte[] sheet(Context context, List<DrawGestureStore.Gesture> gestures) {
        if (gestures == null || gestures.isEmpty()) return null;
        SafeBitmapText text = SafeBitmapText.get(context);
        if (!text.available()) return null;
        int shown = Math.min(gestures.size(), SHEET_COLUMNS * SHEET_ROWS);
        int rows = (shown + SHEET_COLUMNS - 1) / SHEET_COLUMNS;
        int rowsBottom = SHEET_TOP + rows * SHEET_ROW + 8;
        int height = rowsBottom + HINT_ROW;
        Bitmap bitmap = Bitmap.createBitmap(WIDTH, height, Bitmap.Config.ARGB_8888);
        try {
            Canvas canvas = new Canvas(bitmap);
            card(canvas, height, MATCH);
            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            text.draw(canvas, paint, "Your gestures", 32f, 52f, 28f, PodUi.TEXT, Paint.Align.LEFT, true);
            // More than 8 here only when pages can't show (compact style or pages still arriving).
            if (gestures.size() > shown)
                text.draw(canvas, paint, "+" + (gestures.size() - shown) + " more", WIDTH - 32f, 52f, 20f,
                        PodUi.SECONDARY, Paint.Align.RIGHT, false);
            rows(canvas, paint, text, gestures, 0, shown);
            hintRow(canvas, paint, text, rowsBottom, false);  // How to close it
            return png(bitmap);
        } finally {
            bitmap.recycle();
        }
    }

    /** Room under the rows for the page dots (paged sheets). */
    private static final int PAGE_DOTS = 30;
    /** The hint row under a divider: drawn cyan arrows and short words, brighter than the page number. */
    private static final int HINT_ROW = 56;
    static final String HINT_PAGES = "Swipe for pages", HINT_CLOSE = "Swipe to close",
            HINT_CLOSE_ONLY = "Swipe up or down to close";

    /**
     * One page of the paged sheet (more than 8 gestures): the page's gestures, "2 / 4" and page dots. Faint
     * cyan chevrons at both sides (more pages to the side) and the hint row; the 846 filling bar is gone (pages turn
     * by swipes). Every page has the full four-row height, so the card never changes size between pages. Null when
     * nothing can be drawn.
     */
    static byte[] sheetPage(Context context, List<DrawGestureStore.Gesture> gestures, int page, int pages) {
        if (gestures == null || pages < 2 || page < 0 || page >= pages) return null;
        int count = DrawSheetPaging.count(page, gestures.size());
        if (count <= 0) return null;
        SafeBitmapText text = SafeBitmapText.get(context);
        if (!text.available()) return null;
        int rowsBottom = SHEET_TOP + SHEET_ROWS * SHEET_ROW;
        int height = rowsBottom + PAGE_DOTS + HINT_ROW;
        Bitmap bitmap = Bitmap.createBitmap(WIDTH, height, Bitmap.Config.ARGB_8888);
        try {
            Canvas canvas = new Canvas(bitmap);
            card(canvas, height, MATCH);
            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            text.draw(canvas, paint, "Your gestures", 32f, 52f, 28f, PodUi.TEXT, Paint.Align.LEFT, true);
            text.draw(canvas, paint, DrawSheetPaging.label(page, pages), WIDTH - 32f, 52f, 20f,
                    PodUi.SECONDARY, Paint.Align.RIGHT, false);
            rows(canvas, paint, text, gestures, DrawSheetPaging.first(page), count);
            sideChevrons(canvas, SHEET_TOP, rowsBottom);
            // Page dots: the current page cyan and a little larger.
            float dotsY = rowsBottom + 12f, gap = 18f;
            float dotsLeft = WIDTH / 2f - (pages - 1) * gap / 2f;
            paint.setStyle(Paint.Style.FILL);
            for (int i = 0; i < pages; i++) {
                paint.setColor(i == page ? MATCH : 0x55FFFFFF);
                canvas.drawCircle(dotsLeft + i * gap, dotsY, i == page ? 5f : 4f, paint);
            }
            hintRow(canvas, paint, text, rowsBottom + PAGE_DOTS, true);
            return png(bitmap);
        } finally {
            bitmap.recycle();
        }
    }

    /**
     * The hint row under a divider: "↔ Swipe for pages   ↕ Swipe to close" (one page: "↕ Swipe up or down to
     * close"), centred, with the arrows drawn as cyan lines (the font atlas has no arrow glyphs).
     */
    private static void hintRow(Canvas canvas, Paint paint, SafeBitmapText text, float top, boolean paged) {
        Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
        line.setStrokeWidth(1f);
        line.setColor(0x33FFFFFF);
        canvas.drawLine(32f, top, WIDTH - 32f, top, line);
        float size = 22f, baseline = top + 37f, icon = 26f, gap = 9f, between = 46f;
        String[] words = paged ? new String[] {HINT_PAGES, HINT_CLOSE} : new String[] {HINT_CLOSE_ONLY};
        boolean[] sideways = paged ? new boolean[] {true, false} : new boolean[] {false};
        float total = between * (words.length - 1);
        for (String word : words) total += icon + gap + text.width(word, size, false);
        float x = (WIDTH - total) / 2f;
        for (int i = 0; i < words.length; i++) {
            arrow(canvas, x + icon / 2f, baseline - 8f, sideways[i]);
            text.draw(canvas, paint, words[i], x + icon + gap, baseline, size, HINT, Paint.Align.LEFT, false);
            x += icon + gap + text.width(words[i], size, false) + between;
        }
    }

    /** A double-headed arrow, sideways (pages) or up-down (close), in cyan. */
    private static void arrow(Canvas canvas, float cx, float cy, boolean sideways) {
        Paint pen = new Paint(Paint.ANTI_ALIAS_FLAG);
        pen.setStyle(Paint.Style.STROKE);
        pen.setStrokeWidth(2.6f);
        pen.setStrokeCap(Paint.Cap.ROUND);
        pen.setStrokeJoin(Paint.Join.ROUND);
        pen.setColor(MATCH);
        float half = 11f, head = 6f;
        android.graphics.Path path = new android.graphics.Path();
        if (sideways) {
            path.moveTo(cx - half, cy); path.lineTo(cx + half, cy);
            path.moveTo(cx - half + head, cy - head); path.lineTo(cx - half, cy); path.lineTo(cx - half + head, cy + head);
            path.moveTo(cx + half - head, cy - head); path.lineTo(cx + half, cy); path.lineTo(cx + half - head, cy + head);
        } else {
            path.moveTo(cx, cy - half); path.lineTo(cx, cy + half);
            path.moveTo(cx - head, cy - half + head); path.lineTo(cx, cy - half); path.lineTo(cx + head, cy - half + head);
            path.moveTo(cx - head, cy + half - head); path.lineTo(cx, cy + half); path.lineTo(cx + head, cy + half - head);
        }
        canvas.drawPath(path, pen);
    }

    /** Faint cyan chevrons at the card's sides, half way down the rows: more pages to the side. */
    private static void sideChevrons(Canvas canvas, float top, float bottom) {
        Paint pen = new Paint(Paint.ANTI_ALIAS_FLAG);
        pen.setStyle(Paint.Style.STROKE);
        pen.setStrokeWidth(3f);
        pen.setStrokeCap(Paint.Cap.ROUND);
        pen.setStrokeJoin(Paint.Join.ROUND);
        pen.setColor((MATCH & 0x00FFFFFF) | 0x8C000000);
        float cy = (top + bottom) / 2f, h = 12f, w = 7f;
        android.graphics.Path path = new android.graphics.Path();
        path.moveTo(20f + w, cy - h); path.lineTo(20f, cy); path.lineTo(20f + w, cy + h);
        path.moveTo(WIDTH - 20f - w, cy - h); path.lineTo(WIDTH - 20f, cy); path.lineTo(WIDTH - 20f - w, cy + h);
        canvas.drawPath(path, pen);
    }

    /** Gestures {@code from}..{@code from + count - 1} in two columns (thumbnail, name, fingers / off). */
    private static void rows(Canvas canvas, Paint paint, SafeBitmapText text, List<DrawGestureStore.Gesture> gestures,
            int from, int count) {
        float columnWidth = (WIDTH - 64f) / SHEET_COLUMNS;
        for (int i = 0; i < count; i++) {
            DrawGestureStore.Gesture gesture = gestures.get(from + i);
            float left = 32f + (i % SHEET_COLUMNS) * columnWidth;
            float top = SHEET_TOP + (i / SHEET_COLUMNS) * SHEET_ROW;
            float cx = left + 38f, cy = top + 40f;
            DrawThumbnail.drawWell(canvas, paint, cx, cy, 36f, DrawThumbnail.GLASSES_RING);  // Ring
            // Each finger's own path when the gesture has them.
            DrawThumbnail.drawGesture(canvas, paint, gesture.samples()[0],
                    gesture.fingerSamples() == null ? null : gesture.fingerSamples()[0], gesture.fingers(), cx, cy, 27f,
                    gesture.enabled() ? MATCH : PodUi.SECONDARY);
            float textLeft = left + 90f, textWidth = columnWidth - 100f;
            text.draw(canvas, paint, text.ellipsize(SafeBitmapText.normalize(gesture.name()), textWidth, 22f, true),
                    textLeft, cy - 4f, 22f, gesture.enabled() ? PodUi.TEXT : PodUi.SECONDARY, Paint.Align.LEFT, true);
            String line = DrawThumbnail.fingersLabel(gesture.fingers()) + (gesture.enabled() ? "" : " · off");
            text.draw(canvas, paint, line, textLeft, cy + 24f, 18f, PodUi.SECONDARY, Paint.Align.LEFT, false);
        }
    }

    /** Compact sheet (800 x 110) when only compact notices can show: the first names in one line. */
    static byte[] compactSheet(Context context, List<DrawGestureStore.Gesture> gestures) {
        if (gestures == null || gestures.isEmpty()) {
            try {
                return CompactGestureNoticeRenderer.render(context, "No drawn gestures yet",
                        "Record them in Toolkit · swipe up or down to close", GestureIconRenderer.Type.DRAW,
                        ControllerFeedbackAssets.DRAW_ACCENT);
            } catch (RuntimeException unavailable) {
                return null;
            }
        }
        // The sheet stays open after lifting, so the compact one says how to close it before the names.
        StringBuilder names = new StringBuilder("Swipe up or down to close");
        int listed = 0;
        for (DrawGestureStore.Gesture gesture : gestures) {
            if (!gesture.enabled()) continue;
            names.append(" · ").append(gesture.name());
            listed++;
            if (names.length() > 160) break;
        }
        try {
            return CompactGestureNoticeRenderer.render(context, "Your gestures (" + gestures.size() + ")",
                    listed == 0 ? "All gestures are off · swipe up or down to close" : names.toString(),
                    GestureIconRenderer.Type.DRAW,
                    ControllerFeedbackAssets.DRAW_ACCENT);
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    private static void card(Canvas canvas, int height, int accent) {
        card(canvas,WIDTH,height,accent);
    }

    private static void card(Canvas canvas, int width, int height, int accent) {
        RectF card = new RectF(INSET + STROKE / 2f, INSET + STROKE / 2f, width - INSET - STROKE / 2f,
                height - INSET - STROKE / 2f);
        Paint shape = new Paint(Paint.ANTI_ALIAS_FLAG);
        shape.setStyle(Paint.Style.FILL);
        shape.setColor(CARD);
        canvas.drawRoundRect(card, RADIUS, RADIUS, shape);
        shape.setStyle(Paint.Style.STROKE);
        shape.setStrokeWidth(STROKE);
        shape.setColor((accent & 0x00FFFFFF) | 0x80000000);
        canvas.drawRoundRect(card, RADIUS, RADIUS, shape);
    }

    private static void divider(Canvas canvas, int height) {
        Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
        line.setStrokeWidth(1f);
        line.setColor(0x33FFFFFF);
        canvas.drawLine(DIVIDER_X, 28f, DIVIDER_X, height - 28f, line);
    }

    private static byte[] png(Bitmap bitmap) {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        return bitmap.compress(Bitmap.CompressFormat.PNG, 100, output) ? output.toByteArray() : null;
    }
}
