package app.inairos.toolkit;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RectF;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.zip.CRC32;

/**
 * A Sketchpad shape kept as an object under the ink: its kind, centre, size, rotation (degrees), border colour and
 * width, fill (0 for none) and the eraser cuts through it. Immutable; edits return a new shape. Lines and arrows are a
 * box with no height whose width is their length. Cuts are kept in the shape's own frame with the size it had when
 * they were made, so they move, turn and stretch with it. Also the shapes' text form stored inside the drawing's PNG.
 */
final class SketchShape {
    /** One eraser stroke through a shape, in its own frame at the size (w0, h0) it had then. */
    static final class Cut {
        final float w0, h0, width;
        final float[] points;

        Cut(float w0, float h0, float width, float[] points) {
            this.w0 = w0;
            this.h0 = h0;
            this.width = width;
            this.points = points;
        }
    }

    /** Points kept per cut, cuts per shape and cut points on the whole drawing (keeps the file small). */
    static final int MAX_CUT_POINTS = 1200, MAX_CUTS = 48, MAX_TOTAL_CUT_POINTS = 8000;
    /** A cut point is kept only this far from the last one. */
    static final float CUT_STEP = 3f;

    static final int ELLIPSE = 0, RECTANGLE = 1, ROUNDED = 2, TRIANGLE = 3, STAR = 4, HEART = 5, LINE = 6, ARROW = 7,
            BUBBLE = 8, HEXAGON = 9;
    static final int KINDS = 10;
    /** Border widths: None, Thin, Medium, Thick (pixels on the 416 canvas). */
    static final float[] WIDTHS = {0f, 2.5f, 5f, 10f};
    static final int MEDIUM = 2;
    /** Border styles: Solid, Dashed, Dotted. */
    static final int SOLID = 0, DASHED = 1, DOTTED = 2;
    static final String[] STYLE_NAMES = {"Solid", "Dashed", "Dotted"};
    /** Corner presets: Sharp, Slight, Round, Very round (px radius on the 416 canvas); any radius up to MAX_CORNER is kept. */
    static final int[] CORNER_RADII = {0, 4, 10, 20};
    static final String[] CORNER_NAMES = {"Sharp", "Slight", "Round", "Very round"};
    static final int MAX_CORNER = 40;
    /** Smallest size a box keeps while it's drawn or resized. */
    static final float MIN_SIZE = 12f;
    /** At most this many shapes on one drawing. */
    static final int MAX_SHAPES = 200;

    /** What a finger holds: nothing, the shape, a corner or side handle (0-7), an end of a line, the rotate dot. */
    static final int GRAB_NONE = -1, GRAB_MOVE = 100, GRAB_ROTATE = 101, GRAB_START = 102, GRAB_END = 103;
    /** How far above the top edge the rotate dot sits. */
    static final float ROTATE_STEM = 30f;

    final int kind;
    final float cx, cy, w, h, rotation;
    final int stroke;
    final int width;
    final int fill;
    final List<Cut> cuts;
    /** Border style (SOLID, DASHED, DOTTED) and corner radius in px (0 to MAX_CORNER; only kinds with corners). */
    final int style, corner;
    /** Drawn above the brush ink (brought to front) instead of under it. */
    final boolean aboveInk;

    SketchShape(int kind, float cx, float cy, float w, float h, float rotation, int stroke, int width, int fill) {
        this(kind, cx, cy, w, h, rotation, stroke, width, fill, Collections.emptyList());
    }

    SketchShape(int kind, float cx, float cy, float w, float h, float rotation, int stroke, int width, int fill,
            List<Cut> cuts) {
        this(kind, cx, cy, w, h, rotation, stroke, width, fill, cuts, SOLID, 0, false);
    }

    SketchShape(int kind, float cx, float cy, float w, float h, float rotation, int stroke, int width, int fill,
            List<Cut> cuts, int style, int corner, boolean aboveInk) {
        this.aboveInk = aboveInk;
        this.style = style >= SOLID && style <= DOTTED ? style : SOLID;
        this.corner = corners(kind) ? Math.max(0, Math.min(MAX_CORNER, corner)) : 0;
        this.cuts = cuts == null || cuts.isEmpty() ? Collections.emptyList() : Collections.unmodifiableList(new ArrayList<>(cuts));
        this.kind = kind;
        this.cx = cx;
        this.cy = cy;
        this.w = w;
        this.h = line(kind) ? 0f : h;
        this.rotation = normalize(rotation);
        this.stroke = stroke;
        this.width = line(kind) ? Math.max(1, Math.min(3, width)) : Math.max(0, Math.min(3, width));
        this.fill = line(kind) ? 0 : fill;
    }

    static boolean line(int kind) { return kind == LINE || kind == ARROW; }
    /**
     * Kinds whose corners can be rounded (a speech bubble is already round; ellipse, heart, lines have none). A rounded
     * box's corner 0 is its own rounding (ROUNDED_SHARE of its shorter side), so drawings from before stay the same;
     * any other value is the radius, like the other kinds.
     */
    static boolean corners(int kind) {
        return kind == RECTANGLE || kind == ROUNDED || kind == TRIANGLE || kind == STAR || kind == HEXAGON;
    }

