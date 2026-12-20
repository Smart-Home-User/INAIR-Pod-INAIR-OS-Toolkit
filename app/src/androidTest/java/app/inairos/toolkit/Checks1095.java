package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.view.View;
import java.io.File;
import java.io.FileOutputStream;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;

/**
 * 1095: voice commands for TV channels (with a dash, point or dot), channel up and down and the TV's input; the
 * Samsung approval message; Low Power Standby's default shown next to it. Synthetic input only.
 */
final class Checks1095 {
    private static int checks;

    private static void require(boolean ok, String why) {
        if (!ok) throw new AssertionError(why);
        checks++;
    }

    private static <T> T onMain(Instrumentation test, Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        test.runOnMainSync(task);
        return task.get();
    }

    /** For exact 1094: TV channels aren't a voice command. */
    static String previous(Instrumentation test) {
        if (VoiceCommands.byId("tv_channel") == null) throw new AssertionError("No voice command for TV channels");
        return "TV channels are a voice command";
    }

    static String run(Instrumentation test) throws Exception {
        checks = 0;
        Context app = test.getTargetContext();
        matching();
        own();
        guards(app);
        standby(test, app);
        searches();
        glass(test, app);
        return checks + " checks: channel, channel up/down and input phrases, own channel phrases, the command guards, "
                + "Low Power Standby's default on the Pod and in the app, searches, the black glass in Round and Pod "
                + "frame captures (sizes, untouched picture, sheen, smooth edges: " + edges + ")";
    }

    private static VoiceCommands.State state() {
        return new VoiceCommands.State(true, false, false, true, Set.of(), "Living room TV");
    }

    private static void expect(String said, String id, String target) {
        VoiceCommands.Match m = VoiceCommands.match(List.of(said), VoiceCommands.Names.none(), List.of(), state());
        require(m != null && m.exact() && m.command().id().equals(id) && target.equals(m.target() == null ? "" : m.target()),
                "“" + said + "” is " + id + " " + target + ": "
                        + (m == null ? "nothing" : m.command().id() + " " + m.target() + (m.exact() ? "" : " (close)")));
    }

    private static void matching() {
        for (String[] t : new String[][]{
                {"channel 7", "tv_channel", "7"}, {"channel seven", "tv_channel", "7"},
                {"channel 11-1", "tv_channel", "11-1"}, {"go to channel 11.1", "tv_channel", "11-1"},
                {"channel eleven point one", "tv_channel", "11-1"}, {"channel eleven dot one", "tv_channel", "11-1"},
                {"channel 11 dash 1", "tv_channel", "11-1"}, {"switch to channel 5 hyphen 2", "tv_channel", "5-2"},
                {"put the tv on channel 4", "tv_channel", "4"},
                {"channel up", "tv_channel_up", ""}, {"next channel", "tv_channel_up", ""},
                {"channel down", "tv_channel_down", ""}, {"previous channel", "tv_channel_down", ""},
                {"change the input", "tv_input", ""}, {"next input", "tv_input", ""}, {"tv source", "tv_input", ""},
                // Existing commands keep their meaning.
                {"volume up", "volume_up", ""}, {"turn up the tv", "tv_volume_up", ""}, {"pause the tv", "tv_pause", ""},
                {"mute the tv", "tv_mute", ""}}) {
            expect(t[0], t[1], t[2]);
        }
        // "One twenty" could be 120 or 1-20: it never runs.
        VoiceCommands.Match vague = VoiceCommands.match(List.of("channel one twenty"), VoiceCommands.Names.none(),
                List.of(), state());
        require(vague == null || !vague.exact(), "“Channel one twenty” never runs");
        require("TV channel 11-1".equals(VoiceCommands.title(VoiceCommands.byId("tv_channel"), "11-1")), "Its card title");
        require(VoiceTv.COMMANDS.containsAll(List.of("tv_channel", "tv_channel_up", "tv_channel_down", "tv_input")),
                "They're TV commands");
        for (String id : List.of("tv_channel", "tv_channel_up", "tv_channel_down", "tv_input"))
            require(VoiceCommands.byId(id).group().equals(VoiceCommands.byId("tv_mute").group()), id + " is with the TV commands");
    }

