package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.graphics.Bitmap;
import android.os.SystemClock;
import android.view.MotionEvent;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Proxy;
import java.util.concurrent.atomic.AtomicReference;

/** 1098 emulator checks. */
final class Checks1098 {
    private Checks1098() { }

    private static void check(boolean ok, String text) { if (!ok) throw new AssertionError(text); }

    private static void main(Instrumentation test, Runnable work) {
        AtomicReference<Throwable> error = new AtomicReference<>();
        test.runOnMainSync(() -> { try { work.run(); } catch (Throwable e) { error.set(e); } });
        if (error.get() != null) throw new AssertionError(error.get());
    }

    private static void save(Bitmap image, File dir, String name) {
        try (FileOutputStream out = new FileOutputStream(new File(dir, name))) {
            image.compress(Bitmap.CompressFormat.PNG, 100, out);
        } catch (java.io.IOException e) { throw new AssertionError(e); }
    }

    private static void tap(PodWidgetDeckWindowView v, float fx, float fy) {
        int x = Math.round(fx), y = Math.round(fy);
        v.handleRawPointer(MotionEvent.ACTION_DOWN, x, y);
        v.handleRawPointer(MotionEvent.ACTION_UP, x, y);
        v.handleRawGesture(x, y, x, y, 90);
    }

    private static float[] centre(float[] r) { return new float[]{(r[0] + r[2]) / 2f, (r[1] + r[3]) / 2f}; }

    /** Fails on exact 1097: Wallpaper was hidden by default and Pod Settings had no styles card. */
    static String previous(Instrumentation test) {
        boolean wallpaper = false;
        for (int page : WidgetPages.defaultVisible()) wallpaper |= page == WidgetPages.WALLPAPER;
        check(wallpaper, "Wallpaper isn't shown by default");
        check(PodSettingsLayout.actionAt(208f, 153f) == PodSettingsLayout.OPEN_CAPTURE, "Pod Settings has no styles card");
        return "Wallpaper shown by default, styles card on Pod Settings";
    }

