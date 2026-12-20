package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Bluetooth Input with a Trackpad / Air mouse mode list, the Air mouse engine, its
 * settings, the new deck icon, "Runs the Single-window actions" under Run now, and Edit source centred between the
 * Shizuku links.
 */
final class Input962Fixture {
    private static final String CHROME = "com.android.chrome";
    private static final int S = PerAppAutomationSettings.SINGLE, M = PerAppAutomationSettings.MULTI;
    private final Instrumentation inst;
    private final Context context;
    private int checks;

    private Input962Fixture(Instrumentation inst) {
        this.inst = inst;
        this.context = inst.getTargetContext();
    }

    static int run(Instrumentation inst) throws Exception {
        Input962Fixture fixture = new Input962Fixture(inst);
        fixture.pure();
        fixture.engine();
        fixture.layout();
        fixture.backupAndSearch();
        SharedPreferences prefs = fixture.context.getSharedPreferences(BluetoothMouseSettings.STORE, Context.MODE_PRIVATE);
        Map<String, ?> before = prefs.getAll();
        try {
            BluetoothMouseSettings.setInputMode(fixture.context, BluetoothInputMode.TRACKPAD);
            BluetoothMouseSettings.resetAir(fixture.context);
            fixture.artwork();
            fixture.icon();
            fixture.podPopup();
            fixture.appSettings();
        } finally {
            SharedPreferences.Editor edit = prefs.edit();
            for (String key : new String[]{BluetoothMouseSettings.MODE, BluetoothMouseSettings.AIR_SPEED,
                    BluetoothMouseSettings.AIR_TOUCH}) {
                Object value = before.get(key);
                if (value == null) edit.remove(key);
                else if (value instanceof Integer i) edit.putInt(key, i);
                else if (value instanceof Float f) edit.putFloat(key, f);
                else if (value instanceof Boolean b) edit.putBoolean(key, b);
            }
            edit.commit();
        }
        fixture.runNote();
        fixture.linksRow();
        fixture.editSource();
        return fixture.checks;
    }