    /** A rounded box's own rounding: this share of its shorter side. */
    static final float ROUNDED_SHARE = .22f;

    /** The name of corner preset {@code index} for a kind: a rounded box's first one is Default (its own rounding). */
    static String cornerName(int kind, int index) {
        return kind == ROUNDED && CORNER_RADII[index] == 0 ? "Default" : CORNER_NAMES[index];
    }

    /** What a corner value reads as: "Default" for a rounded box's own rounding, else the radius in px. */
    static String cornerLabel(int kind, int corner) {
        return kind == ROUNDED && corner == 0 ? "Default" : corner + " px";
    }
    boolean corners() { return corners(kind); }
    /** This shape's corner radius: the chosen one, at most half its shorter side. */
    float cornerRadius() { return Math.min(corner, Math.min(w, h) / 2f); }
    boolean line() { return line(kind); }

    static String label(int kind) {
        return switch (kind) {
            case ELLIPSE -> "ELLIPSE";
            case RECTANGLE -> "RECTANGLE";
            case TRIANGLE -> "TRIANGLE";
            case STAR -> "STAR";
            case HEART -> "HEART";
            case LINE -> "LINE";
            case ARROW -> "ARROW";
            case ROUNDED -> "ROUNDED BOX";
            case BUBBLE -> "SPEECH BUBBLE";
            default -> "HEXAGON";
        };
    }

    /**
     * The shape dragged from one corner to the other (a line or arrow from its start to its end). A tiny drag (a tap)
     * makes a 48 px shape centred there.
     */
    static SketchShape fromDrag(int kind, float x, float y, float endX, float endY, int stroke) {
        float dx = endX - x, dy = endY - y;
        boolean tap = Math.hypot(dx, dy) < 9f;
        if (line(kind)) {
            if (tap) { dx = 48f; dy = 0f; x -= 24f; }
            float length = (float) Math.hypot(dx, dy);
            return new SketchShape(kind, x + dx / 2f, y + dy / 2f, length, 0f,
                    (float) Math.toDegrees(Math.atan2(dy, dx)), stroke, MEDIUM, 0);
        }
        if (tap) return new SketchShape(kind, x, y, 48f, 48f, 0f, stroke, MEDIUM, 0);
        float bw = Math.max(MIN_SIZE, Math.abs(dx)), bh = Math.max(MIN_SIZE, Math.abs(dy));
        return new SketchShape(kind, x + dx / 2f, y + dy / 2f, bw, bh, 0f, stroke, MEDIUM, 0);
    }

    SketchShape moved(float dx, float dy) { return withCentre(cx + dx, cy + dy); }
    SketchShape withStroke(int color, int borderWidth) {
        return new SketchShape(kind, cx, cy, w, h, rotation, color, borderWidth, fill, cuts, style, corner, aboveInk);
    }
    SketchShape withFill(int color) { return new SketchShape(kind, cx, cy, w, h, rotation, stroke, width, color, cuts, style, corner, aboveInk); }
    SketchShape withCentre(float x, float y) { return new SketchShape(kind, x, y, w, h, rotation, stroke, width, fill, cuts, style, corner, aboveInk); }
    SketchShape withStyle(int next) { return new SketchShape(kind, cx, cy, w, h, rotation, stroke, width, fill, cuts, next, corner, aboveInk); }
    SketchShape withAboveInk(boolean above) {
        return new SketchShape(kind, cx, cy, w, h, rotation, stroke, width, fill, cuts, style, corner, above);
    }
    SketchShape withCorner(int next) { return new SketchShape(kind, cx, cy, w, h, rotation, stroke, width, fill, cuts, style, next, aboveInk); }
    private SketchShape withBox(float x, float y, float bw, float bh, float turn) {
        return new SketchShape(kind, x, y, bw, bh, turn, stroke, width, fill, cuts, style, corner, aboveInk);
    }

    /** Eraser points kept in this shape's cuts. */
    int cutPoints() {
        int total = 0;
        for (Cut cut : cuts) total += cut.points.length / 2;
        return total;
    }

    /**
     * This shape with an eraser point (x, y) of the given width added: a new cut when {@code start}, else the last
     * cut continues. Points closer than CUT_STEP to the last one are skipped. Null when nothing changes.
     */
    SketchShape withCutPoint(float x, float y, float eraserWidth, boolean start) {
        float[] p = local(x, y);
        if (start) {
            if (cuts.size() >= MAX_CUTS) return null;
            List<Cut> next = new ArrayList<>(cuts);
            next.add(new Cut(w, h, eraserWidth, new float[]{p[0], p[1]}));
            return new SketchShape(kind, cx, cy, w, h, rotation, stroke, width, fill, next, style, corner, aboveInk);
        }
        if (cuts.isEmpty()) return null;
        Cut last = cuts.get(cuts.size() - 1);
        int n = last.points.length;
        if (n / 2 >= MAX_CUT_POINTS) return null;
        float sx = last.w0 > 0f && w > 0f ? last.w0 / w : 1f, sy = last.h0 > 0f && h > 0f ? last.h0 / h : 1f;
        float lx = p[0] * sx, ly = p[1] * sy; // into the cut's own size
        if (Math.hypot(lx - last.points[n - 2], ly - last.points[n - 1]) < CUT_STEP) return null;
        float[] points = java.util.Arrays.copyOf(last.points, n + 2);
        points[n] = lx;
        points[n + 1] = ly;
        List<Cut> next = new ArrayList<>(cuts);
        next.set(next.size() - 1, new Cut(last.w0, last.h0, last.width, points));
        return new SketchShape(kind, cx, cy, w, h, rotation, stroke, width, fill, next, style, corner, aboveInk);
    }

