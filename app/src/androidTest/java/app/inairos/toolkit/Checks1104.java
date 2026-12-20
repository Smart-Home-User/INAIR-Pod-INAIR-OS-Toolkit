package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;

/**
 * 1104 emulator checks: the 3D display mode automation's wording, the 3D triggers waiting for the connect automation's
 * run to finish (the rule; the helper's use of it is source-checked), the compact Window controls tabs (labels centred
 * on their pills in both fonts, the whole row still taps), the Pod widgets waiting out a short display drop (the rule;
 * the app's delayed relay is source-checked), and the Sound Meter's high-pitch boost (its response, a live reading with
 * it on and off, the setting in Utilities, backup and both searches) and aiming note.
 */
final class Checks1104 {
    private Checks1104() { }

    private static void require(boolean ok, String why) { if (!ok) throw new AssertionError(why); }

    private static <T> T onMain(Instrumentation test, Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        test.runOnMainSync(task);
        return task.get();
    }

    static String run(Instrumentation test) throws Exception {
        Context app = test.getTargetContext();
        wording();
        order();
        widgetWait();
        File folder = new File(app.getExternalFilesDir(null), "audit/checks1104");
        require(folder.isDirectory() || folder.mkdirs(), "Preview directory");
        onMain(test, () -> { tabs(app, folder); return null; });
        boostResponse();
        boostReading();
        boostSetting(app);
        searchOpensSoundMeter(test, app);
        return "the 3D automation's wording, the 3D triggers waiting for the connect automation's run (at most 40 s past "
                + "its next step), "
                + "the compact tabs (48-unit track in the same row, labels centred in both fonts, taps over the whole "
                + "row), the Pod widgets waiting 2.5 s after Toolkit sees a drop, the high-pitch boost (since 1105 the Auto "
                + "correction: 0 dB to 1 kHz, about +5 at 2 and 4 kHz, only at 32 kHz and up; a loud 4 kHz tone reads 5.3 dB "
                + "higher with it, a 1 kHz tone the same; on by default, Utilities button, backup, both searches, its result opening on the Sound Meter) and "
                + "the aiming note";
    }

    // ---- The 3D display mode automation's wording -------------------------------------------------------------------
    private static String constant(Class<?> type, String name) throws Exception {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        return (String) field.get(null);
    }

    private static void wording() throws Exception {
        String start = constant(PerAppAutomationsActivity.class, "MODE3D_START_SUBTITLE");
        require("INAIR switches to 3D".equals(start), "No new 3D wording: " + start);
        require("INAIR switches back to 2D".equals(constant(PerAppAutomationsActivity.class, "MODE3D_END_SUBTITLE")),
                "Ends subtitle");
        require(("Runs each time INAIR switches to 3D display mode, also when you connect a display with INAIR already "
                + "set to 3D. It waits for INAIR Home or an app to be in front and runs after the External display "
                + "automation.")
                .equals(constant(PerAppAutomationsActivity.class, "MODE3D_START_NOTE")), "3D startup note");
        String end = constant(PerAppAutomationsActivity.class, "MODE3D_END_NOTE");
        require(end.startsWith("Runs each time INAIR switches from 3D back to 2D while the display stays connected."),
                "Ends note");
        for (String text : List.of(start, end))
            require(!text.contains("glasses") && !text.contains("connecting in 3D"), "No glasses-only wording");
    }

    // ---- The 3D triggers wait for the connect automation's run -------------------------------------------------------
    private static void order() {
        require(PrivilegedUserService.CONNECT_RUN_WAIT_MS == 40_000L, "40 s past the next step at most");
        require(PrivilegedUserService.CONNECT_HELD_GRACE_MS == 15_000L, "The 3D trigger's own time limit waits 15 s more");
        long start = PrivilegedUserService.connectHoldUntil(1_000L, 0L);
        require(start == 41_000L, "A run just started holds 40 s");
        require(PrivilegedUserService.connectHoldUntil(1_000L, 60_000L) == 101_000L,
                "A 60 s wait before its next step holds that long plus 40 s");
        require(PrivilegedUserService.connectHoldUntil(1_000L, -5L) == 41_000L, "A negative wait counts as none");
        require(!PrivilegedUserService.connectRunHolds(false, start, 2_000L), "A finished run doesn't hold");
        require(PrivilegedUserService.connectRunHolds(true, start, 1_000L), "A run just started holds");
        require(PrivilegedUserService.connectRunHolds(true, start, 40_999L), "Still holds just under 40 s");
        require(!PrivilegedUserService.connectRunHolds(true, start, 41_000L), "Not past it (a run left unfinished)");
        require(!PrivilegedUserService.connectRunHolds(true, -1L, 2_000L), "No run noted: no hold");
    }

