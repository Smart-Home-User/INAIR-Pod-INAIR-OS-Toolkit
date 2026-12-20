package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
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
 * 1111: the eraser cuts shapes (the cut moves and stretches with the shape, stored with the drawing), snap guides
 * and equal sides, Delete back to the Shapes ring, Save as image (Pod panel and the picture), the same shape tools on
 * the external-display Sketchpad page, and the redrawn Border, Fill, order and Back icons.
 */
final class Checks1111 {
    private Checks1111() {}

    private static final int TOOL_SELECT = 21, BORDER = 22, FILL = 23, FRONT = 24, BACK = 25, COPY = 26, DELETE = 27,
            TOOL_ERASER = 12, TOOL_SAVE_IMAGE = 29, TOOL_MENU_BACK = 11, OBJECT = 400, MENU_SHAPES = 5, MENU_SHAPE_EDIT = 6,
            OVERLAY_SAVE = 5;

    static String run(Instrumentation test) throws Exception {
        // First, so exact 1110 fails here: its eraser can't cut shapes.
        try {
            SketchShape.class.getDeclaredMethod("withCutPoint", float.class, float.class, float.class, boolean.class);
        } catch (NoSuchMethodException older) {
            throw new AssertionError("The eraser can't cut shapes");
        }
        int model = model();
        File folder = new File(test.getTargetContext().getExternalFilesDir(null), "audit/checks1111");
        require(folder.isDirectory() || folder.mkdirs(), "Preview directory");
        int image = image(test.getTargetContext(), folder);
        int pod = onMain(() -> new PodChecks(test.getTargetContext(), folder).run());
        int page = onMain(() -> new PageChecks(test.getTargetContext(), folder).run());
        return model + " cut and snap checks, " + image + " image checks, " + pod + " Pod Sketchpad checks, "
                + page + " external page checks";
    }

    // ----- Cuts and snapping in the shape model -----

    private static int model() {
        int n = 0;
        SketchShape box = new SketchShape(SketchShape.RECTANGLE, 208f, 208f, 120f, 80f, 0f, Color.BLACK, 0, Color.RED);
        SketchShape cut = box.withCutPoint(208f, 160f, 24f, true);
        require(cut != null, "A cut starts on the shape");
        for (float y = 165f; y <= 256f; y += 5f) {
            SketchShape more = cut.withCutPoint(208f, y, 24f, false);
            if (more != null) cut = more;
        }
        require(cut.cuts.size() == 1 && cut.cutPoints() > 10, "One cut with its points: " + cut.cutPoints());
        n++;
        require(cut.withCutPoint(208f, 256.5f, 24f, false) == null, "A point closer than the step adds nothing");
        n++;
        Bitmap whole = draw(cut);
        require(Color.alpha(whole.getPixel(208, 208)) == 0 && whole.getPixel(170, 208) == Color.RED,
                "The cut shows through, the rest stays filled");
        whole.recycle();
        n++;
        Bitmap moved = draw(cut.moved(40f, 0f));
        require(Color.alpha(moved.getPixel(248, 208)) == 0 && moved.getPixel(210, 208) == Color.RED, "The cut moves with the shape");
        moved.recycle();
        n++;
        SketchShape wider = cut.dragged(3, 268f, 208f, 328f, 208f);
        Bitmap stretched = draw(wider);
        // 60 px wider, stretched from the left edge: the cut's centre moves from 208 to 238.
        require(Color.alpha(stretched.getPixel(238, 208)) == 0 && stretched.getPixel(208, 208) == Color.RED,
                "The cut stretches with the shape");
        stretched.recycle();
        n++;
        String text = SketchShape.encode(List.of(cut));
        List<SketchShape> back = SketchShape.decode(text);
        require(text.startsWith("2;") && back != null && back.get(0).cutPoints() == cut.cutPoints(), "Cuts are stored");
        n++;
        require(SketchShape.encode(List.of(box)).startsWith("1;"), "Shapes without cuts are stored as before, for older builds");
        n++;
        require(SketchShape.decode("2;1,208,208,120,80,0,ff000000,0,ffff0000,120:80:24:NaN:1") == null
                && SketchShape.decode("2;1,208,208,120,80,0,ff000000,0,ffff0000,120:80:24:1") == null,
                "Bad cuts are refused");
        n++;
        SketchShape small = new SketchShape(SketchShape.ELLIPSE, 208f, 208f, 20f, 20f, 0f, Color.BLACK, 1, Color.RED);
        SketchShape gone = small.withCutPoint(196f, 208f, 64f, true);
        gone = gone.withCutPoint(220f, 208f, 64f, false);
        require(!gone.anythingLeft() && box.anythingLeft(), "A fully erased shape has nothing left");
        n++;
        // Snapping: equal sides when close, a line end at 45 degrees.
        SketchShape near = new SketchShape(SketchShape.RECTANGLE, 200f, 200f, 60f, 60f, 0f, Color.BLACK, 2, 0);
        SketchShape almost = near.dragged(4, 230f, 230f, 234f, 230f, true);
        require(Math.abs(almost.w - almost.h) < .01f, "Close to square snaps to equal sides: " + almost.w + "x" + almost.h);
        n++;
        SketchShape free = near.dragged(4, 230f, 230f, 260f, 230f, true);
        require(free.w - free.h > 20f, "Far from square stays free");
        n++;
        SketchShape line = SketchShape.fromDrag(SketchShape.LINE, 100f, 100f, 200f, 100f, Color.BLACK);
        SketchShape slanted = line.dragged(SketchShape.GRAB_END, 200f, 100f, 200f, 196f, true);
        require(Math.abs(slanted.rotation - 45f) < .01f, "A line end snaps to 45 degrees: " + slanted.rotation);
        n++;
        return n;
    }