    /** Pod Settings as the helper draws it, through its own taps: hub, Screenshot & camera styles, Widget setup. */
    static String renders(Instrumentation test) {
        Context app = test.getTargetContext();
        File dir = new File(app.getExternalFilesDir(null), "audit/checks1098");
        check(dir.isDirectory() || dir.mkdirs(), "preview folder");
        AtomicReference<PodWidgetDeckWindowView> view = new AtomicReference<>();
        Bitmap[] sheets = new Bitmap[2];
        main(test, () -> {
            PodWidgetDeckWindowView.Host host = (PodWidgetDeckWindowView.Host) Proxy.newProxyInstance(
                    Checks1098.class.getClassLoader(), new Class<?>[]{PodWidgetDeckWindowView.Host.class}, (o, m, args) -> {
                        if (m.getReturnType() == boolean.class) return false;
                        if (m.getReturnType() == int.class) return 0;
                        if (m.getReturnType() == long.class) return 0L;
                        return null;
                    });
            for (int i = 0; i < 2; i++) {
                int page = i == 0 ? WidgetPages.POD_SETTINGS : WidgetPages.WIDGET_SETUP;
                sheets[i] = PodWidgetDeckActivity.renderPageBitmap(app, new String[0], "",
                        PodWidgetDeckActivity.DeckState.empty(), page);
                save(sheets[i], dir, "app-" + page + ".png");
            }
            PodWidgetDeckWindowView v = new PodWidgetDeckWindowView(app, host);
            v.layout(0, 0, 416, 416);
            v.setEnabledPages(new int[]{0, WidgetPages.POD_SETTINGS});
            v.showPage(WidgetPages.POD_SETTINGS);
            view.set(v);
            check(v.getPage() == WidgetPages.POD_SETTINGS, "hub shown");
            v.setPageImage(sheets[0].copy(Bitmap.Config.ARGB_8888, false));
            save(v.borrowPhysicalFrame(null), dir, "pod-hub.png");
            float[] capture = centre(PodSettingsLayout.bounds(PodSettingsLayout.OPEN_CAPTURE));
            check(PodSettingsLayout.actionAt(capture[0], capture[1]) == PodSettingsLayout.OPEN_CAPTURE, "card tap target");
            tap(v, capture[0], capture[1]);
            check(v.getPage() == WidgetPages.WIDGET_SETUP, "card opens the styles page, got " + v.getPage());
            // The app's picture still shows Widget setup (it doesn't know the helper's page); the helper covers it.
            v.setPageImage(sheets[1].copy(Bitmap.Config.ARGB_8888, false));
            save(v.borrowPhysicalFrame(null), dir, "pod-capture.png");
            tap(v, PodSettingsLayout.BACK_X, PodSettingsLayout.BACK_Y);
            check(v.getPage() == WidgetPages.POD_SETTINGS, "Back returns to Pod Settings, got " + v.getPage());
            float[] setup = centre(PodSettingsLayout.bounds(PodSettingsLayout.OPEN_SETUP));
            tap(v, setup[0], setup[1]);
            check(v.getPage() == WidgetPages.WIDGET_SETUP, "Widget setup opens");
            v.setPageImage(sheets[1].copy(Bitmap.Config.ARGB_8888, false));
            save(v.borrowPhysicalFrame(null), dir, "pod-setup.png");
            check(PodWidgetSetupLayout.actionAt(208f, 351f) == 0, "no styles button left on Widget setup");
            // A hub drawn over the Widget setup picture (a page behind) leaves nothing of it below the last row.
            tap(v, PodSettingsLayout.BACK_X, PodSettingsLayout.BACK_Y);
            v.setPageImage(sheets[1].copy(Bitmap.Config.ARGB_8888, false));
            Bitmap stale = v.borrowPhysicalFrame(null);
            save(stale, dir, "pod-hub-over-setup.png");
            Bitmap clean = sheets[0];
            int differ = 0;
            for (int y = 354; y < 372; y++) for (int x = 60; x < 356; x++)
                if (Math.abs(((stale.getPixel(x, y) >> 8) & 0xff) - ((clean.getPixel(x, y) >> 8) & 0xff)) > 24) differ++;
            check(differ == 0, "old picture shows below Low Power Standby: " + differ + " pixels");
        });
        SystemClock.sleep(50);
        bluetoothAndKeypad(test, dir);
        String glass = glass(test, dir);
        return "Pod Settings hub, styles page, Widget setup, Bluetooth list, menu, Re-pair and keypad drawn; " + glass;
    }

    /** The pixel that contains the point at this angle and distance from the Round capture's centre (244, 244). */
    private static int red(Bitmap image, double angle, double radius) {
        return android.graphics.Color.red(image.getPixel((int) Math.floor(244 + radius * Math.cos(angle)),
                (int) Math.floor(244 + radius * Math.sin(angle))));
    }

