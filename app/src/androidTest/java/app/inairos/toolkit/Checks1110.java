package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.view.MotionEvent;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;

/**
 * 1110: Sketchpad shapes as objects under the ink (draw, select, move, resize, rotate, border and fill, order,
 * duplicate, delete, undo, stored in the drawing's PNG), and the voice matcher's "app draw" and near-miss words.
 */
final class Checks1110 {
    private Checks1110() {}

    private static final int TOOL_SELECT = 21, BORDER = 22, FILL = 23, FRONT = 24, BACK = 25, COPY = 26, DELETE = 27,
            DONE = 28, OBJECT = 400, MENU_SHAPES = 5, MENU_SHAPE_EDIT = 6, OVERLAY_COLOR = 1, OVERLAY_STYLE = 4;

    static String run(Instrumentation test) throws Exception {
        // First, so exact 1109 fails here: it has no shape layer.
        try {
            PodWidgetDeckWindowView.class.getDeclaredField("sketchShapes");
        } catch (NoSuchFieldException older) {
            throw new AssertionError("Sketchpad has no shape layer");
        }
        int model = model();
        int stored = stored();
        File folder = new File(test.getTargetContext().getExternalFilesDir(null), "audit/checks1110");
        require(folder.isDirectory() || folder.mkdirs(), "Preview directory");
        int view = onMain(() -> new ViewChecks(test.getTargetContext(), folder).run());
        int voice = voice();
        return model + " shape geometry checks, " + stored + " storage checks, " + view + " Sketchpad checks, "
                + voice + " voice checks";
    }

    // ----- The shape model -----