    // ---- The Pod widgets wait out a short drop ------------------------------------------------------------------------
    private static void widgetWait() {
        require(WidgetDisconnectPolicy.DROP_MS == 2_500L, "2.5 s after Toolkit sees the drop");
        require(!WidgetDisconnectPolicy.dropLasted(10_000L, 11_600L, false), "An SBS switch (about 1.6 s seen) doesn't");
        require(!WidgetDisconnectPolicy.dropLasted(10_000L, 12_499L, false), "Not before 2.5 s");
        require(WidgetDisconnectPolicy.dropLasted(10_000L, 12_500L, false), "At 2.5 s");
        require(!WidgetDisconnectPolicy.dropLasted(10_000L, 13_000L, true), "Not once it's back");
        require(!WidgetDisconnectPolicy.dropLasted(-1L, 13_000L, false), "No drop recorded");
        require(!WidgetDisconnectPolicy.dropLasted(10_000L, 9_000L, false), "A clock going back doesn't");
    }

    // ---- The compact Window controls tabs ---------------------------------------------------------------------------
    private static void tabs(Context app, File folder) throws Exception {
        require(PopupControlLayout.TABS_TRACK_BOTTOM - PopupControlLayout.TABS_TRACK_TOP == 48f, "48-unit track");
        require(PopupControlLayout.TABS_TRACK_TOP - PopupControlLayout.TABS_TOP
                == PopupControlLayout.TABS_BOTTOM - PopupControlLayout.TABS_TRACK_BOTTOM, "Centred in the tab row");
        Method draw = DisplayModePanel.class.getDeclaredMethod("drawTab", Canvas.class, Paint.class, RectF.class,
                String.class, boolean.class, boolean.class, boolean.class, boolean.class, float.class);
        draw.setAccessible(true);
        DisplayModePanel atlas = new DisplayModePanel(app, null);
        DisplayModePanel plain = new DisplayModePanel(null, null);
        try {
            for (float scale : new float[]{1f, 1.5f, 2f}) {
                for (DisplayModePanel panel : new DisplayModePanel[]{atlas, plain}) {
                    String font = panel == atlas ? "atlas" : "fallback";
                    float pillHeight = (48f - 2f * PopupControlLayout.TABS_PILL_INSET) * scale;
                    RectF rect = new RectF(20f, 20f, 20f + 230f * scale, 20f + pillHeight);
                    for (String label : List.of("Window", "Hidden")) {
                        Bitmap image = Bitmap.createBitmap(Math.round(rect.right + 20f), Math.round(rect.bottom + 20f),
                                Bitmap.Config.ARGB_8888);
                        try {
                            draw.invoke(panel, new Canvas(image), new Paint(Paint.ANTI_ALIAS_FLAG), rect, label,
                                    true, false, false, true, scale);
                            int[] ink = inkRows(image, rect);
                            require(ink[0] >= 0, "Label drawn: " + label + " " + font);
                            float center = (ink[0] + ink[1] + 1) / 2f;
                            require(Math.abs(center - rect.centerY()) <= 1.01f * scale + .5f,
                                    label + " centred on its pill (" + font + ", scale " + scale + "): ink "
                                            + ink[0] + ".." + ink[1] + " pill centre " + rect.centerY());
                            if (scale == 2f && "Window".equals(label))
                                save(image, new File(folder, "tab-" + font + ".png"));
                        } finally { image.recycle(); }
                    }
                }
            }
        } catch (InvocationTargetException failed) {
            throw new AssertionError(failed.getCause());
        } finally {
            atlas.destroy();
            plain.destroy();
        }
        // Taps: the whole row (TABS_TOP to TABS_BOTTOM), not only the drawn track.
        Method tabAt = DisplayModePanel.class.getDeclaredMethod("tabAt", float.class, float.class, float.class,
                float.class, float.class, float.class);
        tabAt.setAccessible(true);
        DisplayModePanel panel = new DisplayModePanel(app, null);
        try {
            Field page = DisplayModePanel.class.getDeclaredField("page");
            page.setAccessible(true);
            int system = (Integer) tabAt.invoke(panel, 80f, PopupControlLayout.TABS_TOP + 7f, 0f, 690f, 0f, 1f);
            int hidden = (Integer) tabAt.invoke(panel, 610f, PopupControlLayout.TABS_BOTTOM - 7f, 0f, 690f, 0f, 1f);
            require(system >= 0 && hidden >= 0 && system != hidden,
                    "Taps above and below the drawn track still choose a tab: " + system + " " + hidden);
        } finally { panel.destroy(); }
    }

