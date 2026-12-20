package app.inairos.toolkit;

import android.appwidget.AppWidgetProviderInfo;
import android.content.ComponentName;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Canvas;
import android.graphics.RectF;
import android.graphics.Paint;
import android.os.Bundle;
import android.view.MotionEvent;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * The Pod's Android Widget page Menu: Resize by value, Resize with handles, Remove widget. Drives the
 * helper's real widget view (raw and ordinary touches, the composed Pod frame) with app-like shapes,
 * then the real widget store and page drawing with the emulator's clock widget. Run from
 * {@link PodTitleInstrumentation}; needs "appwidget grantbind --package app.inairos.toolkit".
 */
final class AndroidWidgetMenuChecks {
    private static final ComponentName ANALOG = new ComponentName("com.google.android.deskclock",
            "com.android.alarmclock.AnalogAppWidgetProvider");

    static String verify(Context target) throws Exception {
        helper(target, null);
        store(target);
        return "; Android Widget Menu (screens, greyed choices, grab-bar drag on raw and ordinary touches,"
                + " back over a corner, second finger cancels, swipes off while editing, composed Pod frame,"
                + " real clock widget resize and page drawing)";
    }

    private static int[] shape(int mode, int width, int height, int trimmed) {
        return new int[]{mode, width, height, 60, 1024, 60, 1024, 3, 100, trimmed, 1, 1};
    }

