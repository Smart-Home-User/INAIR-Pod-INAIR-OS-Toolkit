package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.widget.ImageView;

import java.io.ByteArrayOutputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * 978 ("Yes, measure then trim", as long as no feature changes; and "bubble leve keeps saying 'Place flat,
 * on side or upright' ... i dont think that message should appear"). Checks the trims and the bubble level:
 * app icons cached at the largest size Toolkit shows them (72 dp) and dropped when their page closes; Window
 * Controls reusing one picture instead of a new one per redraw; the helper keeping the widget sheet compressed while
 * the widgets are closed; the widgets' wallpaper buffers and the bundled font fallback freed; the level always taking
 * the nearest orientation.
 */
final class Memory978Fixture {
    private final Instrumentation inst;
    private final Context context;
    private int checks;

    private Memory978Fixture(Instrumentation inst) {
        this.inst = inst;
        this.context = inst.getTargetContext();
    }

    static int run(Instrumentation inst) throws Exception {
        Memory978Fixture f = new Memory978Fixture(inst);
        f.icons();
        f.iconCache();
        f.windowControlsFrame();
        f.widgetSheet();
        f.wallpaperBuffers();
        f.fontFallback();
        f.bubbleLevel();
        return f.checks;
    }

    private void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        checks++;
    }

    // ---- app icons ----

    private void icons() throws Exception {
        Resources resources = context.getResources();
        AppIconLoader loader = new AppIconLoader(context);
        try {
            int max = Math.round(AppIconLoader.MAX_ICON_DP * resources.getDisplayMetrics().density);
            check(AppIconLoader.MAX_ICON_DP == DrawerPrefs.ICON_DP[DrawerPrefs.ICON_DP.length - 1],
                    "The icon size kept is the App Drawer's Large icon (" + AppIconLoader.MAX_ICON_DP + " dp)");
            Bitmap big = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888);
            big.eraseColor(Color.rgb(200, 30, 40));
            Drawable shrunk = loader.shrink(new BitmapDrawable(resources, big));
            check(shrunk instanceof BitmapDrawable s && s.getBitmap().getWidth() == max
                            && s.getBitmap().getHeight() == max,
                    "A 512 px icon is kept at 72 dp (" + max + " px)");
            Bitmap kept = ((BitmapDrawable) shrunk).getBitmap();
            check(kept.getPixel(max / 2, max / 2) == Color.rgb(200, 30, 40), "...and still looks the same");
            check(kept.getDensity() == resources.getDisplayMetrics().densityDpi
                            && shrunk.getIntrinsicWidth() == max,
                    "...at the page's density, so it measures 72 dp");
            Bitmap wide = Bitmap.createBitmap(400, 200, Bitmap.Config.ARGB_8888);
            Drawable wideShrunk = loader.shrink(new BitmapDrawable(resources, wide));
            check(wideShrunk instanceof BitmapDrawable w && w.getBitmap().getWidth() == max
                            && Math.abs(w.getBitmap().getHeight() - max / 2) <= 1,
                    "A wide icon keeps its shape");
            Drawable small = new BitmapDrawable(resources, Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888));
            check(loader.shrink(small) == small, "A small icon is kept as it is");
            Drawable app = context.getPackageManager().getApplicationIcon(context.getPackageName());
            Drawable appShrunk = loader.shrink(app);
            check(appShrunk instanceof BitmapDrawable a && a.getBitmap().getWidth() <= max
                            && a.getBitmap().getHeight() <= max && visible(a.getBitmap()),
                    "Toolkit's own launcher icon is drawn into a 72 dp picture");
        } finally {
            loader.close();
        }
    }

    private static boolean visible(Bitmap bitmap) {
        int shown = 0;
        for (int y = 0; y < bitmap.getHeight(); y += 4)
            for (int x = 0; x < bitmap.getWidth(); x += 4)
                if (Color.alpha(bitmap.getPixel(x, y)) > 0) shown++;
        return shown > 10;
    }

    private void iconCache() throws Exception {
        String pkg = context.getPackageName();
        AppIconLoader[] loader = new AppIconLoader[1];
        ImageView[] view = new ImageView[1];
        inst.runOnMainSync(() -> {
            loader[0] = new AppIconLoader(context);
            view[0] = new ImageView(context);
            loader[0].bind(view[0], pkg);
        });
        boolean[] loaded = new boolean[1];
        long until = SystemClock.uptimeMillis() + 5000;
        while (!loaded[0] && SystemClock.uptimeMillis() < until) {
            SystemClock.sleep(50);
            inst.runOnMainSync(() -> loaded[0] = loader[0].loaded(pkg));
        }
        check(loaded[0], "An app icon loads");
        int max = Math.round(AppIconLoader.MAX_ICON_DP * context.getResources().getDisplayMetrics().density);
        Drawable[] shown = new Drawable[1];
        inst.runOnMainSync(() -> shown[0] = view[0].getDrawable());
        check(shown[0] instanceof BitmapDrawable b && b.getBitmap().getWidth() <= max,
                "The list shows the 72 dp copy");
        inst.runOnMainSync(() -> {
            loader[0].close();
            loaded[0] = loader[0].loaded(pkg);
        });
        check(!loaded[0], "Closing the page drops the cached icons");
    }

    // ---- Window Controls ----

    private void windowControlsFrame() throws Exception {
        Throwable[] failure = new Throwable[1];
        inst.runOnMainSync(() -> {
            DisplayModePanel panel = new DisplayModePanel(context, null);
            try {
                Field actual = DisplayModePanel.class.getDeclaredField("actual");
                Field draft = DisplayModePanel.class.getDeclaredField("draft");
                Field page = DisplayModePanel.class.getDeclaredField("page");
                actual.setAccessible(true);
                draft.setAccessible(true);
                page.setAccessible(true);
                DisplayModePanel.ModeState state = new DisplayModePanel.ModeState(3, false, true, "1920x1080", true);
                actual.set(panel, state);
                draft.set(panel, state.copy());
                Method draw = DisplayModePanel.class.getDeclaredMethod("drawPanel", int.class, int.class);
                draw.setAccessible(true);
                Bitmap first = (Bitmap) draw.invoke(panel, 1920, 1080);
                page.setInt(panel, 1);
                Bitmap second = (Bitmap) draw.invoke(panel, 1920, 1080);
                check(first == second && !second.isRecycled() && panel.panelFrameForTest() == second,
                        "Window Controls redraws into one picture (it made a new one for every redraw)");
                Bitmap other = (Bitmap) draw.invoke(panel, 1440, 1080);
                check(other != null && !other.isRecycled() && panel.panelFrameForTest() == other,
                        "A different size gets its own picture");
                check(first == other || first.isRecycled(), "...and the old one is freed");
                panel.hide();
                check(panel.panelFrameForTest() == null && other.isRecycled(), "Closing Window Controls frees it");
            } catch (Throwable e) {
                failure[0] = e;
            } finally {
                panel.destroy();
            }
        });
        if (failure[0] instanceof AssertionError a) throw a;
        if (failure[0] != null) throw new AssertionError(failure[0]);
    }

    // ---- the helper's widget sheet ----

    private void widgetSheet() throws Exception {
        PrivilegedUserService helper = new PrivilegedUserService();
        Bitmap sheet = Bitmap.createBitmap(416, WidgetPages.SHEET_HEIGHT, Bitmap.Config.ARGB_8888);
        sheet.eraseColor(Color.rgb(10, 20, 30));
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        sheet.compress(Bitmap.CompressFormat.PNG, 100, png);
        sheet.recycle();
        Method update = PrivilegedUserService.class.getDeclaredMethod("updatePodWidgetDeckInternal", byte[].class);
        Method ensure = PrivilegedUserService.class.getDeclaredMethod("ensurePodWidgetDeckSheet");
        Method ready = PrivilegedUserService.class.getDeclaredMethod("podWidgetDeckFrameReady");
        Method release = PrivilegedUserService.class.getDeclaredMethod("releasePodWidgetDeckSheetBitmap");
        update.setAccessible(true);
        ensure.setAccessible(true);
        ready.setAccessible(true);
        release.setAccessible(true);
        check((boolean) update.invoke(helper, (Object) png.toByteArray()), "The helper accepts the widget sheet");
        Object[] kept = helper.podWidgetDeckSheetForTest();
        check(kept[0] == null && kept[1] != null,
                "While the widgets are closed it keeps the sheet compressed (it kept an 11 MB picture)");
        check((boolean) ready.invoke(helper), "...and still counts as ready to open");
        check((boolean) ensure.invoke(helper), "Opening decodes it");
        kept = helper.podWidgetDeckSheetForTest();
        check(kept[0] instanceof Bitmap b && b.getWidth() == 416 && b.getHeight() == WidgetPages.SHEET_HEIGHT,
                "...to the full sheet");
        release.invoke(helper);
        kept = helper.podWidgetDeckSheetForTest();
        check(kept[0] == null && kept[1] != null, "Closing drops the picture and keeps the compressed copy");
        Bitmap wrong = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888);
        ByteArrayOutputStream bad = new ByteArrayOutputStream();
        wrong.compress(Bitmap.CompressFormat.PNG, 100, bad);
        wrong.recycle();
        check(!(boolean) update.invoke(helper, (Object) bad.toByteArray())
                        && helper.podWidgetDeckSheetForTest()[1] == kept[1],
                "A picture of the wrong size is refused and the kept sheet stays");
    }

    // ---- the widgets' wallpaper buffers ----

    private void wallpaperBuffers() throws Exception {
        Throwable[] failure = new Throwable[1];
        inst.runOnMainSync(() -> {
            try {
                Context fixture = new android.content.ContextWrapper(context) {
                    @Override public SharedPreferences getSharedPreferences(String name, int mode) {
                        return getBaseContext().getSharedPreferences("memory978_fixture", mode);
                    }
                };
                PodWidgetDeckWindowView deck = new PodWidgetDeckWindowView(fixture, new PodWidgetDeckWindowView.Host() {
                    public void onExit() {}
                    public void onMediaAction(String token, int a) {}
                    public void onVolume(int d) {}
                    public void onWidgetAction(int a) {}
                    public void onCameraZoom(CameraZoom.View view, boolean done) {}
                    public void onHaptic() {}
                    public void onPageChanged() {}
                    public void onVisualChanged() {}
                    public void onSketchSettingsChanged(int b, int e, int c, int bg, int m, boolean eraser) {}
                });
                Field frame = PodWidgetDeckWindowView.class.getDeclaredField("wallpaperFrame");
                Field mask = PodWidgetDeckWindowView.class.getDeclaredField("indicatorMaskFrame");
                frame.setAccessible(true);
                mask.setAccessible(true);
                Bitmap a = Bitmap.createBitmap(416, 416, Bitmap.Config.ARGB_8888);
                Bitmap b = Bitmap.createBitmap(416, 416, Bitmap.Config.ARGB_8888);
                frame.set(deck, a);
                mask.set(deck, b);
                deck.release();
                check(a.isRecycled() && b.isRecycled() && frame.get(deck) == null && mask.get(deck) == null,
                        "Closing the widgets frees the wallpaper page's drawing buffers");
            } catch (Throwable e) {
                failure[0] = e;
            }
        });
        if (failure[0] instanceof AssertionError a) throw a;
        if (failure[0] != null) throw new AssertionError(failure[0]);
    }

    // ---- the bundled font fallback ----

    private void fontFallback() throws Exception {
        Field legacy = SafeBitmapText.class.getDeclaredField("legacy");
        Field installed = SafeBitmapText.class.getDeclaredField("installed");
        legacy.setAccessible(true);
        installed.setAccessible(true);
        Object savedInstalled = installed.get(null);
        Object savedLegacy = legacy.get(null);
        try {
            Class<?> type = Class.forName("app.inairos.toolkit.SafeBitmapText$Legacy");
            Constructor<?> make = type.getDeclaredConstructor(Context.class);
            make.setAccessible(true);
            synchronized (SafeBitmapText.class) {
                installed.set(null, null);
                legacy.set(null, make.newInstance(context));
            }
            check(SafeBitmapText.holdsLegacyForTest(), "The helper starts with the bundled font image");
            SafeBitmapText.Export export = SafeBitmapText.export();
            check(export != null, "The app renders its font image");
            SafeBitmapText.install(SafeBitmapText.decode(export.png(), export.codepoints(), export.metrics()));
            check(SafeBitmapText.installedSystemFont() && !SafeBitmapText.holdsLegacyForTest(),
                    "Once the app's font image arrives the bundled one (1.6 MB) is let go");
        } finally {
            synchronized (SafeBitmapText.class) {
                installed.set(null, savedInstalled);
                legacy.set(null, savedLegacy);
            }
        }
    }

    // ---- the bubble level ----

    private void bubbleLevel() {
        float g = 9.80665f;
        // Between flat and on its smooth side with the long edge tilted too (on its side only the long edge is
        // measured), then a corner, then a far tilt toward upright.
        float n = (float) Math.sqrt(.74 * .74 + .20 * .20 + .64 * .64);
        float[][] tilts = {
                {-g * .74f / n, g * .20f / n, g * .64f / n},
                {-g / (float) Math.sqrt(3), g / (float) Math.sqrt(3), g / (float) Math.sqrt(3)},
                {0, g * sin(50), g * cos(50)},
        };
        for (float[] tilt : tilts) {
            LevelReadings level = new LevelReadings();
            long time = 10_000_000_000L;
            for (int i = 0; i < 40; i++) {
                time += 20_000_000L;
                level.sample(tilt[0], tilt[1], tilt[2], time);
            }
            LevelReadings.Reading reading = level.snapshot(time, true);
            check(LevelReadoutOrientation.measurable(reading.geometry())
                            && Float.isFinite(reading.pitch()) && Float.isFinite(reading.roll())
                            && !reading.status().startsWith("Place flat"),
                    "A tilted Pod still gets a bubble and angles, not 'Place flat, on side or upright' ("
                            + reading.status() + ")");
            check(!LevelReadings.isLevel(reading.pitch(), reading.roll(), true, false, reading.geometry()),
                    "...and is never shown as level");
        }
        LevelReadings side = new LevelReadings();
        long time = 10_000_000_000L;
        for (int i = 0; i < 40; i++) {
            time += 20_000_000L;
            side.sample(g * sin(60), 0, g * cos(60), time);
        }
        check(LevelReadings.VOLUME_SIDE_WARNING.equals(side.snapshot(time, true).status()),
                "The Volume-button side down still shows its warning");
    }

    private static float sin(float degrees) { return (float) Math.sin(Math.toRadians(degrees)); }
    private static float cos(float degrees) { return (float) Math.cos(Math.toRadians(degrees)); }
}