    /** The black glass around Round and Pod frame captures: the same sheen all the way round. */
    private static String glass(Instrumentation test, File dir) {
        Context app = test.getTargetContext();
        AtomicReference<Bitmap> page = new AtomicReference<>();
        main(test, () -> page.set(PodWidgetDeckActivity.renderPageBitmap(app, new String[0], "",
                PodWidgetDeckActivity.DeckState.empty(), WidgetPages.POD_SETTINGS)));
        Bitmap picture = WidgetScreenshotFrame.round(page.get());
        Bitmap round = ScreenGlass.round(picture);
        check(round.getWidth() == 488, "Round is 488 px");
        // The previews first, so there's something to look at even if a check below fails.
        Bitmap frame = PodScreenshotFrame.load(app);
        Bitmap framed = PodScreenshotFrame.compose(frame, picture);
        for (int[] bg : new int[][]{{0xFF121214}, {0xFFF2F2F4}}) {
            String name = bg[0] == 0xFF121214 ? "dark" : "light";
            Bitmap shown = Bitmap.createBitmap(488, 488, Bitmap.Config.ARGB_8888);
            android.graphics.Canvas c = new android.graphics.Canvas(shown);
            c.drawColor(bg[0]);
            c.drawBitmap(round, 0, 0, null);
            save(shown, dir, "glass-round-" + name + ".png");
            shown.recycle();
            Bitmap shownFrame = Bitmap.createBitmap(framed.getWidth(), framed.getHeight(), Bitmap.Config.ARGB_8888);
            c = new android.graphics.Canvas(shownFrame);
            c.drawColor(bg[0]);
            c.drawBitmap(framed, 0, 0, null);
            save(shownFrame, dir, "glass-frame-" + name + ".png");
            shownFrame.recycle();
        }
        // Mid-ring (r 226) and near each edge, at eight directions: the same near-black shade everywhere, a little
        // lighter outward, and no light line around the picture (r 208 to 210).
        int[] mid = new int[8];
        for (int i = 0; i < 8; i++) {
            double a = Math.toRadians(i * 45 + 22.5);
            mid[i] = red(round, a, 226);
            int inner = red(round, a, 213), outer = red(round, a, 239), seam = 0;
            for (double r = 207.5; r <= 210.5; r += 0.25) seam = Math.max(seam, red(round, a, r));
            check(outer > inner && inner >= 6 && outer <= 22, "Near black, lighter toward the outer edge at " + (i * 45 + 22) + "°: " + inner + " to " + outer);
            check(seam <= inner + 3, "No line around the picture at " + (i * 45 + 22) + "°: " + seam + " vs " + inner);
        }
        int low = 255, high = 0;
        for (int v : mid) { low = Math.min(low, v); high = Math.max(high, v); }
        check(high - low <= 2 && low >= 8 && high <= 20, "The same near-black shade all the way round: " + java.util.Arrays.toString(mid));
        framed.recycle(); frame.recycle(); round.recycle(); picture.recycle(); page.get().recycle();
        return "glass ring even all the way round " + java.util.Arrays.toString(mid);
    }

    private static Bitmap canvasFor(Instrumentation test, java.util.function.Consumer<android.graphics.Canvas> draw) {
        Bitmap bitmap = Bitmap.createBitmap(416, 416, Bitmap.Config.ARGB_8888);
        android.graphics.Canvas canvas = new android.graphics.Canvas(bitmap);
        canvas.drawColor(android.graphics.Color.BLACK);
        main(test, () -> draw.accept(canvas));
        return bitmap;
    }

