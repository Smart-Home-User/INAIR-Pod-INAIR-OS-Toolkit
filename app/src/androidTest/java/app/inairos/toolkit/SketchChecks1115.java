package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.SeekBar;
import android.widget.TextView;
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
 * 1115 Sketchpad: the rounded box's corners are adjustable like the other shapes'. Its corner 0 is Default (its own
 * rounding, unchanged for drawings made before); Slight, Round, Very round and the page's slider set the radius.
 */
final class SketchChecks1115 {
    private SketchChecks1115() {}

    private static final int BORDER = 22, OBJECT = 400, OVERLAY_STYLE = 4;

    static String run(Instrumentation test, File folder) throws Exception {
        int model = model();
        int pod = onMain(test, () -> new PodChecks(test.getTargetContext(), folder).run());
        int page = onMain(test, () -> new PageChecks(test.getTargetContext(), folder).run());
        return model + " rounded box checks, " + pod + " Pod Border panel checks, " + page + " external page checks";
    }

    // ----- The model -----

    private static int model() {
        int n = 0;
        require(SketchShape.corners(SketchShape.ROUNDED), "The rounded box has corner options");
        require(!SketchShape.corners(SketchShape.BUBBLE) && !SketchShape.corners(SketchShape.ELLIPSE),
                "The speech bubble and ellipse still don't");
        require("Default".equals(SketchShape.cornerName(SketchShape.ROUNDED, 0))
                && "Sharp".equals(SketchShape.cornerName(SketchShape.RECTANGLE, 0))
                && "Round".equals(SketchShape.cornerName(SketchShape.ROUNDED, 2)), "Default only for the rounded box");
        require("Default".equals(SketchShape.cornerLabel(SketchShape.ROUNDED, 0))
                && "10 px".equals(SketchShape.cornerLabel(SketchShape.ROUNDED, 10))
                && "0 px".equals(SketchShape.cornerLabel(SketchShape.RECTANGLE, 0)), "Values read Default or px");
        n += 4;
        // A filled 120 x 80 box at (100, 100): its own rounding is 22% of 80 = 17.6 px.
        SketchShape plain = new SketchShape(SketchShape.ROUNDED, 100f, 100f, 120f, 80f, 0f, Color.BLACK, 0, Color.RED);
        require(plain.corner == 0 && plain.withCorner(10).corner == 10 && plain.withCorner(99).corner == SketchShape.MAX_CORNER,
                "Its corner is kept from 0 to 40 px");
        // The default draws exactly as before: the kind's own path.
        Bitmap before = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(before);
        canvas.translate(100f, 100f);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(Color.RED);
        canvas.drawPath(SketchShape.path(SketchShape.ROUNDED, 120f, 80f), paint);
        Bitmap now = draw(plain);
        require(now.sameAs(before), "Default draws exactly like the rounded box before 1115");
        before.recycle();
        now.recycle();
        n += 2;
        // Pixel (42, 62) is 2 px in from the top-left corner: empty with the default and Very round, filled with Slight.
        require(alphaAt(plain, 42, 62) == 0, "Default leaves the corner empty");
        require(alphaAt(plain.withCorner(4), 42, 62) == 255, "Slight is almost square");
        require(alphaAt(plain.withCorner(20), 42, 62) == 0 && alphaAt(plain.withCorner(20), 100, 100) == 255,
                "Very round leaves the corner empty and fills the middle");
        n += 3;
        // A bordered rounded box with a chosen radius: the border follows it.
        SketchShape bordered = new SketchShape(SketchShape.ROUNDED, 100f, 100f, 120f, 80f, 0f, Color.BLACK, 2, 0).withCorner(40);
        require(alphaAt(bordered, 42, 62) == 0 && alphaAt(bordered, 100, 61) > 150, "The border follows the radius");
        n++;
        // Stored: a rounded box with a radius uses version 3 and keeps it; the default keeps the old format.
        require(SketchShape.encode(List.of(plain)).startsWith("1;"), "Default keeps the format older builds read");
        String text = SketchShape.encode(List.of(plain.withCorner(12)));
        List<SketchShape> back = SketchShape.decode(text);
        require(text.startsWith("3;") && back != null && back.get(0).corner == 12 && back.get(0).kind == SketchShape.ROUNDED,
                "A chosen radius is stored and read back");
        n += 2;
        return n;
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

    // ----- The Pod's Border panel -----

    private static final class PodChecks {
        private final Context context;
        private final File folder;
        private int n;
        private PodWidgetDeckWindowView deck;

        PodChecks(Context target, File folder) {
            this.context = new ContextWrapper(target) {
                @Override public SharedPreferences getSharedPreferences(String name, int mode) {
                    return getBaseContext().getSharedPreferences("checks1115_fixture", mode);
                }
            };
            this.folder = folder;
        }

        int run() throws Exception {
            context.getSharedPreferences("", 0).edit().clear().commit();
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
            try {
                deck.layout(0, 0, 416, 416);
                deck.setShakeClearEnabled(false);
                deck.setEnabledPages(new int[]{0, 5});
                deck.showPage(5);
                deck.setSketchDocument(png());
                deck.setSketchSettings(10, 30, Color.rgb(200, 30, 40), Color.WHITE, 0, false);
                call("activateSketchTool", new Class<?>[]{int.class}, OBJECT + SketchShape.ROUNDED);
                drag(130f, 150f, 280f, 250f);
                require(shapes().size() == 1 && shapes().get(0).kind == SketchShape.ROUNDED && shapes().get(0).corner == 0,
                        "A rounded box with its own rounding");
                n++;
                call("activateSketchTool", new Class<?>[]{int.class}, BORDER);
                require((int) field("sketchOverlay") == OVERLAY_STYLE, "Border panel");
                n++;
                // The corner row: Default (marked), Slight, Round, Very round, where the rectangle's are.
                save("border-panel-rounded-box");
                tapCenter(box(3, 4, 188f));
                require(shapes().get(0).corner == 20, "Very round from the corner row");
                tapCenter(box(0, 4, 188f));
                require(shapes().get(0).corner == 0, "Default puts its own rounding back");
                tapCenter(box(1, 4, 188f));
                require(shapes().get(0).corner == 4, "Slight");
                n += 3;
                save("border-panel-rounded-slight");
                call("undoSketch");
                require(shapes().get(0).corner == 0, "Undo takes it back");
                n++;
            } finally {
                deck.release();
            }
            return n;
        }

        private Object box(int index, int count, float top) throws Exception {
            Method method = PodWidgetDeckWindowView.class.getDeclaredMethod("styleRowBox", int.class, int.class, float.class);
            method.setAccessible(true);
            return method.invoke(null, index, count, top);
        }

        private void tapCenter(Object box) {
            RectF r = (RectF) box;
            raw(MotionEvent.ACTION_DOWN, r.centerX(), r.centerY());
            raw(MotionEvent.ACTION_UP, r.centerX(), r.centerY());
        }

        private void drag(float x, float y, float endX, float endY) {
            raw(MotionEvent.ACTION_DOWN, x, y);
            for (int step = 1; step <= 6; step++) raw(MotionEvent.ACTION_MOVE, x + (endX - x) * step / 6f, y + (endY - y) * step / 6f);
            raw(MotionEvent.ACTION_UP, endX, endY);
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

        private Object call(String name, Class<?>[] types, Object... args) throws Exception {
            Method method = PodWidgetDeckWindowView.class.getDeclaredMethod(name, types);
            method.setAccessible(true);
            return method.invoke(deck, args);
        }

        private Object call(String name) throws Exception { return call(name, new Class<?>[0]); }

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
        private int n;
        private SketchShape styled;

        PageChecks(Context target, File folder) {
            this.context = target;
            this.folder = folder;
        }

        public void brushSize(int v) {}
        public void eraserSize(int v) {}
        public void brushColor(int v) {}
        public void backgroundColor(int v) {}
        public void shake(boolean v) {}
        public void apply() {}
        public void reset() {}
        public void guide() {}
        @Override public void practiceTool(int value) {}
        @Override public void shapeStyle(SketchShape next) { styled = next; }

        int run() throws Exception {
            SketchpadLivePreview preview = new SketchpadLivePreview(context);
            SketchpadSettingsView view = new SketchpadSettingsView(context, preview, this);
            try {
                SketchShape rounded = new SketchShape(SketchShape.ROUNDED, 200f, 200f, 120f, 80f, 0f, Color.BLACK, 2, 0);
                view.setSelectedShape(rounded, 0, 1);
                require(view.findViewWithTag("sketch-shape-corners").getVisibility() == View.VISIBLE,
                        "The rounded box has corner options on the page");
                Button first = view.findViewWithTag("sketch-shape-corner-sharp");
                require("Default".contentEquals(first.getText()), "Its first corner button reads Default: " + first.getText());
                require("Default".equals(value(view)), "Its value reads Default");
                n += 3;
                view.findViewWithTag("sketch-shape-corner-round").performClick();
                require(styled != null && styled.corner == 10, "Round from the page");
                view.setSelectedShape(rounded.withCorner(14), 0, 1);
                require(((SeekBar) view.findViewWithTag("sketch-shape-corner-radius")).getProgress() == 14
                        && "14 px".equals(value(view)), "The slider shows its radius in px");
                n += 2;
                measure(view, 1440, 900);
                save(view, 1440, 900, "page-rounded-box");
                // A rectangle still reads Sharp.
                view.setSelectedShape(new SketchShape(SketchShape.RECTANGLE, 200f, 200f, 120f, 80f, 0f, Color.BLACK, 2, 0), 0, 1);
                require("Sharp".contentEquals(first.getText()) && "0 px".equals(value(view)), "A rectangle keeps Sharp");
                n++;
            } finally {
                view.release();
                preview.release();
            }
            return n;
        }

        private static String value(View view) {
            View slider = view.findViewWithTag("sketch-shape-corner-radius");
            View section = view.findViewWithTag("sketch-shape-corners");
            // The value sits in the Corners header, the only text in the section ending in "px" or reading Default.
            List<TextView> texts = new ArrayList<>();
            collect(section, texts);
            for (TextView t : texts) {
                String s = t.getText().toString();
                if (t != slider && (s.endsWith(" px") || s.equals("Default")) && !(t instanceof Button)) return s;
            }
            return "";
        }

        private static void collect(View v, List<TextView> out) {
            if (v instanceof TextView t) out.add(t);
            if (v instanceof android.view.ViewGroup g) for (int i = 0; i < g.getChildCount(); i++) collect(g.getChildAt(i), out);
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
            try (FileOutputStream out = new FileOutputStream(new File(folder, name + ".png"))) {
                b.compress(Bitmap.CompressFormat.PNG, 100, out);
            }
            b.recycle();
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