    /** First and last row of the label's ink inside the pill (bright pixels; the fill and its faint edge are dark). */
    private static int[] inkRows(Bitmap image, RectF rect) {
        int top = -1, bottom = -1;
        for (int y = Math.round(rect.top) + 3; y < Math.round(rect.bottom) - 3; y++) {
            for (int x = Math.round(rect.left) + 8; x < Math.round(rect.right) - 8; x++) {
                int pixel = image.getPixel(x, y);
                if (Color.green(pixel) > 150 && Color.blue(pixel) > 180) {
                    if (top < 0) top = y;
                    bottom = y;
                    break;
                }
            }
        }
        return new int[]{top, bottom};
    }

    // ---- The high-pitch boost (1105: the gentler Auto correction; Checks1105 checks it in full) -----------------------
    private static void boostResponse() {
        // 1105 replaced the 1104 boost (+11.4 dB at 4 kHz) with a gentle broad lift: about +5 dB from 2 to 4 kHz.
        double[][] expect = {{125, -.3, .3}, {250, -.3, .3}, {500, -.3, .3}, {1000, -.1, .1}, {2000, 4.4, 5.6},
                {4000, 4.8, 5.8}, {8000, 2.0, 3.0}};
        for (double[] e : expect) {
            double gain = SoundTrebleBoost.gainDb(48000, e[0]);
            require(gain >= e[1] && gain <= e[2], "Boost at " + (int) e[0] + " Hz: " + gain);
        }
        require(Math.abs(SoundTrebleBoost.gainDb(44100, 1000) ) < .15 && SoundTrebleBoost.gainDb(44100, 4000) > 4.5,
                "The same at 44.1 kHz");
        require(SoundTrebleBoost.forRate(16000) == null && SoundTrebleBoost.forRate(48000) != null,
                "Only at 32 kHz and up");
    }

    /** A steady tone through the meter's own measurement, the boost on and off. */
    private static float level(int hz, boolean boost, int weighting) {
        SoundMeasurement measurement = new SoundMeasurement(weighting, SoundResponse.FAST);
        measurement.setTrebleBoost(boost);
        short[] buffer = new short[2048];
        long sample = 0;
        SoundMeasurement.Reading reading = null;
        for (int block = 0; block < 60; block++) {
            for (int i = 0; i < buffer.length; i++, sample++)
                buffer[i] = (short) Math.round(3000d * Math.sin(2d * Math.PI * hz * sample / 48000d) + 40d);
            reading = measurement.update(buffer, buffer.length, 48000, 0f);
        }
        return reading.db;
    }

