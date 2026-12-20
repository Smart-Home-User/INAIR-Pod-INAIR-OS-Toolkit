package app.inairos.toolkit;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;

/**
 * Paint only, for the Widget setup page (page 15). Parent owns background, heading, back chevron, status row and
 * page indicator. Rectangles come from {@link PodWidgetSetupLayout}; text goes through {@link SafeBitmapText} only.
 */
final class PodWidgetSetupArtwork {
    private PodWidgetSetupArtwork() { }

    static void draw(Canvas canvas, Paint paint, SafeBitmapText font, PodSettingsState state, int pressedAction) {
        if (canvas == null || paint == null || font == null) return;
        if (state == null) state = PodSettingsState.initial();
        caption(canvas, paint, font, PodWidgetSetupLayout.CAPTION_AWAKE, PodWidgetSetupLayout.AWAKE_CAPTION_BASELINE);
        PodSettingsArtwork.checkRow(canvas, paint, font, PodWidgetSetupLayout.bounds(PodWidgetSetupLayout.AWAKE_DEBUGGING),
                PodSettingsLayout.LABEL_DEBUGGING, state.debuggingAwake, pressedAction == PodWidgetSetupLayout.AWAKE_DEBUGGING);
        PodSettingsArtwork.checkRow(canvas, paint, font, PodWidgetSetupLayout.bounds(PodWidgetSetupLayout.AWAKE_UTILITIES),
                PodSettingsLayout.LABEL_UTILITIES, state.utilitiesAwake, pressedAction == PodWidgetSetupLayout.AWAKE_UTILITIES);
        PodSettingsArtwork.checkRow(canvas, paint, font, PodWidgetSetupLayout.bounds(PodWidgetSetupLayout.AWAKE_REMOTE),
                PodSettingsLayout.LABEL_REMOTE, state.remoteControlsAwake, pressedAction == PodWidgetSetupLayout.AWAKE_REMOTE);
        // Status row choice above the page indicator.
        caption(canvas, paint, font, PodWidgetSetupLayout.CAPTION_STATUS, PodWidgetSetupLayout.STATUS_CAPTION_BASELINE);
        choice(canvas, paint, font, PodWidgetSetupLayout.STATUS_ALWAYS, PodWidgetSetupLayout.statusAction(state.statusMode), pressedAction);
        caption(canvas, paint, font, PodWidgetSetupLayout.CAPTION_INDICATOR, PodWidgetSetupLayout.INDICATOR_CAPTION_BASELINE);
        choice(canvas, paint, font, PodWidgetSetupLayout.INDICATOR_ALWAYS, PodWidgetSetupLayout.indicatorAction(state.indicatorMode), pressedAction);
        caption(canvas,paint,font,WidgetCloseButton.TITLE,317f);
        choice(canvas,paint,font,PodWidgetSetupLayout.CLOSE_TOUCH,PodWidgetSetupLayout.CLOSE_TOUCH+state.closeMode,pressedAction);
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(null);
    }

    /** Size of the Screenshot & camera styles title: the page title size, smaller only to fit. */
    static float captureTitleSize(SafeBitmapText font) {
        float size = WidgetPages.TITLE_SIZE;
        while (size > PodWidgetSetupLayout.CAPTURE_TITLE_MIN
                && font.width(PodWidgetSetupLayout.CAPTURE_TITLE, size, true) > PodWidgetSetupLayout.CAPTURE_TITLE_ROOM)
            size -= .5f;
        return size;
    }

    static void drawCapture(Canvas canvas, Paint paint, SafeBitmapText font, PodSettingsState state, int pressed) {
        caption(canvas, paint, font, "Pod screenshots", 130f);
        choice(canvas, paint, font, PodWidgetSetupLayout.SHOTS_OFF, PodWidgetSetupLayout.shotsAction(state.screenshotMode), pressed);
        if (state.screenshotMode != WidgetScreenshotSettings.MODE_OFF)
            font.draw(canvas, paint, PodWidgetSetupLayout.SHOTS_HINT, 208f, 193f, 11f, PodUi.SECONDARY, Paint.Align.CENTER, false);
        caption(canvas, paint, font, "USB camera photos & videos", 231f);
        choice(canvas, paint, font, PodWidgetSetupLayout.CAMERA_FULL, PodWidgetSetupLayout.CAMERA_FULL + state.cameraStyle, pressed);
    }