    /** False once the eraser has cut away every visible part (checked on a half-size picture). */
    boolean anythingLeft() {
        if (cuts.isEmpty()) return visible();
        float reach = (float) Math.hypot(w, h) / 2f + WIDTHS[width] + 4f;
        int size = Math.max(4, Math.min(320, (int) Math.ceil(reach)));
        Bitmap picture = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        try {
            Canvas canvas = new Canvas(picture);
            canvas.scale(size / (2f * reach), size / (2f * reach));
            canvas.translate(reach - cx, reach - cy);
            draw(canvas, new Paint(Paint.ANTI_ALIAS_FLAG));
            int[] row = new int[size];
            for (int y = 0; y < size; y++) {
                picture.getPixels(row, 0, size, 0, y, size, 1);
                for (int color : row) if ((color >>> 24) > 40) return true;
            }
            return false;
        } finally {
            picture.recycle();
        }
    }

    /** A border of None is allowed only with a fill; no fill only with a border. Lines always have a border. */
    boolean visible() { return width > 0 || fill != 0; }

    // ----- Geometry -----

    /** A world point in the shape's own frame (centre at 0, unrotated). */
    float[] local(float x, float y) {
        double r = Math.toRadians(-rotation);
        float dx = x - cx, dy = y - cy;
        return new float[]{(float) (dx * Math.cos(r) - dy * Math.sin(r)), (float) (dx * Math.sin(r) + dy * Math.cos(r))};
    }

    /** A point of the shape's own frame in the world. */
    float[] world(float lx, float ly) {
        double r = Math.toRadians(rotation);
        return new float[]{cx + (float) (lx * Math.cos(r) - ly * Math.sin(r)), cy + (float) (lx * Math.sin(r) + ly * Math.cos(r))};
    }

    /** The handles in the shape's own frame: corners 0 (top left), 2, 4, 6 clockwise, sides 1, 3, 5, 7. */
    static float[] handleLocal(int handle, float w, float h) {
        float[][] at = {{-.5f, -.5f}, {0f, -.5f}, {.5f, -.5f}, {.5f, 0f}, {.5f, .5f}, {0f, .5f}, {-.5f, .5f}, {-.5f, 0f}};
        return new float[]{at[handle][0] * w, at[handle][1] * h};
    }

    /** The shape's selection box in its own frame, a little larger than the shape so handles clear the border. */
    float boxW() { return w + WIDTHS[width] + 8f; }
    float boxH() { return line() ? 0f : h + WIDTHS[width] + 8f; }

    /** Where the finger lands on a selected shape: a handle, the rotate dot, the shape itself or nothing. */
    int grabAt(float x, float y, float reach) {
        float[] p = local(x, y);
        if (line()) {
            if (Math.hypot(p[0] + w / 2f, p[1]) <= reach) return GRAB_START;
            if (Math.hypot(p[0] - w / 2f, p[1]) <= reach) return GRAB_END;
            return contains(x, y, reach * .6f) ? GRAB_MOVE : GRAB_NONE;
        }
        float bw = boxW(), bh = boxH();
        if (Math.hypot(p[0], p[1] + bh / 2f + ROTATE_STEM) <= reach) return GRAB_ROTATE;
        int best = GRAB_NONE;
        double nearest = reach;
        for (int handle = 0; handle < 8; handle++) {
            // Side handles only when the side is long enough to tell them from the corners.
            if (handle % 2 == 1 && (handle == 1 || handle == 5 ? bw : bh) < 40f) continue;
            float[] at = handleLocal(handle, bw, bh);
            double d = Math.hypot(p[0] - at[0], p[1] - at[1]);
            if (d <= nearest) { nearest = d; best = handle; }
        }
        if (best != GRAB_NONE) return best;
        return contains(x, y, 6f) ? GRAB_MOVE : GRAB_NONE;
    }

    /** The point is on the shape: inside its box (with {@code slack}), or near a line. */
    boolean contains(float x, float y, float slack) {
        float[] p = local(x, y);
        if (line()) {
            float reach = Math.max(12f, WIDTHS[width] / 2f + slack);
            return Math.abs(p[0]) <= w / 2f + reach && Math.abs(p[1]) <= reach;
        }
        float half = WIDTHS[width] / 2f + slack;
        return Math.abs(p[0]) <= w / 2f + half && Math.abs(p[1]) <= h / 2f + half;
    }

    /**
     * The shape after dragging what was grabbed from (downX, downY) to (x, y), starting from this shape. A corner keeps
     * the opposite corner still, a side the opposite side; a line end keeps the other end. Never smaller than MIN_SIZE.
     */
    SketchShape dragged(int grab, float downX, float downY, float x, float y) {
        return dragged(grab, downX, downY, x, y, false);
    }