    static void helper(Context target, Bundle result) throws Exception {
        Context fixture = new ContextWrapper(target) {
            @Override public SharedPreferences getSharedPreferences(String name, int mode) {
                return getBaseContext().getSharedPreferences("android_menu_fixture", mode);
            }
        };
        fixture.getSharedPreferences("", 0).edit().clear().commit();
        List<Integer> actions = new ArrayList<>();
        List<int[]> sizes = new ArrayList<>();
        int[] pageChanges = {0};
        PodWidgetDeckWindowView deck = new PodWidgetDeckWindowView(fixture, new PodWidgetDeckWindowView.Host() {
            public void onExit() {}
            public void onMediaAction(String token,int a) {}
            public void onVolume(int d) {}
            public void onWidgetAction(int a) { actions.add(a); }
            public void onAndroidWidgetResize(int width, int height) { sizes.add(new int[]{width, height}); }
            public void onHaptic() {}
            public void onPageChanged() { pageChanges[0]++; }
            public void onVisualChanged() {}
            public void onSketchSettingsChanged(int b, int e, int c, int bg, int m, boolean eraser) {}
        });
        try {
            deck.layout(0, 0, 416, 416);
            deck.setShakeClearEnabled(false);
            deck.setEnabledPages(new int[]{AndroidWidgetStore.PAGE, 0, 1});
            deck.showPage(AndroidWidgetStore.PAGE);
            deck.setAndroidWidgetShape(shape(0, 200, 120, 0));
            pageChanges[0] = 0;

            // Menu, then each choice and Back to the Menu (the app answers each step with a new shape).
            rawTap(deck, 96, 54);
            check(lastIs(actions, AndroidWidgetControls.MENU), "Menu opens the Menu");
            deck.setAndroidWidgetShape(shape(3, 200, 120, 0));
            rawTap(deck, 208, 155);
            check(lastIs(actions, AndroidWidgetControls.MENU_VALUE), "Resize by value");
            deck.setAndroidWidgetShape(shape(1, 200, 120, 0));
            rawTap(deck, 300, 167);
            check(lastIs(actions, AndroidWidgetControls.WIDER), "+ on the value screen");
            rawTap(deck, 96, 54);
            check(lastIs(actions, AndroidWidgetControls.BACK), "Back from the value screen");
            deck.setAndroidWidgetShape(shape(3, 200, 120, 0));
            rawTap(deck, 208, 271);
            check(lastIs(actions, AndroidWidgetControls.REMOVE_ASK), "Remove widget asks first");
            deck.setAndroidWidgetShape(shape(2, 200, 120, 0));
            rawTap(deck, 120, 266);
            check(lastIs(actions, AndroidWidgetControls.MENU), "Cancel returns to the Menu");

            // A greyed choice does nothing: a trimmed widget has no handles.
            deck.setAndroidWidgetShape(shape(3, 200, 120, 1));
            int count = actions.size();
            rawTap(deck, 208, 213);
            check(actions.size() == count, "Resize with handles is greyed for a trimmed widget");

            // Resize with handles.
            deck.setAndroidWidgetShape(shape(3, 200, 120, 0));
            rawTap(deck, 208, 213);
            check(lastIs(actions, AndroidWidgetControls.MENU_HANDLES), "Resize with handles");
            deck.setAndroidWidgetShape(shape(4, 200, 120, 0));
            Bitmap base = Bitmap.createBitmap(416, 416, Bitmap.Config.ARGB_8888);
            base.eraseColor(Color.BLACK);
            android.graphics.Paint marker = new android.graphics.Paint(); marker.setColor(Color.GREEN);
            new android.graphics.Canvas(base).drawRect(288,180,304,194,marker);
            Bitmap frame = deck.borrowPhysicalFrame(base);
            check(frame != null && frame != base && isBlue(frame.getPixel(308, 208)) && isBlue(frame.getPixel(308, 170)),
                    "The Pod frame shows the outline and the right handle at the widget's edge (x 308)");
            check(!isBlue(frame.getPixel(338, 170)), "Nothing drawn past the widget");
            save(frame, target, "android-handles-687.png");

            // Drag the right handle 30 to the right: width 260, height kept; no tap, no page change.
            count = actions.size();
            raw(deck, MotionEvent.ACTION_DOWN, 310, 210);
            raw(deck, MotionEvent.ACTION_MOVE, 325, 210);
            check(sizes.size() == 1 && sizes.get(0)[0] == 234, "The widget gets a live size before lift");
            Bitmap dragging = deck.borrowPhysicalFrame(base);
            check(dragging.getPixel(296,185) == Color.GREEN, "Live provider pixels retain their layout instead of stretching with the outline");
            check(isBlue(dragging.getPixel(323, 150)) || isBlue(dragging.getPixel(324, 150)), "The outline follows the finger");
            save(dragging, target, "android-handles-dragging-687.png");
            Bitmap updated = Bitmap.createBitmap(416,416,Bitmap.Config.ARGB_8888); updated.eraseColor(Color.BLACK);
            marker.setColor(Color.MAGENTA); new android.graphics.Canvas(updated).drawRect(280,176,300,190,marker);
            deck.setAndroidWidgetShape(shape(4,234,120,0));
            Bitmap live = deck.borrowPhysicalFrame(updated);
            check(live.getPixel(290,180) == Color.MAGENTA, "A new provider frame is visible while the finger remains held");
            updated.recycle();
            raw(deck, MotionEvent.ACTION_MOVE, 338, 210);
            raw(deck, MotionEvent.ACTION_UP, 338, 210);
            deck.handleRawGesture(310, 210, 338, 210, 400);
            check(sizes.size() == 2 && sizes.get(1)[0] == 260 && sizes.get(1)[1] == 120, "Lifting flushes the final 260 × 120");
            check(actions.size() == count + 2 && actions.get(count) == AndroidWidgetControls.RESIZE_BEGIN
                    && lastIs(actions, AndroidWidgetControls.RESIZE_END) && pageChanges[0] == 0, "Drag lifecycle is never a tap or a page swipe");
            Bitmap after = deck.borrowPhysicalFrame(base);
            check(isBlue(after.getPixel(338, 170)), "The outline stays at the new size until the app redraws");

            // A sideways swipe away from the handles doesn't change page while editing.
            deck.setAndroidWidgetShape(shape(4, 260, 120, 0));
            raw(deck, MotionEvent.ACTION_DOWN, 280, 335);
            raw(deck, MotionEvent.ACTION_MOVE, 200, 335);
            raw(deck, MotionEvent.ACTION_UP, 130, 335);
            deck.handleRawGesture(280, 335, 130, 335, 250);
            check(pageChanges[0] == 0 && deck.getPage() == AndroidWidgetStore.PAGE, "Swipes are off while resizing");

            // A second finger cancels the drag; nothing is reported.
            raw(deck, MotionEvent.ACTION_DOWN, 338, 208);
            raw(deck, MotionEvent.ACTION_MOVE, 360, 208);
            raw(deck, MotionEvent.ACTION_CANCEL, 360, 208);
            deck.handleRawContacts(2, new int[]{1, 2}, new float[]{360, 200}, new float[]{208, 208});
            deck.handleRawContacts(0, new int[0], new float[0], new float[0]);
            deck.handleRawGesture(338, 208, 360, 208, 300);
            check(lastIs(actions, AndroidWidgetControls.RESIZE_CANCEL), "A second finger cancels the live resize");
            int reported = sizes.size();

            // Back wins over a nearby corner of a large widget.
            deck.setAndroidWidgetShape(shape(4, 260, 220, 0));
            count = actions.size();
            rawTap(deck, 92, 60);
            check(actions.size() == count + 1 && lastIs(actions, AndroidWidgetControls.BACK) && sizes.size() == reported,
                    "Back over the top-left corner goes back, not resizing");

            // The ordinary touch path drags the same way.
            deck.setAndroidWidgetShape(shape(4, 200, 120, 0));
            touch(deck, MotionEvent.ACTION_DOWN, 208, 270);
            touch(deck, MotionEvent.ACTION_MOVE, 208, 290);
            touch(deck, MotionEvent.ACTION_UP, 208, 298);
            check(sizes.get(sizes.size()-1)[0] == 200 && sizes.get(sizes.size()-1)[1] == 180
                    && lastIs(actions, AndroidWidgetControls.RESIZE_END), "Bottom handle by touch: live height and final 180");

            // Leaving the page closes the editor on the app side too.
            deck.showPage(0);
            check(lastIs(actions, AndroidWidgetControls.EXIT), "Leaving the page exits the editor");
            Bitmap other = deck.borrowPhysicalFrame(base);
            check(other == base, "No handles on other pages");
            deck.showPage(AndroidWidgetStore.PAGE);
            // The overlay cases end outside edit mode. Run them after verifying the page exit.
            Bitmap borrowed = null;
            if (result != null) {
                overlay(deck, result);
                borrowed = feedback(deck, result);
                settingsFrames(deck, result);
            }
            deck.setAndroidWidgetShape(shape(4, 200, 120, 0));
            raw(deck, MotionEvent.ACTION_DOWN, 308, 208);
            raw(deck, MotionEvent.ACTION_MOVE, 320, 208);
            deck.release();
            check(lastIs(actions, AndroidWidgetControls.RESIZE_CANCEL), "Releasing the helper cancels a live drag");
            if (borrowed != null) {
                check(borrowed.isRecycled() && !base.isRecycled(), "Feedback and caller ownership");
                check(feedbackCanvas(deck) == null, "Released canvas still held");
                check(canvasField(deck, "settingsCanvas") == null, "Settings canvas retained after release");
            }
            base.recycle();
        } finally {
            deck.release();
            fixture.getSharedPreferences("", 0).edit().clear().commit();
        }
    }

