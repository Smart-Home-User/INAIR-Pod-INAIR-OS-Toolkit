package app.inairos.toolkit;

import android.graphics.Canvas;
import android.graphics.Paint;

/** Font-free controls, also used for pressed feedback in the privileged Pod layer. */
final class MediaWidgetArtwork {
    private MediaWidgetArtwork() {}

    static void controls(Canvas canvas, long flags, boolean available, int pressed) {
        boolean split = MediaWidgetLayout.separatePlayPause(flags);
        for (int action = 1; action <= 5; action++) {
            if (action == 1 && split || (action == 2 || action == 3) && !MediaWidgetLayout.tracks(flags)) continue;
            button(canvas, action, flags, available && MediaWidgetLayout.enabled(action, flags), pressed == action);
        }
        if (split) separate(canvas, available ? flags : 0L, pressed);
    }

    /** The pressed state of one control, drawn over the page that is already showing. */
    static void pressed(Canvas canvas, long flags, int action) {
        if (action == MediaWidgetLayout.PLAY || action == MediaWidgetLayout.PAUSE) separate(canvas, flags, action);
        else button(canvas, action, flags, MediaWidgetLayout.enabled(action, flags), true);
    }

    private static void button(Canvas canvas, int action, long flags, boolean enabled, boolean pressed) {
        float x = MediaWidgetLayout.x(action, flags), y = MediaWidgetLayout.y(action, flags), size = 2 * MediaWidgetLayout.radius(action);
        if (action == 1) {
            PodKeyArtwork.blue(canvas, x, y, size, size, enabled, pressed);
            int color = enabled ? PodKeyArtwork.PLAY : PodKeyArtwork.GLYPH_OFF;
            // Combined toggle stays truthful when TV remotes don't report playback state.
            playPause(canvas, color, x, y);
            return;
        }
        PodKeyArtwork.key(canvas, x, y, size, size, enabled, pressed);
        int color = enabled ? PodKeyArtwork.GLYPH : PodKeyArtwork.GLYPH_OFF;
        int way = action == 2 || action == 4 ? -1 : 1;
        if (action >= 4) seek(canvas, color, x, y, way); else track(canvas, color, x, y, way);
    }
    static void playPause(Canvas canvas, int color, float x, float y) {
        PodKeyArtwork.triangle(canvas, color, x - 17.5f, y - 12.5f, x - 17.5f, y + 12.5f, x - 2.5f, y);
        PodKeyArtwork.bar(canvas, color, x + 7.5f, y, 5f, 27f);
        PodKeyArtwork.bar(canvas, color, x + 17f, y, 5f, 27f);
    }
    /** Rewind or fast forward. */
    static void seek(Canvas canvas, int color, float x, float y, int way) {
        for (float at : new float[]{-6.1f, 4.7f})
            PodKeyArtwork.triangle(canvas, color, x + way * (at - 3.6f), y - 6.8f, x + way * (at - 3.6f), y + 6.8f, x + way * (at + 5f), y);
    }
    /** Previous or next. */
    static void track(Canvas canvas, int color, float x, float y, int way) {
        x -= way * 1.2f;
        PodKeyArtwork.triangle(canvas, color, x - way * 5.6f, y - 6.2f, x - way * 5.6f, y + 6.2f, x + way * 3.4f, y);
        PodKeyArtwork.bar(canvas, color, x + way * 7.4f, y, 2.6f, 15f);
    }

    /** One capsule with Play on the left and Pause on the right, for receivers that don't report what is playing. */
    private static void separate(Canvas canvas, long flags, int pressed) {
        float x = MediaWidgetLayout.CENTER_X, y = MediaWidgetLayout.CENTER_Y;
        float w = MediaWidgetLayout.SPLIT_WIDTH, h = MediaWidgetLayout.SPLIT_HEIGHT;
        boolean play = MediaWidgetLayout.enabled(MediaWidgetLayout.PLAY, flags);
        boolean pause = MediaWidgetLayout.enabled(MediaWidgetLayout.PAUSE, flags);
        PodKeyArtwork.blue(canvas, x, y, w, h, play || pause, false);
        if (pressed == MediaWidgetLayout.PLAY && play || pressed == MediaWidgetLayout.PAUSE && pause) {
            int saved = canvas.save();
            float left = pressed == MediaWidgetLayout.PLAY ? x - w : x;
            canvas.clipRect(left, y - h, left + w, y + h);
            PodKeyArtwork.blue(canvas, x, y, w, h, true, true);
            canvas.restoreToCount(saved);
        }
        Paint divider = PodKeyArtwork.line(play || pause ? 0x8f9fbccb : 0xff252e35, 1.2f);
        canvas.drawLine(x, y - 20f, x, y + 20f, divider);
        PodKeyArtwork.triangle(canvas, play ? PodKeyArtwork.PLAY : PodKeyArtwork.GLYPH_OFF, x - 38f, y - 10f, x - 38f, y + 10f, x - 25f, y);
        int color = pause ? PodKeyArtwork.PLAY : PodKeyArtwork.GLYPH_OFF;
        PodKeyArtwork.bar(canvas, color, x + 27f, y, 5f, 23f);
        PodKeyArtwork.bar(canvas, color, x + 37f, y, 5f, 23f);
    }

    /** Opens the TV remote for the device that is playing. */
    static void remote(Canvas canvas, Paint paint, String[] state) {
        if (!MediaWidgetLayout.remote(state)) return;
        int saved = canvas.save();
        canvas.translate(MediaWidgetLayout.remoteX(state), MediaWidgetLayout.remoteY(state));
        float scale = MediaWidgetLayout.remoteButtonsOnly(state) ? 1f : .92f;
        canvas.scale(scale, scale);
        PodKeyArtwork.chevron(canvas, -13f, 0f, -90, .85f, PodUi.CYAN, 2.6f);
        RemoteHubSymbols.remote(canvas, paint, 7f, 0f, PodUi.CYAN);
        canvas.restoreToCount(saved);
    }
}