    /** A sample drawing saved both ways, for looking at: ink over a few shapes on the white canvas. */
    private static void sample(File folder) throws Exception {
        Bitmap ink = Bitmap.createBitmap(416, 416, Bitmap.Config.ARGB_8888);
        Paint pen = new Paint(Paint.ANTI_ALIAS_FLAG);
        pen.setStyle(Paint.Style.STROKE);
        pen.setStrokeCap(Paint.Cap.ROUND);
        pen.setStrokeJoin(Paint.Join.ROUND);
        pen.setStrokeWidth(9f);
        pen.setColor(Color.rgb(47, 125, 244));
        android.graphics.Path wave = new android.graphics.Path();
        wave.moveTo(92f, 300f);
        wave.cubicTo(150f, 230f, 220f, 370f, 318f, 278f);
        new Canvas(ink).drawPath(wave, pen);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ink.compress(Bitmap.CompressFormat.PNG, 100, out);
        ink.recycle();
        List<SketchShape> shapes = new ArrayList<>();
        shapes.add(new SketchShape(SketchShape.ROUNDED, 172f, 160f, 120f, 76f, -8f, Color.rgb(20, 20, 22), 2, Color.rgb(255, 214, 10)));
        shapes.add(new SketchShape(SketchShape.STAR, 288f, 186f, 86f, 86f, 0f, Color.rgb(255, 59, 48), 3, 0));
        shapes.add(SketchShape.fromDrag(SketchShape.ARROW, 120f, 252f, 206f, 214f, Color.rgb(20, 20, 22)));
        byte[] document = SketchShape.withShapes(out.toByteArray(), shapes);
        for (boolean transparent : new boolean[]{false, true}) {
            Bitmap picture = SketchImageExport.render(document, Color.WHITE, transparent);
            try (FileOutputStream file = new FileOutputStream(new File(folder,
                    transparent ? "export-transparent.png" : "export-with-background.png"))) {
                picture.compress(Bitmap.CompressFormat.PNG, 100, file);
            }
            picture.recycle();
        }
    }

    private static Bitmap draw(SketchShape shape) {
        Bitmap bitmap = Bitmap.createBitmap(416, 416, Bitmap.Config.ARGB_8888);
        shape.draw(new Canvas(bitmap), new Paint(Paint.ANTI_ALIAS_FLAG));
        return bitmap;
    }

    // ----- Save as image -----

