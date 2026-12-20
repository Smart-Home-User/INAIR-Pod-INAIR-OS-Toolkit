package app.inairos.toolkit;

import android.content.ComponentName;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;

import java.lang.reflect.Method;
import java.security.MessageDigest;
import java.util.Arrays;

/** Compare the real helper PNG and local page on both the frozen and candidate emulator installs. */
final class WidgetFrameChecks {
    private final Context context;
    private final AndroidWidgetStore store;
    private final Method helper;
    private final MessageDigest digest;
    private int frames;

    WidgetFrameChecks(Context context) throws Exception {
        this.context = context;
        store = AndroidWidgetStore.get(context);
        digest = MessageDigest.getInstance("SHA-256");
        Method path;
        try {
            path = PodWidgetDeckActivity.class.getDeclaredMethod("renderAndroidWidgetPage", Context.class,
                    String.class, PodWidgetDeckActivity.DeckState.class, int[].class);
        } catch (NoSuchMethodException previous) {
            path = null;
        }
        helper = path;
    }

    private void check(boolean ok, String message) {
        if (!ok) throw new AssertionError("Frame " + frames + " " + message);
    }

    private void bind(String name) {
        int id = store.host.allocateAppWidgetId();
        try {
            ComponentName provider = new ComponentName("com.google.android.deskclock",
                    "com.android.alarmclock." + name + "AppWidgetProvider");
            check(store.manager.bindAppWidgetIdIfAllowed(id, provider), "bind " + name);
            check(store.replace(id) && provider.equals(store.info().provider), "replace " + name);
        } finally {
            if (store.id() != id) store.host.deleteAppWidgetId(id);
        }
    }

    private void touch(AndroidWidgetPodPreview view, int action, int x) {
        long time = SystemClock.uptimeMillis();
        MotionEvent e = MotionEvent.obtain(time, time, action, x, 208, 0);
        try { check(view.dispatchTouchEvent(e), "handle touch"); }
        finally { e.recycle(); }
    }

    /** Exercise both editors through their input paths on the isolated emulator's Clock. */
    void resizeEvents() {
        check(store.id() < 0, "empty slot required");
        android.content.SharedPreferences prefs = context.getSharedPreferences("android_widget_slot", 0);
        int[] trim = {4, 0, 4, 0}, clear = new int[4];
        store.visible("resize-events", true);
        try {
            bind("Analog");
            store.resize(240, 200);
            store.editMode = AndroidWidgetControls.MODE_HANDLES;
            Bitmap bitmap = store.render();
            check(bitmap != null, "Clock host ready");
            bitmap.recycle();
            store.handleAction(AndroidWidgetControls.RESIZE_BEGIN);
            check(store.resizeFromHandles(260, 200) && store.width() == 260, "live size");
            check(prefs.getInt("width", 0) == 240, "no early save");
            store.handleAction(AndroidWidgetControls.RESIZE_END);
            check(prefs.getInt("width", 0) == 260, "save on release");
            store.handleAction(AndroidWidgetControls.RESIZE_BEGIN);
            check(store.resizeFromHandles(275, 200), "move before cancel");
            store.handleAction(AndroidWidgetControls.RESIZE_CANCEL);
            check(!store.resizeFromHandles(290, 200) && store.width() == 260, "late move");

            store.handleAction(AndroidWidgetControls.RESIZE_BEGIN);
            check(store.resizeFromHandles(280, 200), "move before trim");
            store.setTrim(trim);
            check(!store.resizeFromHandles(300, 200), "trim blocks move");
            store.setTrim(clear);
            store.handleAction(AndroidWidgetControls.RESIZE_END);
            boolean restored = store.width() == 260 && prefs.getInt("width", 0) == 260;

            store.resize(240, 200);
            store.handleAction(AndroidWidgetControls.RESIZE_BEGIN);
            check(store.resizeFromHandles(280, 200), "move before trim on release");
            store.setTrim(trim);
            store.handleAction(AndroidWidgetControls.RESIZE_END);
            boolean late = store.width() == 240 && prefs.getInt("width", 0) == 240;
            store.setTrim(clear);
            store.resize(240, 200);
            store.editMode = AndroidWidgetControls.MODE_WIDGET;
            int[] changes = {0};
            AndroidWidgetPodPreview view = new AndroidWidgetPodPreview(context, store, true, () -> changes[0]++);
            int spec = View.MeasureSpec.makeMeasureSpec(416, View.MeasureSpec.EXACTLY);
            view.measure(spec, spec);
            view.layout(0, 0, 416, 416);
            touch(view, MotionEvent.ACTION_DOWN, 328);
            touch(view, MotionEvent.ACTION_MOVE, 338);
            check(store.width() == 260 && prefs.getInt("width", 0) == 240, "external live");
            touch(view, MotionEvent.ACTION_UP, 338);
            check(changes[0] == 1 && prefs.getInt("width", 0) == 260, "external release");
            touch(view, MotionEvent.ACTION_DOWN, 338);
            touch(view, MotionEvent.ACTION_MOVE, 318);
            check(store.width() == 220, "external drag");
            store.setTrim(trim);
            touch(view, MotionEvent.ACTION_UP, 318);
            boolean external = changes[0] == 1 && store.width() == 260 && prefs.getInt("width", 0) == 260;
            store.setTrim(clear);
            store.releaseSetupView();
            store.editMode = AndroidWidgetControls.MODE_HANDLES;
            store.handleAction(AndroidWidgetControls.RESIZE_BEGIN);
            check(store.resizeFromHandles(290, 200), "move before replacement");
            bind("Stopwatch");
            int width = store.width();
            store.handleAction(AndroidWidgetControls.RESIZE_END);
            check(store.width() == width && prefs.getInt("width", 0) == width, "replacement");
            check(restored && late && external, "trim rollback " + restored + "/" + late + "/" + external);
        } finally {
            store.releaseSetupView();
            store.visible("resize-events", false);
            if (store.id() >= 0) store.remove();
            store.setTrim(clear);
        }
    }

