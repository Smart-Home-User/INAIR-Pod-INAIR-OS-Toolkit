package app.inairos.toolkit;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;

/**
 * Paint only. Parent supplies its background, heading, native chrome and actual checkbox state.
 * Every rectangle comes from {@link RemoteControlsLayout}, which also performs hit testing.
 * Fills/edges use the shared Pod control palette; text and icons are fully opaque.
 */
final class RemoteControlsArtwork {
    private static final float TITLE_SIZE = 15f, SUBTITLE_SIZE = 12f;
    /** Trackpad, Air mouse, D-pad, Media, Volume, Reader. */
    static final String BLUETOOTH_SUBTITLE = "Mouse, D-pad and more";
    static final String MEDIA_SUBTITLE = "Play, pause, skip & rewind";
    /** The subtitle's room on its 140 px card. */
    static final float SUBTITLE_WIDTH = RemoteControlsLayout.BLUETOOTH_RIGHT - RemoteControlsLayout.BLUETOOTH_LEFT - 4f;
    private RemoteControlsArtwork() {}

    static float subtitleSize(SafeBitmapText font, String subtitle, float width) {
        float measured = font.width(subtitle, SUBTITLE_SIZE, false);
        return measured > width ? SUBTITLE_SIZE * width / measured : SUBTITLE_SIZE;
    }

    static void draw(Canvas canvas, Paint paint, SafeBitmapText font, boolean keepAwake, int pressedAction) {
        if (canvas == null || paint == null || font == null) return;
        String description = "Control your computer, TV and other devices.";
        font.draw(canvas, paint, font.ellipsize(description, RemoteControlsLayout.DESCRIPTION_WIDTH, 12f, false),
                208f, RemoteControlsLayout.DESCRIPTION_BASELINE, 12f, PodUi.SECONDARY, Paint.Align.CENTER, false);
        accentArc(canvas, paint);
        card(canvas, paint, font, RemoteControlsLayout.OPEN_BLUETOOTH, "Bluetooth Input",
                BLUETOOTH_SUBTITLE, pressedAction == RemoteControlsLayout.OPEN_BLUETOOTH);
        card(canvas, paint, font, RemoteControlsLayout.OPEN_MEDIA, "Media Controls",
                MEDIA_SUBTITLE, pressedAction == RemoteControlsLayout.OPEN_MEDIA);
        card(canvas, paint, font, RemoteControlsLayout.OPEN_TV, "Remotes",
                "TVs, streamers & IR devices", pressedAction == RemoteControlsLayout.OPEN_TV);
        footer(canvas, paint, font, keepAwake, pressedAction == RemoteControlsLayout.TOGGLE_AWAKE);
    }

    /** Child Menu uses the shared visible edge alignment. */
    static void drawMenu(Canvas canvas, Paint paint, SafeBitmapText font, boolean pressed) {
        if (canvas == null || paint == null || font == null) return;
        WidgetNavigationGlyphs.drawMenuLabel(canvas, paint, font, pressed ? PodUi.TEXT : PodUi.CYAN);
        paint.setStyle(Paint.Style.FILL);
    }

    private static void card(Canvas c, Paint p, SafeBitmapText font, int action, String title,
            String subtitle, boolean pressed) {
        float[] b = RemoteControlsLayout.card(action);
        if (b == null) return;
        RectF r = new RectF(b[0], b[1], b[2], b[3]);
        float cx = r.centerX(), cy = action == RemoteControlsLayout.OPEN_TV ? 276f : RemoteControlsLayout.ICON_CY, radius = RemoteControlsLayout.ICON_RADIUS;
        if (pressed) {
            // Soft pad over the whole touch target, then a halo around the medallion.
            p.setShader(null);
            p.setStyle(Paint.Style.FILL);
            p.setColor(PodWidgetControlPalette.tint(0x65E6FF, 0x1E));
            c.drawRoundRect(r, RemoteControlsLayout.CARD_RADIUS, RemoteControlsLayout.CARD_RADIUS, p);
            stroke(p, PodWidgetControlPalette.tint(0x65E6FF, 0x66), 3f);
            c.drawCircle(cx, cy, radius + 6f, p);
        }
        // Depth: a dark shadow disc below, the shared fill disc, a fine inner ring and the edge.
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0x55000000);
        c.drawCircle(cx, cy + 3f, radius, p);
        p.setColor(pressed ? PodWidgetControlPalette.PRESSED_FILL : PodWidgetControlPalette.FILL);
        c.drawCircle(cx, cy, radius, p);
        stroke(p, pressed ? PodWidgetControlPalette.tint(0x65E6FF, 0x77) : PodWidgetControlPalette.tint(0x647C8A, 0x55), 1f);
        c.drawCircle(cx, cy, radius - 6f, p);
        stroke(p, pressed ? PodWidgetControlPalette.PRESSED_BORDER : PodWidgetControlPalette.BORDER, 1.5f);
        c.drawCircle(cx, cy, radius - .75f, p);
        p.setStyle(Paint.Style.FILL);