    /** How close (pixels or degrees) a resize gets to equal sides, or a line to a 45 degree step, before it snaps. */
    static final float SNAP = 6f, LINE_SNAP_DEGREES = 4f;

    /**
     * As {@link #dragged(int, float, float, float, float)}; with {@code snap}, a resize that gets close to equal
     * sides makes them equal (a circle or square), and a line end close to a 45 degree step snaps to it.
     */
    SketchShape dragged(int grab, float downX, float downY, float x, float y, boolean snap) {
        if (grab == GRAB_MOVE) return moved(x - downX, y - downY);
        if (grab == GRAB_ROTATE) {
            float angle = (float) Math.toDegrees(Math.atan2(y - cy, x - cx)) + 90f;
            return withBox(cx, cy, w, h, angle);
        }
        if (grab == GRAB_START || grab == GRAB_END) {
            float[] other = world(grab == GRAB_START ? w / 2f : -w / 2f, 0f);
            float[] end = world(grab == GRAB_START ? -w / 2f : w / 2f, 0f);
            float ex = end[0] + (x - downX), ey = end[1] + (y - downY);
            if (snap) {
                double angle = Math.toDegrees(Math.atan2(ey - other[1], ex - other[0]));
                double nearest = Math.round(angle / 45.0) * 45.0;
                if (Math.abs(angle - nearest) <= LINE_SNAP_DEGREES) {
                    double length = Math.hypot(ex - other[0], ey - other[1]);
                    ex = other[0] + (float) (Math.cos(Math.toRadians(nearest)) * length);
                    ey = other[1] + (float) (Math.sin(Math.toRadians(nearest)) * length);
                }
            }
            float sx = grab == GRAB_START ? ex : other[0], sy = grab == GRAB_START ? ey : other[1];
            float tx = grab == GRAB_START ? other[0] : ex, ty = grab == GRAB_START ? other[1] : ey;
            float length = Math.max(MIN_SIZE, (float) Math.hypot(tx - sx, ty - sy));
            return withBox((sx + tx) / 2f, (sy + ty) / 2f, length, 0f, (float) Math.toDegrees(Math.atan2(ty - sy, tx - sx)));
        }
        if (grab < 0 || grab > 7) return this;
        float[] at = handleLocal(grab, w, h);
        float[] start = local(downX, downY), now = local(x, y);
        float hx = at[0] + (now[0] - start[0]), hy = at[1] + (now[1] - start[1]);
        // The fixed edges, in the shape's own frame.
        float left = -w / 2f, right = w / 2f, top = -h / 2f, bottom = h / 2f;
        boolean xMoves = grab != 1 && grab != 5, yMoves = grab != 3 && grab != 7;
        if (xMoves) { if (at[0] < 0) left = Math.min(hx, right - MIN_SIZE); else right = Math.max(hx, left + MIN_SIZE); }
        if (yMoves) { if (at[1] < 0) top = Math.min(hy, bottom - MIN_SIZE); else bottom = Math.max(hy, top + MIN_SIZE); }
        if (snap && !line() && Math.abs((right - left) - (bottom - top)) < SNAP) {
            // Equal sides: the moving edges follow; the fixed corner or side stays put.
            float side = xMoves && yMoves ? Math.max(right - left, bottom - top) : xMoves ? bottom - top : right - left;
            if (xMoves) { if (at[0] < 0) left = right - side; else right = left + side; }
            if (yMoves) { if (at[1] < 0) top = bottom - side; else bottom = top + side; }
        }
        float[] centre = world((left + right) / 2f, (top + bottom) / 2f);
        return withBox(centre[0], centre[1], right - left, bottom - top, rotation);
    }

    /** Equal sides (after a snapped resize): the selection shows a diagonal to say so. */
    boolean square() { return !line() && Math.abs(w - h) < .01f; }

    /** The shape's bounds on the canvas (turned shapes included): left, top, right, bottom. */
    float[] bounds() {
        float hw = w / 2f, hh = h / 2f;
        float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE, maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
        for (float[] corner : new float[][]{{-hw, -hh}, {hw, -hh}, {hw, hh}, {-hw, hh}}) {
            float[] p = world(corner[0], corner[1]);
            minX = Math.min(minX, p[0]); maxX = Math.max(maxX, p[0]);
            minY = Math.min(minY, p[1]); maxY = Math.max(maxY, p[1]);
        }
        return new float[]{minX, minY, maxX, maxY};
    }

    /** The shape moved so its centre stays inside the canvas circle. */
    SketchShape keptInside(float centerX, float centerY, float radius) {
        float dx = cx - centerX, dy = cy - centerY;
        float distance = (float) Math.hypot(dx, dy);
        if (distance <= radius) return this;
        float factor = radius / distance;
        return withCentre(centerX + dx * factor, centerY + dy * factor);
    }

    /** The shape with its rotation snapped to the nearest 45 degrees when within {@code slack} degrees of it. */
    SketchShape snappedRotation(float slack) {
        float nearest = Math.round(rotation / 45f) * 45f;
        if (Math.abs(rotation - nearest) > slack) return this;
        return withBox(cx, cy, w, h, nearest);
    }