    private static int model() {
        int n = 0;
        SketchShape box = SketchShape.fromDrag(SketchShape.RECTANGLE, 100f, 120f, 180f, 160f, Color.RED);
        require(near(box.cx, 140f) && near(box.cy, 140f) && near(box.w, 80f) && near(box.h, 40f), "Corner to corner box");
        n++;
        SketchShape back = SketchShape.fromDrag(SketchShape.RECTANGLE, 180f, 160f, 100f, 120f, Color.RED);
        require(near(back.cx, 140f) && near(back.w, 80f), "Dragged backwards gives the same box");
        n++;
        SketchShape tap = SketchShape.fromDrag(SketchShape.STAR, 200f, 200f, 202f, 201f, Color.RED);
        require(near(tap.w, 48f) && near(tap.h, 48f) && near(tap.cx, 200f), "A tap makes a 48 px shape there");
        n++;
        SketchShape line = SketchShape.fromDrag(SketchShape.ARROW, 100f, 100f, 200f, 200f, Color.BLUE);
        require(line.line() && near(line.h, 0f) && near(line.w, (float) Math.hypot(100, 100)) && near(line.rotation, 45f)
                && line.fill == 0, "An arrow from start to end, no fill");
        n++;
        // The bottom right corner: the top left corner stays put.
        SketchShape grown = box.dragged(4, 180f, 160f, 220f, 190f);
        require(near(grown.cx - grown.w / 2f, 100f) && near(grown.cy - grown.h / 2f, 120f)
                && near(grown.w, 120f) && near(grown.h, 70f), "Corner resize keeps the opposite corner");
        n++;
        // The right side: only the width changes.
        SketchShape wide = box.dragged(3, 180f, 140f, 200f, 170f);
        require(near(wide.h, 40f) && near(wide.w, 100f) && near(wide.cx - wide.w / 2f, 100f), "Side handle stretches one way");
        n++;
        SketchShape tiny = box.dragged(4, 180f, 160f, 0f, 0f);
        require(tiny.w >= SketchShape.MIN_SIZE - .01f && tiny.h >= SketchShape.MIN_SIZE - .01f, "Never below the smallest size");
        n++;
        // Rotated 90 degrees: dragging the shape's own bottom right handle still keeps its opposite corner.
        SketchShape turned = new SketchShape(SketchShape.RECTANGLE, 200f, 200f, 80f, 40f, 90f, Color.RED, 2, 0);
        float[] corner = turned.world(40f, 20f), opposite = turned.world(-40f, -20f);
        SketchShape turnedGrown = turned.dragged(4, corner[0], corner[1], corner[0] - 10f, corner[1] + 20f);
        float[] stays = turnedGrown.world(-turnedGrown.w / 2f, -turnedGrown.h / 2f);
        require(near(stays[0], opposite[0]) && near(stays[1], opposite[1]), "Resizing a rotated shape keeps its corner");
        n++;
        SketchShape spun = box.dragged(SketchShape.GRAB_ROTATE, 140f, 90f, 200f, 140f);
        require(near(spun.rotation, 90f) && near(spun.w, 80f), "The rotate dot turns the shape");
        n++;
        require(near(new SketchShape(SketchShape.RECTANGLE, 0, 0, 10, 10, 87f, 0, 2, 0).snappedRotation(4f).rotation, 90f)
                && near(new SketchShape(SketchShape.RECTANGLE, 0, 0, 10, 10, 80f, 0, 2, 0).snappedRotation(4f).rotation, 80f),
                "Rotation snaps to 45 degree steps only when close");
        n++;
        SketchShape moved = line.dragged(SketchShape.GRAB_END, 200f, 200f, 220f, 160f);
        float[] start = moved.world(-moved.w / 2f, 0f);
        require(near(start[0], 100f) && near(start[1], 100f), "Dragging a line's end keeps its start");
        n++;
        require(box.grabAt(100f - 4f - 1.25f, 120f - 4f - 1.25f, 22f) == 0 && box.grabAt(140f, 140f, 22f) == SketchShape.GRAB_MOVE
                && box.grabAt(140f, 120f - 4f - 1.25f - SketchShape.ROTATE_STEM, 22f) == SketchShape.GRAB_ROTATE
                && box.grabAt(300f, 300f, 22f) == SketchShape.GRAB_NONE, "Handles, rotate dot, body and empty space");
        n++;
        require(box.moved(500f, 0f).keptInside(208f, 208f, 166f).cx <= 208f + 166.01f, "Kept inside the canvas");
        n++;
        require(!new SketchShape(SketchShape.RECTANGLE, 0, 0, 10, 10, 0, Color.RED, 0, 0).visible()
                && new SketchShape(SketchShape.RECTANGLE, 0, 0, 10, 10, 0, Color.RED, 0, Color.BLUE).visible()
                && new SketchShape(SketchShape.LINE, 0, 0, 10, 0, 0, Color.RED, 0, Color.BLUE).width == 1,
                "A shape never ends up invisible; lines always have a border and no fill");
        n++;
        return n;
    }

    // ----- Stored in the PNG -----

