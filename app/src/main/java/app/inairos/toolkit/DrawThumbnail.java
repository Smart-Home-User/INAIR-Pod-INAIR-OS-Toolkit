package app.inairos.toolkit;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;

/**
 * Draws a gesture's shape: the path, a filled dot where it starts, an arrowhead where it ends (shapes are
 * matched in the drawn direction) and, for two or more fingers, the finger count in a small badge at the start.
 * Used by the glasses cards (PNG) and the settings screens.
 */
final class DrawThumbnail {
    private DrawThumbnail() { }

    /** The start dot is white with a coloured border; the finger count inside is dark. */
    static final int START_FILL = 0xFFF5F7FA, START_TEXT = 0xFF0E1116;

    /**
     * The dark circle a gesture is drawn
     * in and its ring. The ring has one width at every size ({@link #RING_DP} on the app's pages, {@link #GLASSES_RING}
     * px on the glasses' cards); it was 2% of the radius, so the 52-64 dp pictures had a faint 1 px line and the
     * glasses' pictures none. Drawn inside the circle; leaves the paint filling.
     */
    static final int WELL = 0xFF0E1116, WELL_RING = 0xFF2F343C;
    static final float RING_DP = 1.75f, GLASSES_RING = 2f;

    static void drawWell(Canvas canvas, Paint paint, float cx, float cy, float radius, float ring) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(WELL);
        canvas.drawCircle(cx, cy, radius, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(ring);
        paint.setColor(WELL_RING);
        canvas.drawCircle(cx, cy, radius - ring / 2f, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    /** {@code xy} is a normalized sample or raw Pod points; it is fitted into the circle (cx, cy, radius). */
    static void draw(Canvas canvas, Paint paint, float[] xy, int fingers, float cx, float cy, float radius, int color) {
        float[] points = xy != null && xy.length == DrawGestureMatcher.POINTS * 2 ? xy : DrawGestureMatcher.normalize(xy);
        if (points == null || points.length < 4) return;
        float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE, maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
        for (int i = 0; i + 1 < points.length; i += 2) {
            minX = Math.min(minX, points[i]); maxX = Math.max(maxX, points[i]);
            minY = Math.min(minY, points[i + 1]); maxY = Math.max(maxY, points[i + 1]);
        }
        float size = Math.max(maxX - minX, maxY - minY);
        if (!(size > 0f)) return;
        float scale = radius * 1.25f / size; // the shape's box fits inside the circle with a margin
        float ox = cx - (minX + maxX) / 2f * scale, oy = cy - (minY + maxY) / 2f * scale;
        render(canvas, paint, points, scale, ox, oy, fingers, radius, color, true);
    }

    /**
     * Raw Pod points (0..416) drawn where they lie on the Pod's round screen (live preview).
     * The Pod's screen maps onto an inner circle that leaves room for the start dot and the
     * arrowhead, and points are kept inside the Pod's circle; a drawing started at the Pod's edge used to put its dot
     * and arrow outside the preview circle, where they were cut off.
     */
    static void drawPod(Canvas canvas, Paint paint, float[] pod, int fingers, float cx, float cy, float radius, int color,
            boolean arrow) {
        if (pod == null || pod.length < 2) return;
        float scale = podInnerRadius(radius, fingers) / 208f;
        if (pod.length < 4) pod = new float[]{pod[0], pod[1], pod[0], pod[1]};
        render(canvas, paint, clampToPod(pod), scale, cx - 208f * scale, cy - 208f * scale, fingers, radius, color, arrow);
    }

    /** The radius the Pod's 208 px circle maps to, so the start dot and arrowhead stay inside {@code radius}. */
    static float podInnerRadius(float radius, int fingers) {
        float stroke = Math.max(2f, radius * 0.11f);
        float margin = stroke * (fingers > 1 ? 2.9f : 2.1f) + 1f;
        return Math.max(radius * 0.5f, radius - margin);
    }

    /** A copy with every point moved inside the Pod's round screen (centre 208,208, radius 208). */
    static float[] clampToPod(float[] pod) {
        float[] out = pod.clone();
        clampInPlace(out, out.length);
        return out;
    }

    private static void clampInPlace(float[] out, int length) {
        for (int i = 0; i + 1 < length; i += 2) {
            float dx = out[i] - 208f, dy = out[i + 1] - 208f;
            double d = Math.hypot(dx, dy);
            if (d > 208d) {
                float k = (float) (208d / d);
                out[i] = 208f + dx * k;
                out[i + 1] = 208f + dy * k;
            }
        }
    }

    /** One per active preview. Process fingers back to front, reusing the same scratch storage. */
    static final class LiveStroke {
        private final Path path = new Path();
        private float[] points = new float[64];

        void draw(Canvas canvas, Paint paint, float[] midpoint, float[][] fingers, int count,
                float cx, float cy, float radius, int color, boolean finished) {
            boolean separate = fingers != null && count > 1;
            float scale = podInnerRadius(radius, separate ? 1 : count) / 208f;
            float ox = cx - 208f * scale, oy = cy - 208f * scale;
            for (int i = separate ? fingers.length - 1 : 0; i >= 0; i--) {
                float[] source = separate ? fingers[i] : midpoint;
                if (source == null || source.length < 2) continue;
                int length = source.length;
                if (points.length < length + 2) points = new float[Math.max(length + 2, points.length * 2)];
                System.arraycopy(source, 0, points, 0, length);
                if (!finished) length = DrawLivePrediction.append(points, length);
                if (!separate && length < 4) {
                    points[2] = points[0]; points[3] = points[1];
                    length = 4;
                }
                clampInPlace(points, length);
                int shade = separate ? fingerColor(color, i) : color;
                if (separate) {
                    float stroke = Math.max(2f, radius * 0.11f);
                    float distance = 0f;
                    for (int k = 2; k + 1 < length && distance * scale < stroke * 1.2f; k += 2)
                        distance += (float) Math.hypot(points[k] - points[k - 2], points[k + 1] - points[k - 1]);
                    if (distance * scale < stroke * 1.2f) {
                        holdRing(canvas, paint, ox + points[0] * scale, oy + points[1] * scale, stroke, shade);
                        continue;
                    }
                }
                render(canvas, paint, points, scale, ox, oy, separate ? 0 : count, radius, shade, finished, length, path);
            }
        }
    }

    private static void render(Canvas canvas, Paint paint, float[] points, float scale, float ox, float oy, int fingers,
            float radius, int color, boolean withArrow) {
        render(canvas, paint, points, scale, ox, oy, fingers, radius, color, withArrow, points.length, new Path());
    }

    private static void render(Canvas canvas, Paint paint, float[] points, float scale, float ox, float oy, int fingers,
            float radius, int color, boolean withArrow, int length, Path path) {
        Paint.Style style = paint.getStyle();
        float width = paint.getStrokeWidth();
        int previous = paint.getColor();
        Paint.Cap cap = paint.getStrokeCap();
        Paint.Join join = paint.getStrokeJoin();
        float stroke = Math.max(2f, radius * 0.11f);
        paint.setColor(color);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(stroke);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        path.rewind();
        path.moveTo(ox + points[0] * scale, oy + points[1] * scale);
        for (int i = 2; i + 1 < length; i += 2) path.lineTo(ox + points[i] * scale, oy + points[i + 1] * scale);
        canvas.drawPath(path, paint);
        // Arrowhead along the last segment that has length.
        int n = length / 2;
        float ex = ox + points[(n - 1) * 2] * scale, ey = oy + points[(n - 1) * 2 + 1] * scale;
        float bx = ex, by = ey;
        for (int i = n - 2; i >= 0; i--) {
            bx = ox + points[i * 2] * scale; by = oy + points[i * 2 + 1] * scale;
            if (Math.hypot(ex - bx, ey - by) > stroke * 1.5f) break;
        }
        if (withArrow && Math.hypot(ex - bx, ey - by) > 0.5f) {
            double angle = Math.atan2(ey - by, ex - bx);
            float head = stroke * 2.4f;
            path.rewind();
            path.moveTo((float) (ex - head * Math.cos(angle - 0.5)), (float) (ey - head * Math.sin(angle - 0.5)));
            path.lineTo(ex, ey);
            path.lineTo((float) (ex - head * Math.cos(angle + 0.5)), (float) (ey - head * Math.sin(angle + 0.5)));
            canvas.drawPath(path, paint);
        }
        // Start: 840 a white dot with a border in the gesture's colour, so "start here" stands out from the
        // line (839 was a dark ring); the finger count is a dark path inside when more than one.
        float sx = ox + points[0] * scale, sy = oy + points[1] * scale;
        // Fingers == 0 is one finger of a multi-finger gesture: a smaller start dot (fingers often start close
        // together, as in a pinch) and no count.
        float ring = fingers > 1 ? stroke * 2.4f : fingers == 0 ? stroke * 1.15f : stroke * 1.6f;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(START_FILL);
        canvas.drawCircle(sx, sy, ring, paint);
        paint.setColor(color);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1.5f, stroke * 0.7f));
        canvas.drawCircle(sx, sy, ring, paint);
        // The isolated helper can abort inside native font lookup. Reuse the stroke path
        // for the two possible multi-finger counts, including legacy midpoint traces.
        if (fingers == 2 || fingers == 3) {
            paint.setColor(START_TEXT);
            paint.setStrokeWidth(ring * .18f);
            path.rewind();
            path.moveTo(sx - .30f * ring, sy - .28f * ring);
            path.cubicTo(sx - .18f * ring, sy - .63f * ring, sx + .32f * ring, sy - .55f * ring,
                    sx + .30f * ring, sy - .23f * ring);
            if (fingers == 2) {
                path.quadTo(sx + .30f * ring, sy - .06f * ring, sx - .30f * ring, sy + .46f * ring);
                path.lineTo(sx + .31f * ring, sy + .46f * ring);
            } else {
                path.quadTo(sx + .28f * ring, sy, sx - .04f * ring, sy);
                path.cubicTo(sx + .57f * ring, sy, sx + .29f * ring, sy + .77f * ring,
                        sx - .30f * ring, sy + .37f * ring);
            }
            canvas.drawPath(path, paint);
        }
        paint.setStyle(style);
        paint.setStrokeWidth(width);
        paint.setColor(previous);
        paint.setStrokeCap(cap);
        paint.setStrokeJoin(join);
    }