    private static void own() {
        VoiceCommands.Own news = new VoiceCommands.Own("watch the news", "tv_channel", "11-1");
        require(VoiceCommandSettings.valid(news), "An own phrase for channel 11-1");
        for (String bad : new String[]{"11.1", "", "0", "1-2-3", "12345"})
            require(!VoiceCommandSettings.valid(new VoiceCommands.Own("watch the news", "tv_channel", bad)),
                    "An own phrase can't keep channel “" + bad + "”");
        VoiceCommands.Match m = VoiceCommands.match(List.of("watch the news"), VoiceCommands.Names.none(), List.of(news),
                state());
        require(m != null && m.own() && m.command().id().equals("tv_channel") && "11-1".equals(m.target()),
                "Saying it goes to channel 11-1");
    }

    private static void guards(Context app) {
        require(VoiceTv.run(app, "unsaved", "tv_channel", "1-2-3", () -> true).contains("channel number"),
                "A malformed channel is refused before anything else");
        require(VoiceTv.run(app, "unsaved", "tv_channel", () -> true).contains("channel number"),
                "A channel command needs a number");
        require(VoiceTv.run(app, "unsaved", "tv_channel_up", "7", () -> true).contains("channel number"),
                "Other commands don't take one");
        require(VoiceTv.run(app, "unsaved", "tv_input", "1-2-3", () -> true).contains("channel number"),
                "Nothing extra for other commands");
        require(VoiceTv.STOPPED.equals(VoiceTv.run(app, "unsaved", "tv_input", () -> false)), "A cancelled press");
        require(!VoiceTv.run(app, "unsaved", "tv_input", () -> true).isEmpty(), "No saved TV: it says so");
        require(VoiceTv.problem(new java.io.IOException("TV approval timed out")).equals(VoiceTv.APPROVAL),
                "Samsung waiting for Allow");
        require(SamsungTv.problem(new java.io.IOException("TV approval timed out"), "x")
                .equals("No answer on the TV · Choose Allow there"), "The same message in TV Remote");
        require(VoiceTv.problem(new java.io.IOException("TV denied access")).startsWith("The TV refused"),
                "Samsung refusing");
    }