    private static int stored() {
        int n = 0;
        List<SketchShape> shapes = new ArrayList<>();
        shapes.add(SketchShape.fromDrag(SketchShape.HEART, 120f, 120f, 200f, 190f, Color.RED).withFill(0xFF3366CC));
        shapes.add(new SketchShape(SketchShape.BUBBLE, 220f, 230f, 90f, 60f, -33.5f, 0xFF112233, 3, 0));
        shapes.add(SketchShape.fromDrag(SketchShape.ARROW, 90f, 300f, 300f, 260f, Color.WHITE));
        List<SketchShape> back = SketchShape.decode(SketchShape.encode(shapes));
        require(back != null && back.size() == 3 && back.get(1).kind == SketchShape.BUBBLE && near(back.get(1).rotation, -33.5f)
                && back.get(1).stroke == 0xFF112233 && back.get(1).width == 3 && back.get(0).fill == 0xFF3366CC,
                "Shapes survive their text form");
        n++;
        byte[] png = png();
        byte[] with = SketchShape.withShapes(png, shapes);
        List<SketchShape> read = SketchShape.fromPng(with);
        require(with.length > png.length && read != null && read.size() == 3, "Shapes ride inside the PNG");
        n++;
        Bitmap still = android.graphics.BitmapFactory.decodeByteArray(with, 0, with.length);
        require(still != null && still.getWidth() == 416, "The PNG with shapes still decodes as the drawing");
        still.recycle();
        n++;
        require(SketchShape.withShapes(png, new ArrayList<>()) == png && SketchShape.fromPng(png).isEmpty(),
                "No shapes, no chunk");
        n++;
        byte[] broken = with.clone();
        int at = indexOf(broken, SketchShape.CHUNK_KEY.getBytes()) + SketchShape.CHUNK_KEY.length() + 3;
        broken[at] ^= 0x01;
        require(SketchShape.fromPng(broken) == null, "A damaged shapes chunk is refused");
        n++;
        require(SketchShape.decode("3;0,1,1,1,1,0,ff,1,0") == null && SketchShape.decode("1;0,1,1") == null
                && SketchShape.decode("1;0,NaN,1,10,10,0,ff,1,0") == null && SketchShape.decode("1;9,1,1,10,10,0,ff,0,0") == null
                && SketchShape.decode("1;0,1,1,10,10,0,ff,7,0") == null, "Bad text is refused");
        n++;
        StringBuilder many = new StringBuilder("1");
        for (int i = 0; i <= SketchShape.MAX_SHAPES; i++) many.append(";0,100,100,20,20,0,ffff0000,2,0");
        require(SketchShape.decode(many.toString()) == null, "No more than " + SketchShape.MAX_SHAPES + " shapes");
        n++;
        return n;
    }

    // ----- The Sketchpad page -----

    private static final class ViewChecks {
        private final Context context;
        private final File folder;
        private int n;
        private PodWidgetDeckWindowView deck;

        ViewChecks(Context target, File folder) {
            this.context = new ContextWrapper(target) {
                @Override public SharedPreferences getSharedPreferences(String name, int mode) {
                    return getBaseContext().getSharedPreferences("checks1110_fixture", mode);
                }
            };
            this.folder = folder;
        }

