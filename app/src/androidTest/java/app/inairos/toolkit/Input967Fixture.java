package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;

/**
 * On the Bluetooth Input screen the mode dropdown takes Guide's place in the top row (between the Pod's
 * Back chevron and Settings) and Guide moves above it; the mode list has no Back chevron of its own (the Pod's top-left
 * chevron already goes back), so its tiles move up under the title.
 */
final class Input967Fixture {
    private final Instrumentation inst;
    private final Context context;
    private int checks;

    private Input967Fixture(Instrumentation inst) {
        this.inst = inst;
        this.context = inst.getTargetContext();
    }

    static int run(Instrumentation inst) throws Exception {
        Input967Fixture fixture = new Input967Fixture(inst);
        fixture.layout();
        fixture.artwork();
        fixture.guideAndTapFeedback();
        return fixture.checks;
    }

    private void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
        checks++;
    }

    // ---- Targets ----

    private void layout() {
        float[] mode = BluetoothMouseLayout.modeRect();
        float cx = (mode[0] + mode[2]) / 2f, cy = (mode[1] + mode[3]) / 2f;
        check(cx == BluetoothMouseLayout.CENTER && cy > BluetoothMouseLayout.CONNECTED_SETTINGS_Y && BluetoothMouseLayout.MODE_Y == cy
                        && mode[1] > BluetoothMouseLayout.CONNECTED_GUIDE_Y + 20f,
                "The lowered mode dropdown leaves space below Guide and stays aligned with its hit area: " + cx + "," + cy);
        check(BluetoothMouseLayout.actionAt(true, false, 0, cx, cy) == BluetoothMouseLayout.MODE, "...and is its target there");
        check(mode[3] - mode[1] >= 40f && mode[2] - mode[0] >= 120f, "The mode target stays at least 40 px tall and 120 wide");
        // Clear of the Pod's Back chevron (96,54 radius 30) and Settings (312,54 radius 20): no point of the target inside.
        float backX = RemoteControlsLayout.MENU_X, backY = RemoteControlsLayout.MENU_Y;
        float nearBack = (float) Math.hypot(Math.max(mode[0] - backX, 0f), Math.max(Math.max(mode[1] - backY, backY - mode[3]), 0f));
        float nearGear = (float) Math.hypot(Math.max(BluetoothMouseLayout.CONNECTED_SETTINGS_X - mode[2], 0f),
                Math.max(Math.max(mode[1] - BluetoothMouseLayout.CONNECTED_SETTINGS_Y, BluetoothMouseLayout.CONNECTED_SETTINGS_Y - mode[3]), 0f));
        check(nearBack > RemoteControlsLayout.MENU_RADIUS && nearGear > BluetoothMouseLayout.CONNECTED_TOOL_RADIUS,
                "The dropdown's target is clear of Back and Settings: " + nearBack + " / " + nearGear);
        check(BluetoothMouseLayout.actionAt(true, false, 0, backX, backY) == BluetoothMouseLayout.SELECTOR
                        && BluetoothMouseLayout.actionAt(true, false, 0, BluetoothMouseLayout.CONNECTED_SETTINGS_X,
                        BluetoothMouseLayout.CONNECTED_SETTINGS_Y) == BluetoothMouseLayout.SETTINGS,
                "Back and Settings keep their targets");
        check(BluetoothMouseLayout.CONNECTED_GUIDE_Y < mode[1]
                        && BluetoothMouseLayout.actionAt(true, false, 0, BluetoothMouseLayout.CONNECTED_GUIDE_X,
                        BluetoothMouseLayout.CONNECTED_GUIDE_Y) == BluetoothMouseLayout.GUIDE,
                "967: Guide sits above the dropdown and is its target there");
        check(BluetoothMouseLayout.actionAt(true, false, 0, 208f, mode[1] - .5f) == 0
                        && BluetoothMouseLayout.actionAt(true, false, 0, 208f, mode[1]) == BluetoothMouseLayout.MODE,
                "The gap between Guide and the dropdown activates neither");
        boolean band = true;
        for (float y = mode[3]; y < 118f; y += 4f) for (float x = 140f; x <= 276f; x += 8f)
            band &= BluetoothMouseLayout.padHit(x, y) && BluetoothMouseLayout.actionAt(true, false, 0, x, y) == 0;
        check(band, "The touch surface starts immediately below the dropdown");
        // The mode list: no Back of its own; the Pod's top-left chevron is Back there.
        int grid = BluetoothMouseLayout.modeGridRows(BluetoothInputMode.COUNT);
        check(BluetoothMouseLayout.actionAt(false, true, grid, 86f, 108f) != BluetoothMouseLayout.PICKER_BACK,
                "967: the mode list has no Back chevron of its own (86,108 was Back)");
        check(BluetoothMouseLayout.actionAt(false, true, grid, backX, backY) == BluetoothMouseLayout.PICKER_BACK
                        && PrivilegeBridge.podBluetoothActionAccepted(BluetoothMouseLayout.PICKER_BACK, true, grid),
                "The Pod's top-left chevron is Back in the mode list, and the app accepts it");
        float[] first = BluetoothMouseLayout.modeTile(0, BluetoothInputMode.COUNT);
        float[] last = BluetoothMouseLayout.modeTile(BluetoothInputMode.COUNT - 1, BluetoothInputMode.COUNT);
        // Seven modes take four rows, which start higher (y 104) to stay inside the round screen.
        check(first[1] == (BluetoothInputMode.COUNT > 6 ? 104f : RemoteControlsLayout.BLUETOOTH_TOP), "967: where the tiles start");
        boolean inside = true;
        for (int i = 0; i < BluetoothInputMode.COUNT; i++) {
            float[] t = BluetoothMouseLayout.modeTile(i, BluetoothInputMode.COUNT);
            inside &= BluetoothMouseLayout.insideSafeCircle(t[0], t[1]) && BluetoothMouseLayout.insideSafeCircle(t[2], t[3])
                    && BluetoothMouseLayout.insideSafeCircle(t[0], t[3]) && BluetoothMouseLayout.insideSafeCircle(t[2], t[1]);
        }
        check(inside && last[3] < 323f, "Every tile stays inside the round screen and above the footer");
        check(first[1] - WidgetPages.TITLE_BASELINE >= (BluetoothInputMode.COUNT > 6 ? 24f : 30f), "...and clear of the title");
    }

    // ---- Artwork ----

    private BluetoothMouseUiState connected(int mode) {
        return new BluetoothMouseUiState("Desk PC", "Connected", "", "Disconnect", true, false, false, true, false,
                new String[0], -1, false, false, 0, -1, false, 0, true, "", -1, BluetoothMouseUiState.RADIO_ON, false,
                false, BluetoothMainButtonPolicy.Kind.NONE, mode, false, false);
    }

    private BluetoothMouseUiState modeList() {
        return new BluetoothMouseUiState("Desk PC", "Connected", "", "Disconnect", true, false, true,
                true, false, BluetoothInputMode.labels(), 1, false, false, 0, -1, false, 0, false, "", -1,
                BluetoothMouseUiState.RADIO_ON, false, false, BluetoothMainButtonPolicy.Kind.NONE,
                BluetoothInputMode.AIR_MOUSE, true, false);
    }

    private Bitmap render(BluetoothMouseUiState state) {
        Bitmap bitmap = Bitmap.createBitmap(416, 416, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.drawColor(Color.BLACK);
        inst.runOnMainSync(() -> BluetoothMouseArtwork.draw(context, canvas, state));
        return bitmap;
    }

    /** Guide's cyan (PodUi.CYAN 101,230,255), not the dropdown's grey-blue chevron or edge. */
    private static boolean isCyan(int c) { return Color.blue(c) > 220 && Color.green(c) > 190 && Color.red(c) < 150; }
    private static boolean isBright(int c, int min) { return Color.red(c) + Color.green(c) + Color.blue(c) >= min * 3; }

    private static int bright(Bitmap b, int left, int top, int right, int bottom, int min) {
        int count = 0;
        for (int y = top; y < bottom; y++) for (int x = left; x < right; x++) if (isBright(b.getPixel(x, y), min)) count++;
        return count;
    }

    private void artwork() throws Exception {
        int[] modes = {BluetoothInputMode.TRACKPAD, BluetoothInputMode.AIR_MOUSE, BluetoothInputMode.DPAD};
        String[] names = {"input-967-trackpad", "input-967-air", "input-967-dpad"};
        for (int m = 0; m < modes.length; m++) {
            Bitmap b = render(connected(modes[m]));
            String label = BluetoothInputMode.label(modes[m]);
            save(b, names[m]);
            // Guide's cyan ink: top and bottom rows in the middle columns, above the dropdown.
            int guideTop = -1, guideBottom = -1, guideCount = 0, outside = 0;
            for (int y = 0; y < 80; y++) for (int x = 150; x < 266; x++) {
                int c = b.getPixel(x, y);
                if (!isCyan(c)) continue;
                guideCount++;
                if (guideTop < 0) guideTop = y;
                guideBottom = y;
                if (Math.hypot(x + .5 - 208, y + .5 - 208) > BluetoothMouseLayout.SAFE_RADIUS) outside++;
            }
            check(guideCount > 40, label + ": Guide is drawn above the dropdown (" + guideCount + " cyan pixels)");
            check(outside == 0, label + ": Guide stays inside the round screen");
            // The dropdown's ink (its white name and lighter edge): from where it starts, below Guide.
            int pillTop = -1;
            for (int y = 30; y < 90 && pillTop < 0; y++) {
                int row = 0;
                for (int x = 140; x < 276; x++) if (isBright(b.getPixel(x, y), 60) && !isCyan(b.getPixel(x, y))) row++;
                if (row > 20) pillTop = y;
            }
            float expectedTop = BluetoothMouseLayout.MODE_Y - BluetoothMouseArtwork.MODE_PILL_HEIGHT / 2f;
            check(Math.abs(pillTop - expectedTop) <= 3, label + ": the dropdown edge follows its target (" + pillTop + ")");
            check(guideBottom < pillTop - 12, label + ": Guide has space above the dropdown (" + guideBottom + " / " + pillTop + ")");
            check(bright(b, 150, 40, 266, 70, 180) > 40, label + ": the mode's name is drawn in the top row");
        }
        Bitmap list = render(modeList());
        save(list, "input-967-modes");
        int tilesTop = (int) BluetoothMouseLayout.modeTile(0, BluetoothInputMode.COUNT)[1];
        check(bright(list, 66, 88, 106, Math.min(117, tilesTop - 1), 90) == 0, "967: no Back chevron under the title in the mode list");
        check(bright(list, 70, 124, 204, 170, 170) > 30 && bright(list, 218, 124, 352, 170, 170) > 30,
                "The mode list's first row (Trackpad, Air mouse) starts under the title");
    }

    private void guideAndTapFeedback() {
        String label = "Fast forward or rewind:";
        android.text.Spanned guide = (android.text.Spanned) BluetoothMouseSettingsActivity.guideText();
        int start = guide.toString().indexOf(label);
        check(start >= 0, "Media guide has a seek gesture");
        boolean white = false;
        for (android.text.style.ForegroundColorSpan span : guide.getSpans(start, start + label.length(), android.text.style.ForegroundColorSpan.class)) {
            white |= guide.getSpanStart(span) == start && guide.getSpanEnd(span) == start + label.length() && span.getForegroundColor() == PodUi.TEXT;
        }
        check(white, "The entire seek gesture label uses the normal white guide heading");

        int[] taps = {0};
        boolean[] accepted = {true};
        BluetoothMouseMotion pad = new BluetoothMouseMotion((buttons, dx, dy, wheel) -> accepted[0], null, () -> taps[0]++);
        BluetoothAirMouse air = new BluetoothAirMouse((buttons, dx, dy, wheel) -> accepted[0], null, () -> taps[0]++);
        int[] up = {};
        float[] none = {};
        pad.beginEpoch(1);
        pad.frame(1, 0, 100, true, up, none, none);
        int seq = 0;
        for (int fingers : new int[]{1, 2, 1}) {
            int[] ids = fingers == 1 ? new int[]{1} : new int[]{1, 2};
            float[] coords = fingers == 1 ? new float[]{200} : new float[]{190, 220};
            long now = 1000L + seq * 1000L;
            accepted[0] = seq < 4;
            pad.frame(1, ++seq, now, true, ids, coords, coords);
            air.frame(now, ids, coords, coords);
            pad.frame(1, ++seq, now + 50, true, up, none, none);
            air.frame(now + 50, up, none, none);
            check(taps[0] == Math.min(seq, 4), "Both surfaces give one pulse per accepted tap, including secondary click");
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