    private static Canvas feedbackCanvas(PodWidgetDeckWindowView deck) throws Exception {
        return canvasField(deck, "feedbackCanvas");
    }

    private static Canvas canvasField(PodWidgetDeckWindowView deck, String name) throws Exception {
        try {
            java.lang.reflect.Field field = PodWidgetDeckWindowView.class.getDeclaredField(name);
            field.setAccessible(true);
            return (Canvas) field.get(deck);
        } catch (NoSuchFieldException previousBuild) {
            return null;
        }
    }

    private static void settingsFrames(PodWidgetDeckWindowView deck, Bundle result) throws Exception {
        java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-256");
        java.nio.ByteBuffer pixels = java.nio.ByteBuffer.allocate(416 * 416 * 4);
        Bitmap input = Bitmap.createBitmap(173, 89, Bitmap.Config.ARGB_8888);
        Bitmap sheet = Bitmap.createBitmap(64, 52 * WidgetPages.COUNT, Bitmap.Config.ARGB_8888);
        try {
            Canvas atlas = new Canvas(sheet);
            Paint fill = new Paint();
            for (int page = 0; page < WidgetPages.COUNT; page++) {
                fill.setColor(Color.rgb(page * 5, 32, 122));
                atlas.drawRect(0, page * 52, 64, page * 52 + 52, fill);
            }
            deck.setSheet(sheet);
            deck.setEnabledPages(new int[]{AndroidWidgetStore.PAGE, WidgetPages.POD_SETTINGS, 0});
            deck.showPage(WidgetPages.POD_SETTINGS);
            Bitmap first = deck.borrowPhysicalFrame(null);
            Canvas retained = canvasField(deck, "settingsCanvas");
            for (int i = 0; i < 36; i++) {
                if (i % 6 == 0) {
                    deck.showPage(WidgetPages.POD_SETTINGS);
                    deck.setPodSettingsState(PodSettingsState.initial().withBrightness(
                            PodBrightnessPolicy.OK, 17 + i, false));
                    if (i / 6 % 3 == 1) rawTap(deck, 208, 110);
                    if (i / 6 % 3 == 2) rawTap(deck, 208, 151);
                }
                int page = i / 6 % 3 == 0 ? WidgetPages.POD_SETTINGS : WidgetPages.WIDGET_SETUP;
                check(deck.getPage() == page, "Settings navigation");
                if (i % 6 == 1 && page == WidgetPages.POD_SETTINGS) raw(deck, MotionEvent.ACTION_DOWN, 246, 232);
                if (i % 6 == 3 && page == WidgetPages.POD_SETTINGS) raw(deck, MotionEvent.ACTION_CANCEL, 246, 232);
                int color = i % 3 == 1 ? Color.TRANSPARENT : Color.rgb(184, i, 19);
                input.eraseColor(color);
                int generation = input.getGenerationId();
                boolean useSheet = i % 3 == 0;
                Bitmap frame = deck.borrowPhysicalFrame(useSheet ? null : input);
                check(first == frame && first != input && first != sheet, "Settings bitmap replaced");
                check(frame.getPixel(5, 5) == (useSheet ? Color.rgb(page * 5, 32, 122) : color),
                        "Stale settings frame or wrong page crop");
                check(input.getGenerationId() == generation, "Changed settings override");
                if (retained != null) check(retained == canvasField(deck, "settingsCanvas")
                        && retained.getSaveCount() == 1, "Settings canvas replaced or clip leaked");
                pixels.clear();
                frame.copyPixelsToBuffer(pixels);
                digest.update(pixels.array());
            }
            StringBuilder hash = new StringBuilder();
            for (byte value : digest.digest()) hash.append(String.format(java.util.Locale.ROOT, "%02x", value & 255));
            result.putString("settingsProof", "36/" + hash);
            check(retained != null, "No retained settings canvas");
            deck.showPage(AndroidWidgetStore.PAGE);
        } finally {
            deck.setSheet(null);
            check(!sheet.isRecycled() && !input.isRecycled(), "Recycled borrowed settings input");
            sheet.recycle();
            input.recycle();
        }
    }