        int run() throws Exception {
            context.getSharedPreferences("", 0).edit().clear().commit();
            deck = newDeck();
            deck.setSketchDocument(png());
            deck.setSketchSettings(12, 30, Color.rgb(74, 207, 255), Color.WHITE, 0, false);

            // The Shapes ring: Back, Select, then ten shapes.
            call("showSketchTools");
            call("openSketchSubmenu", new Class<?>[]{int.class, String.class}, MENU_SHAPES, "SHAPES");
            int[] ring = (int[]) call("currentSketchTools");
            require(ring.length == 12 && ring[1] == TOOL_SELECT && ring[2] == OBJECT + SketchShape.LINE, "Shapes ring order");
            n++;
            save("shapes-ring");
            selectTool(OBJECT + SketchShape.STAR);
            save("pending-star");
            confirm();

            // Draw a rectangle (corner to corner): an object, selected, the ring shows its actions.
            call("activateSketchTool", new Class<?>[]{int.class}, OBJECT + SketchShape.RECTANGLE);
            drag(130f, 150f, 250f, 230f);
            List<SketchShape> shapes = shapes();
            require(shapes.size() == 1 && shapes.get(0).kind == SketchShape.RECTANGLE && near(shapes.get(0).w, 120f)
                    && (int) field("sketchSelectedShape") == 0 && (boolean) field("sketchRingVisible")
                    && (int) field("sketchMenu") == MENU_SHAPE_EDIT, "A drawn shape is an object and stays selected");
            n++;
            require((int) field("sketchLastMenu") != MENU_SHAPE_EDIT, "The shape actions are never saved as the last menu");
            n++;
            save("selected");

            // Move by the body, resize by a corner, rotate by the dot.
            drag(190f, 190f, 200f, 180f);
            SketchShape movedShape = shapes().get(0);
            require(near(movedShape.cx, 200f) && near(movedShape.cy, 180f), "Drag inside moves it");
            n++;
            float[] corner = movedShape.world(movedShape.boxW() / 2f, movedShape.boxH() / 2f);
            drag(corner[0], corner[1], corner[0] + 20f, corner[1] + 10f);
            SketchShape resized = shapes().get(0);
            require(near(resized.w, 140f) && near(resized.h, 90f), "A corner handle resizes: " + resized.w + "x" + resized.h);
            n++;
            float[] dot = resized.world(0f, -resized.boxH() / 2f - SketchShape.ROTATE_STEM);
            drag(dot[0], dot[1], resized.cx + 120f, resized.cy);
            require(near(shapes().get(0).rotation, 90f), "The rotate dot turns it");
            n++;
            call("undoSketch");
            require(near(shapes().get(0).rotation, 0f) && (int) field("sketchSelectedShape") == -1,
                    "Undo puts the rotation back (and lets go)");
            n++;

            // Select picks it again; Fill panel: a preset fill, then Border: None (allowed with a fill).
            SketchShape picked = shapes().get(0);
            call("activateSketchTool", new Class<?>[]{int.class}, TOOL_SELECT);
            require((boolean) field("sketchSelectMode"), "Select waits for a tap");
            n++;
            tap(picked.cx, picked.cy);
            require((int) field("sketchSelectedShape") == 0 && !(boolean) field("sketchSelectMode"), "Select picks the shape");
            n++;
            call("activateSketchTool", new Class<?>[]{int.class}, FILL);
            require((int) field("sketchOverlay") == OVERLAY_STYLE && (boolean) field("sketchStyleFill"), "Fill panel opens");
            n++;
            tap(96f + 5 * 32f, 208f); // sixth preset
            int[] colors = (int[]) staticField("SKETCH_COLORS");
            require(shapes().get(0).fill == colors[5], "A preset fill");
            n++;
            save("fill-panel");
            tap(30f, 30f); // outside the panel: back to the actions
            require((int) field("sketchOverlay") == 0 && (int) field("sketchMenu") == MENU_SHAPE_EDIT, "Outside closes the panel");
            n++;
            call("activateSketchTool", new Class<?>[]{int.class}, BORDER);
            save("border-panel");
            Method box = PodWidgetDeckWindowView.class.getDeclaredMethod("styleWidthBox", int.class, int.class);
            box.setAccessible(true);
            android.graphics.RectF none = (android.graphics.RectF) box.invoke(null, 0, 0);
            tap(none.centerX(), none.centerY());
            require(shapes().get(0).width == 0, "Border None with a fill");
            n++;
            tap(30f, 30f);
            call("activateSketchTool", new Class<?>[]{int.class}, FILL);
            tap(208f, 160f); // No fill: refused, the border is None
            require(shapes().get(0).fill == colors[5] && shapes().get(0).visible(), "No fill is refused without a border");
            n++;
            // Custom colour: the existing picker, pointed at the fill.
            int brush = (int) field("sketchColor");
            tap(208f, 253f);
            require((int) field("sketchOverlay") == OVERLAY_COLOR && (int) field("sketchShapeColorTarget") == 2,
                    "Custom color opens the colour picker for the fill");
            n++;
            Method presetX = PodWidgetDeckWindowView.class.getDeclaredMethod("sketchPickerPresetX", int.class, int.class);
            presetX.setAccessible(true);
            float px = (Float) presetX.invoke(null, 2, colors.length);
            tap(px, 284f);
            require(shapes().get(0).fill == colors[2] && (int) field("sketchColor") == brush,
                    "The picker changed the fill, not the brush");
            n++;
            save("fill-color-picker");
            tap(332f, 129f); // close: back to the shape's actions
            require((int) field("sketchOverlay") == 0 && (int) field("sketchMenu") == MENU_SHAPE_EDIT, "Closing returns to the actions");
            n++;

            // An empty canvas tap lets go; ink drawn now stays above the filled shape.
            tap(100f, 300f);
            require((int) field("sketchSelectedShape") == -1 && !(boolean) field("sketchRingVisible"), "Empty canvas lets go");
            n++;
            call("activateSketchTool", new Class<?>[]{int.class}, 4); // TOOL_BRUSH opens the size picker
            field("sketchOverlay", 0);
            field("sketchOverlayAwaitingRelease", false);
            field("sketchColor", Color.rgb(200, 30, 40));
            SketchShape under = shapes().get(0);
            drag(under.cx - 50f, under.cy, under.cx + 50f, under.cy);
            Bitmap frame = (Bitmap) call("renderSketchpadFrame");
            int ink = frame.getPixel(Math.round(under.cx), Math.round(under.cy));
            int beside = frame.getPixel(Math.round(under.cx), Math.round(under.cy + 25f));
            require(Color.red(ink) > 170 && Color.green(ink) < 80, "Ink stays above the shape: " + Integer.toHexString(ink));
            n++;
            require(Math.abs(Color.blue(beside) - Color.blue(colors[2])) < 12 && Math.abs(Color.red(beside) - Color.red(colors[2])) < 12,
                    "The fill shows beside the ink: " + Integer.toHexString(beside));
            n++;
            call("activateSketchTool", new Class<?>[]{int.class}, TOOL_SELECT);
            tap(under.cx, under.cy - 30f);
            require((int) field("sketchSelectedShape") == 0, "Select again");
            n++;
            // Duplicate, order, delete.
            call("activateSketchTool", new Class<?>[]{int.class}, COPY);
            require(shapes().size() == 2 && (int) field("sketchSelectedShape") == 1 && near(shapes().get(1).cx, shapes().get(0).cx + 18f),
                    "Duplicate adds a copy on top, selected");
            n++;
            call("activateSketchTool", new Class<?>[]{int.class}, BACK);
            require((int) field("sketchSelectedShape") == 0 && near(shapes().get(0).cx, shapes().get(1).cx + 18f),
                    "Send to back");
            n++;
            call("activateSketchTool", new Class<?>[]{int.class}, FRONT);
            require((int) field("sketchSelectedShape") == 1, "Bring to front");
            n++;
            selectTool(DELETE);
            save("pending-delete");
            confirm();
            require(shapes().size() == 1 && (int) field("sketchSelectedShape") == -1, "Delete removes it and lets go");
            n++;

            // Stored with the drawing: a fresh Sketchpad reads the same shapes.
            byte[] document = deck.exportSketchDocument();
            PodWidgetDeckWindowView other = newDeck();
            other.setSketchDocument(document);
            List<SketchShape> copied = shapes(other);
            require(copied.size() == 1 && copied.get(0).fill == shapes().get(0).fill && near(copied.get(0).cx, shapes().get(0).cx),
                    "Shapes saved with the drawing");
            n++;
            require(SketchShape.encode(shapes(other)).equals(SketchShape.encode(shapes())), "Saving again keeps the same shapes");
            n++;
            other.release();

            // Clear removes the ink and the shapes; undo brings them back.
            selectTool(16); // TOOL_CLEAR from the edit ring
            call("activateSketchTool", new Class<?>[]{int.class}, 16);
            require(shapes().isEmpty(), "Clear removes the shapes too");
            n++;
            call("undoSketch");
            require(shapes().size() == 1, "Undo brings them back");
            n++;

            // Every shape kind draws, plus the selected arrow.
            for (int kind = 0; kind < SketchShape.KINDS; kind++) {
                int col = kind % 4, row = kind / 4;
                call("activateSketchTool", new Class<?>[]{int.class}, OBJECT + kind);
                drag(95f + col * 62f, 110f + row * 70f, 140f + col * 62f, 160f + row * 70f);
                call("finishShapeEditing");
            }
            require(shapes().size() == 1 + SketchShape.KINDS, "Every kind adds a shape");
            n++;
            save("all-shapes");
            reselectLast();
            save("selected-arrow-or-last");
            deck.release();
            return n;
        }