    private static int image(Context context, File folder) throws Exception {
        sample(folder);
        int n = 0;
        List<SketchShape> shapes = new ArrayList<>();
        shapes.add(new SketchShape(SketchShape.RECTANGLE, 208f, 208f, 100f, 60f, 0f, Color.BLACK, 0, Color.RED));
        byte[] document = SketchShape.withShapes(png(), shapes);
        Bitmap with = SketchImageExport.render(document, Color.WHITE, false);
        require(with.getWidth() == SketchImageExport.SIZE && with.getHeight() == SketchImageExport.SIZE, "Picture size");
        n++;
        require(with.getPixel(352, 352) == Color.RED && with.getPixel(352, 600) == Color.WHITE
                && Color.alpha(with.getPixel(4, 4)) == 0, "Shape, background, and nothing outside the circle");
        n++;
        // The ink circle at (90, 300) lands at (116, 536) in the picture, above everything.
        require(Color.green(with.getPixel(116, 536)) > 100 && Color.red(with.getPixel(116, 536)) < 60, "Ink in the picture");
        n++;
        Bitmap clear = SketchImageExport.render(document, Color.WHITE, true);
        require(clear.getPixel(352, 352) == Color.RED && Color.alpha(clear.getPixel(352, 600)) == 0, "Transparent around the drawing");
        n++;
        with.recycle();
        clear.recycle();
        byte[] file = SketchImageExport.png(document, Color.WHITE, true);
        require(file != null && file.length > 100 && file[1] == 'P' && file[2] == 'N' && file[3] == 'G', "Saved as a PNG");
        n++;
        // The app's save: a Sketch_ PNG in Pictures/INAIR Toolkit (removed again after the check).
        android.net.Uri saved = WidgetScreenshotStore.saveSketch(context, file);
        try (android.database.Cursor row = context.getContentResolver().query(saved, new String[]{
                android.provider.MediaStore.Images.Media.DISPLAY_NAME, android.provider.MediaStore.Images.Media.RELATIVE_PATH,
                android.provider.MediaStore.Images.Media.MIME_TYPE}, null, null, null)) {
            require(row != null && row.moveToFirst() && row.getString(0).startsWith("Sketch_") && row.getString(0).endsWith(".png")
                    && row.getString(1).contains("INAIR Toolkit") && "image/png".equals(row.getString(2)),
                    "Saved to Pictures as a Sketch_ PNG");
        } finally {
            context.getContentResolver().delete(saved, null, null);
        }
        n++;
        return n;
    }

    // ----- The Pod's Sketchpad -----

    private static final class PodChecks {
        private final Context context;
        private final File folder;
        private final List<Integer> actions = new ArrayList<>();
        private PodWidgetDeckWindowView deck;
        private int n;

        PodChecks(Context target, File folder) {
            this.context = new ContextWrapper(target) {
                @Override public SharedPreferences getSharedPreferences(String name, int mode) {
                    return getBaseContext().getSharedPreferences("checks1111_fixture", mode);
                }
            };
            this.folder = folder;
        }