    private static Bitmap feedback(PodWidgetDeckWindowView deck, Bundle result) throws Exception {
        java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-256");
        java.nio.ByteBuffer pixels = java.nio.ByteBuffer.allocate(416 * 416 * 4);
        Bitmap small = Bitmap.createBitmap(137, 93, Bitmap.Config.ARGB_8888);
        Bitmap large = Bitmap.createBitmap(513, 300, Bitmap.Config.ARGB_8888);
        try {
            deck.setAndroidWidgetShape(shape(4, 200, 120, 0));
            Bitmap first = deck.borrowPhysicalFrame(small);
            Canvas canvas = feedbackCanvas(deck);
            for (int i = 0; i < 24; i++) {
                Bitmap input = i % 2 == 0 ? large : small;
                int color = i % 3 == 0 ? Color.TRANSPARENT : Color.rgb(i, 68, 194);
                input.eraseColor(color);
                int generation = input.getGenerationId();
                Bitmap frame = deck.borrowPhysicalFrame(input);
                check(frame == first && frame != input && frame.getPixel(5, 5) == color, "Stale layer or pixels");
                check(generation == input.getGenerationId(), "Overwrote caller frame");
                if (canvas != null) check(canvas == feedbackCanvas(deck) && canvas.getSaveCount() == 1,
                        "Canvas replacement or unbalanced draw");
                pixels.clear();
                frame.copyPixelsToBuffer(pixels);
                digest.update(pixels.array());
                if (i == 11) {
                    deck.showPage(0);
                    check(deck.borrowPhysicalFrame(input) == input, "Stale feedback after page change");
                    deck.showPage(AndroidWidgetStore.PAGE);
                    deck.setAndroidWidgetShape(shape(4, 200, 120, 0));
                }
            }
            StringBuilder hash = new StringBuilder();
            for (byte value : digest.digest()) hash.append(String.format(java.util.Locale.ROOT, "%02x", value & 255));
            result.putString("feedbackProof", "24/" + hash);
            check(canvas != null, "No retained feedback canvas");
            return first;
        } finally {
            small.recycle();
            large.recycle();
        }
    }