    private static void boostReading() {
        require(!new SoundMeasurement().trebleBoost(), "The plain measurement stays IEC (boost off until the meter sets it)");
        float plain1k = level(1000, false, SoundWeighting.Z), boosted1k = level(1000, true, SoundWeighting.Z);
        require(Math.abs(boosted1k - plain1k) < .15f, "1 kHz unchanged (calibration still matches): " + plain1k + " " + boosted1k);
        float plain4k = level(4000, false, SoundWeighting.Z), boosted4k = level(4000, true, SoundWeighting.Z);
        require(Math.abs(boosted4k - plain4k - 5.3f) < .5f, "4 kHz about 5.3 dB higher: " + plain4k + " " + boosted4k);
        float a4k = level(4000, true, SoundWeighting.A) - level(4000, false, SoundWeighting.A);
        require(Math.abs(a4k - 5.3f) < .5f, "The boost comes before A weighting too: " + a4k);
        SoundMeasurement measurement = new SoundMeasurement(SoundWeighting.Z, SoundResponse.FAST);
        measurement.setTrebleBoost(true);
        short[] buffer = new short[2048];
        for (int i = 0; i < buffer.length; i++) buffer[i] = (short) Math.round(3000d * Math.sin(2d * Math.PI * 4000 * i / 48000d));
        require(Float.isFinite(measurement.update(buffer, buffer.length, 48000, 0f).maximumDb), "A reading");
        measurement.setTrebleBoost(false);
        SoundMeasurement.Reading after = measurement.update(buffer, buffer.length, 48000, 0f);
        require(Math.abs(after.maximumDb - after.db) < .01f, "Turning it off starts min/max over");
    }

    private static void boostSetting(Context app) throws Exception {
        boolean was = AppPreferences.isSoundMeterTrebleBoost(app);
        try {
            AppPreferences.setSoundMeterTrebleBoost(app, false);
            require(!AppPreferences.isSoundMeterTrebleBoost(app), "Saved off");
            String backup = new String(SettingsBackup.encode(SettingsBackup.capture(app)), StandardCharsets.UTF_8);
            require(backup.contains(AppPreferences.KEY_SOUND_METER_TREBLE_BOOST), "Backed up");
            AppPreferences.setSoundMeterTrebleBoost(app, true);
        } finally {
            AppPreferences.setSoundMeterTrebleBoost(app, was);
        }
        // 1105 renamed it "Sound Meter high-pitch correction"; the old words still find it.
        var found = SettingsSearch.search("high pitch boost");
        require(found.stream().anyMatch(e -> e.title().equals("Sound Meter high-pitch correction")), "The main search finds it");
        require(SettingsSearch.search("treble").stream().anyMatch(e -> e.title().equals("Sound Meter high-pitch correction")),
                "Treble finds it");
        require(AllSettingsCatalog.rows().stream().anyMatch(r -> "Sound Meter high-pitch correction".equals(r.name())
                && !r.description().isEmpty() && r.foundIn(found)), "All settings lists and finds it");
        require(UtilitiesSettingsView.SOUND_NOTE.contains("small hole in the middle of the Pod's top edge")
                && UtilitiesSettingsView.SOUND_NOTE.contains("at the sound"), "Aiming note in Utilities");
        require(SoundMeterLayout.GUIDE.startsWith("Point the top edge at the sound"), "Aiming on Meter Settings");
    }

    /** The search result for the boost opens Utilities on the Sound Meter, where its button is. */
    private static void searchOpensSoundMeter(Instrumentation test, Context app) throws Exception {
        var entry = SettingsSearch.search("high pitch boost").stream()
                .filter(e -> e.title().equals("Sound Meter high-pitch correction")).findFirst().orElseThrow();
        require(UtilitiesSettingsView.TREBLE_FIND.equals(entry.find()), "The result finds the boost button");
        require(UtilitiesSettingsView.toolForSearch(entry.find()) == 1, "On the Sound Meter");
        require(UtilitiesSettingsView.toolForSearch(null) == 0 && UtilitiesSettingsView.toolForSearch("Compass") == 2
                && UtilitiesSettingsView.toolForSearch("Magnetometer") == 3
                && UtilitiesSettingsView.toolForSearch("True north") == 0, "Other results as before");
        Intent open = new Intent(app, UtilitiesSettingsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(SettingsSearch.EXTRA_FIND, entry.find());
        Activity page = test.startActivitySync(open);
        try {
            test.waitForIdleSync();
            boolean shown = onMain(test, () -> {
                View button = page.getWindow().getDecorView().findViewWithTag("utility-sound-treble");
                return button != null && button.isShown();
            });
            require(shown, "Opened on the Sound Meter with the boost button shown");
        } finally {
            test.runOnMainSync(page::finish);
        }
    }

    private static void save(Bitmap image, File file) throws Exception {
        try (FileOutputStream out = new FileOutputStream(file)) {
            require(image.compress(Bitmap.CompressFormat.PNG, 100, out), "PNG");
        }
    }
}
