package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;

/**
 * 1114 Sketchpad: border styles (Solid, Dashed, Dotted) and corners on shapes (model, storage, drawing, the Pod's
 * Border panel, the external page), the Highlighter, Fill, hold to straighten, two-finger zoom and recent colours,
 * on the Pod's canvas and on the external display's page.
 */
final class SketchChecks1114 {
    private SketchChecks1114() {}

    private static final int TOOL_BRUSH_PEN = 4, TOOL_COLOR = 5, TOOL_SELECT = 21, BORDER = 22, TOOL_HIGHLIGHTER = 30,
            TOOL_FILL_INK = 31, TOOL_RECENT = 500, OBJECT = 400, MENU_DRAW = 4, MENU_COLOR = 2, OVERLAY_STYLE = 4;

    static String run(Instrumentation test, File folder) throws Exception {
        int model = model();
        int fill = fill();
        int view = onMain(test, () -> new ViewChecks(test.getTargetContext(), folder).run());
        int page = onMain(test, () -> new PageChecks(test.getTargetContext(), folder).run());
        return model + " shape style checks, " + fill + " fill and zoom maths checks, " + view + " Pod Sketchpad checks, "
                + page + " external page checks";
    }

    // ----- Border styles and corners in the shape model -----

    private static int model() {
        int n = 0;
        SketchShape box = new SketchShape(SketchShape.RECTANGLE, 200f, 200f, 80f, 60f, 0f, Color.RED, 2, 0);
        require(box.style == SketchShape.SOLID && box.corner == 0, "New shapes are solid with sharp corners");
        require(box.withCorner(10).corner == 10 && box.withCorner(99).corner == SketchShape.MAX_CORNER
                && box.withCorner(-3).corner == 0, "Corners from 0 to 40 px");
        require(box.withStyle(SketchShape.DASHED).style == SketchShape.DASHED
                && box.withStyle(7).style == SketchShape.SOLID, "Only the three styles");
        n += 3;
        // 1115 gave the rounded box corner options too (its corner 0 is its own rounding).
        for (int kind : new int[]{SketchShape.RECTANGLE, SketchShape.ROUNDED, SketchShape.TRIANGLE, SketchShape.STAR,
                SketchShape.HEXAGON}) {
            require(SketchShape.corners(kind), "Corners for " + SketchShape.label(kind));
            n++;
        }
        for (int kind : new int[]{SketchShape.ELLIPSE, SketchShape.BUBBLE, SketchShape.HEART,
                SketchShape.LINE, SketchShape.ARROW}) {
            SketchShape other = SketchShape.fromDrag(kind, 100f, 100f, 200f, 180f, Color.RED).withCorner(12);
            require(!SketchShape.corners(kind) && other.corner == 0, "No corners for " + SketchShape.label(kind));
            n++;
        }
        require(Math.abs(new SketchShape(SketchShape.RECTANGLE, 50f, 50f, 20f, 12f, 0f, Color.RED, 2, 0).withCorner(20)
                .cornerRadius() - 6f) < .01f, "A corner never rounds past half the shorter side");
        n++;
        SketchShape styled = box.withStyle(SketchShape.DOTTED).withCorner(20);
        SketchShape kept = styled.moved(10f, 5f).withStroke(Color.BLUE, 3).withFill(Color.GREEN)
                .withCutPoint(200f, 200f, 8f, true).withCutPoint(210f, 205f, 8f, false);
        require(kept.style == SketchShape.DOTTED && kept.corner == 20 && !kept.cuts.isEmpty(),
                "Moving, colouring and erasing keep the style and corners");
        n++;
        List<SketchShape> plain = List.of(box, SketchShape.fromDrag(SketchShape.LINE, 10f, 10f, 90f, 40f, Color.BLACK));
        require(SketchShape.encode(plain).startsWith("1;"), "Solid, sharp drawings keep the old format older builds read");
        List<SketchShape> mixed = new ArrayList<>(plain);
        mixed.add(kept);
        String text = SketchShape.encode(mixed);
        require(text.startsWith("3;"), "A dashed or dotted border or rounded corners use version 3");
        List<SketchShape> back = SketchShape.decode(text);
        require(back != null && back.size() == 3 && back.get(2).style == SketchShape.DOTTED && back.get(2).corner == 20
                && back.get(2).cutPoints() == kept.cutPoints() && back.get(0).style == SketchShape.SOLID,
                "Version 3 round trip with cuts");
        n += 3;
        require(SketchShape.decode("3;1,200.0,200.0,80.0,60.0,0.0,ffff0000,2,0,3,0,0") == null
                && SketchShape.decode("3;1,200.0,200.0,80.0,60.0,0.0,ffff0000,2,0,0,41,0") == null
                && SketchShape.decode("3;1,200.0,200.0,80.0,60.0,0.0,ffff0000,2,0,0,0,2") == null
                && SketchShape.decode("3;1,200.0,200.0,80.0,60.0,0.0,ffff0000,2,0") == null, "Bad version 3 entries are refused");
        SketchShape lifted = box.withAboveInk(true);
        List<SketchShape> layered = SketchShape.decode(SketchShape.encode(List.of(lifted, box)));
        require(lifted.withCorner(5).moved(3f, 3f).aboveInk && SketchShape.encode(List.of(lifted)).startsWith("3;")
                && layered != null && layered.get(0).aboveInk && !layered.get(1).aboveInk, "Above the ink is kept and stored");
        n++;
        require(SketchShape.decode("1;1,200.0,200.0,80.0,60.0,0.0,ffff0000,2,0").get(0).style == SketchShape.SOLID,
                "Older drawings still open");
        require(SketchShape.dashes(SketchShape.SOLID, 5f) == null && SketchShape.dashes(SketchShape.DASHED, 5f) != null
                && SketchShape.dashes(SketchShape.DOTTED, 5f) != null, "Dashes only for Dashed and Dotted");
        n += 3;
        // Drawn: a dashed top edge has gaps; a rounded corner leaves the very corner empty.
        int solidGaps = gaps(new SketchShape(SketchShape.RECTANGLE, 100f, 100f, 120f, 80f, 0f, Color.BLACK, 3, 0));
        int dashedGaps = gaps(new SketchShape(SketchShape.RECTANGLE, 100f, 100f, 120f, 80f, 0f, Color.BLACK, 3, 0)
                .withStyle(SketchShape.DASHED));
        int dottedGaps = gaps(new SketchShape(SketchShape.RECTANGLE, 100f, 100f, 120f, 80f, 0f, Color.BLACK, 3, 0)
                .withStyle(SketchShape.DOTTED));
        require(solidGaps == 0 && dashedGaps > 10 && dottedGaps > dashedGaps,
                "Solid has no gaps, dashed some, dotted more: " + solidGaps + "/" + dashedGaps + "/" + dottedGaps);
        require(alphaAt(new SketchShape(SketchShape.RECTANGLE, 100f, 100f, 120f, 80f, 0f, Color.BLACK, 3, 0), 40, 60) > 200
                && alphaAt(new SketchShape(SketchShape.RECTANGLE, 100f, 100f, 120f, 80f, 0f, Color.BLACK, 3, 0).withCorner(20), 40, 60) == 0,
                "A rounded corner leaves its tip empty");
        require(alphaAt(new SketchShape(SketchShape.RECTANGLE, 100f, 100f, 120f, 80f, 0f, Color.BLACK, 0, Color.RED).withCorner(20), 43, 63) == 0
                && alphaAt(new SketchShape(SketchShape.RECTANGLE, 100f, 100f, 120f, 80f, 0f, Color.BLACK, 0, Color.RED).withCorner(20), 100, 100) == 255,
                "The fill follows the rounded corners");
        n += 3;
        return n;
    }