    // ---- Low Power Standby's default -----------------------------------------------------------------------------------
    private static void standby(Instrumentation test, Context app) throws Exception {
        android.content.res.Resources system = android.content.res.Resources.getSystem();
        int id = system.getIdentifier("config_lowPowerStandbyEnabledByDefault", "bool", "android");
        String expected = id == 0 ? "" : system.getBoolean(id) ? "Default: On" : "Default: Off";
        require(!expected.isEmpty(), "The emulator reports a default");
        require(expected.equals(LowPowerStandby.defaultLabel()), "Read from the device: " + LowPowerStandby.defaultLabel());
        require(LowPowerStandby.title(true).toString().equals(LowPowerStandby.TITLE + "  " + expected),
                "The app's switches show it next to the name");
        require(LowPowerStandby.description().equals(LowPowerStandby.TITLE + ", " + expected.toLowerCase().replace(":", "")),
                "A screen reader hears it");

        // On the Pod: the note is drawn after the label, inside the row, for a live and a grey row.
        float[] row = PodSettingsLayout.bounds(PodSettingsLayout.LOW_POWER_STANDBY);
        PodSettingsState state = new PodSettingsState(PodBrightnessPolicy.OK, 40, false, true, true, true,
                PageIndicator.ALWAYS, WidgetScreenshotSettings.MODE_ROUND, StatusRowMode.ALWAYS, CameraStyle.FULL,
                WidgetCloseButton.TOUCH, 0, true);
        for (PodSettingsState s : List.of(state, state.withStandby(1, false))) {
            Bitmap hub = onMain(test, () -> PodWidgetDeckActivity.renderPageBitmap(app, new String[0], "",
                    PodWidgetDeckActivity.DeckState.empty().withPodSettings(s), WidgetPages.POD_SETTINGS));
            int lit = 0, outside = 0;
            for (int x = (int) row[0] + 160; x < (int) row[2] - 4; x++)
                for (int y = (int) row[1] + 4; y < (int) row[3] - 4; y++)
                    if (Color.red(hub.getPixel(x, y)) > 70) lit++;
            for (int x = (int) row[2]; x < (int) row[2] + 12; x++)
                for (int y = (int) row[1]; y < (int) row[3]; y++)
                    if (Color.red(hub.getPixel(x, y)) > 70) outside++;
            require(lit > 25, "The default is drawn after the label (" + lit + " lit pixels)");
            require(outside == 0, "and stays inside the row");
            if (s == state) save(app, Bitmap.createScaledBitmap(Bitmap.createBitmap(hub, 60, 300, 296, 70), 888, 210, true),
                    "pod-settings-standby-default");
            hub.recycle();
        }

        // In the app's Remote Controls settings.
        Intent intent = new Intent(app, RemoteControlsSettingsActivity.class)
                .putExtra(SettingsSearch.EXTRA_FIND, LowPowerStandby.TITLE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        app.getSharedPreferences("remote_controls_settings", Context.MODE_PRIVATE).edit().putInt("selection", 0).commit();
        Activity page = test.startActivitySync(intent);
        try {
            test.waitForIdleSync();
            View root = page.getWindow().getDecorView();
            android.widget.Switch toggle = root.findViewWithTag("remote-settings-low-power-standby");
            require(toggle != null && toggle.getText().toString().endsWith(expected), "Remote Controls shows it: " + (toggle == null ? null : toggle.getText()));
            require(toggle.getContentDescription().toString().equals(LowPowerStandby.description()), "and reads it out");
        } finally {
            page.finish();
            test.waitForIdleSync();
        }
    }

    private static void searches() {
        for (String query : List.of("tv channel", "channel number", "tv input")) {
            var found = SettingsSearch.search(query);
            require(found.stream().anyMatch(e -> e.title().equals(VoiceCommandsActivity.TITLE)),
                    "The main search finds Voice commands for “" + query + "”");
            require(AllSettingsCatalog.rows().stream().anyMatch(r -> VoiceCommandsActivity.TITLE.equals(r.name())
                    && r.foundIn(found)), "All settings finds it for “" + query + "”");
        }
        require(AllSettingsCatalog.rows().stream().anyMatch(r -> VoiceCommandsActivity.TITLE.equals(r.name())
                && r.description().contains("TV channels")), "Its All settings line mentions TV channels");
        require(AllSettingsCatalog.rows().stream().anyMatch(r -> LowPowerStandby.TITLE.equals(r.name())
                && r.description().contains("on by default")), "Low Power Standby's line says its default");
        require(SettingsSearch.search("low power standby default").stream()
                .anyMatch(e -> e.title().equals(LowPowerStandby.TITLE)), "Searching its default finds it");
    }

    // ---- The black glass around Round and Pod frame captures ----------------------------------------------------------
    /** The measured edge radii, for the report. */
    private static String edges = "";

    private static void glass(Instrumentation test, Context app) throws Exception {
        require(ScreenGlass.margin(416) == 35, "Round: 35 px of glass each side of a 416 capture");
        require(PodScreenshotFrame.DISPLAY_RADIUS == 174f, "Pod frame: the display at its measured size");
        require(Math.abs(PodScreenshotFrame.DISPLAY_RADIUS * ScreenGlass.GLASS_PER_DISPLAY - 203.7f) < 0.5f,
                "and its glass ends at the frame's rim");
        // A bright synthetic capture shows both edges clearly; a real page makes the preview.
        Bitmap light = Bitmap.createBitmap(416, 416, Bitmap.Config.ARGB_8888);
        new android.graphics.Canvas(light).drawColor(0xFFBFE3F2);
        Bitmap lightRound = WidgetScreenshotFrame.round(light);
        light.recycle();
        java.io.ByteArrayOutputStream png = new java.io.ByteArrayOutputStream();
        require(lightRound.compress(Bitmap.CompressFormat.PNG, 100, png), "PNG");
        byte[] styled = ScreenGlass.roundPng(png.toByteArray());
        require(styled != null, "Round style made");
        Bitmap out = android.graphics.BitmapFactory.decodeByteArray(styled, 0, styled.length);
        require(out.getWidth() == 488 && out.getHeight() == 488, "488 px: " + out.getWidth());
        require(Color.alpha(out.getPixel(0, 0)) == 0 && Color.alpha(out.getPixel(487, 487)) == 0, "Transparent corners");
        int same = 0;
        int compared = 0;
        for (int y = 60; y < 356; y += 7) for (int x = 60; x < 356; x += 7) {
            if (Math.hypot(x - 208, y - 208) > 200) continue;  // Only inside the picture's circle
            compared++;
            if (out.getPixel(36 + x, 36 + y) == lightRound.getPixel(x, y)) same++;
        }
        require(compared > 1700 && same == compared, "The picture is copied, not resampled (" + same + "/" + compared + ")");
        // 1098: the sheen is even all the way round (it came only from the upper left before).
        int upperLeft = Color.red(out.getPixel(244 - 160, 244 - 160)), lowerRight = Color.red(out.getPixel(244 + 160, 244 + 160));
        require(Math.abs(upperLeft - lowerRight) <= 2 && upperLeft > 6 && upperLeft < 60,
                "A soft sheen all the way round: " + upperLeft + " vs " + lowerRight);
        require(Color.alpha(out.getPixel(244 + 160, 244 + 160)) == 255, "The glass is opaque");
        // Smooth edges: around the whole circle the outer edge (alpha) and the picture's edge (brightness) stay
        // within 0.3 px of a circle (a spread under 0.6 px; a jagged edge steps a whole pixel).
        double outerMin = 1e9, outerMax = -1, innerMin = 1e9, innerMax = -1;
        for (int i = 0; i < 360; i++) {
            double a = Math.toRadians(i + 0.5), c = Math.cos(a), s = Math.sin(a);
            double outer = crossing(out, 244, 244, c, s, 236, 244.5, true), inner = crossing(out, 244, 244, c, s, 200, 216, false);
            outerMin = Math.min(outerMin, outer); outerMax = Math.max(outerMax, outer);
            innerMin = Math.min(innerMin, inner); innerMax = Math.max(innerMax, inner);
        }
        // The enlarged previews first, so there's something to look at even if a check below fails.
        save(app, zoomed(out, 0, 150, 70, 186, 6), "round-edge-left");
        save(app, zoomed(out, 150, 400, 186, 86, 6), "round-edge-bottom");
        require(outerMax - outerMin < 0.6 && Math.abs((outerMax + outerMin) / 2 - 243) < 0.75,
                "Outer edge round: " + outerMin + ".." + outerMax);
        require(innerMax - innerMin < 0.6 && Math.abs((innerMax + innerMin) / 2 - 208) < 0.75,
                "Picture edge round: " + innerMin + ".." + innerMax);
        out.recycle();

        // The Pod frame: the same bright capture, then a real page for the previews.
        Bitmap frame = PodScreenshotFrame.load(app);
        Bitmap framed = PodScreenshotFrame.compose(frame, lightRound);
        float sx = PodScreenshotFrame.SCREEN_X, sy = PodScreenshotFrame.SCREEN_Y;
        require(Color.red(framed.getPixel(Math.round(sx), Math.round(sy + 188))) < 40, "Black glass below the picture");
        require(Color.red(framed.getPixel(Math.round(sx), Math.round(sy + 168))) > 150, "The picture inside 174 px");
        double fMin = 1e9, fMax = -1;
        for (int i = 0; i < 360; i++) {
            double a = Math.toRadians(i + 0.5);
            double r = crossing(framed, sx, sy, Math.cos(a), Math.sin(a), 166, 182, false);
            fMin = Math.min(fMin, r); fMax = Math.max(fMax, r);
        }
        save(app, framed, "frame-raw");
        save(app, zoomed(framed, 272 - 120, 285 + 150, 240, 70, 5), "frame-edge-bottom");
        save(app, zoomed(framed, 272 - 205, 285 - 205, 110, 110, 5), "frame-edge-topleft");
        require(fMax - fMin < 0.6 && Math.abs((fMax + fMin) / 2 - 174) < 0.75, "Framed picture edge round: " + fMin + ".." + fMax);
        edges = String.format(java.util.Locale.US, "glass %.2f-%.2f, picture %.2f-%.2f, framed %.2f-%.2f px", outerMin, outerMax, innerMin, innerMax, fMin, fMax);
        framed.recycle();
        lightRound.recycle();
        PodSettingsState settings = new PodSettingsState(PodBrightnessPolicy.OK, 40, false, true, true, true,
                PageIndicator.ALWAYS, WidgetScreenshotSettings.MODE_ROUND, StatusRowMode.ALWAYS, CameraStyle.FULL,
                WidgetCloseButton.TOUCH, 0, true);
        Bitmap page = onMain(test, () -> PodWidgetDeckActivity.renderPageBitmap(app, new String[0], "",
                PodWidgetDeckActivity.DeckState.empty().withPodSettings(settings), WidgetPages.POD_SETTINGS));
        Bitmap pageRound = WidgetScreenshotFrame.round(page);
        page.recycle();
        Bitmap pageFramed = PodScreenshotFrame.compose(frame, pageRound);
        Bitmap pageGlass = ScreenGlass.round(pageRound);
        save(app, pageGlass, "round-style");
        save(app, Bitmap.createBitmap(pageFramed, 0, 0, 536, 640), "frame-style");
        pageGlass.recycle(); pageFramed.recycle(); pageRound.recycle(); frame.recycle();
        // The framed camera photo and video checks, at the new display size.
        java.io.File dir = new java.io.File(app.getExternalFilesDir(null), "pod-camera-fixture");
        require(dir.isDirectory() || dir.mkdirs(), "fixture folder");
        String camera = onMain(test, () -> CameraPodStyleChecks.verify(app, dir) + CameraStatusChecks.verify(app, dir));
        require(camera != null, "Camera Pod style checks");
    }

    /**
     * Where, along a ray from the centre, the inside (alpha, or red) gives way to the outside: {@code from} plus the
     * inside's share of every step to {@code to}, read between pixel centres (bilinear). Counting coverage, not where
     * a threshold is crossed, gives the edge an antialiased circle really has (a threshold adds up to half a pixel).
     */
    private static double crossing(Bitmap b, double cx, double cy, double c, double s, double from, double to, boolean alpha) {
        double inside = sample(b, cx + from * c, cy + from * s, alpha), outside = sample(b, cx + to * c, cy + to * s, alpha);
        if (Math.abs(inside - outside) < 32) return alpha ? to : from;  // No edge here
        double edge = from, step = 0.0625;
        for (double r = from; r < to; r += step) {
            double share = (sample(b, cx + r * c, cy + r * s, alpha) - outside) / (inside - outside);
            edge += Math.max(0, Math.min(1, share)) * step;
        }
        return edge;
    }

    private static double sample(Bitmap b, double x, double y, boolean alpha) {
        double fx = x - 0.5, fy = y - 0.5;
        int x0 = (int) Math.floor(fx), y0 = (int) Math.floor(fy);
        double tx = fx - x0, ty = fy - y0;
        return (1 - ty) * ((1 - tx) * channel(b, x0, y0, alpha) + tx * channel(b, x0 + 1, y0, alpha))
                + ty * ((1 - tx) * channel(b, x0, y0 + 1, alpha) + tx * channel(b, x0 + 1, y0 + 1, alpha));
    }

    private static int channel(Bitmap b, int x, int y, boolean alpha) {
        int p = x < 0 || y < 0 || x >= b.getWidth() || y >= b.getHeight() ? 0 : b.getPixel(x, y);
        return alpha ? Color.alpha(p) : Color.red(p);
    }

    /** A crop enlarged with hard pixels and brightness boosted, to look for jagged edges. */
    private static Bitmap zoomed(Bitmap source, int x, int y, int w, int h, int scale) {
        Bitmap crop = Bitmap.createBitmap(source, x, y, w, h);
        Bitmap big = Bitmap.createScaledBitmap(crop, w * scale, h * scale, false);
        crop.recycle();
        Bitmap out = Bitmap.createBitmap(big.getWidth(), big.getHeight(), Bitmap.Config.ARGB_8888);
        android.graphics.Canvas canvas = new android.graphics.Canvas(out);
        canvas.drawColor(0xFF7A6A5A);  // A mid background so transparency shows
        android.graphics.Paint boost = new android.graphics.Paint();
        boost.setColorFilter(new android.graphics.ColorMatrixColorFilter(new float[]{
                3, 0, 0, 0, 0, 0, 3, 0, 0, 0, 0, 0, 3, 0, 0, 0, 0, 0, 1, 0}));
        canvas.drawBitmap(big, 0, 0, boost);
        big.recycle();
        return out;
    }

    private static void save(Context app, Bitmap image, String name) throws Exception {
        File dir = new File(app.getExternalFilesDir(null), "audit/checks1095");
        if (!dir.isDirectory() && !dir.mkdirs()) throw new AssertionError("preview folder");
        try (FileOutputStream out = new FileOutputStream(new File(dir, name + ".png"))) {
            require(image.compress(Bitmap.CompressFormat.PNG, 100, out), "PNG");
        }
    }
}