    private static final class OutlineCanvas extends Canvas {
        RectF first;
        boolean reused = true;
        int outlines;
        OutlineCanvas(Bitmap image) { super(image); }
        @Override public void drawRect(RectF rect, Paint paint) {
            if (first == null) first = rect;
            else reused &= first == rect;
            outlines++;
            super.drawRect(rect, paint);
        }
    }

    /** Exercise the actual 416-unit overlay, including small handles that overlap. */
    private static void overlay(PodWidgetDeckWindowView deck, Bundle result) throws Exception {
        java.lang.reflect.Method draw = PodWidgetDeckWindowView.class.getDeclaredMethod("drawAndroidHandles", Canvas.class);
        draw.setAccessible(true);
        java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-256");
        Bitmap image = Bitmap.createBitmap(416, 416, Bitmap.Config.ARGB_8888);
        OutlineCanvas canvas = new OutlineCanvas(image);
        java.nio.ByteBuffer pixels = java.nio.ByteBuffer.allocate(image.getByteCount());
        int frames = 0;
        try {
            for (int[] dims : new int[][]{{200, 120, 100}, {60, 60, 25}, {601, 347, 73}}) {
                for (int axes = 1; axes <= 3; axes++) {
                    int[] input = shape(4, dims[0], dims[1], 0);
                    input[AndroidWidgetResize.FLAGS] = axes;
                    input[AndroidWidgetResize.SCALE] = dims[2];
                    deck.setAndroidWidgetShape(input);
                    float scale = AndroidWidgetResize.fit(input, dims[0], dims[1]);
                    for (int sx = -1; sx <= 1; sx++) for (int sy = -1; sy <= 1; sy++) {
                        if ((sx != 0 && axes == 2) || (sy != 0 && axes == 1)) continue;
                        boolean held = sx != 0 || sy != 0;
                        float x = 208f + sx * dims[0] * scale / 2f;
                        float y = 208f + sy * dims[1] * scale / 2f;
                        if (held) raw(deck, MotionEvent.ACTION_DOWN, x, y);
                        image.eraseColor(Color.TRANSPARENT);
                        draw.invoke(deck, canvas);
                        if (held && dims[0] == 200)
                            check(image.getPixel(Math.round(x), Math.round(y)) == Color.WHITE, "selected handle");
                        pixels.clear();
                        image.copyPixelsToBuffer(pixels);
                        digest.update(pixels.array());
                        frames++;
                        if (held) raw(deck, MotionEvent.ACTION_CANCEL, x, y);
                    }
                }
            }
            check(frames == 45 && canvas.outlines == frames, "every enabled outline");
            for (int flag : new int[]{AndroidWidgetResize.FLAGS, AndroidWidgetResize.TRIMMED,
                    AndroidWidgetResize.HAS_INFO, AndroidWidgetResize.MODE}) {
                int[] input = shape(4, 200, 120, 0);
                input[flag] = flag == AndroidWidgetResize.TRIMMED ? 1 : 0;
                deck.setAndroidWidgetShape(input);
                image.eraseColor(Color.TRANSPARENT);
                draw.invoke(deck, canvas);
                check(canvas.outlines == frames && image.getPixel(308, 208) == Color.TRANSPARENT, "hidden handles");
            }
            StringBuilder hash = new StringBuilder();
            for (byte value : digest.digest()) hash.append(String.format(java.util.Locale.ROOT, "%02x", value & 255));
            result.putString("overlayProof", frames + "/" + hash);
            check(canvas.reused, "allocated a new outline per draw");
        } finally {
            canvas.setBitmap(null);
            image.recycle();
        }
    }

