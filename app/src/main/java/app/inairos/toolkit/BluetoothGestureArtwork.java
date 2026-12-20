package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;

/**
 * Bluetooth Input's D-pad, Media, Volume and Reader pages: what a tap in the center does, and an arrow for each
 * swipe. All arrows are one size and equally far from the center.
 */
final class BluetoothGestureArtwork {
    static final String HINT = "Tap, hold & swipe";
    /** Where an arrow ends: alone, or with an icon beyond it. */
    static final float REACH = 122f, SHORT_REACH = 91f, ICON = 129f;
    static final float HINT_BASELINE = 391f;
    private static final float GLOW = 43f;
    private static final int SWIPE = 0x65e6ff, SCROLL = 0x8fa3b0, INK = 0xffe9fbff, ICON_INK = 0xffdfe8ee, LABEL = 0xffc6d3db;

    private BluetoothGestureArtwork() {}

    static void draw(Context context, Canvas c, Paint p, SafeBitmapText font, int mode, boolean armed, String hint) {
        float x = BluetoothMouseLayout.CENTER, y = BluetoothKeyGestures.CENTER_Y;
        Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
        glow.setShader(new RadialGradient(x, y, GLOW, new int[]{armed ? 0x8c48c9e7 : 0x3a48c9e7,
                armed ? 0x5c48c9e7 : 0x2048c9e7, 0x0048c9e7}, new float[]{0f, .55f, 1f}, Shader.TileMode.CLAMP));
        c.drawCircle(x, y, GLOW, glow);
        boolean sides = mode != BluetoothInputMode.VOLUME;
        boolean icons = mode == BluetoothInputMode.MEDIA || mode == BluetoothInputMode.VOLUME;
        float reach = icons ? SHORT_REACH : REACH;
        for (int degrees = 0; degrees < 360; degrees += 90) {
            boolean upDown = degrees % 180 == 0;
            if (upDown || sides) arrow(c, x, y, degrees, reach, mode == BluetoothInputMode.READER && upDown ? SCROLL : SWIPE);
        }
        switch (mode) {
            case BluetoothInputMode.DPAD -> font.draw(c, p, "OK", x, y + 7.5f, 22f, INK, Paint.Align.CENTER, true);
            case BluetoothInputMode.MEDIA -> {
                int saved = c.save();
                c.translate(x, y); c.scale(.8f, .8f);
                MediaWidgetArtwork.playPause(c, INK, 0f, 0f);
                c.restoreToCount(saved);
                MediaWidgetArtwork.track(c, ICON_INK, x, y - ICON + 4f, -1);
                MediaWidgetArtwork.track(c, ICON_INK, x, y + ICON - 4f, 1);
                MediaWidgetArtwork.seek(c, ICON_INK, x - ICON, y, -1);
                MediaWidgetArtwork.seek(c, ICON_INK, x + ICON, y, 1);
            }
            case BluetoothInputMode.VOLUME -> {
                int saved = c.save();
                c.translate(x, y); c.scale(1.35f, 1.35f);
                RemoteFace.glyphSpeaker(c, p, .5f, 0f, false, INK);
                c.restoreToCount(saved);
                Paint line = PodKeyArtwork.line(ICON_INK, 2.8f);
                float up = y - ICON + 3f, down = y + ICON - 3f;
                c.drawLine(x - 9f, up, x + 9f, up, line);
                c.drawLine(x, up - 9f, x, up + 9f, line);
                c.drawLine(x - 9f, down, x + 9f, down, line);
            }
            default -> {
                int saved = c.save();
                c.translate(x, y - 1f); c.scale(1.9f, 1.9f);
                BluetoothMouseArtwork.guide(context, c, 0f, 0f, INK);
                c.restoreToCount(saved);
                font.draw(c, p, "Next page", x - 104f, y + 33f, 13f, LABEL, Paint.Align.CENTER, false);
                font.draw(c, p, "Previous", x + 104f, y + 33f, 13f, LABEL, Paint.Align.CENTER, false);
            }
        }
        p.setStyle(Paint.Style.FILL);
        font.draw(c, p, hint, x, HINT_BASELINE, 13f, armed ? PodUi.ACTIVE : 0xffa6bbc5, Paint.Align.CENTER, armed);
    }

    /** Three arrowheads that get brighter toward the swipe. */
    private static void arrow(Canvas c, float x, float y, int degrees, float reach, int color) {
        int saved = c.save();
        c.translate(x, y); c.rotate(degrees);
        int[] strength = {0xff, 0x8c, 0x3e};
        for (int i = 2; i >= 0; i--) PodKeyArtwork.chevron(c, 0f, -reach + i * 15f, 0, 1.85f, strength[i] << 24 | color, 2.7f);
        c.restoreToCount(saved);
    }
}