    private Bitmap previewImage(AndroidWidgetPodPreview view, int size, int rotation) {
        int spec = View.MeasureSpec.makeMeasureSpec(size, View.MeasureSpec.EXACTLY);
        view.requestLayout();
        view.measure(spec, spec);
        view.layout(0, 0, size, size);
        Bitmap image = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(image);
        canvas.rotate(rotation, size / 2f, size / 2f);
        view.draw(canvas);
        return image;
    }

    /** A deterministic child lets us compare crop and handle pixels independently of the Clock face. */
    void previewGeometry(Bundle result) {
        check(store.id() < 0, "empty slot required");
        int[] clear = new int[4];
        int initialScale = store.scalePercent();
        try {
            bind("Analog");
            store.resize(240, 200);
            store.setTrim(clear);
            store.setScalePercent(100);
            boolean[] change = {false};
            AndroidWidgetPodPreview preview = new AndroidWidgetPodPreview(context, store, true, () -> {},
                    store.id(), null);
            View child = new View(context) {
                @Override protected void onDraw(Canvas canvas) {
                    canvas.drawColor(Color.MAGENTA);
                    if (change[0]) store.setScalePercent(50);
                }
            };
            preview.addView(child);
            for (int size : new int[]{208, 416}) {
                for (int[] trim : new int[][]{clear, {13, 6, 21, 17}}) {
                    store.setTrim(trim);
                    for (int pct : new int[]{25, 73, 100}) {
                        store.setScalePercent(pct);
                        for (int rotation = 0; rotation < 360; rotation += 90) {
                            Bitmap image = previewImage(preview, size, rotation);
                            try {
                                check(image.getPixel(size / 2, size / 2) == Color.MAGENTA, "visible centre");
                                check(image.getPixel(0, 0) == Color.TRANSPARENT, "circle clip");
                                check(child.getScaleX() == pct / 100f && child.getScaleY() == child.getScaleX(), "scale");
                                check(child.getLeft() == Math.round(208 - (240 - 240 * trim[0] / 100
                                        - 240 * trim[2] / 100) * child.getScaleX() / 2f
                                        - (240 * trim[0] / 100) * child.getScaleX()), "trim offset");
                                int[] row = new int[size];
                                // Only the synthetic child and the handle overlay, excluding dynamic status text.
                                for (int y = 0; y < size; y++) {
                                    image.getPixels(row, 0, size, 0, y, size, 1);
                                    for (int pixel : row)
                                        digest.update((byte) (pixel == Color.MAGENTA ? 1 : pixel == PodUi.BLUE ? 2 : 0));
                                }
                                frames++;
                            } finally { image.recycle(); }
                        }
                    }
                }
            }
            StringBuilder hash = new StringBuilder();
            for (byte value : digest.digest()) hash.append(String.format(java.util.Locale.ROOT, "%02x", value & 255));
            result.putString("geometryProof", frames + "/" + hash);
            store.setTrim(clear);
            store.setScalePercent(100);
            change[0] = true;
            Bitmap during = previewImage(preview, 416, 0);
            change[0] = false;
            Bitmap after = previewImage(preview, 416, 0);
            try {
                check(after.getPixel(268, 208) == PodUi.BLUE && after.getPixel(288, 208) != Color.MAGENTA,
                        "next frame adopts new scale");
                check(during.getPixel(328, 208) == PodUi.BLUE && during.getPixel(268, 208) == Color.MAGENTA,
                        "mixed preview scale");
            } finally { during.recycle(); after.recycle(); }

            // Touch must read the new crop even before a layout or draw.
            AndroidWidgetPodPreview buttons = new AndroidWidgetPodPreview(context, store, false, () -> {},
                    store.id(), null);
            View button = new View(context);
            button.setClickable(true);
            buttons.addView(button);
            store.setScalePercent(100);
            previewImage(buttons, 208, 0).recycle();
            store.setTrim(new int[]{40, 0, 40, 0});
            MotionEvent down = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, 133, 104, 0);
            try {
                check(!buttons.dispatchTouchEvent(down), "outside new crop");
                store.setTrim(clear);
                check(buttons.dispatchTouchEvent(down), "inside restored crop");
                down.setAction(MotionEvent.ACTION_CANCEL);
                buttons.dispatchTouchEvent(down);
            } finally { down.recycle(); }
        } finally {
            store.releaseSetupView();
            if (store.id() >= 0) store.remove();
            store.setTrim(clear);
            store.setScalePercent(initialScale);
        }
    }

    private int[] frame(int mode) throws Exception {
        frames++;
        store.editMode = mode;
        PodWidgetDeckActivity.DeckState state = PodWidgetDeckActivity.DeckState.empty();
        int[] expected = store.podShape();
        int[] shape = new int[AndroidWidgetResize.LENGTH];
        byte[] png;
        if (helper == null) {
            shape = store.podShape();
            png = PodWidgetDeckActivity.renderPage(context, new String[0], "", state, AndroidWidgetStore.PAGE);
        } else {
            png = (byte[]) helper.invoke(null, context, "", state, shape);
        }
        check(AndroidWidgetResize.valid(shape) && Arrays.equals(expected, shape), "helper limits");
        for (int n : shape) {
            digest.update((byte) (n >>> 8));
            digest.update((byte) n);
        }
        Bitmap image = BitmapFactory.decodeByteArray(png, 0, png.length);
        check(image != null && image.getWidth() == 416 && image.getHeight() == 416, "helper PNG");
        Bitmap local = PodWidgetDeckActivity.renderPageBitmap(context, new String[0], "", state, AndroidWidgetStore.PAGE);
        try {
            // Exclude live status and the clock face, which legitimately change between installs.
            int top = store.id() >= 0 && (mode == AndroidWidgetControls.MODE_HANDLES
                    || mode == AndroidWidgetControls.MODE_WIDGET) ? 325 : 80;
            int[] pixels = new int[416 * (360 - top)];
            int[] other = new int[pixels.length];
            image.getPixels(pixels, 0, 416, 0, top, 416, 360 - top);
            local.getPixels(other, 0, 416, 0, top, 416, 360 - top);
            check(Arrays.equals(pixels, other), "helper vs local pixels");
            for (int color : pixels) {
                digest.update((byte) (color >>> 24));
                digest.update((byte) (color >>> 16));
                digest.update((byte) (color >>> 8));
                digest.update((byte) color);
            }
        } finally {
            image.recycle();
            local.recycle();
        }
        return shape;
    }

    void run(Bundle result) throws Exception {
        check(store.id() < 0, "requires empty emulator slot");
        store.visible("frame-test", true);
        try {
            frame(AndroidWidgetControls.MODE_WIDGET);
            bind("Analog");
            int id = store.id();
            int[] initial = frame(AndroidWidgetControls.MODE_MENU);
            check(AndroidWidgetResize.canResize(initial), "resizable clock");
            frame(AndroidWidgetControls.MODE_VALUE);
            store.resize(initial[AndroidWidgetResize.MIN_WIDTH], initial[AndroidWidgetResize.MIN_HEIGHT]);
            int[] small = frame(AndroidWidgetControls.MODE_VALUE);
            store.resize(small[AndroidWidgetResize.MIN_WIDTH] + 40, small[AndroidWidgetResize.MIN_HEIGHT] + 40);
            int[] larger = frame(AndroidWidgetControls.MODE_VALUE);
            check(!Arrays.equals(small, larger), "new dimensions");
            frame(AndroidWidgetControls.MODE_HANDLES);
            frame(AndroidWidgetControls.MODE_WIDGET);
            store.setTrim(new int[]{5, 0, 5, 0});
            check(!AndroidWidgetResize.handlesAllowed(frame(AndroidWidgetControls.MODE_MENU)), "trim");
            frame(AndroidWidgetControls.MODE_REMOVE);
            bind("Stopwatch");
            check(store.id() != id && store.manager.getAppWidgetInfo(id) == null, "old id released");
            check(frame(AndroidWidgetControls.MODE_MENU)[AndroidWidgetResize.TRIMMED] == 0, "replacement");
            store.host.deleteAppWidgetId(store.id());
            check(frame(AndroidWidgetControls.MODE_MENU)[AndroidWidgetResize.HAS_INFO] == 0, "missing provider");
            store.handleAction(AndroidWidgetControls.MENU_VALUE);
            check(store.editMode == AndroidWidgetControls.MODE_MENU, "stale resize refused");
            store.remove();
            check(frame(AndroidWidgetControls.MODE_WIDGET)[AndroidWidgetResize.HAS_WIDGET] == 0, "empty");
        } finally {
            store.visible("frame-test", false);
            if (store.id() >= 0) store.remove();
            store.setTrim(new int[4]);
        }
        StringBuilder hash = new StringBuilder();
        for (byte value : digest.digest()) hash.append(String.format(java.util.Locale.ROOT, "%02x", value & 255));
        result.putString("frameProof", frames + "/" + (helper == null ? "prior" : "shared") + "/" + hash);
    }
}
