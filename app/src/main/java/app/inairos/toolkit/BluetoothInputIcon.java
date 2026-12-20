package app.inairos.toolkit;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;

/**
 * Bluetooth Input's Widget Deck icon: a four-button D-pad with a small mouse above right and a
 * pointer below right. Geometry from the approved mockup in a 24-unit box; the pointer keeps its exact spot, the mouse
 * clears the D-pad, and the pointer's dark outline (the tile colour) never notches an arm.
 */
final class BluetoothInputIcon {
    /** About the dark tile the Widget Navigation rows draw the icon on: the pointer's separating outline. */
    static final int TILE = android.graphics.Color.rgb(16, 24, 31);

    private BluetoothInputIcon() {}

    /** The D-pad arms in 24-unit space, before the group's translate(-0.4, 0.2) and scale(0.72). */
    static Path[] arms() {
        Path top = new Path();
        top.moveTo(15f, 7.5f); top.lineTo(15f, 2f); top.lineTo(9f, 2f); top.lineTo(9f, 7.5f); top.lineTo(12f, 10.5f);
        top.close();
        Path left = new Path();
        left.moveTo(7.5f, 9f); left.lineTo(2f, 9f); left.lineTo(2f, 15f); left.lineTo(7.5f, 15f); left.lineTo(10.5f, 12f);
        left.close();
        Path bottom = new Path();
        bottom.moveTo(9f, 16.5f); bottom.lineTo(9f, 22f); bottom.lineTo(15f, 22f); bottom.lineTo(15f, 16.5f);
        bottom.lineTo(12f, 13.5f); bottom.close();
        Path right = new Path();
        right.moveTo(16.5f, 9f); right.lineTo(13.5f, 12f); right.lineTo(16.5f, 15f); right.lineTo(22f, 15f);
        right.lineTo(22f, 9f); right.close();
        return new Path[]{top, left, bottom, right};
    }

    static Path pointer() {
        Path path = new Path();
        path.moveTo(14.5f, 12.5f); path.lineTo(14.5f, 22.5f); path.lineTo(16.9f, 20.2f); path.lineTo(18.6f, 23.6f);
        path.lineTo(20.2f, 22.9f); path.lineTo(18.6f, 19.6f); path.lineTo(21.9f, 19.6f); path.close();
        return path;
    }

    /** The mouse body in 24-unit space. */
    static final RectF MOUSE = new RectF(18.4f, .5f, 23.3f, 8.5f);

    /**
     * Draws the icon centred on the canvas origin, {@code size} px across. {@code ink} for the outlines and pointer,
     * {@code tile} for the pointer's separating outline.
     */
    static void draw(Canvas c, Paint p, float size, int ink, int tile) {
        float unit = size / 24f;
        int save = c.save();
        c.scale(unit, unit);
        c.translate(-12f, -12f);
        p.setShader(null);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setStyle(Paint.Style.STROKE);
        p.setColor(ink);
        int group = c.save();
        c.translate(-.4f, .2f);
        c.scale(.72f, .72f);
        // The approved stroke, 1.5 inside the scaled group (about 1.1 units): heavier strokes close the gaps between
        // the arms' inner points.
        p.setStrokeWidth(1.5f);
        for (Path arm : arms()) c.drawPath(arm, p);
        c.restoreToCount(group);
        p.setStrokeWidth(1.3f);
        c.drawRoundRect(MOUSE, 2.45f, 2.45f, p);
        p.setStrokeWidth(1.1f);
        c.drawLine(18.4f, 3.6f, 23.3f, 3.6f, p);
        c.drawLine(20.85f, .9f, 20.85f, 3.6f, p);
        Path pointer = pointer();
        p.setColor(tile);
        p.setStrokeWidth(1.2f);
        c.drawPath(pointer, p);
        p.setStyle(Paint.Style.FILL);
        p.setColor(ink);
        c.drawPath(pointer, p);
        c.restoreToCount(save);
        p.setStyle(Paint.Style.STROKE);
    }
}