        int ink = pressed ? PodUi.TEXT : PodUi.CYAN;
        c.save();
        c.scale(.91f, .91f, cx, cy);
        if (action == RemoteControlsLayout.OPEN_BLUETOOTH) {
            // Bluetooth Input's icon, a D-pad with a mouse and a pointer.
            int saved = c.save();
            c.translate(cx, cy);
            BluetoothInputIcon.draw(c, p, 36f, ink, MEDALLION);  // as heavy as Media's play icon beside it
            c.restoreToCount(saved);
            p.setStyle(Paint.Style.FILL);
        }
        else if(action == RemoteControlsLayout.OPEN_TV) RemoteHubSymbols.remote(c,p,cx,cy,ink);
        else mediaIcon(c, p, cx, cy, ink);
        c.restore();

        float width = r.width() - 4f;
        font.draw(c, p, font.ellipsize(title, width, TITLE_SIZE, true), cx,
                cy + 47f, TITLE_SIZE, PodUi.TEXT, Paint.Align.CENTER, true);
        float size = subtitleSize(font, subtitle, width);
        font.draw(c, p, subtitle, cx, cy + 64f, size,
                pressed ? PodUi.TEXT : PodUi.SECONDARY, Paint.Align.CENTER, false);
        p.setStyle(Paint.Style.FILL);
    }

    /** Faint connector with clear space around each medallion and its pressed halo. */
    private static void accentArc(Canvas c, Paint p) {
        float cx = RemoteControlsLayout.ARC_CX, cy = RemoteControlsLayout.ARC_CY, r = RemoteControlsLayout.ARC_RADIUS;
        int saved = c.save();
        Path clear = new Path();
        float clearance = RemoteControlsLayout.ICON_RADIUS + 9f;
        clear.addCircle(RemoteControlsLayout.BLUETOOTH_ICON_CX, RemoteControlsLayout.ICON_CY,
                clearance, Path.Direction.CW);
        clear.addCircle(RemoteControlsLayout.MEDIA_ICON_CX, RemoteControlsLayout.ICON_CY,
                clearance, Path.Direction.CW);
        clear.addCircle(cx,276f,clearance,Path.Direction.CW);
        c.clipOutPath(clear);
        c.clipOutRect(52f,192f,364f,230f);
        stroke(p, 0xFF344C59, 1.5f);
        c.drawCircle(cx, cy, r, p);
        c.restoreToCount(saved);
        p.setStyle(Paint.Style.FILL);
    }

    private static void footer(Canvas c, Paint p, SafeBitmapText font, boolean keepAwake, boolean pressed) {
        float size = RemoteControlsLayout.FOOTER_TEXT_SIZE;
        String label = RemoteControlsLayout.AWAKE_LABEL;
        float textOffset = 24f; // 18 px checkbox and a 6 px gap.
        float available = RemoteControlsLayout.FOOTER_CONTENT_WIDTH - textOffset;
        float measured = font.width(label, size, false);
        if (measured > available) size *= available / measured;
        float left = RemoteControlsLayout.FOOTER_CENTER_X - (textOffset + font.width(label, size, false)) * .5f;
        float cy = RemoteControlsLayout.FOOTER_CENTER_Y;
        RectF box = new RectF(left, cy - 9f, left + 18f, cy + 9f);
        int edge = keepAwake || pressed ? PodUi.ACTIVE : PodUi.SECONDARY;
        fillAndEdge(c, p, new RectF(box.left + .75f, box.top + .75f, box.right - .75f, box.bottom - .75f), 3f,
                keepAwake ? PodWidgetControlPalette.SELECTED_FILL
                        : pressed ? PodWidgetControlPalette.PRESSED_FILL : PodWidgetControlPalette.FILL, edge);
        if (keepAwake) {
            Path check = new Path();
            check.moveTo(left + 4f, cy - 1f); check.lineTo(left + 8f, cy + 3f); check.lineTo(left + 15f, cy - 5f);
            stroke(p, PodUi.TEXT, 1.8f);
            c.drawPath(check, p);
        }
        p.setStyle(Paint.Style.FILL);
        font.draw(c, p, label, left + textOffset, cy - font.bounds(label, size, false).centerY(), size,
                PodUi.SECONDARY, Paint.Align.LEFT, false);
    }

    /** About the medallion's colour behind the icon, for the pointer's separating outline. */
    private static final int MEDALLION = android.graphics.Color.rgb(24, 34, 43);

    private static void mediaIcon(Canvas c, Paint p, float x, float y, int color) {
        stroke(p, color, 2f);
        c.drawCircle(x, y, 16f, p);
        p.setStyle(Paint.Style.FILL);
        p.setColor(color);
        Path play = new Path();
        play.moveTo(x - 4f, y - 8f); play.lineTo(x + 9f, y); play.lineTo(x - 4f, y + 8f); play.close();
        c.drawPath(play, p);
    }

    /** Translucent fill plus an edge centred half a stroke inside the bounds, matching the hit shape. */
    private static void fillAndEdge(Canvas c, Paint p, RectF r, float radius, int fill, int edge) {
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(fill);
        c.drawRoundRect(r, radius, radius, p);
        float half = .75f;
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.5f);
        p.setColor(edge);
        c.drawRoundRect(new RectF(r.left + half, r.top + half, r.right - half, r.bottom - half),
                Math.max(0f, radius - half), Math.max(0f, radius - half), p);
        p.setStyle(Paint.Style.FILL);
    }

    private static void stroke(Paint p, int color, float width) {
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(width);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setColor(color);
    }
}
