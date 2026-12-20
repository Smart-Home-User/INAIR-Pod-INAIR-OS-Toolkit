package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.os.SystemClock;
import android.view.View;
import android.widget.Switch;

import java.lang.reflect.Field;

/**
 * Wireless
 * debugging's drawn Debugging switch and its row, and the Bluetooth Input settings' switches and rows, are no taller
 * than the compact buttons beside them. Touch areas stay as they were.
 */
final class Input966Fixture {
    private final Instrumentation inst;
    private final Context context;
    private int checks;
    private long tapSequence;

    private Input966Fixture(Instrumentation inst) {
        this.inst = inst;
        this.context = inst.getTargetContext();
    }

    static int run(Instrumentation inst) throws Exception {
        Input966Fixture f = new Input966Fixture(inst);
        f.debugging();
        f.remoteCaption();
        f.haptics();
        f.holds();
        SharedPreferences prefs = f.context.getSharedPreferences(BluetoothMouseSettings.STORE, Context.MODE_PRIVATE);
        Object mode = prefs.getAll().get(BluetoothMouseSettings.MODE);
        try {
            f.popupSwitches(BluetoothInputMode.TRACKPAD, "trackpad", "bluetooth-mouse-precision");
            f.popupSwitches(BluetoothInputMode.AIR_MOUSE, "air", "bluetooth-air-touch");
            f.popupSwitches(BluetoothInputMode.READER, "reader", "bluetooth-reader-pagekeys");
            f.guideDropdown();
        } finally {
            SharedPreferences.Editor p = prefs.edit();
            if (mode instanceof Integer i) p.putInt(BluetoothMouseSettings.MODE, i); else p.remove(BluetoothMouseSettings.MODE);
            p.commit();
        }
        return f.checks;
    }