    private static void caption(Canvas c, Paint p, SafeBitmapText font, String text, float baseline) {
        font.draw(c, p, text, PodWidgetSetupLayout.CAPTION_X, baseline, PodWidgetSetupLayout.CAPTION_SIZE,
                PodUi.SECONDARY, Paint.Align.LEFT, false);
    }

    /** One rounded outline split in three; the selected part is filled blue-tinted with white text. */
    private static void choice(Canvas c, Paint p, SafeBitmapText font, int first, int selected, int pressed) {
        float[] whole = PodWidgetSetupLayout.choiceAt(first);
        RectF outline = new RectF(whole[0], whole[1], whole[2], whole[3]);
        float radius = PodWidgetSetupLayout.CHOICE_RADIUS;
        PodSettingsArtwork.fillAndEdge(c, p, outline, radius, PodWidgetControlPalette.FILL, PodWidgetControlPalette.BORDER, 1.5f);
        String[] labels = first == PodWidgetSetupLayout.CLOSE_TOUCH ? WidgetCloseButton.LABELS
                : first == PodWidgetSetupLayout.STATUS_ALWAYS ? PodWidgetSetupLayout.STATUS_LABELS
                : first == PodWidgetSetupLayout.INDICATOR_ALWAYS ? PodWidgetSetupLayout.INDICATOR_LABELS
                : first == PodWidgetSetupLayout.CAMERA_FULL ? PodWidgetSetupLayout.CAMERA_LABELS : PodWidgetSetupLayout.SHOTS_LABELS;
        // One size for the whole row, small enough for its longest label ("With Pod frame"), bold width.
        float size = PodWidgetSetupLayout.CHOICE_TEXT_SIZE;
        for (int i = 0; i < labels.length; i++) {
            float[] b = PodWidgetSetupLayout.bounds(first + i);
            float room = b[2] - b[0] - 16f;
            while (size > PodWidgetSetupLayout.CHOICE_TEXT_MIN && font.width(labels[i], size, true) > room) size -= .5f;
        }
        for (int i = 0; i < labels.length; i++) {
            int action = first + i;
            float[] b = PodWidgetSetupLayout.bounds(action);
            RectF part = new RectF(b[0] + 3f, b[1] + 3f, b[2] - 3f, b[3] - 3f);
            boolean on = action == selected, down = action == pressed;
            if (on || down) {
                p.setShader(null);
                p.setStyle(Paint.Style.FILL);
                p.setColor(on ? PodWidgetControlPalette.SELECTED_FILL : PodWidgetControlPalette.PRESSED_FILL);
                c.drawRoundRect(part, radius - 3f, radius - 3f, p);
                if (on) {
                    PodSettingsArtwork.stroke(p, PodUi.ACTIVE, 1.2f);
                    c.drawRoundRect(part, radius - 3f, radius - 3f, p);
                    p.setStyle(Paint.Style.FILL);
                }
            }
            if (i > 0 && !on && action - 1 != selected) {
                PodSettingsArtwork.stroke(p, PodWidgetControlPalette.BORDER, 1f);
                c.drawLine(b[0], b[1] + 8f, b[0], b[3] - 8f, p);
                p.setStyle(Paint.Style.FILL);
            }
            String text = font.ellipsize(labels[i], part.width() - 6f, size, on);
            font.draw(c, p, text, part.centerX(), part.centerY() - font.bounds(text, size, false).centerY(), size,
                    on ? PodUi.TEXT : PodUi.SECONDARY, Paint.Align.CENTER, on);
        }
    }
}