    private static void store(Context target) throws Exception {
        AndroidWidgetStore store = AndroidWidgetStore.get(target);
        int saved = store.editMode;
        check(store.id() < 0, "Emulator store starts without a widget (test data only)");
        try {
            // No widget: the Menu opens, its resize and remove choices do nothing.
            store.editMode = 0;
            store.handleAction(AndroidWidgetControls.MENU);
            check(store.editMode == AndroidWidgetControls.MODE_MENU, "Menu opens without a widget");
            store.handleAction(AndroidWidgetControls.MENU_VALUE);
            store.handleAction(AndroidWidgetControls.MENU_HANDLES);
            store.handleAction(AndroidWidgetControls.REMOVE_ASK);
            check(store.editMode == AndroidWidgetControls.MODE_MENU, "Greyed choices do nothing");
            int[] none = store.podShape();
            check(AndroidWidgetResize.valid(none) && none[AndroidWidgetResize.HAS_WIDGET] == 0, "Shape without a widget");
            saveRender(target, "android-menu-empty-687.png");
            store.handleAction(AndroidWidgetControls.BACK);
            check(store.editMode == 0, "Back from the Menu");

            int id = bind(store);
            try {
                check(store.replace(id), "Clock widget saved");
                store.visible("menu-test", true);
                for (int i = 0; i < 30 && !store.refreshContent(); i++) android.os.SystemClock.sleep(100);
                AppWidgetProviderInfo info = store.info();
                check(info != null && (info.resizeMode & 3) == 3, "The clock resizes both ways");
                int[] s = store.podShape();
                check(AndroidWidgetResize.handlesAllowed(s) && AndroidWidgetResize.canRemove(s), "Shape allows handles and remove");
                check(s[AndroidWidgetResize.MIN_WIDTH] == AndroidWidgetStore.layoutMinimumWidth(info)
                        && s[AndroidWidgetResize.MAX_WIDTH] == AndroidWidgetStore.maximumWidth(info)
                        && s[AndroidWidgetResize.MAX_HEIGHT] == AndroidWidgetStore.maximumHeight(info), "Same limits as the Widget Deck page");

                store.handleAction(AndroidWidgetControls.MENU);
                saveRender(target, "android-menu-687.png");
                store.handleAction(AndroidWidgetControls.MENU_VALUE);
                check(store.editMode == AndroidWidgetControls.MODE_VALUE, "Resize by value opens");
                int width = store.width();
                store.handleAction(AndroidWidgetControls.WIDER);
                check(store.width() == Math.min(s[AndroidWidgetResize.MAX_WIDTH], width + 10), "+ adds 10");
                saveRender(target, "android-value-687.png");
                store.handleAction(AndroidWidgetControls.BACK);
                check(store.editMode == AndroidWidgetControls.MODE_MENU, "Back to the Menu");
                check(!store.resizeFromHandles(240, 200), "Grab-bar sizes only apply on the handles screen");
                store.handleAction(AndroidWidgetControls.MENU_HANDLES);
                check(store.editMode == AndroidWidgetControls.MODE_HANDLES, "Resize with handles opens");
                check(!store.resizeFromHandles(240, 200), "A live size requires Begin");
                store.handleAction(AndroidWidgetControls.RESIZE_BEGIN);
                check(store.resizeFromHandles(240, 200) && store.width() == 240 && store.height() == 200, "Grab-bar size saved");
                check(store.resizeFromHandles(5000, 10) && store.width() == s[AndroidWidgetResize.MAX_WIDTH]
                        && store.height() == AndroidWidgetStore.layoutMinimumHeight(info), "Clamped like every resize");
                store.resizeFromHandles(240, 200);
                store.handleAction(AndroidWidgetControls.RESIZE_END);
                byte[] png = saveRender(target, "android-handles-page-687.png");
                Bitmap page = BitmapFactory.decodeByteArray(png, 0, png.length);
                check(page != null && page.getWidth() == 416, "Handles page drawn");
                check(!isBlue(page.getPixel(328, 208)), "The app draws no handles itself (the Pod helper does)");
                // What the Pod shows: the page with the helper's outline and grab bars on top.
                Bitmap pod = composeOnPod(target, page, store.podShape());
                check(isBlue(pod.getPixel(328, 208)) && isBlue(pod.getPixel(208, 108)), "Grab bars sit on the widget's edges");
                save(pod, target, "android-handles-pod-687.png");
                page.recycle();
                store.setTrim(new int[]{5, 0, 0, 0});
                check(!store.resizeFromHandles(260, 200), "No grab-bar sizes for a trimmed widget");
                store.setTrim(new int[]{0, 0, 0, 0});
                store.handleAction(AndroidWidgetControls.EXIT);
                check(store.editMode == 0, "Exit returns to the widget");
                store.handleAction(AndroidWidgetControls.MENU);
                store.handleAction(AndroidWidgetControls.REMOVE_ASK);
                check(store.editMode == AndroidWidgetControls.MODE_REMOVE, "Remove asks first");
                store.handleAction(AndroidWidgetControls.REMOVE);
                check(store.editMode == 0 && store.id() < 0, "Remove removes the widget");
            } finally {
                store.visible("menu-test", false);
                if (store.id() >= 0) store.remove();
                if (store.manager.getAppWidgetInfo(id) != null) store.host.deleteAppWidgetId(id);
                store.setScalePercent(100);
                store.setTrim(new int[]{0, 0, 0, 0});
            }
        } finally {
            store.editMode = saved;
        }
    }