    private void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        checks++;
    }

    // ---- Pure ----

    private void pure() {
        // Four key modes follow (Input964Fixture checks them).
        check(BluetoothInputMode.COUNT >= 2 && "Trackpad".equals(BluetoothInputMode.label(0))
                        && "Air mouse".equals(BluetoothInputMode.label(1)),
                "Modes in order: Trackpad, then Air mouse");
        check(BluetoothInputMode.normalize(-1) == BluetoothInputMode.TRACKPAD
                        && BluetoothInputMode.normalize(9) == BluetoothInputMode.TRACKPAD,
                "Anything unknown is Trackpad (the default)");
        check("Air mouse gestures".equals(BluetoothInputMode.guideTitle(1))
                        && "Trackpad settings".equals(BluetoothInputMode.settingsTitle(0)),
                "The Pod's guide and settings are titled by mode");
        check("Use air mouse".equals(BluetoothInputMode.useLabel(1)) && "Use trackpad".equals(BluetoothInputMode.useLabel(0)),
                "The device page's button names the mode");
        check("Bluetooth Input".equals(AppPreferences.WidgetPage.BLUETOOTH_MOUSE.label)
                        && "Bluetooth Input".equals(BluetoothMouseArtwork.TITLE),
                "Bluetooth Mouse is now Bluetooth Input");
        check(BluetoothMouseHelp.AIR_GESTURES.contains("Click: Tap once")
                        && BluetoothMouseHelp.AIR_GESTURES.contains("Right-click: Tap two fingers")
                        && BluetoothMouseHelp.AIR_GESTURES.contains("Scroll: Slide two fingers"),
                "Air mouse's guide lists its gestures");
        // Turn rates: the same turn reads the same held upright (up = device +Y) or flat (up = device +Z).
        float[] uprightLeft = BluetoothAirMouse.turnRates(0f, 1f, 0f, 0f, 9.81f, 0f);
        float[] flatLeft = BluetoothAirMouse.turnRates(0f, 0f, 1f, 0f, 0f, 9.81f);
        check(near(uprightLeft[0], -1f) && near(uprightLeft[1], 0f) && near(flatLeft[0], -1f) && near(flatLeft[1], 0f),
                "Turning left moves the cursor left, held upright or flat");
        float[] uprightUp = BluetoothAirMouse.turnRates(1f, 0f, 0f, 0f, 9.81f, 0f);
        float[] flatUp = BluetoothAirMouse.turnRates(1f, 0f, 0f, 0f, 0f, 9.81f);
        check(near(uprightUp[1], 1f) && near(flatUp[1], 1f) && near(uprightUp[0], 0f),
                "Tilting the top up points up, held upright or flat");
        float[] tilted = BluetoothAirMouse.turnRates(0f, .7071f, .7071f, 0f, 6.94f, 6.94f);
        check(near(tilted[0], -1f), "Halfway between upright and flat, a turn still reads as a turn");
        check(BluetoothAirMouse.counts(.02f, .01f, 1f) == 0f, "Hand tremor below the dead zone doesn't move");
        float slow = BluetoothAirMouse.counts(.5f, 1f, 1f), fast = BluetoothAirMouse.counts(1.5f, 1f, 1f);
        check(slow > 0f && fast > 3f * slow, "Faster turns go further than in proportion (gentle acceleration)");
        check(BluetoothAirMouse.counts(-.5f, 1f, 1f) == -slow, "Direction keeps its sign");
        check(near(BluetoothAirMouse.counts(.5f, 1f, 2f), 2f * slow), "Speed scales the movement");
        check(BluetoothAirMouse.isTap(120, false, false) && !BluetoothAirMouse.isTap(400, false, false)
                        && !BluetoothAirMouse.isTap(120, true, false) && !BluetoothAirMouse.isTap(120, false, true),
                "A tap is quick, still and not a scroll");
        check(!BluetoothAirMouse.pointing(true, 0, 0, 1000, 0) && BluetoothAirMouse.pointing(false, 0, 0, 1000, 0),
                "Move only while touching: no finger, no pointing (off: always)");
        check(!BluetoothAirMouse.pointing(true, 1, 100, 1000, 0) && BluetoothAirMouse.pointing(true, 1, 200, 1000, 0),
                "A resting finger points after 150 ms (a tap doesn't move the cursor)");
        check(!BluetoothAirMouse.pointing(false, 0, 0, 1000, 1100) && !BluetoothAirMouse.pointing(false, 2, 500, 1000, 0),
                "Frozen just after a tap; two fingers scroll instead");
        // Run now's note.
        PerAppAutomationSettings.Rule both = PerAppAutomationSettings.DEFAULT
                .withLayout(S, AppPreferences.WindowLayout.LANDSCAPE).withLayout(M, AppPreferences.WindowLayout.PORTRAIT);
        PerAppAutomationSettings.Rule single = PerAppAutomationSettings.DEFAULT.withLayout(S, AppPreferences.WindowLayout.LANDSCAPE);
        check("Runs the Single-window actions".equals(PerAppAutomationsActivity.runsNote(S, both))
                        && "Runs the Multi-window actions".equals(PerAppAutomationsActivity.runsNote(M, both)),
                "Both tabs set: Run now says which ones it runs");
        check(PerAppAutomationsActivity.runsNote(S, single) == null && PerAppAutomationsActivity.runsNote(0, both) == null,
                "One tab only, or the mode unknown: no note");
        PerAppAutomationSettings.Rule position = single.withPosition(WindowPositionRules.CENTER);
        check("Runs the Single-window actions".equals(PerAppAutomationsActivity.runsNote(S, position)),
                "Window position counts as Multi-window's own action");
        ConnectAutomation.Modes trigger = new ConnectAutomation.Modes(
                ConnectAutomation.DEFAULT.withOpen(ConnectAutomation.WINDOW_CONTROLS),
                ConnectAutomation.DEFAULT.withOpen(ConnectAutomation.APP_DRAWER));
        check("Runs the Multi-window actions".equals(PerAppAutomationsActivity.runsNote(M, trigger)),
                "A display automation set differently on both tabs");
    }

    private static boolean near(float a, float b) { return Math.abs(a - b) < .01f; }

    // ---- The Air mouse engine (touch side) ----

    private void engine() {
        List<int[]> reports = new ArrayList<>();
        BluetoothAirMouse air = new BluetoothAirMouse((buttons, dx, dy, wheel) -> {
            reports.add(new int[]{buttons, dx, dy, wheel});
            return true;
        });
        long t = 10_000L;
        air.frame(t, new int[]{1}, new float[]{208f}, new float[]{220f});
        air.frame(t + 90, new int[0], new float[0], new float[0]);
        check(reports.size() == 2 && reports.get(0)[0] == 1 && reports.get(1)[0] == 0,
                "A quick tap clicks (press, release)");
        reports.clear();
        t += 2000;
        air.frame(t, new int[]{1, 2}, new float[]{190f, 230f}, new float[]{220f, 220f});
        air.frame(t + 100, new int[0], new float[0], new float[0]);
        check(reports.size() == 2 && reports.get(0)[0] == 2, "A two-finger tap right-clicks");
        reports.clear();
        t += 2000;
        air.frame(t, new int[]{1}, new float[]{208f}, new float[]{220f});
        air.frame(t + 50, new int[]{1}, new float[]{240f}, new float[]{220f});
        air.frame(t + 100, new int[0], new float[0], new float[0]);
        check(reports.isEmpty(), "A touch that slides isn't a click");
        t += 2000;
        air.frame(t, new int[]{1, 2}, new float[]{190f, 230f}, new float[]{200f, 200f});
        air.frame(t + 40, new int[]{1, 2}, new float[]{190f, 230f}, new float[]{230f, 230f});
        air.frame(t + 80, new int[]{1, 2}, new float[]{190f, 230f}, new float[]{260f, 260f});
        air.frame(t + 400, new int[0], new float[0], new float[0]);
        int wheel = 0, clicks = 0;
        for (int[] report : reports) { wheel += report[3]; if (report[0] != 0) clicks++; }
        check(wheel <= -3 && wheel >= -5 && clicks == 0,
                "Sliding two fingers down scrolls down (negative wheel), no click: " + wheel);
        reports.clear();
        air.frame(t + 3000, new int[]{1}, new float[]{208f}, new float[]{220f});
        air.cancel();
        air.frame(t + 3050, new int[0], new float[0], new float[0]);
        check(reports.isEmpty(), "A cancelled touch doesn't click");
    }

    // ---- Layout ----

    private void layout() {
        float[] mode = BluetoothMouseLayout.modeRect();
        float cx = (mode[0] + mode[2]) / 2f, cy = (mode[1] + mode[3]) / 2f;
        check(BluetoothMouseLayout.actionAt(true, false, 0, cx, cy) == BluetoothMouseLayout.MODE,
                "The mode name is a tap target on the trackpad screen");
        check(!BluetoothMouseLayout.padHit(cx, cy) && BluetoothMouseLayout.padHit(208f, 226f),
                "...outside the touch surface, which still covers the middle");
        check(BluetoothMouseLayout.actionAt(true, false, 0, BluetoothMouseLayout.CONNECTED_GUIDE_X,
                        BluetoothMouseLayout.CONNECTED_GUIDE_Y) == BluetoothMouseLayout.GUIDE
                        && BluetoothMouseLayout.actionAt(true, false, 0, BluetoothMouseLayout.CONNECTED_SETTINGS_X,
                        BluetoothMouseLayout.CONNECTED_SETTINGS_Y) == BluetoothMouseLayout.SETTINGS,
                "Guide and Settings keep their targets");
        check(mode[3] - mode[1] >= 40f && mode[2] - mode[0] >= 120f, "The mode target is at least 40 px tall");
        // The device page's row: 14 px each side of the wide button, measured to Guide's word.
        float guide = SafeBitmapText.get(context).width("Guide", 12f, true);
        float[] wide = BluetoothMouseLayout.rect(false, BluetoothMouseLayout.RESUME_PAD);
        float leftGap = wide[0] - (BluetoothMouseLayout.RADIO_CX + BluetoothMouseLayout.RADIO_RADIUS);
        float rightGap = BluetoothMouseLayout.GUIDE_CX - guide / 2f - wide[2];
        check(Math.abs(leftGap - 14f) <= 1f && Math.abs(rightGap - 14f) <= 1.5f,
                "Equal gaps either side of the wide button: " + leftGap + " / " + rightGap);
        float pairGap = BluetoothMouseLayout.GUIDE_PAIR_CX - guide / 2f
                - (BluetoothMouseLayout.RADIO_PAIR_CX + BluetoothMouseLayout.RADIO_RADIUS);
        float pairCentre = (BluetoothMouseLayout.RADIO_PAIR_CX - BluetoothMouseLayout.RADIO_RADIUS
                + BluetoothMouseLayout.GUIDE_PAIR_CX + guide / 2f) / 2f;
        check(Math.abs(pairGap - 14f) <= 1.5f && Math.abs(pairCentre - 208f) <= 1.5f,
                "Bluetooth and Guide alone: a 14 px gap, centred: " + pairGap + " / " + pairCentre);
        float[] guideTarget = BluetoothMouseLayout.rect(false, BluetoothMouseLayout.GUIDE);
        check(guideTarget[0] >= wide[2] && guideTarget[0] < BluetoothMouseLayout.GUIDE_CX - guide / 2f
                        && guideTarget[2] > BluetoothMouseLayout.GUIDE_CX + guide / 2f,
                "Guide's target covers the word and stays off the wide button");
        check(BluetoothMouseLayout.actionAt(false, true, 2, 208f, BluetoothMouseLayout.ROW_TOP + 10f)
                        == BluetoothMouseLayout.ROW_BASE
                        && BluetoothMouseLayout.actionAt(false, true, 2, 208f,
                        BluetoothMouseLayout.ROW_TOP + BluetoothMouseLayout.ROW_PITCH + 10f) == BluetoothMouseLayout.ROW_BASE + 1,
                "The mode list's two rows are the device list's row targets");
    }

    // ---- Backup, reset and search ----

    private void backupAndSearch() throws Exception {
        Field specsField = SettingsBackup.class.getDeclaredField("SPECS");
        specsField.setAccessible(true);
        String all = ((Map<?, ?>) specsField.get(null)).keySet().toString();
        for (String key : new String[]{BluetoothMouseSettings.MODE, BluetoothMouseSettings.AIR_SPEED,
                BluetoothMouseSettings.AIR_TOUCH})
            check(all.contains(BluetoothMouseSettings.STORE + "/" + key), "Backed up, restored and reset: " + key);
        for (String title : new String[]{"Bluetooth Input", "Air mouse speed", "Air mouse: Move only while touching",
                "Reset Air mouse defaults", "Reset Bluetooth Input trackpad defaults", "Bluetooth Input hold to drag"}) {
            boolean found = false;
            for (SettingsSearch.Entry entry : SettingsSearch.ENTRIES) found |= title.equals(entry.title());
            check(found && !AllSettingsCatalog.DESCRIPTIONS.getOrDefault(title, "").isEmpty(),
                    "Search and All settings list '" + title + "'");
        }
        boolean stale = false;
        for (SettingsSearch.Entry entry : SettingsSearch.ENTRIES)
            stale |= entry.title().contains("Bluetooth Mouse") || entry.toString().contains("Bluetooth Mouse");
        check(!stale, "No search entry says Bluetooth Mouse");
    }

    // ---- The Pod page ----

    private BluetoothMouseUiState connected(int mode, boolean touchOnly) {
        return new BluetoothMouseUiState("Desk PC", "Connected", "", "Disconnect", true, false, false, true, false,
                new String[0], -1, false, false, 0, -1, false, 0, true, "", -1, BluetoothMouseUiState.RADIO_ON, false,
                false, BluetoothMainButtonPolicy.Kind.NONE, mode, false, touchOnly);
    }

    private Bitmap render(BluetoothMouseUiState state) {
        Bitmap bitmap = Bitmap.createBitmap(416, 416, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.drawColor(Color.BLACK);
        inst.runOnMainSync(() -> BluetoothMouseArtwork.draw(context, canvas, state));
        return bitmap;
    }

    private static int bright(Bitmap b, int left, int top, int right, int bottom, int min) {
        int count = 0;
        for (int y = top; y < bottom; y++) for (int x = left; x < right; x++) {
            int c = b.getPixel(x, y);
            if (Color.red(c) + Color.green(c) + Color.blue(c) >= min * 3) count++;
        }
        return count;
    }

    private static int cyan(Bitmap b, int left, int top, int right, int bottom) {
        int count = 0;
        for (int y = top; y < bottom; y++) for (int x = left; x < right; x++) {
            int c = b.getPixel(x, y);
            if (Color.blue(c) > 150 && Color.green(c) > 130 && Color.red(c) < 140) count++;
        }
        return count;
    }

    private void artwork() throws Exception {
        boolean touch = BluetoothMouseSettings.DEFAULT_AIR_TOUCH;
        check(!touch, "Air mouse moves as soon as its screen is open (Move only while touching is off by default)");
        Bitmap pad = render(connected(BluetoothInputMode.TRACKPAD, touch));
        Bitmap air = render(connected(BluetoothInputMode.AIR_MOUSE, touch));
        float[] mode = BluetoothMouseLayout.modeRect();
        check(bright(pad, (int) mode[0], (int) mode[1], (int) mode[2], (int) mode[3], 180) > 40
                        && bright(air, (int) mode[0], (int) mode[1], (int) mode[2], (int) mode[3], 180) > 40,
                "The mode's name is drawn under the top row");
        // The pill's outline: a lighter edge left of the name, inside the target (Air mouse: no dots behind it).
        check(bright(air, (int) mode[0], (int) mode[1], 160, (int) mode[3], 40) > 10, "The mode name sits in a pill");
        // A trackpad dot sits on the 24-px grid at (160, 280); Air mouse has no dots.
        check(bright(pad, 157, 277, 164, 284, 70) > 0 && bright(air, 157, 277, 164, 284, 70) == 0,
                "Trackpad shows its dots; Air mouse doesn't");
        // Air mouse: the Pod's Air Mouse symbol (cyan arcs either side) and one line of what to do.
        check(cyan(air, 160, 190, 190, 235) > 15 && cyan(air, 226, 190, 256, 235) > 15 && cyan(pad, 160, 190, 256, 235) == 0,
                "Air mouse shows the Pod's Air Mouse symbol in the middle");
        check(bright(air, 130, 288, 286, 312, 150) > 30, "...with its tap instruction below the icon");
        Bitmap modes = render(new BluetoothMouseUiState("Desk PC", "Connected", "", "Disconnect", true, false, true,
                true, false, BluetoothInputMode.labels(), 1, false, false, 0, -1, false, 0, false, "", -1,
                BluetoothMouseUiState.RADIO_ON, false, false, BluetoothMainButtonPolicy.Kind.NONE,
                BluetoothInputMode.AIR_MOUSE, true, true));
        // The mode list is a grid of tiles (two across); Trackpad and Air mouse share its first row.
        float[] t0 = BluetoothMouseLayout.modeTile(0, BluetoothInputMode.COUNT), t1 = BluetoothMouseLayout.modeTile(1, BluetoothInputMode.COUNT);
        check(bright(modes, (int) t0[0] + 6, (int) t0[1] + 4, (int) t0[2] - 6, (int) t0[3] - 4, 170) > 30
                && bright(modes, (int) t1[0] + 6, (int) t1[1] + 4, (int) t1[2] - 6, (int) t1[3] - 4, 170) > 30,
                "The mode list shows both modes");
        Bitmap main = render(new BluetoothMouseUiState("Desk PC", "Connected", "", "Disconnect", true, false, false,
                true, false, new String[0], -1, false, false, 0, -1, false, 0, false, "", -1,
                BluetoothMouseUiState.RADIO_ON, false, false, BluetoothMainButtonPolicy.Kind.NONE,
                BluetoothInputMode.AIR_MOUSE, false, BluetoothMouseSettings.DEFAULT_AIR_TOUCH));
        check(bright(main, 140, 208, 276, 260, 170) > 30, "The device page's button is drawn");
        Bitmap pair = render(new BluetoothMouseUiState("Desk PC", "Not connected", "Connect to use the touchpad.",
                "Connect", false, false, false, true, true, new String[0], -1, false, false, 0, -1, false, 0, false, "",
                -1, BluetoothMouseUiState.RADIO_ON, false, false, BluetoothMainButtonPolicy.Kind.NONE,
                BluetoothInputMode.TRACKPAD, false, false));
        save(pair, "input-962-pair");
        save(pad, "input-962-trackpad");
        save(air, "input-962-air");
        save(modes, "input-962-modes");
        save(main, "input-962-main");
    }

    private void icon() throws Exception {
        int size = 240;
        Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.drawColor(BluetoothInputIcon.TILE);
        canvas.translate(size / 2f, size / 2f);
        BluetoothInputIcon.draw(canvas, new Paint(Paint.ANTI_ALIAS_FLAG), size, Color.WHITE, BluetoothInputIcon.TILE);
        float unit = size / 24f;
        check(isInk(bitmap, 15.6f * unit, 17.5f * unit), "The pointer is filled");
        check(!isInk(bitmap, 16.9f * unit, 4.5f * unit) && !isInk(bitmap, 17.1f * unit, 7.5f * unit),
                "The mouse doesn't touch the D-pad");
        // The right arm's bottom edge (y 15 → 11.0 once scaled), just left of where the pointer's tip is.
        check(isInk(bitmap, 14.6f * unit, 11.0f * unit), "The pointer's outline doesn't notch the right arm");
        // The arms' inner points (top arm's at 12,10.5 and left arm's at 10.5,12) stay apart: tile between them.
        float gapX = (11.25f * .72f - .4f) * unit, gapY = (11.25f * .72f + .2f) * unit;
        check(!isInk(bitmap, gapX, gapY), "The D-pad's arms don't touch in the middle");
        save(bitmap, "input-962-icon");
        // At the Widget Navigation page's size (30 px), enlarged 4× without smoothing to look at.
        Bitmap small = Bitmap.createBitmap(60, 60, Bitmap.Config.ARGB_8888);
        Canvas smallCanvas = new Canvas(small);
        smallCanvas.drawColor(BluetoothInputIcon.TILE);
        smallCanvas.translate(30f, 30f);
        BluetoothInputIcon.draw(smallCanvas, new Paint(Paint.ANTI_ALIAS_FLAG), 30f, PodUi.SECONDARY, BluetoothInputIcon.TILE);
        save(Bitmap.createScaledBitmap(small, 240, 240, false), "input-962-icon-small");
        // Where it's seen: Bluetooth Input's card on the Pod's Remote Controls page (beside Media Controls).
        Bitmap page = Bitmap.createBitmap(416, 416, Bitmap.Config.ARGB_8888);
        page.eraseColor(PodUi.BG);
        inst.runOnMainSync(() -> RemoteControlsArtwork.draw(new Canvas(page), new Paint(Paint.ANTI_ALIAS_FLAG),
                SafeBitmapText.get(context), false, 0));
        float[] card = RemoteControlsLayout.card(RemoteControlsLayout.OPEN_BLUETOOTH);
        int cx = Math.round((card[0] + card[2]) / 2f), cy = Math.round(RemoteControlsLayout.ICON_CY);
        check(cyan(page, cx - 20, cy - 20, cx + 20, cy + 20) > 40, "The Remote Controls card shows the new icon");
        save(page, "input-962-remote");
    }

    private static boolean isInk(Bitmap b, float x, float y) {
        int c = b.getPixel(Math.round(x), Math.round(y));
        return Color.red(c) > 150;
    }

    // ---- The Pod's guide and settings ----

    private void podPopup() throws Exception {
        String[] title = new String[2];
        boolean[] seen = new boolean[4];
        Bitmap[] shot = new Bitmap[1];
        inst.runOnMainSync(() -> {
            Context visual = PodUi.podBitmapContext(PodWindowHost.podVisualContext(context));
            PodBluetoothSettingsLayout guide = new PodBluetoothSettingsLayout(visual, true, null,
                    BluetoothInputMode.SWITCH_LINE + "\n\n" + BluetoothInputMode.gestures(BluetoothInputMode.AIR_MOUSE),
                    "", null, null, BluetoothInputMode.guideTitle(BluetoothInputMode.AIR_MOUSE));
            title[0] = String.valueOf(((TextView) guide.root.findViewWithTag("bluetooth-settings-title")).getText());
            ViewGroup rows = guide.root.findViewWithTag("bluetooth-guide-text");
            title[1] = String.valueOf(((TextView) rows.getChildAt(0)).getText());
            int exact = View.MeasureSpec.makeMeasureSpec(416, View.MeasureSpec.EXACTLY);
            guide.root.measure(exact, exact);
            guide.root.layout(0, 0, 416, 416);
            shot[0] = Bitmap.createBitmap(416, 416, Bitmap.Config.ARGB_8888);
            guide.root.draw(new Canvas(shot[0]));
            BluetoothMouseSettingsPanel airOnly = new BluetoothMouseSettingsPanel(visual, BluetoothMouseSettingsPanel.AIR,
                    2f, true, true, TrackpadPointerPacing.OFF, BluetoothMouseSettings.DEFAULT_AIR_SPEED,
                    BluetoothMouseSettings.DEFAULT_AIR_TOUCH, null);
            seen[0] = airOnly.findViewWithTag("bluetooth-air-speed") != null && airOnly.findViewWithTag("bluetooth-mouse-speed") == null;
            seen[1] = airOnly.findViewWithTag("bluetooth-settings-heading-air") == null;
            View reset = airOnly.findViewWithTag("bluetooth-air-reset");
            seen[2] = reset != null && !reset.isEnabled();
            BluetoothMouseSettingsPanel padOnly = new BluetoothMouseSettingsPanel(visual, BluetoothMouseSettingsPanel.TRACKPAD,
                    2f, true, true, TrackpadPointerPacing.OFF, BluetoothMouseSettings.DEFAULT_AIR_SPEED, true, null);
            seen[3] = padOnly.findViewWithTag("bluetooth-mouse-speed") != null && padOnly.findViewWithTag("bluetooth-air-speed") == null;
        });
        check("Air mouse gestures".equals(title[0].replace(' ', ' ')),
                "The Pod's guide is titled by the mode: " + title[0]);
        check(title[1].startsWith("Switch modes:"), "...and starts with how to switch modes");
        check(seen[0] && seen[1], "The Pod's settings show only the current mode's section, without a heading");
        check(seen[2], "Air mouse's reset is off at its defaults");
        check(seen[3], "Trackpad's section alone, likewise");
        save(shot[0], "input-962-guide");
    }

    private void appSettings() throws Exception {
        Activity page = inst.startActivitySync(new Intent(context, BluetoothMouseSettingsActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        inst.waitForIdleSync();
        android.os.SystemClock.sleep(500L);
        try {
            boolean[] seen = new boolean[3];
            inst.runOnMainSync(() -> {
                seen[0] = global("bluetooth-settings-heading-trackpad") != null && global("bluetooth-settings-heading-air") != null;
                seen[1] = global("bluetooth-air-speed") != null && global("bluetooth-air-touch") != null
                        && global("bluetooth-mouse-speed") != null;
                seen[2] = hasText(BluetoothMouseSettingsActivity.SETTINGS_TITLE);
            });
            check(seen[0], "The app's Bluetooth Input settings show Trackpad and Air mouse under headings");
            check(seen[1], "...with both modes' controls");
            check(seen[2], "...titled Bluetooth Input settings");
            capture("input-962-settings");
        } finally {
            inst.runOnMainSync(page::finish);
            inst.waitForIdleSync();
        }
    }

    // ---- Run now ----

    private void runNote() throws Exception {
        PerAppAutomationSettings.Rule original =
                PerAppAutomationSettings.load(context).getOrDefault(CHROME, PerAppAutomationSettings.DEFAULT);
        PerAppAutomationSettings.Rule both = PerAppAutomationSettings.DEFAULT
                .withLayout(S, AppPreferences.WindowLayout.LANDSCAPE).withLayout(M, AppPreferences.WindowLayout.PORTRAIT);
        check(PerAppAutomationSettings.save(context, CHROME, original, both), "A Chrome rule on both tabs");
        Activity page = inst.startActivitySync(new Intent(context, PerAppAutomationsActivity.class)
                .putExtra(PerAppAutomationsActivity.EXTRA_PACKAGE, CHROME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        inst.waitForIdleSync();
        android.os.SystemClock.sleep(800L);
        Method refresh = PerAppAutomationsActivity.class.getDeclaredMethod("refreshFooter");
        refresh.setAccessible(true);
        try {
            Object[] seen = new Object[2];
            Throwable[] failure = new Throwable[1];
            inst.runOnMainSync(() -> {
                try {
                    View button = (View) field(page, "testButton");
                    TextView hint = (TextView) field(page, "runHint");
                    set(page, "windowMode", ExternalShortcutPolicy.SINGLE);
                    refresh.invoke(page);
                    seen[0] = button != null && button.isEnabled() && hint.getVisibility() == View.VISIBLE
                            && "Runs the Single-window actions".equals(String.valueOf(hint.getText()).replace(' ', ' '));
                    set(page, "windowMode", ExternalShortcutPolicy.UNKNOWN);
                    refresh.invoke(page);
                    seen[1] = hint.getVisibility() == View.GONE;
                    set(page, "windowMode", ExternalShortcutPolicy.SINGLE);
                    refresh.invoke(page);
                } catch (Throwable error) { failure[0] = error; }
            });
            if (failure[0] != null) throw new AssertionError(failure[0]);
            check(Boolean.TRUE.equals(seen[0]), "With both tabs set, Run now says it runs the Single-window actions");
            check(Boolean.TRUE.equals(seen[1]), "With the mode unknown, no note");
            capture("input-962-run-note");
        } finally {
            inst.runOnMainSync(page::finish);
            inst.waitForIdleSync();
            PerAppAutomationSettings.save(context, CHROME,
                    PerAppAutomationSettings.load(context).getOrDefault(CHROME, PerAppAutomationSettings.DEFAULT), original);
        }
    }

    // ---- Edit source ----

    private void linksRow() {
        int[] result = new int[8];
        boolean[] stacked = new boolean[2];
        inst.runOnMainSync(() -> {
            ShizukuBuildChooser.LinksRow row = new ShizukuBuildChooser.LinksRow(context);
            TextView left = text("Release notes"), middle = text("Edit source"), right = text("View on GitHub");
            for (TextView view : new TextView[]{left, middle, right})
                row.addView(view, new ViewGroup.MarginLayoutParams(-2, 80));
            row.links(left, middle, right);
            int wide = PodUi.dp(context, 700);
            row.measure(View.MeasureSpec.makeMeasureSpec(wide, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            row.layout(0, 0, wide, row.getMeasuredHeight());
            stacked[0] = row.stacked();
            result[0] = (middle.getLeft() + middle.getRight()) / 2 - wide / 2;
            result[1] = middle.getTop() - left.getTop();
            result[2] = left.getRight() <= middle.getLeft() && middle.getRight() <= right.getLeft() ? 1 : 0;
            result[3] = right.getRight() == wide ? 1 : 0;
            int narrow = left.getMeasuredWidth() + right.getMeasuredWidth() + middle.getMeasuredWidth() / 2;
            row.measure(View.MeasureSpec.makeMeasureSpec(narrow, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            row.layout(0, 0, narrow, row.getMeasuredHeight());
            stacked[1] = row.stacked();
            result[4] = middle.getTop() >= left.getBottom() ? 1 : 0;
            result[5] = Math.abs((middle.getLeft() + middle.getRight()) / 2 - narrow / 2);
            middle.setVisibility(View.GONE);
            row.measure(View.MeasureSpec.makeMeasureSpec(narrow, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            result[6] = row.getMeasuredHeight() == 80 ? 1 : 0;
        });
        check(!stacked[0] && Math.abs(result[0]) <= 1 && result[1] == 0 && result[2] == 1 && result[3] == 1,
                "Wide: Edit source is centred on the same row as Release notes and View on GitHub");
        check(stacked[1] && result[4] == 1 && result[5] <= 1, "Too narrow: Edit source moves to its own centred line");
        check(result[6] == 1, "Without a custom source the row is one line");
    }

    private TextView text(String value) {
        TextView view = new TextView(context);
        view.setText(value);
        view.setTextSize(13f);
        return view;
    }

    private void editSource() throws Exception {
        ShizukuBuildCatalog.Build previous = CustomShizukuSource.load(context);
        ShizukuBuildCatalog.Build unsigned = CustomShizukuSource.parse("https://github.com/example/editsource", "");
        CustomShizukuSource.save(context, unsigned);
        Activity activity = inst.startActivitySync(new Intent(context, SettingsHubActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        inst.waitForIdleSync();
        try {
            Throwable[] failure = new Throwable[1];
            ShizukuBuildChooser[] made = new ShizukuBuildChooser[1];
            inst.runOnMainSync(() -> {
                try {
                    ShizukuBuildChooser.Host host = new ShizukuBuildChooser.Host() {
                        @Override public boolean helperReady() { return false; }
                        @Override public boolean rootHelperReady() { return false; }
                        @Override public boolean shizukuSelected() { return true; }
                        @Override public PrivilegeBridge bridge() { return null; }
                        @Override public Activity activity() { return activity; }
                        @Override public void openPage(String url) { throw new AssertionError("Unexpected browser launch"); }
                        @Override public int maxDialogHeight() { return 600; }
                    };
                    ShizukuBuildChooser chooser = new ShizukuBuildChooser(activity, host);
                    Field selected = ShizukuBuildChooser.class.getDeclaredField("selected");
                    selected.setAccessible(true);
                    selected.setInt(chooser, ShizukuBuildCatalog.BUILDS.size());
                    Field userChose = ShizukuBuildChooser.class.getDeclaredField("userChose");
                    userChose.setAccessible(true);
                    userChose.setBoolean(chooser, true);
                    // About the Shizuku controls card's width.
                    FrameLayout holder = new FrameLayout(activity);
                    holder.setBackgroundColor(PodUi.BG);
                    holder.setPadding(PodUi.dp(activity, 24), PodUi.dp(activity, 24), PodUi.dp(activity, 24), 0);
                    holder.addView(chooser, new FrameLayout.LayoutParams(Math.min(PodUi.dp(activity, 520),
                            activity.getResources().getDisplayMetrics().widthPixels - PodUi.dp(activity, 48)), -2));
                    ((ViewGroup) activity.findViewById(android.R.id.content)).addView(holder,
                            new FrameLayout.LayoutParams(-1, -1));
                    chooser.refresh();
                    made[0] = chooser;
                } catch (Throwable error) { failure[0] = error; }
            });
            if (failure[0] != null) throw new AssertionError(failure[0]);
            inst.waitForIdleSync();
            android.os.SystemClock.sleep(400L);
            int[] at = new int[6];
            boolean[] seen = new boolean[2];
            inst.runOnMainSync(() -> {
                View edit = made[0].findViewWithTag("shizuku-build-edit-source");
                View notes = made[0].findViewWithTag("shizuku-build-notes");
                View github = made[0].findViewWithTag("shizuku-build-github");
                View row = made[0].findViewWithTag("shizuku-build-links");
                seen[0] = edit != null && edit.isShown() && edit.getParent() == row;
                seen[1] = row instanceof ShizukuBuildChooser.LinksRow links && links.stacked();
                if (edit != null && notes != null && github != null && row != null) {
                    at[0] = (edit.getLeft() + edit.getRight()) / 2 - row.getWidth() / 2;
                    at[1] = edit.getTop() - notes.getTop();
                    at[2] = notes.getRight() <= edit.getLeft() && edit.getRight() <= github.getLeft() ? 1 : 0;
                    at[3] = edit.getTop() >= notes.getBottom() ? 1 : 0;
                }
            });
            check(seen[0], "A custom source shows Edit source in the links row");
            if (!seen[1]) check(Math.abs(at[0]) <= 1 && at[1] == 0 && at[2] == 1,
                    "Edit source is centred between Release notes and View on GitHub");
            else check(at[3] == 1 && Math.abs(at[0]) <= 1, "Edit source has its own centred line here");
            capture("input-962-edit-source");
        } finally {
            inst.runOnMainSync(activity::finish);
            inst.waitForIdleSync();
            CustomShizukuSource.save(context, previous);
        }
    }

    // ---- Helpers ----

    private static Object field(Object owner, String name) throws ReflectiveOperationException {
        Field field = owner.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(owner);
    }

    private static void set(Object owner, String name, Object value) throws ReflectiveOperationException {
        Field field = owner.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(owner, value);
    }

    private static View global(String tag) {
        for (View window : android.view.inspector.WindowInspector.getGlobalWindowViews()) {
            if (!window.isShown()) continue;
            View found = window.findViewWithTag(tag);
            if (found != null && found.isShown()) return found;
        }
        return null;
    }

    private static boolean hasText(String text) {
        for (View window : android.view.inspector.WindowInspector.getGlobalWindowViews())
            if (window.isShown() && find(window, text)) return true;
        return false;
    }

    private static boolean find(View view, String text) {
        if (view instanceof TextView label && view.isShown()
                && String.valueOf(label.getText()).replace(' ', ' ').equals(text)) return true;
        if (view instanceof ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++) if (find(group.getChildAt(i), text)) return true;
        return false;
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
