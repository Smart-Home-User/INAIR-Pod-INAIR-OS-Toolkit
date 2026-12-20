package app.inairos.toolkit;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.view.View;

/** Measures, from drawn pixels, how far a control's hover highlight sits from the middle of what it highlights. */
final class HighlightCenter {
    private HighlightCenter() {}

    /** {dx, dy, highlight width, height, content width, height} in pixels; null when no separate highlight is drawn. */
    static float[] measure(View view) {
        int room = PodUi.dp(view.getContext(), 14);
        boolean was = view.isHovered();
        Rect ink = drawn(view, room, false), lit = drawn(view, room, true);
        view.setHovered(was);
        view.refreshDrawableState();
        view.jumpDrawablesToCurrentState();
        if (ink == null || lit == null || lit.equals(ink)) return null;
        return new float[]{lit.exactCenterX() - ink.exactCenterX(), lit.exactCenterY() - ink.exactCenterY(),
                lit.width(), lit.height(), ink.width(), ink.height()};
    }

    private static Rect drawn(View view, int room, boolean hovered) {
        view.setHovered(hovered);
        view.refreshDrawableState();
        view.jumpDrawablesToCurrentState();
        int w = view.getWidth() + 2 * room, h = view.getHeight() + 2 * room;
        Bitmap image = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(image);
        canvas.translate(room, room);
        view.draw(canvas);
        int[] row = new int[w];
        Rect box = null;
        for (int y = 0; y < h; y++) {
            image.getPixels(row, 0, w, 0, y, w, 1);
            for (int x = 0; x < w; x++) {
                if ((row[x] >>> 24) <= 10) continue;
                if (box == null) box = new Rect(x, y, x + 1, y + 1); else box.union(x, y);
                if (x + 1 > box.right) box.right = x + 1;
                if (y + 1 > box.bottom) box.bottom = y + 1;
            }
        }
        image.recycle();
        return box;
    }
}