    // ---- Each finger's own path -------------------------------------------------------------------------

    /** A saved gesture: its fingers' own paths when it has them, otherwise the midpoint path with the finger badge. */
    static void drawGesture(Canvas canvas, Paint paint, float[] sample, float[][] fingerSample, int fingers,
            float cx, float cy, float radius, int color) {
        if (fingerSample != null && fingerSample.length >= 2) drawFingers(canvas, paint, fingerSample, cx, cy, radius, color, true);
        else draw(canvas, paint, sample, fingers, cx, cy, radius, color);
    }

    /** The shade of finger {@code index}: the gesture's colour, then lighter versions (white blended in). */
    static int fingerColor(int color, int index) {
        float mix = index == 0 ? 0f : index == 1 ? 0.55f : 0.3f;
        int r = (color >> 16) & 0xFF, g = (color >> 8) & 0xFF, b = color & 0xFF;
        r = Math.round(r + (255 - r) * mix); g = Math.round(g + (255 - g) * mix); b = Math.round(b + (255 - b) * mix);
        return (color & 0xFF000000) | (r << 16) | (g << 8) | b;
    }

    /**
     * Fingers' own paths (normalized together, or raw Pod points when {@code pod}) fitted into the circle together, so
     * their positions relative to each other show: each in its own shade with its own start dot and arrowhead; a finger
     * that held still is a hollow ring ("holds here").
     */
    static void drawFingers(Canvas canvas, Paint paint, float[][] fingerPoints, float cx, float cy, float radius, int color,
            boolean arrows) {
        if (fingerPoints == null || fingerPoints.length == 0) return;
        float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE, maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
        for (float[] path : fingerPoints) {
            if (path == null) continue;
            for (int i = 0; i + 1 < path.length; i += 2) {
                minX = Math.min(minX, path[i]); maxX = Math.max(maxX, path[i]);
                minY = Math.min(minY, path[i + 1]); maxY = Math.max(maxY, path[i + 1]);
            }
        }
        if (minX == Float.MAX_VALUE) return;
        float size = Math.max(maxX - minX, maxY - minY);
        float scale = size > 0f ? radius * 1.25f / size : 1f;
        float ox = cx - (minX + maxX) / 2f * scale, oy = cy - (minY + maxY) / 2f * scale;
        renderFingers(canvas, paint, fingerPoints, scale, ox, oy, radius, color, arrows);
    }