        private PodWidgetDeckWindowView newDeck() {
            PodWidgetDeckWindowView view = new PodWidgetDeckWindowView(context, new PodWidgetDeckWindowView.Host() {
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
            view.layout(0, 0, 416, 416);
            view.setShakeClearEnabled(false);
            view.setEnabledPages(new int[]{0, 5});
            view.showPage(5);
            return view;
        }

        private void selectTool(int tool) throws Exception { call("selectSketchTool", new Class<?>[]{int.class}, tool); }
        private void confirm() throws Exception { call("confirmPendingSketchTool"); }


        private void reselectLast() throws Exception {
            SketchShape last = shapes().get(shapes().size() - 1);
            call("activateSketchTool", new Class<?>[]{int.class}, TOOL_SELECT);
            tap(last.cx, last.cy);
        }

        private void drag(float x, float y, float endX, float endY) {
            raw(MotionEvent.ACTION_DOWN, x, y);
            for (int step = 1; step <= 6; step++) {
                raw(MotionEvent.ACTION_MOVE, x + (endX - x) * step / 6f, y + (endY - y) * step / 6f);
            }
            raw(MotionEvent.ACTION_UP, endX, endY);
        }

        private void tap(float x, float y) {
            raw(MotionEvent.ACTION_DOWN, x, y);
            raw(MotionEvent.ACTION_UP, x, y);
        }

        private void raw(int action, float x, float y) { deck.handleRawPointer(action, x, y); }

        @SuppressWarnings("unchecked")
        private List<SketchShape> shapes() throws Exception { return shapes(deck); }

        @SuppressWarnings("unchecked")
        private static List<SketchShape> shapes(PodWidgetDeckWindowView view) throws Exception {
            Field field = PodWidgetDeckWindowView.class.getDeclaredField("sketchShapes");
            field.setAccessible(true);
            return new ArrayList<>((List<SketchShape>) field.get(view));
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

        private static Object staticField(String name) throws Exception {
            Field field = PodWidgetDeckWindowView.class.getDeclaredField(name);
            field.setAccessible(true);
            return field.get(null);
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

    // ----- Voice -----

    private static int voice() {
        VoiceCommands.State state = new VoiceCommands.State(true, false, true, true);
        VoiceCommands.Names names = new VoiceCommands.Names(Map.of("Settings", "com.android.settings"), Map.of(),
                Map.of(), Map.of());
        int n = 0;
        for (String said : new String[]{"open app draw", "app draw", "open the apps draw", "show app drawers", "app door"}) {
            VoiceCommands.Match match = VoiceCommands.match(List.of(said), names, List.of(), state);
            require(match != null && match.command().id().equals("app_drawer"), "\"" + said + "\" opens App drawer: "
                    + (match == null ? "nothing" : match.command().id()));
            n++;
        }
        VoiceCommands.Match exact = VoiceCommands.match(List.of("open app drawer"), names, List.of(), state);
        require(exact != null && exact.exact() && exact.command().id().equals("app_drawer"), "\"open app drawer\" stays exact");
        n++;
        VoiceCommands.Match clipped = VoiceCommands.match(List.of("open setting"), names, List.of(), state);
        require(clipped != null && "com.android.settings".equals(clipped.target()), "A word missing its last letter still matches");
        n++;
        return n;
    }

    // ----- Helpers -----

    private static byte[] png() {
        Bitmap bitmap = Bitmap.createBitmap(416, 416, Bitmap.Config.ARGB_8888);
        new android.graphics.Canvas(bitmap).drawCircle(90f, 300f, 14f, paint(Color.rgb(30, 120, 60)));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
        bitmap.recycle();
        return out.toByteArray();
    }

    private static android.graphics.Paint paint(int color) {
        android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        paint.setColor(color);
        return paint;
    }

    private static int indexOf(byte[] data, byte[] part) {
        outer:
        for (int i = 0; i + part.length <= data.length; i++) {
            for (int j = 0; j < part.length; j++) if (data[i + j] != part[j]) continue outer;
            return i;
        }
        return -1;
    }

    private static boolean near(float a, float b) { return Math.abs(a - b) < .6f; }

    private static <T> T onMain(Callable<T> work) throws Exception {
        FutureTask<T> task = new FutureTask<>(work);
        new android.os.Handler(android.os.Looper.getMainLooper()).post(task);
        try {
            return task.get(60, java.util.concurrent.TimeUnit.SECONDS);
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