        int run() throws Exception {
            context.getSharedPreferences("", 0).edit().clear().commit();
            deck = newDeck();
            deck.setSketchDocument(png());
            deck.setSketchSettings(12, 30, Color.rgb(74, 207, 255), Color.WHITE, 0, false);

            // A filled rectangle; let go; the eraser cuts through it.
            call("activateSketchTool", new Class<?>[]{int.class}, OBJECT + SketchShape.RECTANGLE);
            drag(130f, 170f, 250f, 250f);
            setShape(0, shapes().get(0).withFill(Color.rgb(47, 125, 244)));
            call("finishShapeEditing");
            eraser();
            drag(190f, 150f, 190f, 270f);
            SketchShape cut = shapes().get(0);
            require(shapes().size() == 1 && cut.cutPoints() > 0, "The eraser cut the shape");
            n++;
            Bitmap frame = (Bitmap) call("renderSketchpadFrame");
            int hole = frame.getPixel(190, 210), kept = frame.getPixel(150, 210);
            require(hole == Color.WHITE && Color.blue(kept) > 200, "Background shows through the cut: "
                    + Integer.toHexString(hole) + " / " + Integer.toHexString(kept));
            n++;
            save("eraser-cut");
            call("undoSketch");
            require(shapes().get(0).cutPoints() == 0, "Undo takes the cut back");
            n++;
            call("redoSketch");
            // Saved with the drawing.
            PodWidgetDeckWindowView other = newDeck();
            other.setSketchDocument(deck.exportSketchDocument());
            require(Checks1111.shapes(other).size() == 1 && Checks1111.shapes(other).get(0).cutPoints() == shapes().get(0).cutPoints(),
                    "Cuts are saved with the drawing");
            other.release();
            n++;
            // A small shape erased completely is removed.
            pen();
            call("activateSketchTool", new Class<?>[]{int.class}, OBJECT + SketchShape.ELLIPSE);
            drag(290f, 300f, 300f, 310f);
            call("finishShapeEditing");
            int before = shapes().size();
            eraser();
            field("sketchEraserSize", 64f);
            drag(282f, 305f, 318f, 305f);
            require(shapes().size() == before - 1, "A shape erased completely is removed");
            n++;
            call("undoSketch");
            require(shapes().size() == before, "Undo brings it back");
            n++;

            // Snap: moving one shape so its centre is 3 px from another's lines up exactly, with a guide.
            pen();
            call("activateSketchTool", new Class<?>[]{int.class}, OBJECT + SketchShape.TRIANGLE);
            drag(240f, 120f, 300f, 160f);
            int moving = shapes().size() - 1;
            SketchShape target = shapes().get(0);
            SketchShape start = shapes().get(moving);
            raw(MotionEvent.ACTION_DOWN, start.cx, start.cy);
            float toX = target.cx + 3f, toY = start.cy + 8f;
            for (int step = 1; step <= 6; step++) {
                raw(MotionEvent.ACTION_MOVE, start.cx + (toX - start.cx) * step / 6f, start.cy + (toY - start.cy) * step / 6f);
            }
            float guide = (float) field("sketchGuideX");
            require(Math.abs(guide - target.cx) < .01f, "A guide shows where it lines up: " + guide);
            n++;
            save("snap-guide");
            raw(MotionEvent.ACTION_UP, toX, toY);
            require(Math.abs(shapes().get(moving).cx - target.cx) < .01f, "It snaps into line");
            n++;

            // Delete returns to the Shapes ring, not to drawing.
            selectTool(DELETE);
            call("confirmPendingSketchTool");
            require((boolean) field("sketchRingVisible") && (int) field("sketchMenu") == MENU_SHAPES
                    && "SHAPE DELETED".equals(field("sketchMenuLabel")), "Delete goes back to the Shapes ring");
            n++;
            save("after-delete");

            // Done after drawing a shape keeps that shape tool; after Select it goes back to the brush.
            call("finishShapeEditing");
            pen();
            call("activateSketchTool", new Class<?>[]{int.class}, OBJECT + SketchShape.STAR);
            drag(110f, 110f, 150f, 150f);
            int stars = shapes().size();
            call("activateShapeAction", new Class<?>[]{int.class}, 28);
            require((int) field("sketchShapeTool") == OBJECT + SketchShape.STAR && (int) field("sketchSelectedShape") == -1
                    && "DRAG CORNER TO CORNER".equals(field("sketchMenuLabel")), "Done keeps the shape tool that drew it");
            n++;
            drag(110f, 262f, 150f, 302f);
            require(shapes().size() == stars + 1 && shapes().get(stars).kind == SketchShape.STAR, "The next drag draws another");
            n++;
            call("finishShapeEditing");
            pen();
            reselect(0);
            call("activateShapeAction", new Class<?>[]{int.class}, 28);
            require((int) field("sketchShapeTool") == 0 && !(boolean) field("sketchEraser"), "After Select, Done goes back to the brush");
            n++;

            // The new icons, close up: the shape's actions and the Shapes ring's Back.
            reselect(0);
            require((int) field("sketchMenu") == MENU_SHAPE_EDIT, "The shape's actions");
            save("selected-ring");
            iconSheet("icons-edit-ring", (int[]) call("currentSketchTools"));
            // The Border panel's X goes back to the shape's actions.
            call("activateSketchTool", new Class<?>[]{int.class}, BORDER);
            require((int) field("sketchOverlay") == 4, "Border panel");
            save("border-panel");
            // 1114: the Border panel grew (style and corner rows), so its X moved up: (322, 92) for shapes with
            // corners, (326, 110) for the others; this point is within reach of either.
            tap(324f, 101f);
            require((int) field("sketchOverlay") == 0 && (int) field("sketchMenu") == MENU_SHAPE_EDIT, "Its X closes it");
            n++;
            call("finishShapeEditing");
            call("showSketchTools");
            call("openSketchSubmenu", new Class<?>[]{int.class, String.class}, MENU_SHAPES, "SHAPES");
            int[] ring = (int[]) call("currentSketchTools");
            require(ring[0] == TOOL_MENU_BACK, "Back leads the Shapes ring");
            n++;
            save("shapes-ring");
            iconSheet("icons-shapes-ring", ring);

            // Save as image: the panel on the main ring, then the two choices go to the app.
            Field primaryMenu = PodWidgetDeckWindowView.class.getDeclaredField("SKETCH_MENU_PRIMARY");
            primaryMenu.setAccessible(true);
            field("sketchMenu", primaryMenu.get(null));
            int[] primary = (int[]) call("currentSketchTools");
            boolean has = false;
            for (int tool : primary) has |= tool == TOOL_SAVE_IMAGE;
            require(has, "Save as image is on the main ring");
            n++;
            save("main-ring");
            call("activateSketchTool", new Class<?>[]{int.class}, TOOL_SAVE_IMAGE);
            require((int) field("sketchOverlay") == OVERLAY_SAVE, "Save as image opens its panel");
            n++;
            save("save-panel");
            tap(208f, 189f);
            call("activateSketchTool", new Class<?>[]{int.class}, TOOL_SAVE_IMAGE);
            tap(208f, 241f);
            require(actions.equals(List.of(SketchImageExport.SAVE_WITH_BACKGROUND, SketchImageExport.SAVE_TRANSPARENT)),
                    "With background and Transparent reach the app: " + actions);
            n++;
            deck.release();
            return n;
        }