    // ----- Drawing -----

    /** The outline of a kind in a box centred at 0 (lines along x). */
    static Path path(int kind, float w, float h) {
        Path path = new Path();
        float hw = w / 2f, hh = h / 2f;
        switch (kind) {
            case ELLIPSE -> path.addOval(new RectF(-hw, -hh, hw, hh), Path.Direction.CW);
            case RECTANGLE -> path.addRect(-hw, -hh, hw, hh, Path.Direction.CW);
            case ROUNDED -> {
                float r = Math.min(w, h) * ROUNDED_SHARE;
                path.addRoundRect(new RectF(-hw, -hh, hw, hh), r, r, Path.Direction.CW);
            }
            case TRIANGLE -> { path.moveTo(0f, -hh); path.lineTo(hw, hh); path.lineTo(-hw, hh); path.close(); }
            case STAR -> {
                for (int i = 0; i < 10; i++) {
                    double a = Math.toRadians(-90 + i * 36);
                    float r = i % 2 == 0 ? 1f : .43f;
                    float px = (float) Math.cos(a) * hw * r, py = (float) Math.sin(a) * hh * r + hh * .1f;
                    if (i == 0) path.moveTo(px, py); else path.lineTo(px, py);
                }
                path.close();
            }
            case HEART -> {
                path.moveTo(0f, hh);
                path.cubicTo(-hw * 1.15f, hh * .1f, -hw, -hh * 1.05f, -hw * .5f, -hh);
                path.cubicTo(-hw * .18f, -hh * .98f, 0f, -hh * .72f, 0f, -hh * .48f);
                path.cubicTo(0f, -hh * .72f, hw * .18f, -hh * .98f, hw * .5f, -hh);
                path.cubicTo(hw, -hh * 1.05f, hw * 1.15f, hh * .1f, 0f, hh);
                path.close();
            }
            case HEXAGON -> {
                path.moveTo(-hw, 0f); path.lineTo(-hw * .5f, -hh); path.lineTo(hw * .5f, -hh);
                path.lineTo(hw, 0f); path.lineTo(hw * .5f, hh); path.lineTo(-hw * .5f, hh); path.close();
            }
            case BUBBLE -> {
                float body = hh * .55f; // the body is the top 78% of the box; the tail goes to the bottom left
                float r = Math.min(w, h * .78f) * .3f;
                path.addRoundRect(new RectF(-hw, -hh, hw, body), r, r, Path.Direction.CW);
                Path tail = new Path();
                tail.moveTo(-hw * .55f, body - 1f);
                tail.lineTo(-hw * .62f, hh);
                tail.lineTo(-hw * .15f, body - 1f);
                tail.close();
                path.op(tail, Path.Op.UNION);
            }
            case LINE, ARROW -> { path.moveTo(-hw, 0f); path.lineTo(hw, 0f); }
            default -> path.addRect(-hw, -hh, hw, hh, Path.Direction.CW);
        }
        return path;
    }

    /** This shape's outline: a rounded box with a chosen corner uses that radius, everything else its kind's path. */
    Path outline() {
        if (kind != ROUNDED || corner <= 0) return path(kind, w, h);
        Path path = new Path();
        float r = cornerRadius();
        path.addRoundRect(new RectF(-w / 2f, -h / 2f, w / 2f, h / 2f), r, r, Path.Direction.CW);
        return path;
    }