    /** The helper's composed Pod frame for an app page picture and shape (a copy; the helper's own frame is reused). */
    private static Bitmap composeOnPod(Context target, Bitmap page, int[] shape) {
        PodWidgetDeckWindowView deck = new PodWidgetDeckWindowView(target, new PodWidgetDeckWindowView.Host() {
            public void onExit() {}
            public void onMediaAction(String token,int a) {}
            public void onVolume(int d) {}
            public void onWidgetAction(int a) {}
            public void onHaptic() {}
            public void onPageChanged() {}
            public void onVisualChanged() {}
            public void onSketchSettingsChanged(int b, int e, int c, int bg, int m, boolean eraser) {}
        });
        try {
            deck.layout(0, 0, 416, 416);
            deck.setShakeClearEnabled(false);
            deck.setEnabledPages(new int[]{AndroidWidgetStore.PAGE, 0});
            deck.showPage(AndroidWidgetStore.PAGE);
            deck.setAndroidWidgetShape(shape);
            Bitmap frame = deck.borrowPhysicalFrame(page);
            return frame.copy(Bitmap.Config.ARGB_8888, false);
        } finally { deck.release(); }
    }

    private static int bind(AndroidWidgetStore store) {
        int id = store.host.allocateAppWidgetId();
        if (!store.manager.bindAppWidgetIdIfAllowed(id, ANALOG)) {
            store.host.deleteAppWidgetId(id);
            throw new AssertionError("Grant bind first: adb shell appwidget grantbind --package app.inairos.toolkit");
        }
        return id;
    }

    private static byte[] saveRender(Context target, String name) throws Exception {
        byte[] png = PodWidgetDeckActivity.renderPage(target, new String[0], "", PodWidgetDeckActivity.DeckState.empty(),
                AndroidWidgetStore.PAGE);
        try (FileOutputStream out = new FileOutputStream(new File(target.getExternalFilesDir(null), name))) { out.write(png); }
        return png;
    }

    private static void save(Bitmap bitmap, Context target, String name) {
        try (FileOutputStream out = new FileOutputStream(new File(target.getExternalFilesDir(null), name))) {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
        } catch (java.io.IOException failure) { throw new AssertionError(failure); }
    }

    private static boolean isBlue(int color) {
        return Color.blue(color) > 150 && Color.red(color) < 140 && Color.alpha(color) > 200;
    }

    private static void raw(PodWidgetDeckWindowView deck, int action, float x, float y) { deck.handleRawPointer(action, x, y); }

    private static void rawTap(PodWidgetDeckWindowView deck, float x, float y) {
        raw(deck, MotionEvent.ACTION_DOWN, x, y);
        raw(deck, MotionEvent.ACTION_UP, x, y);
        deck.handleRawGesture(x, y, x, y, 80);
    }

    private static void touch(PodWidgetDeckWindowView deck, int action, float x, float y) {
        long now = android.os.SystemClock.uptimeMillis();
        MotionEvent event = MotionEvent.obtain(now, now, action, x, y, 0);
        try { deck.onTouchEvent(event); } finally { event.recycle(); }
    }

    private static boolean lastIs(List<Integer> list, int value) { return !list.isEmpty() && list.get(list.size() - 1) == value; }

    private static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); }

    private AndroidWidgetMenuChecks() {}
}