        private void eraser() throws Exception {
            call("activateSketchTool", new Class<?>[]{int.class}, TOOL_ERASER);
            field("sketchOverlay", 0);
            field("sketchOverlayAwaitingRelease", false);
            field("sketchRingVisible", false);
            require((boolean) field("sketchEraser"), "Eraser on");
        }

        private void pen() throws Exception {
            call("activateSketchTool", new Class<?>[]{int.class}, 4);
            field("sketchOverlay", 0);
            field("sketchOverlayAwaitingRelease", false);
            field("sketchRingVisible", false);
        }

        private void reselect(int index) throws Exception {
            SketchShape shape = shapes().get(index);
            call("activateSketchTool", new Class<?>[]{int.class}, TOOL_SELECT);
            tap(shape.cx - 40f, shape.cy); // clear of the eraser cut
        }

        /** Each ring icon, six times larger, side by side, for looking at closely. */
        private void iconSheet(String name, int[] tools) throws Exception {
            Bitmap frame = ((Bitmap) call("renderSketchpadFrame")).copy(Bitmap.Config.ARGB_8888, false);
            int cell = 44, zoom = 6;
            Bitmap sheet = Bitmap.createBitmap(tools.length * cell * zoom, cell * zoom, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(sheet);
            canvas.drawColor(Color.rgb(6, 9, 13));
            Paint smooth = new Paint(Paint.FILTER_BITMAP_FLAG);
            for (int i = 0; i < tools.length; i++) {
                double radians = Math.toRadians(-90f + i * (360f / tools.length));
                int x = Math.round(208f + (float) Math.cos(radians) * 184f), y = Math.round(208f + (float) Math.sin(radians) * 184f);
                Rect source = new Rect(x - cell / 2, y - cell / 2, x + cell / 2, y + cell / 2);
                Rect target = new Rect(i * cell * zoom, 0, (i + 1) * cell * zoom, cell * zoom);
                canvas.drawBitmap(frame, source, target, smooth);
            }
            try (FileOutputStream out = new FileOutputStream(new File(folder, name + ".png"))) {
                sheet.compress(Bitmap.CompressFormat.PNG, 100, out);
            }
            sheet.recycle();
            frame.recycle();
        }

        private PodWidgetDeckWindowView newDeck() {
            PodWidgetDeckWindowView view = new PodWidgetDeckWindowView(context, new PodWidgetDeckWindowView.Host() {
                public void onExit() {}
                public void onMediaAction(String token, int a) {}
                public void onVolume(int d) {}
                public void onWidgetAction(int a) { actions.add(a); }
                public void onSetupCancel(int page, long shown) {}
                public void onHaptic() {}
                public void onPageChanged() {}
                public void onVisualChanged() {}
                public void onSketchSettingsChanged(int b, int e, int c, int bg, int m, boolean eraser) {}
            });
            view.layout(0, 0, 416, 416);
            view.setShakeClearEnabled(false);
            view.setEnabledPages(new int[]{0, 5});
            view.showPage(5);
            return view;
        }

        private void selectTool(int tool) throws Exception { call("selectSketchTool", new Class<?>[]{int.class}, tool); }

        private void drag(float x, float y, float endX, float endY) {
            raw(MotionEvent.ACTION_DOWN, x, y);
            for (int step = 1; step <= 8; step++) {
                raw(MotionEvent.ACTION_MOVE, x + (endX - x) * step / 8f, y + (endY - y) * step / 8f);
            }
            raw(MotionEvent.ACTION_UP, endX, endY);
        }

        private void tap(float x, float y) {
            raw(MotionEvent.ACTION_DOWN, x, y);
            raw(MotionEvent.ACTION_UP, x, y);
        }

        private void raw(int action, float x, float y) { deck.handleRawPointer(action, x, y); }

        private List<SketchShape> shapes() throws Exception { return Checks1111.shapes(deck); }

        @SuppressWarnings("unchecked")
        private void setShape(int index, SketchShape shape) throws Exception {
            Field field = PodWidgetDeckWindowView.class.getDeclaredField("sketchShapes");
            field.setAccessible(true);
            ((List<SketchShape>) field.get(deck)).set(index, shape);
        }

        private Object field(String name) throws Exception {
            Field field = PodWidgetDeckWindowView.class.getDeclaredField(name);
            field.setAccessible(true);
            return field.get(deck);
        }

        private void field(String name, Object value) throws Exception {
            Field field = PodWidgetDeckWindowView.class.getDeclaredField(name);
            field.setAccessible(true);
            field.set(deck, value);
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

    // ----- The external-display Sketchpad page -----

    private static final class PageChecks implements SketchpadSettingsView.Actions {
        private final Context context;
        private final File folder;
        private int n, tool = -1, action = -1, saves;
        private boolean transparent;
        private SketchShape styled;

        PageChecks(Context target, File folder) {
            this.context = target;
            this.folder = folder;
        }

        // Actions
        public void brushSize(int v) {}
        public void eraserSize(int v) {}
        public void brushColor(int v) {}
        public void backgroundColor(int v) {}
        public void shake(boolean v) {}
        public void apply() {}
        public void reset() {}
        public void guide() {}
        @Override public void practiceTool(int value) { tool = value; }
        @Override public void shapeStyle(SketchShape next) { styled = next; }
        @Override public void shapeAction(int value) { action = value; }
        @Override public void saveImage(boolean clear) { saves++; transparent = clear; }

        int run() throws Exception {
            preview();
            page();
            return n;
        }

        /** The page's preview: the Pod's drawing engine fed with streamed Pod touch paths. */
        private void preview() throws Exception {
            SketchpadLivePreview preview = new SketchpadLivePreview(context);
            try {
                int[] values = {12, 30, Color.rgb(200, 30, 40), Color.WHITE, 0, 0, 0};
                preview.document(png());
                int rectangle = 2 + SketchShape.RECTANGLE;
                preview.style(values, rectangle);
                float[] corners = {130f, 150f, 200f, 190f, 250f, 230f};
                preview.path(corners, rectangle, false);
                require(preview.shapeCount() == 0 && frame(preview).getPixel(190, 150) == values[2],
                        "A shape follows the finger before it's added");
                n++;
                preview.path(corners, rectangle, true);
                require(preview.shapeCount() == 1 && preview.selectedIndex() == 0
                        && Math.abs(preview.selectedShape().w - 120f) < .6f, "Lifting adds the shape, selected");
                n++;
                // Select drags it 50 px right.
                preview.style(values, SketchpadSettingsView.TOOL_SELECT);
                float[] move = {190f, 190f, 215f, 190f, 240f, 190f};
                preview.path(move, SketchpadSettingsView.TOOL_SELECT, false);
                preview.path(move, SketchpadSettingsView.TOOL_SELECT, true);
                require(Math.abs(preview.selectedShape().cx - 240f) < .6f && Math.abs(preview.selectedShape().cy - 190f) < .6f,
                        "Select moves the shape: " + preview.selectedShape().cx);
                n++;
                preview.setSelectedShape(preview.selectedShape().withFill(Color.rgb(47, 125, 244)));
                require(preview.selectedShape().fill == Color.rgb(47, 125, 244), "A fill from the page");
                n++;
                preview.shapeAction(PodWidgetDeckWindowView.PRACTICE_COPY);
                require(preview.shapeCount() == 2 && preview.selectedIndex() == 1, "Duplicate");
                n++;
                preview.shapeAction(PodWidgetDeckWindowView.PRACTICE_BACK);
                require(preview.selectedIndex() == 0, "Send to back");
                n++;
                preview.shapeAction(PodWidgetDeckWindowView.PRACTICE_DELETE);
                require(preview.shapeCount() == 1 && preview.selectedShape() == null, "Delete");
                n++;
                require(preview.canUndo(), "Shape edits can be undone");
                n++;
                // The eraser cuts it; the cut is saved with the drawing.
                preview.style(values, 1);
                float[] erase = {240f, 140f, 240f, 190f, 240f, 240f};
                preview.path(erase, 1, false);
                preview.path(erase, 1, true);
                Bitmap cutFrame = frame(preview);
                require(cutFrame.getPixel(240, 190) == Color.WHITE && Color.blue(cutFrame.getPixel(200, 190)) > 200,
                        "The page's eraser cuts the shape");
                n++;
                List<SketchShape> saved = SketchShape.fromPng(preview.export());
                require(saved != null && saved.size() == 1 && saved.get(0).cutPoints() > 0, "The cut is in the saved drawing");
                n++;
                // A Select tap picks it; drawing with the brush lets go.
                preview.style(values, SketchpadSettingsView.TOOL_SELECT);
                preview.path(new float[]{200f, 190f}, SketchpadSettingsView.TOOL_SELECT, true);
                require(preview.selectedIndex() == 0, "A Select tap picks the shape");
                n++;
                preview.style(values, 0);
                preview.path(new float[]{100f, 300f, 140f, 310f}, 0, true);
                require(preview.selectedShape() == null, "Drawing with the brush lets go of it");
                n++;
                preview.path(new float[]{200f, 190f}, SketchpadSettingsView.TOOL_SELECT, true);
                save(frame(preview), "page-preview-selected");
            } finally {
                preview.release();
            }
        }

        private void page() throws Exception {
            SketchpadLivePreview preview = new SketchpadLivePreview(context);
            SketchpadSettingsView view = new SketchpadSettingsView(context, preview, this);
            try {
                require(view.findViewWithTag("sketch-practice-shape-select") != null
                        && view.findViewWithTag("sketch-practice-shape-speech-bubble") != null
                        && view.findViewWithTag("sketch-practice-shape-hexagon") != null
                        && view.findViewWithTag("sketch-practice-shape-square") == null, "Select and the ten Pod shapes");
                n++;
                view.findViewWithTag("sketch-practice-tool-shapes").performClick();
                view.findViewWithTag("sketch-practice-shape-star").performClick();
                require(tool == 2 + SketchShape.STAR, "A shape button picks that shape");
                n++;
                view.findViewWithTag("sketch-practice-shape-select").performClick();
                require(tool == SketchpadSettingsView.TOOL_SELECT, "Select");
                n++;
                measure(view, 1440, 900);
                save(view, 1440, 900, "page-shapes");
                View panel = view.findViewWithTag("sketch-shape-panel");
                require(panel.getVisibility() == View.GONE, "No shape options without a selected shape");
                n++;
                SketchShape box = new SketchShape(SketchShape.RECTANGLE, 200f, 200f, 100f, 60f, 0f, Color.BLACK, 2, 0);
                view.setSelectedShape(box, 0, 2);
                require(panel.getVisibility() == View.VISIBLE
                        && view.findViewWithTag("sketch-practice-shapes").getVisibility() == View.GONE,
                        "A selected shape shows its options first");
                n++;
                Button none = view.findViewWithTag("sketch-shape-width-none");
                require(!none.isEnabled(), "No border needs a fill");
                n++;
                view.findViewWithTag("sketch-shape-width-thick").performClick();
                require(styled != null && styled.width == 3 && styled.stroke == Color.BLACK, "Thick border");
                n++;
                require(view.findViewWithTag("sketch-shape-front").isEnabled() && !view.findViewWithTag("sketch-shape-back").isEnabled(),
                        "Order buttons follow its place in the stack");
                n++;
                view.findViewWithTag("sketch-shape-done").performClick();
                require(action == PodWidgetDeckWindowView.PRACTICE_DONE, "Done");
                n++;
                view.findViewWithTag("sketch-shape-delete").performClick();
                require(action == PodWidgetDeckWindowView.PRACTICE_DELETE, "Delete");
                n++;
                measure(view, 1440, 900);
                save(view, 1440, 900, "page-shape-panel");
                measure(view, 810, 1080);
                save(view, 810, 1080, "page-shape-panel-portrait");
                SketchShape arrow = SketchShape.fromDrag(SketchShape.ARROW, 100f, 100f, 200f, 160f, Color.BLACK);
                view.setSelectedShape(arrow, 1, 2);
                require(view.findViewWithTag("sketch-shape-width-none").getVisibility() == View.GONE
                        && ((View) view.findViewWithTag("sketch-shape-fill").getParent()).getVisibility() == View.GONE,
                        "Lines: no None border, no fill");
                n++;
                view.setSelectedShape(null, -1, 2);
                require(panel.getVisibility() == View.GONE, "Letting go hides the options");
                n++;
                Button save = view.findViewWithTag("sketch-save-image-transparent");
                require(!save.isEnabled(), "Nothing to save on an empty drawing");
                n++;
                view.setPracticeState(false, false, true, false, false, "");
                save.performClick();
                view.findViewWithTag("sketch-save-image-background").performClick();
                require(saves == 2 && !transparent, "Both Save as image buttons");
                n++;
                view.setPracticeState(true, true, true, false, false, "");
                require(!save.isEnabled(), "Not while drawing");
                n++;
            } finally {
                view.release();
                preview.release();
            }
        }

        private static Bitmap frame(SketchpadLivePreview preview) throws Exception {
            Field field = SketchpadLivePreview.class.getDeclaredField("sketch");
            field.setAccessible(true);
            return ((PodWidgetDeckWindowView) field.get(preview)).renderSketchpadFrame();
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

    @SuppressWarnings("unchecked")
    private static List<SketchShape> shapes(PodWidgetDeckWindowView view) throws Exception {
        Field field = PodWidgetDeckWindowView.class.getDeclaredField("sketchShapes");
        field.setAccessible(true);
        return new ArrayList<>((List<SketchShape>) field.get(view));
    }

    private static byte[] png() {
        Bitmap bitmap = Bitmap.createBitmap(416, 416, Bitmap.Config.ARGB_8888);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(Color.rgb(30, 120, 60));
        new Canvas(bitmap).drawCircle(90f, 300f, 14f, paint);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
        bitmap.recycle();
        return out.toByteArray();
    }

    private static <T> T onMain(Callable<T> work) throws Exception {
        FutureTask<T> task = new FutureTask<>(work);
        new android.os.Handler(android.os.Looper.getMainLooper()).post(task);
        try {
            return task.get(90, java.util.concurrent.TimeUnit.SECONDS);
        } catch (java.util.concurrent.ExecutionException failed) {
            Throwable cause = failed.getCause();
            while (cause instanceof java.lang.reflect.InvocationTargetException && cause.getCause() != null) cause = cause.getCause();
            if (cause instanceof AssertionError) throw (AssertionError) cause;
            throw new AssertionError("Sketchpad check failed: " + cause, cause);
        }
    }

    private static void require(boolean passed, String description) {
        if (!passed) throw new AssertionError(description);
    }
}