    private static void bluetoothAndKeypad(Instrumentation test, File dir) {
        Context app = test.getTargetContext();
        String[] rows = {"Desk PC", "Galaxy S24", "iPad"};
        BluetoothMouseUiState list = new BluetoothMouseUiState("Desk PC", "Not connected", "", "Connect", false, false,
                true, true, true, rows, 0, false, false, 0, -1, false, 0, false, "", -1,
                BluetoothMouseUiState.RADIO_ON, false, false, BluetoothMainButtonPolicy.Kind.NONE,
                BluetoothInputMode.TRACKPAD, false, false);
        Bitmap picker = canvasFor(test, c -> BluetoothMouseArtwork.draw(app, c, list));
        save(picker, dir, "bt-list.png");
        // No second Back: nothing bright where the list's own chevron was (66..106 x 88..128).
        int bright = 0;
        for (int y = 92; y < 124; y++) for (int x = 70; x < 102; x++) {
            int px = picker.getPixel(x, y);
            if (android.graphics.Color.red(px) + android.graphics.Color.green(px) + android.graphics.Color.blue(px) > 300) bright++;
        }
        check(bright == 0, "the device list draws no Back of its own: " + bright);
        check(BluetoothMouseLayout.actionAt(true, 3, 86f, 108f) == 0, "its old Back spot does nothing");
        check(BluetoothMouseLayout.actionAt(false, true, 3, PodSettingsLayout.BACK_X, PodSettingsLayout.BACK_Y)
                == BluetoothMouseLayout.PICKER_BACK, "the top-left chevron is the list's Back");
        float[] primary = BluetoothMouseLayout.rect(true, BluetoothMouseLayout.PRIMARY);
        check((primary[0] + primary[2]) / 2f == 208f, "Connect is centred");
        BluetoothMouseUiState menu = new BluetoothMouseUiState("Desk PC", "Not connected", "", "", false, false,
                true, true, true, new String[]{"Connect", "Advanced", "Re-pair", "Remove device", "Cancel"}, -1, false, false,
                0, -1, false, 0, false, "Desk PC", 3, BluetoothMouseUiState.RADIO_ON, false, false,
                BluetoothMainButtonPolicy.Kind.NONE, BluetoothInputMode.TRACKPAD, false, false);
        save(canvasFor(test, c -> BluetoothMouseArtwork.draw(app, c, menu)), dir, "bt-menu.png");
        BluetoothMouseUiState lost = new BluetoothMouseUiState("Desk PC", "Stopped accepting input",
                "Desk PC stopped accepting Pod input. Re-pair once to fix.", "Connect", false, false, false, true, true,
                new String[0], -1, false, false, 0, -1, false, 0, false, "", -1, BluetoothMouseUiState.RADIO_ON, false,
                false, BluetoothMainButtonPolicy.Kind.REPAIR, BluetoothInputMode.TRACKPAD, false, false);
        save(canvasFor(test, c -> BluetoothMouseArtwork.draw(app, c, lost)), dir, "bt-input-lost.png");
        check(BluetoothMainButtonPolicy.decide(true, true, false, false, false, true, true, true)
                == BluetoothMainButtonPolicy.Kind.REPAIR, "input lost: the wide button is Re-pair");
        check(BluetoothMainButtonPolicy.decide(true, true, false, false, false, true, true, false)
                == BluetoothMainButtonPolicy.Kind.CONNECT, "otherwise Connect");
        // A TV's pairing code keypad: Cancel beside Pair.
        int[] keys = new int[LgRemotePanel.LENGTH];
        keys[0] = LgRemotePanel.NAME_ENTRY;
        int token = LgRemotePanel.MIN_TOKEN;
        for (int i = 1; i <= 12; i++) if (i != 10) keys[i] = ++token;
        keys[LgRemotePanel.NAVIGATE] = ++token;
        keys[LgRemotePanel.KEYPAD_CANCEL] = ++token;
        LgRemotePanel.Frame frame = new LgRemotePanel.Frame(keys, "TV pairing code", "●●——", "Enter the code on the TV",
                new String[]{"Pair", "1", "2", "3", "4", "5", "6", "7", "8", "9", "", "0", "⌫"}, "", "", false, false, 1, 1);
        Bitmap pad = canvasFor(test, c -> TvDevicePickerFace.draw(app, c, new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG),
                SafeBitmapText.get(app), frame));
        save(pad, dir, "tv-code-keypad.png");
        check(LgRemotePanel.slot(keys, 150f, 344f) == LgRemotePanel.KEYPAD_CANCEL, "Cancel can be tapped");
        check(LgRemotePanel.slot(keys, 264f, 344f) == LgRemotePanel.SUBMIT, "Pair stays tappable beside it");
        check(LgRemotePanel.slot(keys, 208f, 344f) == 0, "the gap between them does nothing");
        keys[LgRemotePanel.KEYPAD_CANCEL] = 0;
        check(LgRemotePanel.slot(keys, 208f, 344f) == LgRemotePanel.SUBMIT, "without Cancel the blue button is whole");
    }
}