    /** Live preview of each finger, 1:1 with the Pod's round screen (as {@link #drawPod}). */
    static void drawPodFingers(Canvas canvas, Paint paint, float[][] pod, float cx, float cy, float radius, int color,
            boolean arrows) {
        if (pod == null || pod.length == 0) return;
        float scale = podInnerRadius(radius, 1) / 208f;
        float[][] clamped = new float[pod.length][];
        for (int f = 0; f < pod.length; f++) clamped[f] = pod[f] == null ? null : clampToPod(pod[f]);
        renderFingers(canvas, paint, clamped, scale, cx - 208f * scale, cy - 208f * scale, radius, color, arrows);
    }

    private static void renderFingers(Canvas canvas, Paint paint, float[][] fingerPoints, float scale, float ox, float oy,
            float radius, int color, boolean arrows) {
        float stroke = Math.max(2f, radius * 0.11f);
        // Second and third fingers first, so the first finger's line stays on top where they cross.
        for (int f = fingerPoints.length - 1; f >= 0; f--) {
            float[] path = fingerPoints[f];
            if (path == null || path.length < 2) continue;
            int shade = fingerColor(color, f);
            if (DrawGestureMatcher.pathLength(path) * scale < stroke * 1.2f) {
                holdRing(canvas, paint, ox + path[0] * scale, oy + path[1] * scale, stroke, shade);
                continue;
            }
            render(canvas, paint, path, scale, ox, oy, 0, radius, shade, arrows);
        }
    }

    /** A finger that held still: a hollow ring with a small centre dot. */
    private static void holdRing(Canvas canvas, Paint paint, float x, float y, float stroke, int color) {
        Paint.Style style = paint.getStyle();
        float width = paint.getStrokeWidth();
        int previous = paint.getColor();
        paint.setColor(color);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1.5f, stroke * 0.7f));
        canvas.drawCircle(x, y, stroke * 2.2f, paint);
        paint.setStyle(Paint.Style.FILL);
        canvas.drawCircle(x, y, stroke * 0.8f, paint);
        paint.setStyle(style);
        paint.setStrokeWidth(width);
        paint.setColor(previous);
    }

    /** "C · 1 finger" style shape line. */
    static String fingersLabel(int fingers) {
        return fingers == 1 ? "1 finger" : fingers + " fingers";
    }
}