    private void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        checks++;
    }

    // ---- Wireless debugging ----

    /** Rows y..y+h of the bitmap between x0..x1 that hold any non-black pixel. */
    private static int[] inkRows(Bitmap b, int x0, int x1, int y0, int y1, java.util.function.IntPredicate test) {
        int top = -1, bottom = -1;
        for (int y = y0; y < y1; y++) {
            boolean any = false;
            for (int x = x0; x < x1 && !any; x++) any = test.test(b.getPixel(x, y));
            if (any) { if (top < 0) top = y; bottom = y; }
        }
        return new int[]{top, bottom};
    }

    private static int[] inkCols(Bitmap b, int x0, int x1, int y0, int y1, java.util.function.IntPredicate test) {
        int left = -1, right = -1;
        for (int x = x0; x < x1; x++) {
            boolean any = false;
            for (int y = y0; y < y1 && !any; y++) any = test.test(b.getPixel(x, y));
            if (any) { if (left < 0) left = x; right = x; }
        }
        return new int[]{left, right};
    }

    private static boolean cyanTrack(int c) { return Color.blue(c) - Color.red(c) > 60 && Color.green(c) - Color.red(c) > 50; }
    private static boolean white(int c) { return Color.red(c) > 200 && Color.green(c) > 200 && Color.blue(c) > 200; }

    private void debugging() throws Exception {
        for (int enabled : new int[]{1, 0}) {
            PodDebuggingWidget.State s = new PodDebuggingWidget.State();
            s.available = true; s.enabled = enabled; s.ip = "192.168.1.20"; s.port = enabled == 1 ? 37000 : 0; s.portKnown = true;
            Bitmap b = Bitmap.createBitmap(416, 416, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(b);
            canvas.drawColor(Color.BLACK);
            inst.runOnMainSync(() -> PodDebuggingWidget.draw(context, canvas, s));
            // The row (card) and the Pair code button, measured from their drawn pixels in a column clear of text.
            // Columns clear of text and of the rounded ends: between "Debugging" and On/Off, and between the 123 icon
            // and "Pair code".
            int[] row = inkRows(b, 205, 225, 100, 175, c -> c != Color.BLACK);
            int[] pair = inkRows(b, 116, 120, 236, 296, c -> c != Color.BLACK);
            int rowHeight = row[1] - row[0] + 1, pairHeight = pair[1] - pair[0] + 1;
            check(rowHeight > 0 && pairHeight > 0 && rowHeight <= pairHeight - 2,
                    "The Debugging row is lower than the Pair code button: " + rowHeight + " vs " + pairHeight + " (enabled " + enabled + ")");
            check(rowHeight >= 32, "...but still a clear row: " + rowHeight);
            // The switch itself (from x 262, clear of the cyan On label): its track (cyan when on) and its white thumb.
            int[] track = enabled == 1 ? inkRows(b, 262, 312, 110, 165, Input966Fixture::cyanTrack) : new int[]{-1, -1};
            int[] thumb = inkRows(b, 262, 312, 110, 165, Input966Fixture::white);
            int[] thumbX = inkCols(b, 262, 312, 110, 165, Input966Fixture::white);
            int thumbHeight = thumb[1] - thumb[0] + 1;
            check(thumb[0] > row[0] + 4 && thumb[1] < row[1] - 4, "The thumb sits inside the row with room around it: "
                    + thumb[0] + ".." + thumb[1] + " in " + row[0] + ".." + row[1]);
            check(thumbHeight <= 16, "The thumb is small (at most 16 px): " + thumbHeight);
            if (enabled == 1) {
                int trackHeight = track[1] - track[0] + 1;
                int[] trackX = inkCols(b, 262, 312, 110, 165, Input966Fixture::cyanTrack);
                int trackWidth = trackX[1] - trackX[0] + 1;
                check(trackHeight <= 22 && trackHeight >= 16, "The track is 20 px tall: " + trackHeight);
                check(trackWidth <= 38 && trackWidth >= 30, "...and about 34 px wide: " + trackWidth);
                check(thumbX[1] > (trackX[0] + trackX[1]) / 2, "On: the thumb sits at the right");
            } else {
                check((thumbX[0] + thumbX[1]) / 2 < 284, "Off: the thumb sits at the left: " + thumbX[0] + ".." + thumbX[1]);
            }
            for (float[] p : new float[][]{{208, 112}, {208, 160}, {104, 136}, {312, 136}})
                check(PodDebuggingWidget.at(s.shape(), p[0], p[1]) == PodDebuggingWidget.TOGGLE, "The switch's touch area is unchanged: " + p[0] + "," + p[1]);
            save(b, "input-966-debugging-" + (enabled == 1 ? "on" : "off"));
        }
    }

    // ---- Haptics (as the Pod's own gesture modes) and holds ----

    static final int TICK = HapticEngine.TICK, ACTION = HapticEngine.ACTION, ACTIVATE = HapticEngine.ACTIVATE;
    static final class Rec implements BluetoothKeyGestures.Out {
        final java.util.List<String> keys = new java.util.ArrayList<>();
        final java.util.List<Integer> types = new java.util.ArrayList<>();
        @Override public void key(int kind, int usage) { keys.add(Integer.toHexString(usage)); }
        @Override public void wheel(int notches) { keys.add("W" + notches); }
        @Override public void click() { keys.add("CLICK"); }
        @Override public void haptic(int type) { types.add(type); }
    }
    private static BluetoothKeyGestures gestures(Rec rec, int mode) {
        BluetoothKeyGestures g = new BluetoothKeyGestures(rec);
        g.setMode(mode, 0L);
        return g;
    }
    private static void down(BluetoothKeyGestures g, long t, float x, float y) { g.frame(t, new int[]{1}, new float[]{x}, new float[]{y}); }
    private static void up(BluetoothKeyGestures g, long t) { g.frame(t, new int[0], new float[0], new float[0]); }
    private static void swipe(BluetoothKeyGestures g, long t, float x0, float y0, float x1, float y1, boolean lift) {
        down(g, t, x0, y0);
        for (int i = 1; i <= 4; i++) down(g, t + i * 16L, x0 + (x1 - x0) * i / 4f, y0 + (y1 - y0) * i / 4f);
        if (lift) up(g, t + 80L);
    }
    private static java.util.List<Integer> list(Integer... values) { return java.util.Arrays.asList(values); }

    private void haptics() {
        Rec r = new Rec();
        BluetoothKeyGestures g = gestures(r, BluetoothInputMode.DPAD);
        swipe(g, 10_000, 208, 300, 260, 300, false);
        check(r.types.equals(list(ACTION)), "966: a D-pad step vibrates (ACTION): " + r.types);
        long next = g.nextTick(10_064);
        g.tick(next);
        check(r.keys.size() == 2 && r.types.equals(list(ACTION, TICK)), "966: each repeat ticks: " + r.types);
        long again = g.nextTick(next);
        g.tick(again);
        check(r.types.size() == 3 && again - next >= BluetoothKeyGestures.TICK_GAP_MS, "...repeats 110 ms apart all tick");
        up(g, again + 5);
        // Two fingers: the Menu key.
        r = new Rec(); g = gestures(r, BluetoothInputMode.DPAD);
        g.frame(10_000, new int[]{1, 2}, new float[]{180, 236}, new float[]{208, 208});
        up(g, 10_100);
        check(r.keys.equals(java.util.List.of("65")) && r.types.equals(list(ACTION)), "966: the Menu key vibrates");
        // Media: next track, then seek with repeats.
        r = new Rec(); g = gestures(r, BluetoothInputMode.MEDIA);
        swipe(g, 12_000, 208, 140, 208, 230, true);
        check(r.types.equals(list(ACTION)), "966: a track skip vibrates: " + r.types);
        swipe(g, 14_000, 150, 300, 200, 300, false);
        next = g.nextTick(14_064);
        g.tick(next);
        check(r.types.equals(list(ACTION, ACTION, TICK)), "966: seeking vibrates, then ticks each repeat: " + r.types);
        up(g, next + 1);
        // Volume.
        r = new Rec(); g = gestures(r, BluetoothInputMode.VOLUME);
        swipe(g, 10_000, 208, 260, 208, 210, false);
        next = g.nextTick(10_064);
        g.tick(next);
        check(r.types.equals(list(ACTION, TICK)), "966: a volume step vibrates, repeats tick: " + r.types);
        up(g, next + 1);
        // Reader: a page turn.
        r = new Rec(); g = gestures(r, BluetoothInputMode.READER);
        swipe(g, 10_000, 300, 208, 200, 208, true);
        check(r.keys.size() == 1 && r.types.equals(list(ACTION)), "966: a page turn vibrates: " + r.keys + " " + r.types);
        // Scrolling is continuous: no vibration per notch.
        r = new Rec(); g = gestures(r, BluetoothInputMode.READER);
        swipe(g, 10_000, 208, 120, 208, 300, true);
        check(r.types.isEmpty(), "966: Reader scrolling does not vibrate: " + r.types);
        // Center tap: OK with one vibration.
        r = new Rec(); g = gestures(r, BluetoothInputMode.DPAD);
        down(g, 10_000, 208, 208); up(g, 10_080);
        check(r.keys.equals(java.util.List.of("28")) && r.types.equals(list(ACTION)), "a center tap: OK and one vibration");
    }

    private void holds() {
        check(BluetoothKeyGestures.HOLD_MS == 500L && CenterActionConfirmation.HOLD_MS == 600L,
                "966: Bluetooth Input's long press is 500 ms (the Pod's own modes keep 600 ms)");
        Rec r = new Rec();
        BluetoothKeyGestures g = gestures(r, BluetoothInputMode.DPAD);
        down(g, 10_000, 208, 208);
        check(g.nextTick(10_010) == 10_500, "966: a center hold schedules its tick at 500 ms: " + g.nextTick(10_010));
        g.tick(10_499);
        check(r.types.isEmpty(), "...not before");
        g.tick(10_500);
        check(r.types.equals(list(ACTIVATE)), "966: the Pod vibrates the moment the hold is long enough, finger still down");
        check(g.nextTick(10_510) < 0, "...once");
        up(g, 10_620);
        check(r.keys.isEmpty() && g.armed(10_700) == BluetoothKeyGestures.ARMED_HOLD && r.types.equals(list(ACTIVATE)),
                "letting go arms Back without a second vibration");
        down(g, 11_000, 208, 208);
        g.tick(g.nextTick(11_000));
        up(g, 11_560);
        check(r.keys.equals(java.util.List.of("224")) && r.types.equals(list(ACTIVATE, ACTIVATE, ACTION)),
                "the second hold ticks too, and sending Back vibrates: " + r.types);
        // 520 ms is a hold now (it was a tap under 600 ms).
        r = new Rec(); g = gestures(r, BluetoothInputMode.MEDIA);
        down(g, 10_000, 208, 208); up(g, 10_520);
        check(r.keys.isEmpty() && g.armed(10_600) == BluetoothKeyGestures.ARMED_HOLD, "966: a 520 ms press is a hold");
        r = new Rec(); g = gestures(r, BluetoothInputMode.MEDIA);
        down(g, 10_000, 208, 208); up(g, 10_450);
        check(r.keys.equals(java.util.List.of("cd")), "a 450 ms press is still a tap (play or pause)");
        // Volume has no hold action: no hold tick.
        r = new Rec(); g = gestures(r, BluetoothInputMode.VOLUME);
        down(g, 10_000, 208, 208);
        check(g.nextTick(10_010) < 0, "966: Volume has no center hold, so no hold tick");
        up(g, 10_700);
        // A hold that wanders out of the center doesn't tick.
        r = new Rec(); g = gestures(r, BluetoothInputMode.DPAD);
        down(g, 10_000, 208, 208); down(g, 10_100, 208, 208 + BluetoothKeyGestures.CENTER_RADIUS + 20);
        g.tick(10_500);
        check(!r.types.contains(ACTIVATE), "a finger that left the center gets no hold tick: " + r.types);
    }

    // ---- The guide's mode dropdown ----

    private void guideDropdown() throws Exception {
        BluetoothMouseSettings.setInputMode(context, BluetoothInputMode.MEDIA);
        FakeHost host = new FakeHost();
        PodBluetoothSettingsPopup[] guide = new PodBluetoothSettingsPopup[1];
        inst.runOnMainSync(() -> guide[0] = new PodBluetoothSettingsPopup(context, new Object(), 1L, 1L, true, host));
        try {
            for (int i = 0; i < 40 && host.presents == 0; i++) { inst.waitForIdleSync(); SystemClock.sleep(50L); }
            View root = root(guide[0]);
            String[] title = new String[1];
            float[][] r = new float[3][];
            boolean[] pill = new boolean[2];
            inst.runOnMainSync(() -> {
                title[0] = String.valueOf(((android.widget.TextView) root.findViewWithTag("bluetooth-settings-title")).getText());
                View p = root.findViewWithTag("bluetooth-guide-mode-pill");
                pill[0] = p instanceof PodBluetoothSettingsPopup.GuidePill g && g.mode() == BluetoothInputMode.MEDIA && !g.open();
                r[0] = rectIn(p, root);
                r[1] = rectIn(root.findViewWithTag("bluetooth-settings-done"), root);
            });
            boolean[] header = new boolean[2];
            inst.runOnMainSync(() -> {
                View t = root.findViewWithTag("bluetooth-settings-title");
                header[0] = t.getVisibility() == View.GONE;
                View p = root.findViewWithTag("bluetooth-guide-mode-pill");
                header[1] = String.valueOf(p.getContentDescription()).startsWith(PodBluetoothSettingsPopup.GUIDE_TITLE + ": Media");
            });
            check(header[0] && PodBluetoothSettingsPopup.GUIDE_TITLE.equals(title[0].replace((char) 0xa0, ' ')),
                    "966 (owner): no visible title; it stays for screen readers");
            check(header[1], "966: the pill says what the page is to screen readers: Gesture guide: Media");
            check(pill[0], "966: the mode in use, in a pill (as on the controls screen)");
            float pillHeight = r[0][3] - r[0][1], pillMid = (r[0][1] + r[0][3]) / 2f, doneMid = (r[1][1] + r[1][3]) / 2f;
            float pillCenter = (r[0][0] + r[0][2]) / 2f;
            check(Math.abs(pillCenter - 208f) <= 1.5f && pillHeight >= 30f && pillHeight <= 36f && Math.abs(pillMid - doneMid) <= 2f
                            && r[1][0] - r[0][2] >= PodBluetoothSettingsLayout.PILL_DONE_GAP,
                    "966 (owner): the pill is centred on the card in the header, level with Done and clear of it: "
                            + pillCenter + " " + pillHeight + " " + pillMid + "/" + doneMid + " gap " + (r[1][0] - r[0][2]));
            // Every mode's pill: centred, or (a long name) moved left only as far as keeps 8 px from Done.
            SafeBitmapText headerFont = SafeBitmapText.get(context);
            for (int m = 0; m < BluetoothInputMode.COUNT; m++) {
                float width = (float) Math.ceil(BluetoothMouseArtwork.modePillWidth(headerFont, m)) + 4f;
                float right = Math.min(208f + width / 2f, r[1][0] - PodBluetoothSettingsLayout.PILL_DONE_GAP);
                check(right - width >= 80f, "966: even " + BluetoothInputMode.label(m) + "'s pill stays inside the header: " + (right - width));
                check(208f - (right - width / 2f) <= 12f, "966: " + BluetoothInputMode.label(m) + "'s pill is within 12 px of centre: "
                        + (208f - (right - width / 2f)));
            }
            check(guide[0].guideMode() == BluetoothInputMode.MEDIA, "...and the guide shows its gestures");
            tap(guide[0], root, host, "bluetooth-guide-mode-pill");
            int[] shownModes = PodBluetoothSettingsPopup.guideModes(context, BluetoothInputMode.MEDIA);
            boolean[] tiles = new boolean[4];
            inst.runOnMainSync(() -> {
                View list = root.findViewWithTag("bluetooth-guide-modes");
                int count = 0;
                if (list instanceof android.view.ViewGroup rows)
                    for (int i = 0; i < rows.getChildCount(); i++)
                        if (rows.getChildAt(i) instanceof android.view.ViewGroup row) count += row.getChildCount();
                tiles[0] = count == shownModes.length;
                View media = root.findViewWithTag("bluetooth-guide-mode-" + BluetoothInputMode.MEDIA);
                tiles[1] = media instanceof PodBluetoothSettingsPopup.GuideTile t && t.isSelected()
                        && PodBluetoothSettingsPopup.IN_USE.equals(t.note);
                View air = root.findViewWithTag("bluetooth-guide-mode-" + BluetoothInputMode.AIR_MOUSE);
                tiles[2] = air instanceof PodBluetoothSettingsPopup.GuideTile a && !a.isSelected()
                        && BluetoothInputMode.note(BluetoothInputMode.AIR_MOUSE).equals(a.note);
                View p = root.findViewWithTag("bluetooth-guide-mode-pill");
                tiles[3] = p instanceof PodBluetoothSettingsPopup.GuidePill g && g.open();
                r[2] = rectIn(media, root);
            });
            check(tiles[0], "966: tapping the pill opens the mode tiles (the mode list's shown modes, in its order)");
            check(tiles[1], "...the one shown is selected with a check, and the mode in use says In use");
            check(tiles[2], "...the others show their notes, as on the controls screen");
            check(tiles[3], "...and the pill shows it is open");
            float tileHeight = r[2][3] - r[2][1];
            check(tileHeight >= 46f && tileHeight <= 56f && r[2][0] >= 64f && r[2][2] <= 352f && r[2][2] - r[2][0] >= 138f,
                    "966: tiles are the controls screen's size, inside the card: " + java.util.Arrays.toString(r[2]));
            SafeBitmapText font = SafeBitmapText.get(context);
            float noteRoom = (r[2][2] - r[2][0]) - 1.5f - 41f - 8f;  // drawModeTile's note room in this tile
            for (int mode : shownModes) check(font.width(BluetoothInputMode.note(mode), 11f, false) <= noteRoom,
                    "966: every mode's note fits its tile unshortened: " + BluetoothInputMode.note(mode) + " "
                            + font.width(BluetoothInputMode.note(mode), 11f, false) + " in " + noteRoom);
            saveBytes(host.png, "input-966-guide-menu");
            tap(guide[0], root, host, "bluetooth-guide-mode-" + BluetoothInputMode.READER);
            boolean[] shown = new boolean[2];
            inst.runOnMainSync(() -> {
                View p = root.findViewWithTag("bluetooth-guide-mode-pill");
                shown[0] = p instanceof PodBluetoothSettingsPopup.GuidePill g && g.mode() == BluetoothInputMode.READER && !g.open();
                shown[1] = root.findViewWithTag("bluetooth-guide-modes") == null && root.findViewWithTag("bluetooth-guide-text") != null;
            });
            check(guide[0].guideMode() == BluetoothInputMode.READER && shown[0] && shown[1],
                    "966: picking Reader shows Reader's gestures and the pill says Reader");
            check(BluetoothMouseSettings.inputMode(context) == BluetoothInputMode.MEDIA, "966: ...without changing the mode in use");
            saveBytes(host.png, "input-966-guide-reader");
            // Tapping the pill twice closes the tiles again without changing the guide.
            tap(guide[0], root, host, "bluetooth-guide-mode-pill");
            tap(guide[0], root, host, "bluetooth-guide-mode-pill");
            boolean[] closedAgain = new boolean[1];
            inst.runOnMainSync(() -> closedAgain[0] = root.findViewWithTag("bluetooth-guide-modes") == null);
            check(closedAgain[0] && guide[0].guideMode() == BluetoothInputMode.READER, "966: the pill closes the tiles again");
            // The longest name: the pill moves left only as far as keeps 8 px from Done.
            tap(guide[0], root, host, "bluetooth-guide-mode-pill");
            tap(guide[0], root, host, "bluetooth-guide-mode-" + BluetoothInputMode.AIR_MOUSE);
            float[][] air = new float[2][];
            inst.runOnMainSync(() -> {
                air[0] = rectIn(root.findViewWithTag("bluetooth-guide-mode-pill"), root);
                air[1] = rectIn(root.findViewWithTag("bluetooth-settings-done"), root);
            });
            float airGap = air[1][0] - air[0][2], airCenter = (air[0][0] + air[0][2]) / 2f;
            check(guide[0].guideMode() == BluetoothInputMode.AIR_MOUSE && airGap >= PodBluetoothSettingsLayout.PILL_DONE_GAP - 0.5f
                    && 208f - airCenter <= 12f, "966: Air mouse's pill keeps 8 px from Done, near the centre: gap " + airGap + " centre " + airCenter);
            saveBytes(host.png, "input-966-guide-air");
        } finally {
            inst.runOnMainSync(() -> guide[0].close());
        }
        // Opening the guide again (or after coming back to the page) shows the mode in use again.
        FakeHost again = new FakeHost();
        PodBluetoothSettingsPopup[] reopened = new PodBluetoothSettingsPopup[1];
        inst.runOnMainSync(() -> reopened[0] = new PodBluetoothSettingsPopup(context, new Object(), 1L, 1L, true, again));
        try {
            check(reopened[0].guideMode() == BluetoothInputMode.MEDIA, "966: the guide opens on the mode in use again");
        } finally {
            inst.runOnMainSync(() -> reopened[0].close());
        }
    }
    /** A tap on a tagged view through the Pod's own touch path (raw frames, as the helper sends them). */
    private void tap(PodBluetoothSettingsPopup popup, View root, FakeHost host, String tag) throws Exception {
        float[] at = new float[2];
        inst.runOnMainSync(() -> {
            View view = root.findViewWithTag(tag);
            float[] r = rectIn(view, root);
            at[0] = (r[0] + r[2]) / 2f; at[1] = (r[1] + r[3]) / 2f;
        });
        int before = host.presents;
        long now = SystemClock.uptimeMillis();
        long sequence = ++tapSequence * 2;  // the Pod's touch path ignores frames that don't move forward
        popup.offer(7, sequence, now, true, false, new int[]{3}, new float[]{at[0]}, new float[]{at[1]});
        SystemClock.sleep(40L);
        popup.offer(7, sequence + 1, SystemClock.uptimeMillis(), true, false, new int[0], new float[0], new float[0]);
        for (int i = 0; i < 40 && host.presents <= before; i++) { inst.waitForIdleSync(); SystemClock.sleep(50L); }
        SystemClock.sleep(120L);
        inst.waitForIdleSync();
    }

    private void saveBytes(byte[] png, String name) throws java.io.IOException {
        if (png == null) return;
        int width = context.getResources().getDisplayMetrics().widthPixels;
        try (java.io.FileOutputStream out = new java.io.FileOutputStream(
                new java.io.File(context.getExternalFilesDir(null), name + "-" + width + ".png"))) {
            out.write(png);
        }
    }

    // ---- Remote Controls ----

    /** The Bluetooth Input card no longer says only "Trackpad or air mouse". */
    private void remoteCaption() throws Exception {
        String caption = RemoteControlsArtwork.BLUETOOTH_SUBTITLE;
        check(!caption.toLowerCase(java.util.Locale.ROOT).contains("trackpad or air mouse") && caption.contains("D-pad"),
                "The Bluetooth Input card names more than the trackpad and air mouse: " + caption);
        SafeBitmapText font = SafeBitmapText.get(context);
        check(font.width(caption, 12f, false) <= RemoteControlsArtwork.SUBTITLE_WIDTH,
                "...and fits its card unshortened: " + font.width(caption, 12f, false) + " of " + RemoteControlsArtwork.SUBTITLE_WIDTH);
        check(font.ellipsize(caption, RemoteControlsArtwork.SUBTITLE_WIDTH, 12f, false).equals(caption), "...without an ellipsis");
        Bitmap b = Bitmap.createBitmap(416, 416, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(b);
        canvas.drawColor(Color.BLACK);
        inst.runOnMainSync(() -> RemoteControlsArtwork.draw(canvas, new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG), font, true, 0));
        save(b, "input-966-remote");
    }

    // ---- Bluetooth Input settings ----

    private static final class FakeHost implements PodBluetoothSettingsPopup.Host {
        volatile byte[] png;
        volatile int presents;
        @Override public boolean current(PodBluetoothSettingsPopup popup) { return true; }
        @Override public void present(PodBluetoothSettingsPopup popup, byte[] bytes) { png = bytes; presents++; }
        @Override public void done(PodBluetoothSettingsPopup popup) { }
        @Override public void grant(PodBluetoothSettingsPopup popup, java.util.function.IntConsumer result) { }
    }

    private View root(PodBluetoothSettingsPopup popup) throws Exception {
        Field field = PodBluetoothSettingsPopup.class.getDeclaredField("root");
        field.setAccessible(true);
        return (View) field.get(popup);
    }

    private static float[] rectIn(View view, View root) {
        float x = 0, y = 0;
        View v = view;
        while (v != root && v != null) {
            x += v.getLeft() - v.getScrollX();
            y += v.getTop() - v.getScrollY();
            v = (View) v.getParent();
        }
        return new float[]{x, y, x + view.getWidth(), y + view.getHeight()};
    }

    private void popupSwitches(int mode, String name, String rowTag) throws Exception {
        BluetoothMouseSettings.setInputMode(context, mode);
        FakeHost host = new FakeHost();
        PodBluetoothSettingsPopup[] popup = new PodBluetoothSettingsPopup[1];
        inst.runOnMainSync(() -> popup[0] = new PodBluetoothSettingsPopup(context, new Object(), 1L, 1L, false, host));
        try {
            for (int i = 0; i < 40 && host.presents == 0; i++) { inst.waitForIdleSync(); SystemClock.sleep(50L); }
            View root = root(popup[0]);
            float[][] r = new float[3][];
            int[] sizes = new int[4];
            Bitmap[] shot = new Bitmap[1];
            inst.runOnMainSync(() -> {
                View row = root.findViewWithTag(rowTag);
                View done = root.findViewWithTag("bluetooth-settings-done");
                View tabs = root.findViewWithTag("bluetooth-settings-tabs");
                // Scroll the row into view, then draw the popup as the Pod shows it.
                View scroll = root.findViewWithTag("bluetooth-settings-scroll");
                float[] at = rectIn(row, scroll);
                scroll.scrollTo(0, Math.max(0, (int) (at[1] + scroll.getScrollY()) - 40));
                r[0] = rectIn(row, root);
                r[1] = rectIn(done, root);
                r[2] = rectIn(tabs, root);
                Switch control = (Switch) row;
                sizes[0] = control.getThumbDrawable() == null ? -1 : control.getThumbDrawable().getIntrinsicHeight();
                sizes[1] = control.getTrackDrawable() == null ? -1 : control.getTrackDrawable().getIntrinsicHeight();
                sizes[2] = control.getSwitchMinWidth();
                sizes[3] = control.getHeight();
                shot[0] = Bitmap.createBitmap(416, 416, Bitmap.Config.ARGB_8888);
                Canvas canvas = new Canvas(shot[0]);
                canvas.drawColor(Color.BLACK);
                root.draw(canvas);
            });
            float doneHeight = r[1][3] - r[1][1], tabsHeight = r[2][3] - r[2][1];
            check(sizes[3] <= tabsHeight + 2, "The switch row is no taller than the tabs: " + sizes[3] + " vs " + tabsHeight + " " + name);
            check(sizes[3] >= 32, "...and still easy to tap: " + sizes[3] + " " + name);
            check(sizes[0] > 0 && sizes[0] < doneHeight, "The switch is lower than Done: " + sizes[0] + " vs " + doneHeight + " " + name);
            check(sizes[1] > 0 && sizes[1] <= sizes[0], "The track is no taller than the thumb: " + sizes[1] + " " + name);
            save(shot[0], "input-966-switches-" + name);
        } finally {
            inst.runOnMainSync(() -> popup[0].close());
        }
    }

    private void save(Bitmap bitmap, String name) throws java.io.IOException {
        int width = context.getResources().getDisplayMetrics().widthPixels;
        try (java.io.FileOutputStream out = new java.io.FileOutputStream(
                new java.io.File(context.getExternalFilesDir(null), name + "-" + width + ".png"))) {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
    }
}
