package app.inairos.toolkit;

/**
 * The Sketchpad's fill bucket and zoom maths, kept free of Android drawing so they can be checked directly.
 * Pixels are ARGB ints (not premultiplied), as {@code Bitmap.getPixels} gives them.
 */
final class SketchFill {
    private SketchFill() {}

    /** Below this alpha a pixel counts as empty canvas. */
    static final int EMPTY_ALPHA = 96;
    /** How far (sum of red, green and blue differences) a pixel may be from the touched ink to count as the same. */
    static final int COLOR_TOLERANCE = 90;

    /**
     * Fills the area under (x, y) inside the canvas circle with {@code color} and returns how many pixels changed.
     * Empty canvas: the empty area bounded by ink is filled, painted under the edges' soft pixels so no light rim
     * stays. Ink: the touched ink area takes the colour, keeping its own edge softness.
     */
    static int fill(int[] pixels, int width, int height, int x, int y, int color,
            float centerX, float centerY, float radius) {
        if (pixels == null || width <= 0 || height <= 0 || pixels.length < width * height) return 0;
        if (x < 0 || y < 0 || x >= width || y >= height || !inside(x, y, centerX, centerY, radius)) return 0;
        color |= 0xFF000000;
        int seed = pixels[y * width + x];
        boolean empty = alpha(seed) < EMPTY_ALPHA;
        if (!empty && (seed | 0xFF000000) == color && alpha(seed) == 255) return 0;
        boolean[] area = new boolean[width * height];
        int[] stack = new int[width * height];
        int top = 0;
        stack[top++] = y * width + x;
        area[y * width + x] = true;
        while (top > 0) {
            int at = stack[--top];
            int ax = at % width, ay = at / width;
            for (int d = 0; d < 4; d++) {
                int nx = ax + (d == 0 ? 1 : d == 1 ? -1 : 0), ny = ay + (d == 2 ? 1 : d == 3 ? -1 : 0);
                if (nx < 0 || ny < 0 || nx >= width || ny >= height) continue;
                int next = ny * width + nx;
                if (area[next] || !inside(nx, ny, centerX, centerY, radius)) continue;
                if (!same(pixels[next], seed, empty)) continue;
                area[next] = true;
                stack[top++] = next;
            }
        }
        int changed = 0;
        if (empty) {
            // The area and the one-pixel rim around it (the ink's soft edge) get the colour underneath.
            boolean[] rim = new boolean[width * height];
            for (int index = 0; index < area.length; index++) {
                if (!area[index]) continue;
                int ax = index % width, ay = index / width;
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dx = -1; dx <= 1; dx++) {
                        int nx = ax + dx, ny = ay + dy;
                        if (nx < 0 || ny < 0 || nx >= width || ny >= height) continue;
                        if (inside(nx, ny, centerX, centerY, radius)) rim[ny * width + nx] = true;
                    }
                }
            }
            for (int index = 0; index < rim.length; index++) {
                if (!rim[index]) continue;
                int before = pixels[index];
                int after = under(before, color);
                if (after != before) { pixels[index] = after; changed++; }
            }
        } else {
            for (int index = 0; index < area.length; index++) {
                if (!area[index]) continue;
                int before = pixels[index];
                int after = (before & 0xFF000000) | (color & 0x00FFFFFF);
                if (after != before) { pixels[index] = after; changed++; }
            }
        }
        return changed;
    }

    private static boolean inside(int x, int y, float centerX, float centerY, float radius) {
        float dx = x + .5f - centerX, dy = y + .5f - centerY;
        return dx * dx + dy * dy <= radius * radius;
    }

    private static int alpha(int pixel) { return pixel >>> 24; }

    private static boolean same(int pixel, int seed, boolean empty) {
        if (empty) return alpha(pixel) < EMPTY_ALPHA;
        if (alpha(pixel) < EMPTY_ALPHA) return false;
        int difference = Math.abs(((pixel >> 16) & 255) - ((seed >> 16) & 255))
                + Math.abs(((pixel >> 8) & 255) - ((seed >> 8) & 255))
                + Math.abs((pixel & 255) - (seed & 255));
        return difference <= COLOR_TOLERANCE;
    }

    /** {@code pixel} drawn over an opaque {@code color}: the result is opaque. */
    static int under(int pixel, int color) {
        int a = alpha(pixel);
        if (a == 255) return pixel;
        int r = (((pixel >> 16) & 255) * a + ((color >> 16) & 255) * (255 - a)) / 255;
        int g = (((pixel >> 8) & 255) * a + ((color >> 8) & 255) * (255 - a)) / 255;
        int b = ((pixel & 255) * a + (color & 255) * (255 - a)) / 255;
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    /**
     * The canvas point to show at the screen centre so that canvas point (canvasX, canvasY) stays under the screen
     * point (screenX, screenY) at this zoom; kept so the view never leaves the canvas circle.
     */
    static float[] focusFor(float canvasX, float canvasY, float screenX, float screenY, float zoom,
            float centerX, float centerY, float radius) {
        float fx = canvasX - (screenX - centerX) / zoom, fy = canvasY - (screenY - centerY) / zoom;
        float reach = radius - radius / zoom, dx = fx - centerX, dy = fy - centerY;
        float away = (float) Math.hypot(dx, dy);
        if (away > reach) {
            float scale = reach <= 0f ? 0f : reach / away;
            fx = centerX + dx * scale;
            fy = centerY + dy * scale;
        }
        return new float[]{fx, fy};
    }
}
