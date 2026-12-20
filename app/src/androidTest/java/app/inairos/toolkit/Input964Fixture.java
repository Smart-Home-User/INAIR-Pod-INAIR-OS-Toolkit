package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.view.View;
import android.view.ViewGroup;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * D-pad, Media, Volume and Reader for Bluetooth Input: the Pod's own gestures sent as keys (recognizer),
 * the mode grid (seven modes), the key modes' faces and settings, the mode list's order/hide and Start in, backup and
 * search. The Bluetooth side (key reports) is checked by the host transport cases (keys-964/KeyCases).
 */
final class Input964Fixture {
    private final Instrumentation inst;
    private final Context context;
    private int checks;
    static final int K = BluetoothKeyGestures.KEYBOARD, C = BluetoothKeyGestures.CONSUMER;

    private Input964Fixture(Instrumentation inst) {
        this.inst = inst;
        this.context = inst.getTargetContext();
    }

    static int run(Instrumentation inst) throws Exception {
        Input964Fixture f = new Input964Fixture(inst);
        f.modes();
        f.dpad();
        f.media();
        f.volume();
        f.reader();
        f.layout();
        f.backupAndSearch();
        SharedPreferences prefs = f.context.getSharedPreferences(BluetoothMouseSettings.STORE, Context.MODE_PRIVATE);
        Map<String, ?> before = new java.util.HashMap<>(prefs.getAll());
        try {
            f.settings();
            f.artwork();
            f.panels();
            f.appPage();
        } finally {
            SharedPreferences.Editor edit = prefs.edit();
            for (String key : new String[]{BluetoothMouseSettings.MODE,
                    BluetoothMouseSettings.READER_KEYS, BluetoothMouseSettings.ORDER, BluetoothMouseSettings.HIDDEN,
                    BluetoothMouseSettings.START}) {
                Object value = before.get(key);
                if (value == null) edit.remove(key);
                else if (value instanceof Integer i) edit.putInt(key, i);
                else if (value instanceof Boolean b) edit.putBoolean(key, b);
                else if (value instanceof String s) edit.putString(key, s);
            }
            edit.commit();
        }
        return f.checks;
    }