    /** Draws the shape (fill, then border, then its eraser cuts taken out); {@code paint} is reused. */
    void draw(Canvas canvas, Paint paint) {
        canvas.save();
        canvas.translate(cx, cy);
        canvas.rotate(rotation);
        Path outline = outline();
        // Rounded corners for fill and border alike; the border's dashes or dots follow the rounded outline. A rounded
        // box's corners are already in its outline.
        android.graphics.PathEffect round = corner > 0 && kind != ROUNDED
                ? new android.graphics.CornerPathEffect(cornerRadius()) : null;
        int layer = -1;
        if (!cuts.isEmpty()) {
            float reach = WIDTHS[width] + 16f + (kind == ARROW ? 40f : 0f);
            layer = canvas.saveLayer(-w / 2f - reach, -h / 2f - reach, w / 2f + reach, h / 2f + reach, null);
        }
        paint.setXfermode(null);
        paint.setShader(null);
        if (fill != 0 && !line()) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(fill);
            paint.setPathEffect(round);
            canvas.drawPath(outline, paint);
        }
        if (width > 0) {
            float stroke = WIDTHS[width];
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(stroke);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setColor(this.stroke);
            android.graphics.PathEffect dash = dashes(style, stroke);
            paint.setPathEffect(dash == null ? round : round == null ? dash : new android.graphics.ComposePathEffect(dash, round));
            canvas.drawPath(outline, paint);
            paint.setPathEffect(null);  // An arrow's head is always solid
            if (kind == ARROW) {
                float head = Math.max(12f, stroke * 3.2f), tip = w / 2f;
                Path arrow = new Path();
                arrow.moveTo(tip - head, -head * .6f);
                arrow.lineTo(tip, 0f);
                arrow.lineTo(tip - head, head * .6f);
                canvas.drawPath(arrow, paint);
            }
        }
        paint.setPathEffect(null);
        if (layer >= 0) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.CLEAR));
            for (Cut cut : cuts) {
                canvas.save();
                canvas.scale(cut.w0 > 0f ? w / cut.w0 : 1f, cut.h0 > 0f ? h / cut.h0 : 1f);
                paint.setStrokeWidth(cut.width);
                if (cut.points.length == 2) {
                    paint.setStyle(Paint.Style.FILL);
                    canvas.drawCircle(cut.points[0], cut.points[1], cut.width / 2f, paint);
                    paint.setStyle(Paint.Style.STROKE);
                } else {
                    Path stroke = new Path();
                    stroke.moveTo(cut.points[0], cut.points[1]);
                    for (int i = 2; i < cut.points.length; i += 2) stroke.lineTo(cut.points[i], cut.points[i + 1]);
                    canvas.drawPath(stroke, paint);
                }
                canvas.restore();
            }
            paint.setXfermode(null);
            canvas.restoreToCount(layer);
        }
        canvas.restore();
    }

    /** The dashes or dots of a border style for a stroke this wide (round caps make the dots), or null for solid. Pure. */
    static android.graphics.PathEffect dashes(int style, float stroke) {
        if (style == DASHED) return new android.graphics.DashPathEffect(new float[]{stroke * 3f + 4f, stroke * 2f + 4f}, 0f);
        if (style == DOTTED) return new android.graphics.DashPathEffect(new float[]{0.01f, stroke * 2f + 2f}, 0f);
        return null;
    }

    /** The selection box, its handles and the rotate dot (lines: their two ends); a diagonal while a resize has equal sides. */
    void drawSelection(Canvas canvas, Paint paint, int accent, boolean resizing) {
        canvas.save();
        canvas.translate(cx, cy);
        canvas.rotate(rotation);
        paint.setXfermode(null);
        paint.setShader(null);
        paint.setStrokeCap(Paint.Cap.BUTT);
        float bw = boxW(), bh = boxH();
        if (!line()) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1.4f);
            paint.setColor(accent);
            paint.setPathEffect(new android.graphics.DashPathEffect(new float[]{6f, 4f}, 0f));
            canvas.drawRect(-bw / 2f, -bh / 2f, bw / 2f, bh / 2f, paint);
            if (resizing && square()) canvas.drawLine(-bw / 2f, bh / 2f, bw / 2f, -bh / 2f, paint); // equal sides
            paint.setPathEffect(null);
            canvas.drawLine(0f, -bh / 2f, 0f, -bh / 2f - ROTATE_STEM + 6f, paint);
            handle(canvas, paint, 0f, -bh / 2f - ROTATE_STEM, accent, true);
            for (int i = 0; i < 8; i++) {
                if (i % 2 == 1 && (i == 1 || i == 5 ? bw : bh) < 40f) continue;
                float[] at = handleLocal(i, bw, bh);
                handle(canvas, paint, at[0], at[1], accent, false);
            }
        } else {
            handle(canvas, paint, -w / 2f, 0f, accent, false);
            handle(canvas, paint, w / 2f, 0f, accent, false);
        }
        canvas.restore();
    }

    private static void handle(Canvas canvas, Paint paint, float x, float y, int accent, boolean round) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFFFFFFFF);
        if (round) canvas.drawCircle(x, y, 6.5f, paint); else canvas.drawRect(x - 5.5f, y - 5.5f, x + 5.5f, y + 5.5f, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2f);
        paint.setColor(accent);
        if (round) canvas.drawCircle(x, y, 6.5f, paint); else canvas.drawRect(x - 5.5f, y - 5.5f, x + 5.5f, y + 5.5f, paint);
    }

    /** A small outline icon of a kind, about 16 px, centred at (x, y). */
    static void drawIcon(Canvas canvas, Paint paint, int kind, float x, float y) {
        canvas.save();
        canvas.translate(x, y);
        paint.setStyle(Paint.Style.STROKE);
        float iw = kind == RECTANGLE || kind == ROUNDED || kind == BUBBLE || kind == HEXAGON || kind == ELLIPSE ? 17f : 14f;
        float ih = kind == RECTANGLE || kind == ROUNDED || kind == ELLIPSE ? 11f : 14f;
        if (line(kind)) {
            canvas.rotate(-40f);
            canvas.drawLine(-8f, 0f, 8f, 0f, paint);
            if (kind == ARROW) { canvas.drawLine(8f, 0f, 3.5f, -4f, paint); canvas.drawLine(8f, 0f, 3.5f, 4f, paint); }
        } else canvas.drawPath(path(kind, iw, ih), paint);
        canvas.restore();
    }

    // ----- Stored form -----

    /** The PNG text chunk keyword that holds the shapes inside the drawing's file. */
    static final String CHUNK_KEY = "ToolkitSketchShapes";

    /**
     * The shapes as text: a version, then one entry per shape, oldest (bottom) first. Version 1 has nine fields per
     * shape; version 2 (only when some shape has eraser cuts, so older builds still read plain shapes) may add a tenth:
     * its cuts, each "w0:h0:width:x:y:x:y..." in the shape's own frame, joined by "|". Version 3 (only when some shape
     * has a dashed or dotted border, rounded corners or sits above the ink) puts the border style, the corners and
     * above-ink (0 or 1) after the fill, then the cuts if any.
     */
    static String encode(List<SketchShape> shapes) {
        boolean cut = false, styled = false;
        for (SketchShape s : shapes) {
            cut |= !s.cuts.isEmpty();
            styled |= s.style != SOLID || s.corner != 0 || s.aboveInk;
        }
        StringBuilder out = new StringBuilder(styled ? "3" : cut ? "2" : "1");
        for (SketchShape s : shapes) {
            out.append(';').append(s.kind).append(',').append(num(s.cx)).append(',').append(num(s.cy)).append(',')
                    .append(num(s.w)).append(',').append(num(s.h)).append(',').append(num(s.rotation)).append(',')
                    .append(Integer.toHexString(s.stroke)).append(',').append(s.width).append(',')
                    .append(Integer.toHexString(s.fill));
            if (styled) out.append(',').append(s.style).append(',').append(s.corner).append(',').append(s.aboveInk ? 1 : 0);
            if (s.cuts.isEmpty()) continue;
            out.append(',');
            for (int c = 0; c < s.cuts.size(); c++) {
                Cut k = s.cuts.get(c);
                if (c > 0) out.append('|');
                out.append(num(k.w0)).append(':').append(num(k.h0)).append(':').append(num(k.width));
                for (float v : k.points) out.append(':').append(num(v));
            }
        }
        return out.toString();
    }

    private static String num(float value) { return String.format(Locale.ROOT, "%.1f", value); }

    /** The shapes from their text; null if the text isn't valid (then the drawing keeps no shapes). */
    static List<SketchShape> decode(String text) {
        if (text == null) return null;
        int version = text.equals("1") || text.startsWith("1;") ? 1 : text.equals("2") || text.startsWith("2;") ? 2
                : text.equals("3") || text.startsWith("3;") ? 3 : 0;
        if (version == 0) return null;
        List<SketchShape> out = new ArrayList<>();
        String[] parts = text.split(";", -1);
        if (parts.length - 1 > MAX_SHAPES) return null;
        int cutPoints = 0;
        try {
            for (int i = 1; i < parts.length; i++) {
                String[] f = parts[i].split(",", -1);
                // Version 3: style, corners and above-ink after the fill (12 fields), then the cuts if any (13).
                int base = version == 3 ? 12 : 9;
                if (f.length != base && !(version >= 2 && f.length == base + 1)) return null;
                int style = SOLID, corner = 0;
                boolean above = false;
                if (version == 3) {
                    style = Integer.parseInt(f[9]);
                    corner = Integer.parseInt(f[10]);
                    int layer = Integer.parseInt(f[11]);
                    if (style < SOLID || style > DOTTED || corner < 0 || corner > MAX_CORNER || layer < 0 || layer > 1) return null;
                    above = layer == 1;
                }
                int kind = Integer.parseInt(f[0]);
                float cx = Float.parseFloat(f[1]), cy = Float.parseFloat(f[2]), w = Float.parseFloat(f[3]),
                        h = Float.parseFloat(f[4]), rot = Float.parseFloat(f[5]);
                int stroke = (int) Long.parseLong(f[6], 16), width = Integer.parseInt(f[7]), fill = (int) Long.parseLong(f[8], 16);
                if (kind < 0 || kind >= KINDS || width < 0 || width > 3) return null;
                for (float v : new float[]{cx, cy, w, h, rot}) if (!Float.isFinite(v)) return null;
                if (cx < -200 || cx > 616 || cy < -200 || cy > 616 || w < 1 || w > 900 || h < 0 || h > 900) return null;
                List<Cut> cuts = new ArrayList<>();
                if (f.length == base + 1) {
                    String[] all = f[base].split("\\|", -1);
                    if (all.length > MAX_CUTS) return null;
                    for (String one : all) {
                        String[] v = one.split(":", -1);
                        if (v.length < 5 || v.length % 2 == 0 || (v.length - 3) / 2 > MAX_CUT_POINTS) return null;
                        float[] values = new float[v.length];
                        for (int j = 0; j < v.length; j++) {
                            values[j] = Float.parseFloat(v[j]);
                            if (!Float.isFinite(values[j]) || Math.abs(values[j]) > 2000f) return null;
                        }
                        if (values[0] < 0 || values[1] < 0 || values[2] <= 0 || values[2] > 200) return null;
                        cutPoints += (v.length - 3) / 2;
                        cuts.add(new Cut(values[0], values[1], values[2], java.util.Arrays.copyOfRange(values, 3, values.length)));
                    }
                    if (cutPoints > MAX_TOTAL_CUT_POINTS) return null;
                }
                SketchShape shape = new SketchShape(kind, cx, cy, w, h, rot, stroke, width, fill, cuts, style, corner, above);
                if (!shape.visible()) return null;
                out.add(shape);
            }
        } catch (NumberFormatException bad) {
            return null;
        }
        return out;
    }

    /** The PNG with the shapes' text added as a tEXt chunk before its end (the PNG itself when there are none). */
    static byte[] withShapes(byte[] png, List<SketchShape> shapes) {
        if (shapes == null || shapes.isEmpty()) return png;
        return withText(png, CHUNK_KEY, encode(shapes));
    }

    /** The PNG with a tEXt chunk {@code key} holding {@code text} added before its end (the PNG itself if not a PNG). */
    static byte[] withText(byte[] png, String key, String text) {
        if (png == null || key == null || text == null || !isPng(png) || png.length < 20) return png;
        int iend = png.length - 12;
        if (!"IEND".equals(new String(png, iend + 4, 4, StandardCharsets.ISO_8859_1))) return png;
        byte[] data = (key + '\0' + text).getBytes(StandardCharsets.ISO_8859_1);
        ByteArrayOutputStream out = new ByteArrayOutputStream(png.length + data.length + 12);
        out.write(png, 0, iend);
        writeInt(out, data.length);
        byte[] type = "tEXt".getBytes(StandardCharsets.ISO_8859_1);
        out.write(type, 0, 4);
        out.write(data, 0, data.length);
        CRC32 crc = new CRC32();
        crc.update(type);
        crc.update(data);
        writeInt(out, (int) crc.getValue());
        out.write(png, iend, 12);
        return out.toByteArray();
    }

    /** The shapes stored in a PNG: an empty list if it has none, null if they can't be read. */
    static List<SketchShape> fromPng(byte[] png) {
        if (png == null || !isPng(png)) return new ArrayList<>();
        int at = 8;
        while (at + 12 <= png.length) {
            int length = readInt(png, at);
            if (length < 0 || at + 12L + length > png.length) return null;
            String type = new String(png, at + 4, 4, StandardCharsets.ISO_8859_1);
            if (type.equals("tEXt")) {
                String body = new String(png, at + 8, length, StandardCharsets.ISO_8859_1);
                int zero = body.indexOf('\0');
                if (zero > 0 && body.substring(0, zero).equals(CHUNK_KEY)) {
                    CRC32 crc = new CRC32();
                    crc.update(png, at + 4, 4 + length);
                    if ((int) crc.getValue() != readInt(png, at + 8 + length)) return null;
                    return decode(body.substring(zero + 1));
                }
            }
            if (type.equals("IEND")) break;
            at += 12 + length;
        }
        return new ArrayList<>();
    }

    /** The text of the tEXt chunk {@code key} in a PNG (its CRC checked), or null. */
    static String textChunk(byte[] png, String key) {
        if (png == null || key == null || !isPng(png)) return null;
        int at = 8;
        while (at + 12 <= png.length) {
            int length = readInt(png, at);
            if (length < 0 || at + 12L + length > png.length) return null;
            String type = new String(png, at + 4, 4, StandardCharsets.ISO_8859_1);
            if (type.equals("tEXt")) {
                String body = new String(png, at + 8, length, StandardCharsets.ISO_8859_1);
                int zero = body.indexOf('\0');
                if (zero > 0 && body.substring(0, zero).equals(key)) {
                    CRC32 crc = new CRC32();
                    crc.update(png, at + 4, 4 + length);
                    return (int) crc.getValue() == readInt(png, at + 8 + length) ? body.substring(zero + 1) : null;
                }
            }
            if (type.equals("IEND")) break;
            at += 12 + length;
        }
        return null;
    }

    /** Colours as text: opaque RGB hex values joined by commas. */
    static String encodeColors(int[] colors) {
        StringBuilder out = new StringBuilder();
        for (int index = 0; colors != null && index < colors.length; index++) {
            if (index > 0) out.append(',');
            out.append(String.format(Locale.ROOT, "%06x", colors[index] & 0xFFFFFF));
        }
        return out.toString();
    }

    /** At most {@code limit} opaque colours from their text; anything unreadable is skipped. */
    static int[] decodeColors(String text, int limit) {
        if (text == null || text.isEmpty() || limit <= 0) return new int[0];
        String[] parts = text.split(",", -1);
        int[] out = new int[Math.min(limit, parts.length)];
        int count = 0;
        for (String part : parts) {
            if (count >= out.length) break;
            if (part.length() != 6) continue;
            try {
                out[count++] = 0xFF000000 | Integer.parseInt(part, 16);
            } catch (NumberFormatException ignored) {
                // skipped
            }
        }
        return java.util.Arrays.copyOf(out, count);
    }

    private static boolean isPng(byte[] png) {
        byte[] magic = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n'};
        if (png.length < 8) return false;
        for (int i = 0; i < 8; i++) if (png[i] != magic[i]) return false;
        return true;
    }

    private static void writeInt(ByteArrayOutputStream out, int value) {
        out.write(value >>> 24);
        out.write(value >>> 16);
        out.write(value >>> 8);
        out.write(value);
    }

    private static int readInt(byte[] b, int at) {
        return (b[at] & 0xff) << 24 | (b[at + 1] & 0xff) << 16 | (b[at + 2] & 0xff) << 8 | (b[at + 3] & 0xff);
    }

    private static float normalize(float degrees) {
        float d = degrees % 360f;
        if (d > 180f) d -= 360f;
        if (d <= -180f) d += 360f;
        return d;
    }
}