    /** Empty pixels along the middle of a rectangle's top edge (x 70..130 at y 60). */
    private static int gaps(SketchShape shape) {
        Bitmap b = draw(shape);
        int empty = 0;
        for (int x = 70; x <= 130; x++) if (Color.alpha(b.getPixel(x, 60)) < 40) empty++;
        b.recycle();
        return empty;
    }

    private static int alphaAt(SketchShape shape, int x, int y) {
        Bitmap b = draw(shape);
        int a = Color.alpha(b.getPixel(x, y));
        b.recycle();
        return a;
    }

    private static Bitmap draw(SketchShape shape) {
        Bitmap b = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888);
        shape.draw(new Canvas(b), new Paint(Paint.ANTI_ALIAS_FLAG));
        return b;
    }

    // ----- Fill and zoom maths -----

    private static int fill() {
        int n = 0;
        int w = 40, h = 40;
        int[] p = new int[w * h];
        int black = 0xFF000000, red = 0xFFFF0000, blue = 0xFF0000FF;
        for (int i = 10; i <= 29; i++) {
            p[10 * w + i] = black; p[29 * w + i] = black; p[i * w + 10] = black; p[i * w + 29] = black;
        }
        int changed = SketchFill.fill(p, w, h, 20, 20, red, 20f, 20f, 30f);
        require(changed > 0 && p[20 * w + 20] == red && p[11 * w + 11] == red, "The empty area inside the ink is filled");
        require(p[2 * w + 2] == 0 && p[10 * w + 20] == black, "Outside and the ink itself stay");
        require(SketchFill.fill(p, w, h, 20, 20, red, 20f, 20f, 30f) == 0, "Filling with the same colour changes nothing");
        n += 3;
        require(SketchFill.fill(p, w, h, 10, 20, blue, 20f, 20f, 30f) > 0 && p[10 * w + 20] == blue && p[29 * w + 29] == blue
                && p[20 * w + 20] == red, "A tap on ink recolours that ink");
        require(SketchFill.fill(p, w, h, 2, 2, red, 20f, 20f, 10f) == 0, "Outside the canvas circle nothing fills");
        n += 2;
        int[] open = new int[w * h];
        require(SketchFill.fill(open, w, h, 20, 20, red, 20f, 20f, 12f) > 0 && open[20 * w + 20] == red
                && open[20 * w + 33] == 0, "An open area fills to the circle's edge only");
        n++;
        require(SketchFill.under(0x80FF0000, 0xFF0000FF) == 0xFF80007F, "Soft ink edges sit over the fill colour");
        n++;
        float[] f = SketchFill.focusFor(208f, 208f, 208f, 208f, 1f, 208f, 208f, 200f);
        require(f[0] == 208f && f[1] == 208f, "At 1x the whole canvas shows");
        f = SketchFill.focusFor(300f, 208f, 208f, 208f, 2f, 208f, 208f, 200f);
        require(Math.abs(f[0] - 300f) < .01f, "The pinched point stays under the fingers");
        f = SketchFill.focusFor(400f, 208f, 208f, 208f, 2f, 208f, 208f, 200f);
        require(Math.abs(f[0] - 308f) < .01f, "The view never leaves the canvas: " + f[0]);
        n += 3;
        return n;
    }

    // ----- The Pod's Sketchpad -----

    private static final class ViewChecks {
        private final Context context;
        private final File folder;
        private int n;
        private PodWidgetDeckWindowView deck;

        ViewChecks(Context target, File folder) {
            this.context = new ContextWrapper(target) {
                @Override public SharedPreferences getSharedPreferences(String name, int mode) {
                    return getBaseContext().getSharedPreferences("checks1114_fixture", mode);
                }
            };
            this.folder = folder;
        }

        int run() throws Exception {
            context.getSharedPreferences("", 0).edit().clear().commit();
            deck = fresh(Color.rgb(200, 30, 40));

            // Draw tools: Back, Brush, Highlighter, Fill, Colors.
            call("openSketchSubmenu", new Class<?>[]{int.class, String.class}, MENU_DRAW, "DRAW TOOLS");
            int[] ring = (int[]) call("currentSketchTools");
            require(java.util.Arrays.equals(ring, new int[]{11, TOOL_BRUSH_PEN, TOOL_HIGHLIGHTER, TOOL_FILL_INK, TOOL_COLOR}),
                    "Draw tools ring: " + java.util.Arrays.toString(ring));
            n++;
            call("showSketchTools");
            save("draw-tools-ring");
            call("closeSketchToolsAfterChoice");

            borderPanel();
            highlighter();
            straighten();
            fillArea();
            layers();
            recent();
            zoom();
            deck.release();
            return n;
        }

        private PodWidgetDeckWindowView fresh(int brush) throws Exception {
            if (deck != null) deck.release();
            deck = new PodWidgetDeckWindowView(context, new PodWidgetDeckWindowView.Host() {
                public void onExit() {}
                public void onMediaAction(String token, int a) {}
                public void onVolume(int d) {}
                public void onWidgetAction(int a) {}
                public void onSetupCancel(int page, long shown) {}
                public void onHaptic() {}
                public void onPageChanged() {}
                public void onVisualChanged() {}
                public void onSketchSettingsChanged(int b, int e, int c, int bg, int m, boolean eraser) {}
            });
            deck.layout(0, 0, 416, 416);
            deck.setShakeClearEnabled(false);
            deck.setEnabledPages(new int[]{0, 5});
            deck.showPage(5);
            deck.setSketchDocument(png());
            deck.setSketchSettings(10, 30, brush, Color.WHITE, 0, false);
            return deck;
        }

        private void borderPanel() throws Exception {
            call("activateSketchTool", new Class<?>[]{int.class}, OBJECT + SketchShape.RECTANGLE);
            drag(130f, 150f, 260f, 240f);
            require(shapes().size() == 1 && (int) field("sketchSelectedShape") == 0, "A rectangle, selected");
            n++;
            call("activateSketchTool", new Class<?>[]{int.class}, BORDER);
            require((int) field("sketchOverlay") == OVERLAY_STYLE && !(boolean) field("sketchStyleFill"), "Border panel");
            n++;
            save("border-panel-rectangle");
            tapCenter(box(1, 3, 148f));
            require(shapes().get(0).style == SketchShape.DASHED, "Dashed from the style row");
            n++;
            tapCenter(box(2, 4, 188f));
            require(shapes().get(0).corner == 10, "Round corners from the corner row");
            n++;
            save("border-panel-dashed-round");
            tapCenter(box(3, 4, 108f));
            require(shapes().get(0).width == 3 && shapes().get(0).style == SketchShape.DASHED, "Width keeps the style");
            n++;
            call("undoSketch");
            require(shapes().get(0).width == 2 && shapes().get(0).corner == 10, "Undo takes back one change");
            n++;
            // Ellipse: no corner row; the style row sits higher.
            tap(30f, 30f);
            call("finishShapeEditing");
            call("activateSketchTool", new Class<?>[]{int.class}, OBJECT + SketchShape.ELLIPSE);
            drag(140f, 270f, 260f, 330f);
            call("activateSketchTool", new Class<?>[]{int.class}, BORDER);
            int ellipse = shapes().size() - 1;
            tapCenter(box(2, 3, 166f));
            require(shapes().get(ellipse).style == SketchShape.DOTTED && shapes().get(ellipse).corner == 0,
                    "An ellipse: dotted, no corners");
            n++;
            save("border-panel-ellipse");
            tap(30f, 30f);
            call("showShapeActions");
            call("showSketchTools");
            save("shape-actions-icons");
            require(!PodWidgetDeckWindowView.visibleOnRing(Color.BLACK) && PodWidgetDeckWindowView.visibleOnRing(Color.WHITE)
                    && PodWidgetDeckWindowView.visibleOnRing(Color.rgb(74, 207, 255)), "Icon colours stay readable on the ring");
            n++;
            call("finishShapeEditing");
            call("clearSketchContent");
        }

        private void highlighter() throws Exception {
            fresh(Color.rgb(200, 30, 40));
            call("activateSketchTool", new Class<?>[]{int.class}, TOOL_HIGHLIGHTER);
            require((int) field("sketchInk") == 1 && !(boolean) field("sketchEraser"), "Highlighter chosen");
            n++;
            // One stroke that crosses itself at (205, 200).
            raw(MotionEvent.ACTION_DOWN, 120f, 200f);
            for (int x = 130; x <= 290; x += 10) raw(MotionEvent.ACTION_MOVE, x, 200f);
            raw(MotionEvent.ACTION_MOVE, 205f, 120f);
            for (int y = 130; y <= 290; y += 10) raw(MotionEvent.ACTION_MOVE, 205f, y);
            raw(MotionEvent.ACTION_UP, 205f, 290f);
            Bitmap ink = (Bitmap) field("sketchBitmap");
            int plain = Color.alpha(ink.getPixel(160, 200)), crossing = Color.alpha(ink.getPixel(205, 200));
            require(Math.abs(plain - PodWidgetDeckWindowView.HIGHLIGHTER_ALPHA) <= 3, "See-through: alpha " + plain);
            require(Math.abs(crossing - plain) <= 3, "No darker where the stroke crosses itself: " + crossing + " vs " + plain);
            require(Color.alpha(ink.getPixel(160, 200 + Math.round(PodWidgetDeckWindowView.highlighterWidth(10f) / 2f) - 2)) > 0,
                    "Wider than the brush");
            n += 3;
            save("highlighter");
        }

        private void straighten() throws Exception {
            fresh(Color.rgb(30, 60, 200));
            call("activateSketchBrush");
            raw(MotionEvent.ACTION_DOWN, 120f, 300f);
            raw(MotionEvent.ACTION_MOVE, 150f, 330f);
            raw(MotionEvent.ACTION_MOVE, 180f, 300f);
            call("straightenHeldStroke"); // what the held finger's timer does
            require((boolean) field("sketchStraight"), "Holding still makes it straight");
            n++;
            raw(MotionEvent.ACTION_MOVE, 290f, 300f);
            raw(MotionEvent.ACTION_UP, 290f, 300f);
            Bitmap ink = (Bitmap) field("sketchBitmap");
            require(Color.alpha(ink.getPixel(150, 330)) == 0, "The wiggle before the hold is gone");
            require(ink.getPixel(240, 300) == Color.rgb(30, 60, 200), "A straight line to where the finger lifted");
            n += 2;
            require(!(boolean) field("sketchStraight"), "The next stroke starts freehand");
            n++;
            // A short stroke doesn't straighten.
            raw(MotionEvent.ACTION_DOWN, 100f, 150f);
            raw(MotionEvent.ACTION_MOVE, 110f, 152f);
            call("straightenHeldStroke");
            require(!(boolean) field("sketchStraight"), "A dot or short stroke stays as drawn");
            raw(MotionEvent.ACTION_UP, 110f, 152f);
            n++;
            save("straight-line");
        }

        private void fillArea() throws Exception {
            fresh(Color.rgb(20, 20, 20));
            call("activateSketchBrush");
            raw(MotionEvent.ACTION_DOWN, 160f, 160f);
            for (float[] p : new float[][]{{250f, 160f}, {250f, 250f}, {160f, 250f}, {160f, 160f}})
                raw(MotionEvent.ACTION_MOVE, p[0], p[1]);
            raw(MotionEvent.ACTION_UP, 160f, 160f);
            deck.setSketchAppearance(10, 30, Color.rgb(255, 200, 0), Color.WHITE);
            call("activateSketchTool", new Class<?>[]{int.class}, TOOL_FILL_INK);
            require((int) field("sketchInk") == 2, "Fill chosen");
            tap(205f, 205f);
            Bitmap ink = (Bitmap) field("sketchBitmap");
            require(ink.getPixel(205, 205) == Color.rgb(255, 200, 0) && ink.getPixel(170, 240) == Color.rgb(255, 200, 0),
                    "Fill colours the area inside the ink");
            require(Color.alpha(ink.getPixel(100, 100)) == 0 && ink.getPixel(160, 205) == Color.rgb(20, 20, 20),
                    "Outside the ink and the ink itself stay");
            n += 3;
            save("fill");
            call("undoSketch");
            require(Color.alpha(((Bitmap) field("sketchBitmap")).getPixel(205, 205)) == 0, "Undo takes the fill back");
            n++;
        }

        /** Bring to front lifts a shape above the brush ink; Send to back puts it under the ink. */
        private void layers() throws Exception {
            fresh(Color.rgb(20, 20, 20));
            call("activateSketchTool", new Class<?>[]{int.class}, OBJECT + SketchShape.RECTANGLE);
            drag(150f, 170f, 270f, 250f);
            call("activateSketchTool", new Class<?>[]{int.class}, 23); // Fill panel
            tapCenter(new android.graphics.RectF(96f + 5 * 32f - 10f, 198f, 96f + 5 * 32f + 10f, 218f)); // a preset fill
            int fill = shapes().get(0).fill;
            tap(30f, 30f);
            call("finishShapeEditing");
            call("activateSketchBrush");
            drag(110f, 240f, 300f, 240f); // ink across the shape (below the label band)
            Bitmap frame = (Bitmap) call("renderSketchpadFrame");
            require(frame.getPixel(210, 240) == Color.rgb(20, 20, 20), "A new shape sits under the ink");
            n++;
            call("activateSketchTool", new Class<?>[]{int.class}, TOOL_SELECT);
            tap(210f, 200f);
            call("activateSketchTool", new Class<?>[]{int.class}, 24); // Bring to front
            require(shapes().get(0).aboveInk, "Bring to front lifts it above the ink");
            frame = (Bitmap) call("renderSketchpadFrame");
            require(frame.getPixel(210, 240) == fill, "In front of the drawing: " + Integer.toHexString(frame.getPixel(210, 240)));
            n += 2;
            save("front-above-ink");
            call("activateSketchTool", new Class<?>[]{int.class}, 24);
            require("ALREADY IN FRONT".equals(field("sketchMenuLabel")), "Already in front");
            call("activateSketchTool", new Class<?>[]{int.class}, 25); // Send to back
            frame = (Bitmap) call("renderSketchpadFrame");
            require(!shapes().get(0).aboveInk && frame.getPixel(210, 240) == Color.rgb(20, 20, 20), "Send to back puts it under the ink");
            n += 2;
            call("undoSketch");
            require(shapes().get(0).aboveInk, "Undo puts it back in front");
            n++;
            byte[] picture = SketchImageExport.png(deck.exportSketchDocument(), Color.WHITE, false);
            Bitmap saved = android.graphics.BitmapFactory.decodeByteArray(picture, 0, picture.length);
            int at = Math.round(210f * SketchImageExport.SIZE / 416f), atY = Math.round(240f * SketchImageExport.SIZE / 416f);
            require(saved.getPixel(at, atY) == fill, "Save as image keeps it in front of the drawing: "
                    + Integer.toHexString(saved.getPixel(at, atY)));
            n++;
            saved.recycle();
        }

        private void recent() throws Exception {
            int custom = Color.rgb(12, 34, 56);
            fresh(custom);
            call("activateSketchBrush");
            drag(120f, 120f, 180f, 130f);
            int[] recent = deck.sketchRecentColors();
            require(recent.length == 1 && recent[0] == custom, "A custom colour drawn with becomes recent");
            n++;
            deck.setSketchAppearance(10, 30, Color.WHITE, Color.WHITE);
            drag(120f, 160f, 180f, 170f);
            require(deck.sketchRecentColors().length == 1, "Presets aren't added");
            n++;
            int[] more = {Color.rgb(1, 2, 3), Color.rgb(4, 5, 6), Color.rgb(7, 8, 9), Color.rgb(10, 11, 12)};
            for (int color : more) {
                deck.setSketchAppearance(10, 30, color, Color.WHITE);
                drag(120f, 200f, 180f, 210f);
            }
            recent = deck.sketchRecentColors();
            require(recent.length == 4 && recent[0] == more[3] && recent[3] == more[0], "Four, newest first");
            n++;
            call("openSketchSubmenu", new Class<?>[]{int.class, String.class}, MENU_COLOR, "COLORS");
            int[] ring = (int[]) call("currentSketchTools");
            require(ring.length == 14 && ring[2] == TOOL_RECENT && ring[5] == TOOL_RECENT + 3, "Recent colours on the Colors ring");
            n++;
            call("showSketchTools");
            save("colors-ring-recent");
            call("activateSketchTool", new Class<?>[]{int.class}, TOOL_RECENT + 2);
            require((int) field("sketchColor") == more[1], "A recent colour picks that colour");
            n++;
            byte[] document = deck.exportSketchDocument();
            require(SketchShape.textChunk(document, PodWidgetDeckWindowView.RECENT_CHUNK_KEY) != null,
                    "Recent colours are kept with the drawing");
            int[] expected = deck.sketchRecentColors();
            fresh(Color.BLACK);
            deck.setSketchDocument(document);
            require(java.util.Arrays.equals(deck.sketchRecentColors(), expected), "And come back with it");
            n += 2;
        }

        private void zoom() throws Exception {
            fresh(Color.rgb(200, 30, 40));
            call("activateSketchBrush");
            // The first finger's dot is taken back when a second finger makes it a pinch.
            raw(MotionEvent.ACTION_DOWN, 100f, 200f);
            raw(MotionEvent.ACTION_CANCEL, 100f, 200f);
            contacts(new float[]{178f, 238f});
            require(Color.alpha(((Bitmap) field("sketchBitmap")).getPixel(100, 200)) == 0, "The first finger's dot is undone");
            n++;
            contacts(new float[]{148f, 268f});
            require(Math.abs(deck.sketchZoom() - 2f) < .01f, "Pinch zooms: " + deck.sketchZoom());
            n++;
            deck.handleRawContacts(0, new int[0], new float[0], new float[0]);
            save("zoom-2x");
            // Screen (258, 208) is canvas (233, 208) at 2x around the centre.
            raw(MotionEvent.ACTION_DOWN, 258f, 208f);
            raw(MotionEvent.ACTION_UP, 258f, 208f);
            Bitmap ink = (Bitmap) field("sketchBitmap");
            require(ink.getPixel(233, 208) == Color.rgb(200, 30, 40) && Color.alpha(ink.getPixel(258, 208)) == 0,
                    "Drawing lands where it shows while zoomed");
            n++;
            contacts(new float[]{148f, 268f});
            contacts(new float[]{188f, 228f});
            deck.handleRawContacts(0, new int[0], new float[0], new float[0]);
            require(deck.sketchZoom() == 1f, "Pinching back in returns to the whole canvas");
            n++;
            contacts(new float[]{178f, 238f});
            contacts(new float[]{148f, 268f});
            deck.handleRawContacts(0, new int[0], new float[0], new float[0]);
            call("clearSketchContent");
            require(deck.sketchZoom() == 1f, "Clear shows the whole canvas again");
            n++;
        }

        private void contacts(float[] xs) {
            deck.handleRawContacts(2, new int[]{1, 2}, xs, new float[]{208f, 208f});
        }

        private Object box(int index, int count, float top) throws Exception {
            Method method = PodWidgetDeckWindowView.class.getDeclaredMethod("styleRowBox", int.class, int.class, float.class);
            method.setAccessible(true);
            return method.invoke(null, index, count, top);
        }

        private void tapCenter(Object box) {
            android.graphics.RectF r = (android.graphics.RectF) box;
            tap(r.centerX(), r.centerY());
        }

        private void drag(float x, float y, float endX, float endY) {
            raw(MotionEvent.ACTION_DOWN, x, y);
            for (int step = 1; step <= 6; step++) raw(MotionEvent.ACTION_MOVE, x + (endX - x) * step / 6f, y + (endY - y) * step / 6f);
            raw(MotionEvent.ACTION_UP, endX, endY);
        }

        private void tap(float x, float y) {
            raw(MotionEvent.ACTION_DOWN, x, y);
            raw(MotionEvent.ACTION_UP, x, y);
        }

        private void raw(int action, float x, float y) { deck.handleRawPointer(action, x, y); }

        @SuppressWarnings("unchecked")
        private List<SketchShape> shapes() throws Exception {
            Field field = PodWidgetDeckWindowView.class.getDeclaredField("sketchShapes");
            field.setAccessible(true);
            return new ArrayList<>((List<SketchShape>) field.get(deck));
        }

        private Object field(String name) throws Exception {
            Field field = PodWidgetDeckWindowView.class.getDeclaredField(name);
            field.setAccessible(true);
            return field.get(deck);
        }

        private Object call(String name) throws Exception { return call(name, new Class<?>[0]); }

        private Object call(String name, Class<?>[] types, Object... args) throws Exception {
            Method method = PodWidgetDeckWindowView.class.getDeclaredMethod(name, types);
            method.setAccessible(true);
            return method.invoke(deck, args);
        }

        private void save(String name) throws Exception {
            Bitmap frame = (Bitmap) call("renderSketchpadFrame");
            try (FileOutputStream out = new FileOutputStream(new File(folder, name + ".png"))) {
                frame.compress(Bitmap.CompressFormat.PNG, 100, out);
            }
        }
    }

    // ----- The external display's Sketchpad page -----

    private static final class PageChecks implements SketchpadSettingsView.Actions {
        private final Context context;
        private final File folder;
        private int n, tool = -1, brush = -1;
        private SketchShape styled;

        PageChecks(Context target, File folder) {
            this.context = target;
            this.folder = folder;
        }

        public void brushSize(int v) {}
        public void eraserSize(int v) {}
        public void brushColor(int v) { brush = v; }
        public void backgroundColor(int v) {}
        public void shake(boolean v) {}
        public void apply() {}
        public void reset() {}
        public void guide() {}
        @Override public void practiceTool(int value) { tool = value; }
        @Override public void shapeStyle(SketchShape next) { styled = next; }

        int run() throws Exception {
            preview();
            page();
            return n;
        }

        private void preview() throws Exception {
            SketchpadLivePreview preview = new SketchpadLivePreview(context);
            try {
                int[] values = {10, 30, Color.rgb(20, 20, 20), Color.WHITE, 0, 0, 0};
                preview.document(png());
                // A closed square with the brush, then Fill inside it.
                preview.style(values, 0);
                float[] square = {160f, 160f, 250f, 160f, 250f, 250f, 160f, 250f, 160f, 160f};
                preview.path(square, 0, true);
                values[2] = Color.rgb(255, 200, 0);
                preview.style(values, SketchpadSettingsView.TOOL_FILL);
                preview.path(new float[]{205f, 205f}, SketchpadSettingsView.TOOL_FILL, true);
                require(frame(preview).getPixel(205, 205) == Color.rgb(255, 200, 0), "Fill on the page");
                n++;
                // Highlighter: see-through over the white canvas.
                values[2] = Color.rgb(0, 0, 255);
                preview.style(values, SketchpadSettingsView.TOOL_HIGHLIGHTER);
                preview.path(new float[]{100f, 320f, 300f, 320f}, SketchpadSettingsView.TOOL_HIGHLIGHTER, true);
                int seen = frame(preview).getPixel(200, 320);
                require(Color.blue(seen) == 255 && Color.red(seen) > 100 && Color.red(seen) < 200,
                        "Highlighter on the page is see-through: " + Integer.toHexString(seen));
                n++;
                // Hold to straighten: the page's stroke straightens when the finger stays still.
                values[2] = Color.rgb(200, 30, 40);
                preview.style(values, 0);
                float[] wiggle = {100f, 100f, 130f, 130f, 160f, 100f};
                preview.path(wiggle, 0, false);
                PodWidgetDeckWindowView sketch = sketch(preview);
                Field field = PodWidgetDeckWindowView.class.getDeclaredField("practiceStraighten");
                field.setAccessible(true);
                ((Runnable) field.get(sketch)).run();
                float[] longer = {100f, 100f, 130f, 130f, 160f, 100f, 300f, 100f};
                preview.path(longer, 0, true);
                Bitmap after = frame(preview);
                require(after.getPixel(130, 130) == Color.WHITE && after.getPixel(250, 100) == Color.rgb(200, 30, 40),
                        "Hold still on the page: a straight line");
                n++;
                require(java.util.Arrays.equals(preview.recentColors(), new int[]{Color.rgb(200, 30, 40), Color.rgb(0, 0, 255), Color.rgb(255, 200, 0), Color.rgb(20, 20, 20)}),
                        "Recent colours from the page's strokes and fills: " + java.util.Arrays.toString(preview.recentColors()));
                n++;
                save(after, "page-preview-tools");
            } finally {
                preview.release();
            }
        }

        private void page() throws Exception {
            SketchpadLivePreview preview = new SketchpadLivePreview(context);
            SketchpadSettingsView view = new SketchpadSettingsView(context, preview, this);
            try {
                view.findViewWithTag("sketch-practice-tool-highlighter").performClick();
                require(tool == SketchpadSettingsView.TOOL_HIGHLIGHTER, "Highlighter button");
                view.findViewWithTag("sketch-practice-tool-fill").performClick();
                require(tool == SketchpadSettingsView.TOOL_FILL, "Fill button");
                n += 2;
                require(view.findViewWithTag("sketch-setup-brush-size").getVisibility() == View.GONE,
                        "Fill has no size, only its colour");
                require(SketchpadSettingsView.FILL_HINT.equals(hint(view)),
                        "Fill explains itself");
                n += 2;
                view.setRecentColors(new int[]{Color.rgb(12, 34, 56), Color.rgb(1, 2, 3)});
                View recent = view.findViewWithTag("sketch-recent-colors");
                require(recent.getVisibility() == View.VISIBLE, "Recent colours show");
                view.findViewWithTag("sketch-recent-color-1").performClick();
                require(brush == Color.rgb(1, 2, 3), "A recent colour becomes the brush colour");
                n += 2;
                measure(view, 1440, 900);
                save(view, 1440, 900, "page-fill-recent");
                view.findViewWithTag("sketch-practice-tool-brush").performClick();
                require(SketchpadSettingsView.STRAIGHTEN_HINT.equals(hint(view))
                        && view.findViewWithTag("sketch-setup-brush-size").getVisibility() == View.VISIBLE,
                        "Brush: size, and how to make a straight line");
                n++;
                SketchShape box = new SketchShape(SketchShape.RECTANGLE, 200f, 200f, 100f, 60f, 0f, Color.BLACK, 2, 0);
                view.setSelectedShape(box, 0, 1);
                View corners = view.findViewWithTag("sketch-shape-corners");
                require(corners.getVisibility() == View.VISIBLE, "A rectangle has corner options");
                view.findViewWithTag("sketch-shape-style-dotted").performClick();
                require(styled != null && styled.style == SketchShape.DOTTED, "Dotted from the page");
                view.findViewWithTag("sketch-shape-corner-very-round").performClick();
                require(styled.corner == 20, "Very round corners from the page");
                n += 3;
                view.setSelectedShape(box.withCorner(14), 0, 1);
                require(((android.widget.SeekBar) view.findViewWithTag("sketch-shape-corner-radius")).getProgress() == 14,
                        "The slider shows any radius in px");
                n++;
                measure(view, 1440, 900);
                save(view, 1440, 900, "page-shape-styles");
                measure(view, 810, 1080);
                save(view, 810, 1080, "page-shape-styles-portrait");
                view.setSelectedShape(SketchShape.fromDrag(SketchShape.ELLIPSE, 100f, 100f, 200f, 160f, Color.BLACK), 0, 1);
                require(corners.getVisibility() == View.GONE, "No corner options for an ellipse");
                SketchShape noBorder = new SketchShape(SketchShape.RECTANGLE, 200f, 200f, 100f, 60f, 0f, Color.BLACK, 0, Color.RED);
                view.setSelectedShape(noBorder, 0, 1);
                require(!((Button) view.findViewWithTag("sketch-shape-style-dashed")).isEnabled(), "No style without a border");
                n += 2;
            } finally {
                view.release();
                preview.release();
            }
        }

        /** The tool hint as written (the page keeps its last two words together with a no-break space). */
        private static String hint(View view) {
            return ((android.widget.TextView) view.findViewWithTag("sketch-ink-hint")).getText().toString().replace('\u00A0', ' ');
        }

        private static PodWidgetDeckWindowView sketch(SketchpadLivePreview preview) throws Exception {
            Field field = SketchpadLivePreview.class.getDeclaredField("sketch");
            field.setAccessible(true);
            return (PodWidgetDeckWindowView) field.get(preview);
        }

        private static Bitmap frame(SketchpadLivePreview preview) throws Exception {
            return sketch(preview).renderSketchpadFrame();
        }

        private static void measure(View v, int w, int h) {
            for (int i = 0; i < 3; i++) {
                v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
                v.layout(0, 0, w, h);
            }
        }

        private void save(View v, int w, int h, String name) throws Exception {
            Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            v.draw(new Canvas(b));
            save(b, name);
            b.recycle();
        }

        private void save(Bitmap b, String name) throws Exception {
            try (FileOutputStream out = new FileOutputStream(new File(folder, name + ".png"))) {
                b.compress(Bitmap.CompressFormat.PNG, 100, out);
            }
        }
    }

    // ----- Helpers -----

    private static byte[] png() {
        Bitmap empty = Bitmap.createBitmap(416, 416, Bitmap.Config.ARGB_8888);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        empty.compress(Bitmap.CompressFormat.PNG, 100, out);
        empty.recycle();
        return out.toByteArray();
    }

    private static <T> T onMain(Instrumentation test, Callable<T> work) throws Exception {
        FutureTask<T> task = new FutureTask<>(work);
        test.runOnMainSync(task);
        try {
            return task.get();
        } catch (java.util.concurrent.ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof java.lang.reflect.InvocationTargetException ite && ite.getCause() != null) cause = ite.getCause();
            if (cause instanceof Error error) throw error;
            if (cause instanceof Exception exception) throw exception;
            throw e;
        }
    }

    private static void require(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
}