    private void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        checks++;
    }

    // ---- The modes ----

    private void modes() {
        check(BluetoothInputMode.COUNT == 7, "Seven modes");
        String[] labels = BluetoothInputMode.labels();
        check(Arrays.equals(labels, new String[]{"Trackpad", "Air mouse", "D-pad", "Media", "Volume", "Reader", "Voice"}),
                "In order: Trackpad, Air mouse, then the Pod's D-pad, Media, Volume and Reader, then Voice");
        check(!BluetoothInputMode.needsKeys(0) && !BluetoothInputMode.needsKeys(1)
                && BluetoothInputMode.needsKeys(2) && BluetoothInputMode.needsKeys(5), "Only the key modes need keys");
        check(BluetoothInputMode.icon(BluetoothInputMode.DPAD) == GestureIconRenderer.Type.DPAD
                && BluetoothInputMode.icon(BluetoothInputMode.MEDIA) == GestureIconRenderer.Type.MEDIA
                && BluetoothInputMode.icon(BluetoothInputMode.VOLUME) == GestureIconRenderer.Type.VOLUME
                && BluetoothInputMode.icon(BluetoothInputMode.READER) == GestureIconRenderer.Type.READER,
                "Each key mode has the Pod's own icon");
        check(BluetoothInputMode.gestures(BluetoothInputMode.DPAD).contains("OK: Tap the center\n"),
                "965: D-pad's OK is one tap on the center");
        for (int mode = 2; mode < 6; mode++)
            check(!BluetoothInputMode.gestures(mode).contains(BluetoothMouseHelp.REQUIRES_PREFIX)
                    && !BluetoothInputMode.gestures(mode).contains("twice"), "965: key mode guides have no setup line or double tap: " + mode);
        // Order and hidden set.
        check(Arrays.equals(BluetoothInputMode.order(null), new int[]{0, 1, 2, 3, 4, 5, 6}), "Default order");
        check(Arrays.equals(BluetoothInputMode.order("3,0,x,3,9"), new int[]{3, 0, 1, 2, 4, 5, 6}),
                "A saved order keeps valid modes once each, then the rest");
        boolean[] all = BluetoothInputMode.hidden("0,1,2,3,4,5,6");
        check(!all[0], "Hiding everything brings Trackpad back");
        check(Arrays.equals(BluetoothInputMode.shown(new int[]{4, 0, 1, 2, 3, 5, 6}, BluetoothInputMode.hidden("1,2"), 0),
                new int[]{4, 0, 3, 5, 6}), "Shown modes follow the order without hidden ones");
        check(Arrays.equals(BluetoothInputMode.shown(new int[]{0, 1, 2, 3, 4, 5, 6}, BluetoothInputMode.hidden("2"), 2),
                new int[]{0, 1, 2, 3, 4, 5, 6}), "The current mode stays listed even when hidden");
        check(BluetoothInputMode.validList("", 6) && BluetoothInputMode.validList("5,0,3", 6)
                && !BluetoothInputMode.validList("0,0", 6) && !BluetoothInputMode.validList("7", 7)
                && !BluetoothInputMode.validList("0,1,2,3,4,5", 5) && !BluetoothInputMode.validList("1,,2", 6),
                "Backup lists are checked");
        check(BluetoothInputMode.opening(-1, 3) == 3 && BluetoothInputMode.opening(2, 3) == 2, "Start in: last used or chosen");
        SafeBitmapText font = SafeBitmapText.get(context);
        for (int mode = 0; mode < BluetoothInputMode.COUNT; mode++) {
            check(font.width(BluetoothInputMode.label(mode), 13f, true) <= 140f - 41f - 24f, "Tile name fits: " + mode);
            check(font.width(BluetoothInputMode.note(mode), 11f, false) <= 140f - 41f - 8f, "Tile note fits: " + mode);
            check(font.width(BluetoothInputMode.useLabel(mode), 13f, true) <= 128f, "Device page button fits: " + mode);
            check(font.width(BluetoothInputMode.useHint(mode, false), 11f, false) <= 250f, "Device page hint fits: " + mode);
        }
        check(font.width(BluetoothInputMode.NEEDS_KEYS_NOTE, 11f, false) <= 91f, "Re-pair once fits a tile");
    }

    // ---- The recognizer (the Pod's gestures, sent as keys) ----

    static final class Rec implements BluetoothKeyGestures.Out {
        final List<String> events = new ArrayList<>();
        int haptics;
        final List<Integer> types = new ArrayList<>();  // HapticEngine types
        @Override public void key(int kind, int usage) { events.add((kind == K ? "K" : "C") + Integer.toHexString(usage)); }
        @Override public void wheel(int notches) { events.add("W" + notches); }
        @Override public void click() { events.add("CLICK"); }
        @Override public void haptic(int type) { haptics++; types.add(type); }
    }
    private static BluetoothKeyGestures gestures(Rec rec, int mode, boolean single, boolean pageKeys) {
        BluetoothKeyGestures g = new BluetoothKeyGestures(rec);
        g.setMode(mode, 0L);
        g.configure(pageKeys);  // No single-tap option (a center tap always acts at once)
        return g;
    }
    private static void down(BluetoothKeyGestures g, long t, float x, float y) { g.frame(t, new int[]{1}, new float[]{x}, new float[]{y}); }
    private static void up(BluetoothKeyGestures g, long t) { g.frame(t, new int[0], new float[0], new float[0]); }
    private static void tap(BluetoothKeyGestures g, long t, long duration) { down(g, t, 208, 208); up(g, t + duration); }
    private static void swipe(BluetoothKeyGestures g, long t, float x0, float y0, float x1, float y1, boolean lift) {
        down(g, t, x0, y0);
        for (int i = 1; i <= 4; i++) down(g, t + i * 16L, x0 + (x1 - x0) * i / 4f, y0 + (y1 - y0) * i / 4f);
        if (lift) up(g, t + 80L);
    }

    private void dpad() {
        Rec r = new Rec();
        BluetoothKeyGestures g = gestures(r, BluetoothInputMode.DPAD, false, false);
        swipe(g, 10_000, 208, 300, 260, 300, false);
        check(r.events.equals(List.of("K4f")), "D-pad: a swipe right sends the Right arrow once: " + r.events);
        long next = g.nextTick(10_064);
        check(next == 10_016 + DpadGesture.INITIAL_DELAY_MS + 16 || next > 10_064, "D-pad: holding schedules a repeat: " + next);
        g.tick(next);
        check(r.events.equals(List.of("K4f", "K4f")), "D-pad: holding repeats it: " + r.events);
        up(g, next + 10);
        check(g.nextTick(next + 20) < 0, "D-pad: lifting stops the repeats");

        r = new Rec(); g = gestures(r, BluetoothInputMode.DPAD, false, false);
        tap(g, 10_000, 80);
        check(r.events.equals(List.of("K28")) && r.haptics == 1 && g.armed(10_100) == BluetoothKeyGestures.ARMED_NONE,
                "965: D-pad: one center tap sends OK (Enter) at once and vibrates");
        check(g.nextTick(10_100) < 0, "965: nothing waits after a tap");
        tap(g, 10_500, 80);
        check(r.events.equals(List.of("K28", "K28")) && r.haptics == 2, "965: each tap is its own OK");

        r = new Rec(); g = gestures(r, BluetoothInputMode.DPAD, false, false);
        tap(g, 100, 60);
        check(r.events.isEmpty() && g.armed(170) == BluetoothKeyGestures.ARMED_NONE,
                "D-pad: center taps in its first 300 ms are ignored, as on the Pod");

        r = new Rec(); g = gestures(r, BluetoothInputMode.DPAD, false, false);
        tap(g, 10_000, 700);
        check(r.events.isEmpty() && g.armed(10_800) == BluetoothKeyGestures.ARMED_HOLD && r.haptics == 1,
                "D-pad: a first hold arms Back (and vibrates)");
        tap(g, 11_200, 700);
        check(r.events.equals(List.of("C224")), "D-pad: hold, release, hold again sends Back (AC Back)");

        r = new Rec(); g = gestures(r, BluetoothInputMode.DPAD, false, false);
        g.frame(10_000, new int[]{1, 2}, new float[]{180, 236}, new float[]{208, 208});
        up(g, 10_100);
        check(r.events.equals(List.of("K65")), "D-pad: a two-finger tap sends the Menu key: " + r.events);

        r = new Rec(); g = gestures(r, BluetoothInputMode.DPAD, false, false);
        swipe(g, 10_000, 208, 208, 208, 150, true);
        check(r.events.equals(List.of("K52")) && g.armed(10_200) == BluetoothKeyGestures.ARMED_NONE,
                "D-pad: a swipe from the center is navigation, not a center tap");
    }

    private void media() {
        Rec r = new Rec();
        BluetoothKeyGestures g = gestures(r, BluetoothInputMode.MEDIA, false, false);
        tap(g, 10_000, 80);
        check(r.events.equals(List.of("Ccd")), "965: Media: one tap on the center plays or pauses");
        swipe(g, 12_000, 208, 140, 208, 230, true);
        swipe(g, 13_000, 208, 300, 208, 200, true);
        check(r.events.equals(List.of("Ccd", "Cb5", "Cb6")), "Media: swipe down is next, up is previous (as the Pod): " + r.events);
        r.events.clear();
        swipe(g, 14_000, 150, 300, 200, 300, false);
        check(r.events.equals(List.of("Cb3")), "Media: swipe right and hold fast-forwards at once");
        long next = g.nextTick(14_064);
        check(next == 14_032 + BluetoothKeyGestures.MEDIA_REPEAT_DELAY_MS || next == 14_048 + BluetoothKeyGestures.MEDIA_REPEAT_DELAY_MS
                || next > 14_064, "Media: and repeats while held: " + next);
        g.tick(next);
        check(r.events.size() == 2 && g.nextTick(next) == next + BluetoothKeyGestures.MEDIA_REPEAT_INTERVAL_MS,
                "Media: then every 380 ms");
        up(g, next + 1);
        r.events.clear();
        tap(g, 20_000, 700); tap(g, 21_000, 700);
        check(r.events.equals(List.of("Cb7")), "Media: hold, release, hold again sends Stop");
    }

    private void volume() {
        Rec r = new Rec();
        BluetoothKeyGestures g = gestures(r, BluetoothInputMode.VOLUME, false, false);
        swipe(g, 10_000, 208, 260, 208, 210, false);
        check(r.events.equals(List.of("Ce9")), "Volume: swipe up raises the volume at once");
        long next = g.nextTick(10_064);
        g.tick(next);
        check(r.events.size() == 2 && g.nextTick(next) == next + BluetoothKeyGestures.VOLUME_REPEAT_INTERVAL_MS,
                "Volume: holding keeps raising it (165 ms)");
        down(g, next + 10, 208, 255);
        check(g.nextTick(next + 20) < 0, "Volume: back near the start stops");
        up(g, next + 40);
        r.events.clear();
        swipe(g, 12_000, 208, 160, 208, 210, true);
        check(r.events.equals(List.of("Cea")), "Volume: swipe down lowers it");
        r.events.clear();
        tap(g, 13_000, 80);
        check(r.events.equals(List.of("Ce2")), "965: Volume: one tap on the center mutes");
        r.events.clear();
        tap(g, 15_000, 700);
        check(r.events.isEmpty() && g.armed(15_800) == BluetoothKeyGestures.ARMED_NONE, "Volume: a hold does nothing (no Back here)");
    }

    private void reader() {
        Rec r = new Rec();
        BluetoothKeyGestures g = gestures(r, BluetoothInputMode.READER, false, false);
        swipe(g, 10_000, 300, 300, 240, 300, false);
        check(r.events.equals(List.of("K4f")), "Reader: swipe left turns to the next page (Right arrow)");
        long next = g.nextTick(10_064);
        check(next >= 10_016 + ReaderGesture.REPEAT_DELAY_MS, "Reader: holding repeats after 600 ms");
        g.tick(next);
        check(r.events.size() == 2, "Reader: and keeps turning");
        up(g, next + 1);
        r = new Rec(); g = gestures(r, BluetoothInputMode.READER, false, true);
        swipe(g, 10_000, 140, 300, 220, 300, true);
        check(r.events.equals(List.of("K4b")), "Reader: with page keys, swipe right is Page Up");
        r = new Rec(); g = gestures(r, BluetoothInputMode.READER, false, false);
        down(g, 10_000, 208, 120);
        for (int i = 1; i <= 6; i++) down(g, 10_000 + i * 16L, 208, 120 + i * 12);
        up(g, 10_200);
        int wheel = 0;
        for (String e : r.events) { check(e.startsWith("W"), "Reader: up/down only scrolls: " + e); wheel += Integer.parseInt(e.substring(1)); }
        check(wheel <= -5 && wheel >= -7, "Reader: a downward swipe scrolls down (negative wheel, as the trackpad): " + wheel);
        r.events.clear();
        tap(g, 12_000, 80);
        check(r.events.equals(List.of("CLICK")), "965: Reader: one tap on the center clicks (taps the page)");
        r.events.clear();
        tap(g, 14_000, 700); tap(g, 15_000, 700);
        check(r.events.equals(List.of("C224")), "Reader: hold, release, hold again goes Back");
    }

    // ---- The Pod screen: mode grid ----

    private void layout() {
        check(BluetoothMouseLayout.modeGridRows(6) == BluetoothMouseLayout.MODE_GRID + 6
                && BluetoothMouseLayout.listRows(BluetoothMouseLayout.modeGridRows(6)) == 6
                && BluetoothMouseLayout.listRows(4) == 4, "The helper learns the grid from the row count");
        for (int n = 0; n <= 30; n++) {
            boolean expected = n <= 5 || n > BluetoothMouseLayout.MODE_GRID && n <= BluetoothMouseLayout.MODE_GRID + BluetoothInputMode.COUNT;
            check(BluetoothMouseLayout.validRowCount(n) == expected, "Row count " + n + " valid=" + expected);
        }
        for (int tiles = 1; tiles <= 6; tiles++) {
            List<float[]> rects = new ArrayList<>();
            for (int i = 0; i < tiles; i++) {
                float[] t = BluetoothMouseLayout.modeTile(i, tiles);
                for (float[] corner : new float[][]{{t[0], t[1]}, {t[2], t[1]}, {t[0], t[3]}, {t[2], t[3]}})
                    check(BluetoothMouseLayout.insideSafeCircle(corner[0], corner[1]), "Tile corner inside the round screen");
                // The grid's own Back row (y 88..128) is gone, so the header ends at the title.
                check(t[1] >= WidgetPages.TITLE_BASELINE + 30f && t[3] <= 330f, "Tiles stay between the header and the footer");
                for (float[] other : rects)
                    check(t[2] <= other[0] || other[2] <= t[0] || t[3] <= other[1] || other[3] <= t[1], "Tiles don't overlap");
                rects.add(t);
                int row = BluetoothMouseLayout.ROW_BASE + i;
                check(BluetoothMouseLayout.actionAt(false, true, BluetoothMouseLayout.modeGridRows(tiles), (t[0] + t[2]) / 2f,
                        (t[1] + t[3]) / 2f) == row, "A tap on tile " + i + " of " + tiles + " is its row");
                check(PrivilegeBridge.podBluetoothActionAccepted(row, true, BluetoothMouseLayout.modeGridRows(tiles)),
                        "The app accepts tile " + i + " of " + tiles);
            }
            if (tiles % 2 == 1) {
                float[] lone = BluetoothMouseLayout.modeTile(tiles - 1, tiles);
                check(Math.abs((lone[0] + lone[2]) / 2f - 208f) < .01f, "A lone last tile is centred");
            }
        }
        float[] t = BluetoothMouseLayout.modeTile(5, 6);
        check(!PrivilegeBridge.podBluetoothActionAccepted(BluetoothMouseLayout.ROW_BASE + 5, true, BluetoothMouseLayout.modeGridRows(5)),
                "A sixth tile isn't accepted when five are shown");
        // The grid has no Back of its own; the Pod's top-left chevron is Back there.
        check(BluetoothMouseLayout.actionAt(false, true, BluetoothMouseLayout.modeGridRows(6), RemoteControlsLayout.MENU_X,
                RemoteControlsLayout.MENU_Y) == BluetoothMouseLayout.PICKER_BACK, "Back works in the grid");
        check(BluetoothMouseLayout.actionAt(false, true, BluetoothMouseLayout.modeGridRows(6), 300f, 346f) == 0,
                "The device list's footer buttons aren't in the grid");
        // Every target the Pod can hit in a grid passes the app's check (963's rule, for the grid too).
        for (int tiles = 1; tiles <= 6; tiles++) {
            int rows = BluetoothMouseLayout.modeGridRows(tiles);
            for (int y = 0; y < 416; y += 3) for (int x = 0; x < 416; x += 3) {
                int action = BluetoothMouseLayout.actionAt(false, true, rows, x + .5f, y + .5f);
                if (action != 0 && !PrivilegeBridge.podBluetoothActionAccepted(action, true, rows))
                    throw new AssertionError("The app refuses " + action + " in a grid of " + tiles);
            }
            checks++;
        }
    }

    // ---- Settings, backup and search ----

    private void backupAndSearch() throws Exception {
        Field specsField = SettingsBackup.class.getDeclaredField("SPECS");
        specsField.setAccessible(true);
        String all = ((Map<?, ?>) specsField.get(null)).keySet().toString();
        for (String key : new String[]{BluetoothMouseSettings.READER_KEYS,
                BluetoothMouseSettings.ORDER, BluetoothMouseSettings.HIDDEN, BluetoothMouseSettings.START})
            check(all.contains(BluetoothMouseSettings.STORE + "/" + key), "Backed up, restored and reset: " + key);
        for (String retired : new String[]{BluetoothMouseSettings.RETIRED_KEYS, BluetoothMouseSettings.RETIRED_DPAD_OK})
            check(!((Map<?, ?>) specsField.get(null)).containsKey(BluetoothMouseSettings.STORE + "/" + retired), "965: no longer backed up: " + retired);
        for (String title : new String[]{"Bluetooth Input Reader page keys", "Bluetooth Input mode list",
                "Bluetooth Input start in"}) {
            boolean found = false;
            for (SettingsSearch.Entry entry : SettingsSearch.ENTRIES) found |= title.equals(entry.title());
            check(found && !AllSettingsCatalog.DESCRIPTIONS.getOrDefault(title, "").isEmpty(),
                    "Search and All settings list '" + title + "'");
        }
        for (String gone : new String[]{"Bluetooth Input D-pad and media keys", "Bluetooth Input D-pad OK with a single tap",
                "Reset Bluetooth Input key mode defaults"}) {
            boolean found = false;
            for (SettingsSearch.Entry entry : SettingsSearch.ENTRIES) found |= gone.equals(entry.title());
            check(!found && !AllSettingsCatalog.DESCRIPTIONS.containsKey(gone), "965: '" + gone + "' is gone from search");
        }
    }

    private void settings() {
        SharedPreferences.Editor clear = context.getSharedPreferences(BluetoothMouseSettings.STORE, Context.MODE_PRIVATE).edit();
        for (String key : new String[]{BluetoothMouseSettings.READER_KEYS,
                BluetoothMouseSettings.ORDER, BluetoothMouseSettings.HIDDEN, BluetoothMouseSettings.START}) clear.remove(key);
        clear.commit();
        check(!BluetoothMouseSettings.readerPageKeys(context), "Arrow page keys by default");
        check(BluetoothMouseSettings.startMode(context) == BluetoothMouseSettings.START_LAST, "Start in: last used by default");
        check(BluetoothMouseSettings.orderIsDefault(context) && BluetoothMouseSettings.allShown(context), "Default order, all shown");
        for (int mode = 1; mode < BluetoothInputMode.COUNT; mode++) check(BluetoothMouseSettings.setShown(context, mode, false), "Hide " + mode);
        check(!BluetoothMouseSettings.setShown(context, 0, false), "The last shown mode can't be hidden");
        BluetoothMouseSettings.showAll(context);
        BluetoothMouseSettings.setOrder(context, new int[]{6, 5, 4, 3, 2, 1, 0});
        check(Arrays.equals(BluetoothMouseSettings.order(context), new int[]{6, 5, 4, 3, 2, 1, 0}) && !BluetoothMouseSettings.orderIsDefault(context),
                "The order is saved");
        BluetoothMouseSettings.resetOrder(context);
        BluetoothMouseSettings.setStartMode(context, BluetoothInputMode.MEDIA);
        BluetoothMouseSettings.setInputMode(context, BluetoothInputMode.AIR_MOUSE);
        check(BluetoothMouseSettings.openingMode(context) == BluetoothInputMode.MEDIA, "Start in a chosen mode");
        BluetoothMouseSettings.setStartMode(context, BluetoothMouseSettings.START_LAST);
        check(BluetoothMouseSettings.openingMode(context) == BluetoothInputMode.AIR_MOUSE, "Start in the last used mode");
    }

    // ---- Faces and the grid ----

    private BluetoothMouseUiState connected(int mode) {
        return new BluetoothMouseUiState("Desk PC", "Connected", "", "Disconnect", true, false, false, true, false,
                new String[0], -1, false, false, 0, -1, false, 0, true, "", -1, BluetoothMouseUiState.RADIO_ON, false,
                false, BluetoothMainButtonPolicy.Kind.NONE, mode, false, false);
    }

    private BluetoothMouseUiState grid(int[] modes, int current, int keysState) {
        String[] labels = new String[modes.length];
        for (int i = 0; i < modes.length; i++) labels[i] = BluetoothInputMode.label(modes[i]);
        return new BluetoothMouseUiState("Desk PC", "Connected", "", "Disconnect", true, false, true, true, false,
                labels, -1, false, false, 0, -1, false, 0, false, "", -1, BluetoothMouseUiState.RADIO_ON, false, false,
                BluetoothMainButtonPolicy.Kind.NONE, current, true, false).withInput(modes, keysState, 0, false);
    }

    private Bitmap render(BluetoothMouseUiState state) {
        Bitmap bitmap = Bitmap.createBitmap(416, 416, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.drawColor(Color.BLACK);
        inst.runOnMainSync(() -> BluetoothMouseArtwork.draw(context, canvas, state));
        return bitmap;
    }

    private static int count(Bitmap b, int left, int top, int right, int bottom, java.util.function.IntPredicate test) {
        int n = 0;
        for (int y = top; y < bottom; y++) for (int x = left; x < right; x++) if (test.test(b.getPixel(x, y))) n++;
        return n;
    }
    private static boolean cyan(int c) { return Color.blue(c) > 150 && Color.green(c) > 130 && Color.red(c) < 140; }
    private static boolean amber(int c) { return Color.red(c) > 170 && Color.green(c) > 110 && Color.blue(c) < 110; }
    private static boolean bright(int c) { return Color.red(c) + Color.green(c) + Color.blue(c) >= 480; }

    private void artwork() throws Exception {
        String[] names = {"dpad", "media", "volume", "reader"};
        for (int mode = BluetoothInputMode.DPAD; mode <= BluetoothInputMode.READER; mode++) {
            Bitmap ok = render(connected(mode).withInput(null, BluetoothMouseUiState.KEYS_OK, 0, false));
            check(count(ok, 70, 95, 346, 360, Input964Fixture::cyan) > 60, "Key mode " + mode + ": cyan arrows show its swipes");
            check(count(ok, 168, 191, 248, 271, Input964Fixture::bright) > 25, "...around its icon in the center");
            check(count(ok, 100, 378, 316, 398, Input964Fixture::bright) > 40, "...with one line at the bottom");
            check(count(ok, 70, 296, 346, 336, Input964Fixture::amber) == 0, "...and no warning when keys work");
            check(count(ok, 157, 277, 164, 284, c -> Color.red(c) + Color.green(c) + Color.blue(c) > 210) == 0,
                    "...on a face without the trackpad's dots");
            save(ok, "input-964-" + names[mode - 2]);
            String idle = BluetoothMouseArtwork.keysFaceHint(connected(mode).withInput(null, BluetoothMouseUiState.KEYS_OK, 0, false));
            String held = BluetoothMouseArtwork.keysFaceHint(connected(mode).withInput(null, BluetoothMouseUiState.KEYS_OK,
                    BluetoothKeyGestures.ARMED_HOLD, false));
            check(idle.equals(BluetoothGestureArtwork.HINT) && SafeBitmapText.get(context).width(idle, 13f, true) <= 300f,
                    "The one line fits: " + idle);
            check((mode == BluetoothInputMode.VOLUME ? idle.equals(held) : held.startsWith("Hold again"))
                    && SafeBitmapText.get(context).width(held, 13f, true) <= 300f, "Armed hint fits its action: " + held);
        }
        BluetoothMouseUiState repair = connected(BluetoothInputMode.DPAD).withInput(null, BluetoothMouseUiState.KEYS_REPAIR, 0, false);
        Bitmap b = render(repair);
        check(count(b, 70, 224, 346, 244, Input964Fixture::amber) > 30, "965: a device paired before keys: one amber line");
        for (String line : new String[]{BluetoothMouseArtwork.REPAIR_HINT, BluetoothMouseArtwork.REPAIR_REASON})
            check(SafeBitmapText.get(context).width(line, 13f, true) <= 300f, "Explanation fits: " + line);
        save(b, "input-964-keys-repair");
        Bitmap armed = render(connected(BluetoothInputMode.DPAD).withInput(null, BluetoothMouseUiState.KEYS_OK,
                BluetoothKeyGestures.ARMED_HOLD, false));
        check(count(armed, 90, 378, 326, 398, Input964Fixture::cyan) > 15, "The hold reminder replaces the bottom line in cyan");
        check("Hold again to go back".equals(BluetoothMouseArtwork.keysFaceHint(connected(BluetoothInputMode.DPAD)
                .withInput(null, BluetoothMouseUiState.KEYS_OK, BluetoothKeyGestures.ARMED_HOLD, false))), "...saying what the second hold does");
        save(armed, "input-964-armed");
        Bitmap all = render(grid(new int[]{0, 1, 2, 3, 4, 5}, BluetoothInputMode.MEDIA, BluetoothMouseUiState.KEYS_OK));
        for (int i = 0; i < 6; i++) {
            float[] t = BluetoothMouseLayout.modeTile(i, 6);
            check(count(all, (int) t[0] + 41, (int) t[1] + 14, (int) t[2] - 4, (int) t[1] + 34, Input964Fixture::bright) > 20,
                    "Grid tile " + i + " shows its name");
        }
        float[] media = BluetoothMouseLayout.modeTile(3, 6);
        check(count(all, (int) media[0] + 8, (int) media[1] + 14, (int) media[0] + 36, (int) media[3] - 14, Input964Fixture::cyan) > 10,
                "The selected mode's icon is cyan");
        save(all, "input-964-grid");
        Bitmap needs = render(grid(new int[]{2, 0, 1, 3, 5}, BluetoothInputMode.TRACKPAD, BluetoothMouseUiState.KEYS_REPAIR));
        float[] lone = BluetoothMouseLayout.modeTile(4, 5), first = BluetoothMouseLayout.modeTile(0, 5);
        check(count(needs, (int) first[0] + 41, (int) first[1] + 36, (int) first[2] - 4, (int) first[3] - 4, Input964Fixture::amber) > 8,
                "A key mode's tile says Re-pair once while keys can't be sent");
        check(count(needs, (int) lone[0] + 41, (int) lone[1] + 14, (int) lone[2] - 4, (int) lone[1] + 34, Input964Fixture::bright) > 20,
                "Five shown modes: the lone last tile is drawn centred");
        save(needs, "input-964-grid5");
    }

    private void panels() throws Exception {
        boolean[] seen = new boolean[8];
        inst.runOnMainSync(() -> {
            Context visual = PodUi.podBitmapContext(PodWindowHost.podVisualContext(context));
            BluetoothMouseSettingsPanel reader = new BluetoothMouseSettingsPanel(visual, BluetoothMouseSettingsPanel.READER,
                    2f, true, true, TrackpadPointerPacing.OFF, 1.5f, false, null);
            seen[2] = reader.findViewWithTag("bluetooth-reader-pagekeys") != null && reader.findViewWithTag("bluetooth-mouse-speed") == null
                    && reader.findViewWithTag("bluetooth-keys") == null && reader.findViewWithTag("bluetooth-dpad-single") == null;
            BluetoothMouseSettingsPanel app = new BluetoothMouseSettingsPanel(context, 2f, true, true, TrackpadPointerPacing.OFF, null);
            View rows = app.findViewWithTag("bluetooth-mode-rows");
            seen[4] = app.findViewWithTag("bluetooth-start-in") != null
                    && app.findViewWithTag("bluetooth-start-in-label") instanceof android.widget.TextView label
                    && "Start in".equals(String.valueOf(label.getText()).replace('\u00a0', ' '));  // reading text keeps its last two words together
            View dpadRow = app.findViewWithTag("bluetooth-mode-2");
            seen[4] &= dpadRow != null && !hasText(dpadRow, "Needs keys");
            seen[5] = rows instanceof ViewGroup group && group.getChildCount() == BluetoothInputMode.COUNT;
            seen[6] = app.findViewWithTag("bluetooth-mode-eye-0") != null && app.findViewWithTag("bluetooth-mode-up-5") != null;
            seen[7] = app.findViewWithTag("bluetooth-keys") == null && app.findViewWithTag("bluetooth-dpad-single") == null
                    && app.findViewWithTag("bluetooth-keys-reset") == null && app.findViewWithTag("bluetooth-reader-pagekeys") != null;
        });
        check(seen[2], "The Pod's Reader settings: its page keys option only");
        check(seen[4] && seen[5] && seen[6], "The app's settings: Start in and the mode list (eye, arrows)");
        check(seen[7], "965: no keys switch, single-tap OK or key-mode reset; Reader's page keys stay");
    }
    private void appPage() throws Exception {
        Activity page = inst.startActivitySync(new Intent(context, BluetoothMouseSettingsActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            inst.waitForIdleSync();
            View[] found = new View[1];
            for (int i = 0; i < 20 && found[0] == null; i++) {
                inst.runOnMainSync(() -> {
                    for (View window : android.view.inspector.WindowInspector.getGlobalWindowViews()) {
                        View rows = window.findViewWithTag("bluetooth-mode-rows");
                        if (rows != null && rows.isAttachedToWindow()) found[0] = rows;
                    }
                });
                if (found[0] == null) android.os.SystemClock.sleep(150L);
            }
            check(found[0] != null, "The app's Bluetooth Input settings show the mode list");
            View keys = findTag("bluetooth-reader-pagekeys");
            check(keys != null, "...and Reader's page keys");
            inst.runOnMainSync(() -> keys.requestRectangleOnScreen(new android.graphics.Rect(0, 0, keys.getWidth(), keys.getHeight()), true));
            capture("input-964-settings");
            inst.runOnMainSync(() -> found[0].requestRectangleOnScreen(
                    new android.graphics.Rect(0, 0, found[0].getWidth(), Math.min(found[0].getHeight(), 400)), true));
            capture("input-964-modelist");
        } finally {
            inst.runOnMainSync(page::finish);
            inst.waitForIdleSync();
        }
    }

    private static boolean hasText(View view, String part) {
        if (view instanceof android.widget.TextView text
                && String.valueOf(text.getText()).replace(' ', ' ').contains(part)) return true;
        if (view instanceof ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++) if (hasText(group.getChildAt(i), part)) return true;
        return false;
    }

    private View findTag(String tag) {
        View[] out = new View[1];
        inst.runOnMainSync(() -> {
            for (View window : android.view.inspector.WindowInspector.getGlobalWindowViews()) {
                View v = window.findViewWithTag(tag);
                if (v != null && v.isAttachedToWindow()) out[0] = v;
            }
        });
        return out[0];
    }

    private void save(Bitmap bitmap, String name) throws java.io.IOException {
        int width = context.getResources().getDisplayMetrics().widthPixels;
        try (java.io.FileOutputStream out = new java.io.FileOutputStream(
                new java.io.File(context.getExternalFilesDir(null), name + "-" + width + ".png"))) {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
    }

    private void capture(String name) throws java.io.IOException {
        inst.waitForIdleSync();
        android.os.SystemClock.sleep(360L);
        Bitmap image = inst.getUiAutomation().takeScreenshot();
        if (image == null) return;
        try { save(image, name); } finally { image.recycle(); }
    }
}
