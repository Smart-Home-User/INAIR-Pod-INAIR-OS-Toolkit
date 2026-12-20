package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.function.Consumer;

/**
 * 1105 emulator checks: Remove root access on the Pod (two taps, the rule for when it can run, its frame target) and
 * the Root tab in the selection blue; a root request from the Pod screen needing a display; Cancel while Bluetooth
 * Input pairs (not while the Pod's own prompt is up) and on the Android Widget / Wallpaper display wait (only on the
 * empty page); Pod Wi-Fi's switch (two taps while connected), Stop while scanning and the connected network's details;
 * voice commands for Wi-Fi on/off and the widgets' screenshot; the Sound Meter's high-pitch correction (Auto: a gentle
 * 2 to 6 kHz lift only above the microphone's hiss; Off: as measured), its Meter Settings choice and the reading with
 * one decimal; the small device labels in the app's Untested devices card; the startup hint after Remove root access.
 */
final class Checks1105 {
    private Checks1105() { }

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

    static String run(Instrumentation test) throws Exception {
        checks = 0;
        Context app = test.getTargetContext();
        // First, so exact 1104 fails here with a clear reason.
        try {
            PodAccessState.class.getDeclaredField("REMOVE_ROOT");
        } catch (NoSuchFieldException missing) {
            throw new AssertionError("No Remove root access on the Pod");
        }
        File folder = new File(app.getExternalFilesDir(null), "audit/checks1105");
        require(folder.isDirectory() || folder.mkdirs(), "Preview directory");
        rootRules();
        onMain(test, () -> { rootPages(app, folder); return null; });
        onMain(test, () -> { removeArming(app); return null; });
        startupHint(app);
        bluetoothCancel();
        waitingCancel(app, folder);
        wifiSwitch(app);
        wifiStop(app);
        wifiDetails(app);
        wifiTogglePoll(test, app);
        wifiDetailsFollow(test, app);
        onMain(test, () -> { wifiPreviews(app, folder); return null; });
        voice();
        soundResponse();
        soundAuto();
        soundReadingText();
        soundSettings(app);
        onMain(test, () -> { soundPreviews(app, folder); return null; });
        untestedLabels(test, app);
        return checks + " checks: Remove root access on the Pod (rule, two taps, frame target, red when armed), the Root "
                + "tab in the selection blue, Root and Toolkit connected, a Pod-screen root request needing a display, "
                + "the startup hint (device-only), Cancel while Bluetooth Input pairs (not over the Pod's prompt), Cancel "
                + "on the Android Widget / Wallpaper display wait (empty page only), the Wi-Fi switch (two taps while "
                + "connected), Stop while scanning, the connected network's details, voice Wi-Fi on/off and screenshot, "
                + "the Sound Meter's Auto high-pitch correction (about +5 dB at 2 to 4 kHz when loud, none in a quiet room, "
                + "calibrated level, fading in), its Meter Settings choice, the reading with one decimal, the Untested devices "
                + "labels; the review fixes: Remove root access's question dropped on leaving the page, nothing reinstalls "
                + "the boot script while removing, the startup hint only with Start on boot, Wi-Fi off asks unless Android "
                + "says nothing is connected, a queued Wi-Fi change checks its page first, the switch's delayed read yields "
                + "to newer work, details follow Android's link, a late Cancel starts nothing";
    }

    // ---- Root on the Pod's Shizuku & Root page -----------------------------------------------------------------------
    private static void rootRules() {
        require(PodAccessState.rootNeedsDisplay(false, false), "No display, never granted: needs a display");
        require(!PodAccessState.rootNeedsDisplay(false, true), "A grant Toolkit already has reconnects without one");
        require(!PodAccessState.rootNeedsDisplay(true, false) && !PodAccessState.rootNeedsDisplay(true, true),
                "With a display the request goes out");
        require(PodAccessState.NEEDS_DISPLAY.equals(PodAccessState.rootDetail(false, false, false, true)),
                "Says to connect a display first");
        require(PodAccessState.ANSWER_ON_DISPLAY.equals(PodAccessState.rootDetail(true, false, true, true)),
                "While checking with a display: answer Magisk's prompt there");
        require(PodAccessState.rootDetail(true, false, false, true).contains("display"), "Use Root with a display");
        require("Root and Toolkit connected".equals(PodAccessState.ROOT_CONNECTED), "Root status like Shizuku's");
        PodAccessState s = new PodAccessState();
        s.root = true; s.rootReady = true;
        require(s.actionEnabled(PodAccessState.REMOVE_ROOT), "Remove root access while Root is connected");
        s.removing = true;
        require(!s.actionEnabled(PodAccessState.REMOVE_ROOT), "Not twice");
        s.removing = false; s.busy = true;
        require(!s.actionEnabled(PodAccessState.REMOVE_ROOT), "Not while busy");
        s.busy = false; s.bootBusy = true;
        require(!s.actionEnabled(PodAccessState.REMOVE_ROOT), "Not while Pod widget startup works");
        s.bootBusy = false; s.rootReady = false;
        require(!s.actionEnabled(PodAccessState.REMOVE_ROOT), "Not without Root connected");
        s.rootReady = true; s.root = false;
        require(!s.actionEnabled(PodAccessState.REMOVE_ROOT), "Not on the Shizuku side");
        PodAccessState removing = rootState(true);
        removing.removing = true;
        for (int locked : new int[]{PodAccessState.BOOT_ENABLE, PodAccessState.BOOT_OFF, PodAccessState.BOOT_CONTROLS,
                PodAccessState.RECONNECT, PodAccessState.ROOT}) {
            removing.canEnableBoot = true; removing.canDisableBoot = true; removing.ready = false; removing.rootReady = true;
            require(!removing.actionEnabled(locked), "Nothing can put the boot script back or ask for Root while removing: " + locked);
        }
        require(removing.actionEnabled(PodAccessState.BACK) && removing.actionEnabled(PodAccessState.CLOSE),
                "Back and Close still work while removing");
        require(!RootTurnOff.running() && RootTurnOff.DESTROY_WAIT_MS > 0 && RootTurnOff.DESTROY_WAIT_MS <= 2000,
                "Removal runs once at a time and waits a bounded time for the helper's shutdown");
        PodAccessState retry = new PodAccessState();
        retry.root = true; retry.selected = true;
        require(retry.actionEnabled(PodAccessState.RECONNECT), "Retry root access with a display (or an earlier grant)");
        retry.needsDisplay = true;
        require(!retry.actionEnabled(PodAccessState.RECONNECT), "No Retry while a request could only time out");
        retry.root = false; retry.running = true;
        require(retry.actionEnabled(PodAccessState.RECONNECT), "Shizuku's Reconnect is unaffected");
        int[] frame = {1, 0, 1, PodAccessState.REMOVE_ROOT, 76, 268, 340, 312};
        require(PodAccessFrame.valid(frame), "The frame takes Remove root access as a target");
        require(PodAccessFrame.hit(frame, 208f, 290f) == PodAccessState.REMOVE_ROOT, "Its tap area");
        require(!PodAccessFrame.valid(new int[]{1, 0, 1, PodAccessFrame.SCROLL_UP, 76, 268, 340, 312}),
                "The scroll codes still can't be targets");
        require(!PodAccessFrame.valid(new int[]{1, 0, 1, PodAccessState.REMOVE_ROOT + 1, 76, 268, 340, 312}),
                "Nothing past Remove root access");
    }

    private static Bitmap draw(PodAccessView view) {
        view.measure(View.MeasureSpec.makeMeasureSpec(416, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(416, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, 416, 416);
        Bitmap bitmap = Bitmap.createBitmap(416, 416, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.drawColor(0xff000000);
        view.draw(canvas);
        return bitmap;
    }

    /** Pixels in a box matching a test. */
    private static int count(Bitmap b, int l, int t, int r, int bottom, java.util.function.IntPredicate test) {
        int n = 0;
        for (int y = Math.max(0, t); y < Math.min(b.getHeight(), bottom); y++)
            for (int x = Math.max(0, l); x < Math.min(b.getWidth(), r); x++) if (test.test(b.getPixel(x, y))) n++;
        return n;
    }

    private static boolean selectionBlue(int c) {
        return Color.blue(c) > 200 && Color.red(c) < 160 && Color.green(c) > 140;
    }

    private static PodAccessState rootState(boolean root) {
        PodAccessState s = new PodAccessState();
        s.root = root; s.selected = true; s.ready = root; s.rootReady = root; s.running = !root;
        s.status = root ? PodAccessState.ROOT_CONNECTED : "Shizuku and Toolkit connected";
        s.detail = ""; s.position = 2; s.count = 3;
        return s;
    }

    private static void rootPages(Context context, File folder) throws Exception {
        PodAccessView view = new PodAccessView(context, action -> { });
        view.setState(rootState(true));
        Bitmap rootHome = draw(view);
        // The Root tab (212..340 x 114..158 on this page): its edge in the selection blue when Root is chosen.
        int blue = count(rootHome, 210, 112, 342, 160, Checks1105::selectionBlue);
        view.setState(rootState(false));
        Bitmap shizukuHome = draw(view);
        int unchosen = count(shizukuHome, 210, 112, 342, 160, Checks1105::selectionBlue);
        require(blue > 150 && unchosen == 0, "The chosen Root tab is drawn in the selection blue: " + blue + " vs " + unchosen);
        save(rootHome, new File(folder, "pod-root-home.png"));
        PodAccessState more = rootState(true);
        more.page = PodAccessState.MORE;
        view.setState(more);
        Bitmap moreShot = draw(view);
        save(moreShot, new File(folder, "pod-root-more.png"));
        more = rootState(true);
        more.page = PodAccessState.MORE; more.removeArmed = true;
        view.setState(more);
        Bitmap armed = draw(view);
        // Armed: a red edge round the button (76..340 x 268..312) and the note where the status was.
        int red = count(armed, 74, 266, 342, 314, c -> Color.red(c) > 200 && Color.green(c) < 140 && Color.blue(c) < 160);
        int redBefore = count(moreShot, 74, 266, 342, 314, c -> Color.red(c) > 200 && Color.green(c) < 140 && Color.blue(c) < 160);
        require(red > redBefore + 150, "The armed button gets a red edge: " + red + " vs " + redBefore);
        require(hasText(view, "Tap again to remove root access") && hasText(view, PodAccessState.REMOVE_NOTE),
                "Armed: Tap again, and what it does");
        save(armed, new File(folder, "pod-root-more-armed.png"));
        PodAccessState hint = rootState(true);
        hint.inline = true; hint.startupHint = true; hint.canEnableBoot = true;
        view.setState(hint);
        save(draw(view), new File(folder, "pod-root-startup-hint.png"));
        require(hasText(view, "Turn on Pod widget startup"), "The startup hint's button");
        PodAccessState needs = rootState(true);
        needs.ready = false; needs.rootReady = false; needs.status = "Not connected";
        needs.detail = PodAccessState.rootDetail(false, false, false, true); needs.needsDisplay = true;
        view.setState(needs);
        save(draw(view), new File(folder, "pod-root-needs-display.png"));
        require(hasText(view, PodAccessState.NEEDS_DISPLAY), "Connect a display first");
        View retryButton = button(view, "Retry root access");
        require(retryButton != null && !retryButton.isEnabled(), "Retry root access is off until a display is connected");
    }

    /** The controller as the Pod uses it: the Remove root access confirmation and the startup hint. */
    private static void removeArming(Context context) throws Exception {
        Object link = new Object();
        int[] removes = {0};
        boolean[] boot = {false};
        PodAccessDeckController.Port port = new PodAccessDeckController.Port() {
            public Object connection() { return link; }
            public PodAccessState read(boolean root) { PodAccessState s = rootState(true); s.status = PodAccessState.ROOT_CONNECTED; return s; }
            public void credentials() { }
            public void select(boolean root) { }
            public void service(int operation) { }
            public void bootStatus(Consumer<String> reply) { reply.accept("not_installed"); }
            public void boot(boolean enable, Consumer<String> reply) { }
            public void close() { }
            @Override public void removeRoot(Consumer<String> reply) { removes[0]++; }
            @Override public boolean startupHint() { return true; }
            @Override public boolean startOnBoot() { return boot[0]; }
        };
        long[] revision = {0};
        PodAccessDeckController.Host host = new PodAccessDeckController.Host() {
            public boolean available() { return true; }
            public void frame(Object owner, long session, long rev, int[] targets, byte[] png) { revision[0] = rev; }
            public void directory(Object owner, long session, long rev) { }
            public void exit() { }
        };
        PodAccessDeckController deck = new PodAccessDeckController(context, port, host);
        java.lang.reflect.Field shownField = PodAccessDeckController.class.getDeclaredField("shown");
        shownField.setAccessible(true);
        try {
            deck.open(PodAccessState.ROOT, 5);
            require(!((PodAccessState) shownField.get(deck)).startupHint, "No startup hint while Start on boot is off");
            boot[0] = true;
            deck.refresh();
            require(((PodAccessState) shownField.get(deck)).startupHint, "The startup hint with Start on boot on");
            deck.action(link, 5, revision[0], PodAccessState.MORE_OPTIONS);
            require(((PodAccessState) shownField.get(deck)).page == PodAccessState.MORE, "More controls");
            deck.action(link, 5, revision[0], PodAccessState.REMOVE_ROOT);
            require(((PodAccessState) shownField.get(deck)).removeArmed && removes[0] == 0, "First tap: asks again");
            deck.action(link, 5, revision[0], PodAccessState.BACK);
            deck.action(link, 5, revision[0], PodAccessState.MORE_OPTIONS);
            require(!((PodAccessState) shownField.get(deck)).removeArmed, "Leaving the page drops the question");
            deck.action(link, 5, revision[0], PodAccessState.REMOVE_ROOT);
            require(((PodAccessState) shownField.get(deck)).removeArmed && removes[0] == 0,
                    "Back on the page, the next tap only asks again (nothing removed)");
            deck.open(PodAccessState.ROOT, 6);
            deck.action(link, 6, revision[0], PodAccessState.MORE_OPTIONS);
            require(!((PodAccessState) shownField.get(deck)).removeArmed, "Opening the page again drops it too");
            deck.action(link, 6, revision[0], PodAccessState.REMOVE_ROOT);
            deck.action(link, 6, revision[0], PodAccessState.REMOVE_ROOT);
            require(removes[0] == 1 && ((PodAccessState) shownField.get(deck)).removing, "Two taps in a row remove root access");
            require(!((PodAccessState) shownField.get(deck)).actionEnabled(PodAccessState.BOOT_CONTROLS),
                    "While it runs, Pod widget startup can't be opened");
        } finally {
            deck.close();
        }
    }

    private static View button(View view, String text) {
        if (view instanceof android.widget.Button b && text.contentEquals(b.getText())) return b;
        if (view instanceof ViewGroup g)
            for (int i = 0; i < g.getChildCount(); i++) { View found = button(g.getChildAt(i), text); if (found != null) return found; }
        return null;
    }

    private static boolean hasText(View view, String text) {
        if (view instanceof TextView t && text.contentEquals(t.getText())) return true;
        if (view instanceof ViewGroup g)
            for (int i = 0; i < g.getChildCount(); i++) if (hasText(g.getChildAt(i), text)) return true;
        return false;
    }

    private static void startupHint(Context app) throws Exception {
        boolean was = RootBootHelperSettings.startupHint(app);
        try {
            RootBootHelperSettings.setStartupHint(app, true);
            require(RootBootHelperSettings.startupHint(app), "The hint is saved");
            String backup = new String(SettingsBackup.encode(SettingsBackup.capture(app)), StandardCharsets.UTF_8);
            require(!backup.contains("startup_hint"), "The hint is device-only (not backed up)");
            RootBootHelperSettings.setStartupHint(app, false);
            require(!RootBootHelperSettings.startupHint(app), "Cleared");
        } finally {
            RootBootHelperSettings.setStartupHint(app, was);
        }
    }

    // ---- Cancel while waiting ----------------------------------------------------------------------------------------
    private static void bluetoothCancel() {
        require(BluetoothMainButtonPolicy.decide(true, true, true, false, false, false, true, false, false)
                == BluetoothMainButtonPolicy.Kind.CANCEL, "Pairing: the wide button is Cancel");
        require(BluetoothMainButtonPolicy.decide(true, true, true, false, false, false, true, false, true)
                == BluetoothMainButtonPolicy.Kind.NONE, "Not while the Pod's own pairing prompt is up");
        require(BluetoothMainButtonPolicy.decide(false, true, true, false, false, false, true, false, false)
                == BluetoothMainButtonPolicy.Kind.NONE, "Nothing before the page is ready");
        require(BluetoothMainButtonPolicy.decide(true, true, false, true, false, false, true, false, false)
                == BluetoothMainButtonPolicy.Kind.NONE, "Another device connected: as before");
        // The page's Ready-to-pair line picks its ending from these coordinator statuses (wording: source checks).
        require(!BluetoothMousePairingCoordinator.CONFIRM_ON_POD.equals(BluetoothMousePairingCoordinator.CONFIRM_ON_ANDROID),
                "Two confirm statuses");
    }

    private static void waitingCancel(Context context, File folder) throws Exception {
        float x = 208f, y = (PodWallpaperLayout.KEEP_TOP + PodWallpaperLayout.KEEP_BOTTOM) / 2f;
        require(PodEmptyFace.cancelHit(x, y) && !PodEmptyFace.cancelHit(x, 250f), "Cancel's tap area");
        int mode = AndroidWidgetControls.MODE_WIDGET;
        require(AndroidWidgetControls.actionAt(mode, x, y, true) == AndroidWidgetControls.SETUP_CANCEL,
                "Cancel on the + Add widget page");
        require(AndroidWidgetControls.actionAt(mode, x, y, false) != AndroidWidgetControls.SETUP_CANCEL,
                "Not over a widget");
        require(AndroidWidgetControls.actionAt(mode, x, 200f, true) == PodWidgetDeckWindowView.ACTION_ANDROID_WIDGET_HELP,
                "The rest of the page as before");
        require(AndroidWidgetControls.actionAt(mode, x, 200f) == AndroidWidgetControls.actionAt(mode, x, 200f, false)
                && AndroidWidgetControls.actionAt(mode, x, y) == AndroidWidgetControls.actionAt(mode, x, y, false),
                "The old call keeps its areas");
        require(AndroidWidgetControls.isAction(AndroidWidgetControls.SETUP_CANCEL)
                && AndroidWidgetControls.SETUP_CANCEL != PodWidgetDeckWindowView.ACTION_SOUND_WEIGHTING, "Its own action number");
        require(PodWallpaperLayout.LAST_ACTION == PodWallpaperLayout.ACTION_CANCEL_SETUP
                && PodWallpaperLayout.isAction(PodWallpaperLayout.ACTION_CANCEL_SETUP), "Wallpaper's Cancel action");
        SafeBitmapText font = SafeBitmapText.get(context);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        for (int kind : new int[]{PodEmptyFace.WIDGET, PodEmptyFace.PHOTO}) {
            Bitmap page = Bitmap.createBitmap(416, 416, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(page);
            canvas.drawColor(0xff000000);
            PodEmptyFace.page(canvas, paint, font, kind, "Connect a display within 2:41", WidgetSetupPolicy.HINT_BOTTOM);
            int pill = count(page, (int) PodWallpaperLayout.KEEP_LEFT, (int) PodWallpaperLayout.KEEP_TOP,
                    (int) PodWallpaperLayout.KEEP_RIGHT, (int) PodWallpaperLayout.KEEP_BOTTOM, c -> (c & 0xffffff) != 0);
            require(pill > 2000, "Cancel is drawn while waiting: " + pill);
            // Nothing else between the hint lines and the pill (they don't overlap it).
            int gap = count(page, 60, (int) PodWallpaperLayout.KEEP_TOP - 5, 356, (int) PodWallpaperLayout.KEEP_TOP - 1,
                    c -> Color.red(c) + Color.green(c) + Color.blue(c) > 120);
            require(gap == 0, "The hint ends above Cancel: " + gap);
            save(page, new File(folder, (kind == PodEmptyFace.WIDGET ? "widget" : "wallpaper") + "-waiting.png"));
            String drawn = "checks1105-" + kind;
            require(!WidgetSetupHandoff.shownWaitingRecently(drawn, WidgetSetupHandoff.CANCEL_GRACE_MS),
                    "A page that never showed a wait has no late Cancel");
            WidgetSetupHandoff.markWaitingShown(drawn);
            require(WidgetSetupHandoff.shownWaitingRecently(drawn, WidgetSetupHandoff.CANCEL_GRACE_MS)
                            && !WidgetSetupHandoff.shownWaitingRecently(drawn, -1),
                    "A Cancel from a picture just drawn with the wait does nothing (no new request)");
            Bitmap plain = Bitmap.createBitmap(416, 416, Bitmap.Config.ARGB_8888);
            Canvas plainCanvas = new Canvas(plain);
            plainCanvas.drawColor(0xff000000);
            PodEmptyFace.page(plainCanvas, paint, font, kind, "", "");
            int noPill = count(plain, (int) PodWallpaperLayout.KEEP_LEFT + 4, (int) PodWallpaperLayout.KEEP_TOP + 14,
                    (int) PodWallpaperLayout.KEEP_RIGHT - 4, (int) PodWallpaperLayout.KEEP_BOTTOM, c -> (c & 0xffffff) != 0);
            require(noPill < pill / 4, "No Cancel when nothing waits");
            plain.recycle();
        }
    }

    // ---- Pod Wi-Fi ---------------------------------------------------------------------------------------------------
    private static final class FakeWifi implements PodWifiController.Access {
        final List<Consumer<String>> networks = java.util.Collections.synchronizedList(new ArrayList<>()),
                disables = new ArrayList<>(), enables = new ArrayList<>();
        final List<java.util.function.BooleanSupplier> stills = new ArrayList<>();
        volatile int link = PodWifiStatus.CONNECTED;
        final List<Boolean> scans = new ArrayList<>();
        PodWifiDetails.Info details = new PodWifiDetails.Info(true, -52, 866, 5180, 6, "192.168.1.20");
        int detailReads;
        public void enable(Consumer<String> callback) { enables.add(callback); }
        public void networks(boolean scan, Consumer<String> callback) { scans.add(scan); networks.add(callback); }
        public void connect(String token, String password, Consumer<String> callback) { }
        public void forget(String token, Consumer<String> callback) { }
        @Override public void disable(Consumer<String> callback) { disables.add(callback); }
        @Override public void disable(Consumer<String> callback, java.util.function.BooleanSupplier still) {
            stills.add(still); disables.add(callback);
        }
        @Override public void enable(Consumer<String> callback, java.util.function.BooleanSupplier still) {
            stills.add(still); enables.add(callback);
        }
        @Override public int link() { return link; }
        @Override public PodWifiDetails.Info details() { detailReads++; return details; }
    }

    private static String list(boolean connected) {
        return "{\"enabled\":true,\"networks\":[{\"token\":\"t1\",\"name\":\"Home\",\"security\":2,\"level\":-52,"
                + "\"saved\":true,\"connected\":" + connected + ",\"nearby\":true},{\"token\":\"t2\",\"name\":\"Office\","
                + "\"security\":2,\"level\":-70,\"saved\":false,\"connected\":false,\"nearby\":true}]}";
    }

    private static void tap(PodWifiController wifi, int operation) {
        wifi.action(PodWifiPanel.encode(wifi.snapshot().revision, operation));
    }

    private static int tapAt(PodWifiBrowser.State s, float x, float y) {
        return PodWifiPanel.operation(PodWifiPanel.tapAction(s.shape(), x, y, x, y));
    }

    private static void wifiSwitch(Context context) {
        FakeWifi fake = new FakeWifi();
        PodWifiController wifi = new PodWifiController(context, fake, () -> { });
        try {
            wifi.open();
            fake.networks.get(0).accept(list(true));
            PodWifiBrowser.State s = wifi.snapshot();
            float sx = PodWifiPanel.SWITCH_LEFT + PodWifiPanel.SWITCH_WIDTH / 2f, sy = PodWifiPanel.SWITCH_TOP + PodWifiPanel.SWITCH_HEIGHT / 2f;
            require(tapAt(s, sx, sy) == PodWifiPanel.SWITCH, "The switch takes a tap at the top right");
            require(PodWifiPanel.SWITCH_LEFT + PodWifiPanel.SWITCH_WIDTH == PodWifiPanel.CARD_RIGHT,
                    "The switch lines up with the cards' right edge");
            tap(wifi, PodWifiPanel.SWITCH);
            require(wifi.snapshot().offArmed && fake.disables.isEmpty(), "Connected: the first tap only asks again");
            tap(wifi, PodWifiPanel.REFRESH);
            require(!wifi.snapshot().offArmed, "Another tap drops the question");
            fake.networks.get(fake.networks.size() - 1).accept(list(true));
            tap(wifi, PodWifiPanel.SWITCH);
            tap(wifi, PodWifiPanel.SWITCH);
            require(fake.disables.size() == 1 && wifi.snapshot().busy, "The second tap turns Wi-Fi off");
            require(fake.stills.get(0).getAsBoolean(), "Asked and confirmed: it goes out while connected");
            fake.disables.get(0).accept("requested");
            require(wifi.snapshot().message.startsWith("Turning off Wi-Fi"), "Says it's turning off");
            wifi.open();
            fake.networks.get(fake.networks.size() - 1).accept(list(false));
            fake.link = PodWifiStatus.CONNECTED;
            tap(wifi, PodWifiPanel.SWITCH);
            require(wifi.snapshot().offArmed && fake.disables.size() == 1,
                    "The list says not connected but Android's live link is: asks again");
            wifi.open();
            fake.networks.get(fake.networks.size() - 1).accept(list(false));
            fake.link = PodWifiStatus.UNKNOWN;
            tap(wifi, PodWifiPanel.SWITCH);
            require(wifi.snapshot().offArmed && fake.disables.size() == 1, "An unknown link counts as connected");
            wifi.open();
            fake.networks.get(fake.networks.size() - 1).accept(list(false));
            fake.link = PodWifiStatus.DISCONNECTED;
            tap(wifi, PodWifiPanel.SWITCH);
            require(fake.disables.size() == 2, "Not connected for sure: one tap");
            java.util.function.BooleanSupplier still = fake.stills.get(fake.stills.size() - 1);
            require(still.getAsBoolean(), "The request is current while its page waits for it");
            fake.link = PodWifiStatus.CONNECTED;
            require(!still.getAsBoolean(), "A network connected meanwhile: the unasked Off doesn't go out");
            fake.disables.get(1).accept(PrivilegeBridge.WIFI_NOT_CURRENT);
            require(wifi.snapshot().message.startsWith("Connected meanwhile") && !wifi.snapshot().busy, "And the page says so");
            fake.link = PodWifiStatus.DISCONNECTED;
            wifi.close();
            require(!still.getAsBoolean(), "Page closed: a request still queued changes nothing");
            wifi.open();
            fake.networks.get(fake.networks.size() - 1).accept("{\"enabled\":false,\"networks\":[]}");
            tap(wifi, PodWifiPanel.SWITCH);
            require(fake.enables.size() == 1 && fake.disables.size() == 2, "Off: the switch turns it on");
            require(PodWifiPanel.OFF_NOTE.contains("Wireless debugging") && PodWifiPanel.OFF_NOTE.contains("need Wi-Fi"),
                    "The off page says what needs Wi-Fi");
        } finally {
            wifi.close();
        }
    }

    private static void wifiStop(Context context) {
        FakeWifi fake = new FakeWifi();
        PodWifiController wifi = new PodWifiController(context, fake, () -> { });
        try {
            wifi.open();
            fake.networks.get(0).accept(list(false));
            tap(wifi, PodWifiPanel.REFRESH);
            PodWifiBrowser.State s = wifi.snapshot();
            require(s.scanning && s.busy && fake.scans.get(fake.scans.size() - 1), "Rescan scans");
            float rx = PodWifiPanel.RESCAN_RIGHT - 16f, ry = PodWifiPanel.RESCAN_BASELINE - 5f;
            require(tapAt(s, rx, ry) == PodWifiPanel.REFRESH, "Stop takes a tap while the list is busy scanning");
            float sx = PodWifiPanel.SWITCH_LEFT + 20f, sy = PodWifiPanel.SWITCH_TOP + 11f;
            require(tapAt(s, sx, sy) == 0, "Nothing else does while scanning");
            int before = fake.networks.size();
            wifi.action(PodWifiPanel.tapAction(s.shape(), rx, ry, rx, ry));
            s = wifi.snapshot();
            require(!s.scanning && !s.busy && "Scan stopped".equals(s.message), "Stop ends the wait");
            require(fake.networks.size() == before + 1 && !fake.scans.get(fake.scans.size() - 1),
                    "Stop reads what was found (no new scan)");
            fake.networks.get(before - 1).accept("{\"enabled\":true,\"networks\":[]}");
            require(wifi.snapshot().networks.size() == 2, "The stopped scan's late answer is ignored");
            fake.networks.get(before).accept(list(false));
            require(wifi.snapshot().networks.size() == 2 && !wifi.snapshot().busy, "The list after Stop");
            require(tapAt(wifi.snapshot(), rx, ry) == PodWifiPanel.REFRESH, "Rescan again afterwards");
        } finally {
            wifi.close();
        }
    }

    /** The switch's read 1.5 s after its request: skipped once newer work started, so it can't drop that work's answer. */
    private static void wifiTogglePoll(Instrumentation test, Context context) throws Exception {
        FakeWifi fake = new FakeWifi();
        fake.link = PodWifiStatus.DISCONNECTED;
        PodWifiController wifi = onMain(test, () -> new PodWifiController(context, fake, () -> { }));
        try {
            int before = onMain(test, () -> {
                wifi.open();
                fake.networks.get(0).accept(list(false));
                tap(wifi, PodWifiPanel.SWITCH);
                fake.disables.get(0).accept("requested");
                tap(wifi, PodWifiPanel.REFRESH);  // newer work: a rescan
                return fake.networks.size();
            });
            Thread.sleep(1900);
            onMain(test, () -> {
                require(fake.networks.size() == before, "The switch's delayed read is skipped once a rescan started");
                fake.networks.get(before - 1).accept(list(false));
                require(!wifi.snapshot().busy && !wifi.snapshot().scanning, "The rescan's answer is still taken");
                tap(wifi, PodWifiPanel.SWITCH);
                fake.disables.get(1).accept("requested");
                tap(wifi, PodWifiPanel.ROW);
                tap(wifi, PodWifiPanel.BACK);
                return null;
            });
            Thread.sleep(1900);
            require(onMain(test, () -> fake.networks.size()) == before + 1,
                    "With nothing waiting, the delayed read runs (also after opening a network and going back)");
        } finally {
            onMain(test, () -> { wifi.close(); return null; });
        }
    }

    /** The details page follows Android's link: a new link is checked against the list before showing readings. */
    private static void wifiDetailsFollow(Instrumentation test, Context context) throws Exception {
        FakeWifi fake = new FakeWifi();
        fake.details = new PodWifiDetails.Info(true, -52, 866, 5180, 6, "192.168.1.20", 7L);
        PodWifiController wifi = onMain(test, () -> new PodWifiController(context, fake, () -> { }));
        try {
            int lists = onMain(test, () -> {
                wifi.open();
                fake.networks.get(0).accept(list(true));
                tap(wifi, PodWifiPanel.ROW);
                fake.details = new PodWifiDetails.Info(true, -60, 866, 5180, 6, "192.168.1.20", 7L);
                return fake.networks.size();
            });
            Thread.sleep(2300);
            int again = onMain(test, () -> {
                require(fake.networks.size() == lists && wifi.snapshot().details.rssi() == -60,
                        "Same link: the readings follow, no list read");
                fake.details = new PodWifiDetails.Info(true, -40, 1200, 5180, 6, "192.168.1.30", 8L);
                return fake.networks.size();
            });
            Thread.sleep(2300);
            require(onMain(test, () -> fake.networks.size() == again + 1 && wifi.snapshot().details.rssi() == -60),
                    "A new link: the list is read first, nothing shown from it yet");
            Thread.sleep(2300);
            onMain(test, () -> {
                require(fake.networks.size() == again + 1, "One quiet read at a time while it hasn't answered");
                fake.networks.get(again).accept("{\"enabled\":true,\"networks\":[{\"token\":\"t2\",\"name\":\"Office\","
                        + "\"security\":2,\"level\":-40,\"saved\":true,\"connected\":true,\"nearby\":true}]}");
                PodWifiBrowser.State s = wifi.snapshot();
                require(s.screen == PodWifiPanel.DETAIL && "t1".equals(s.selected.token) && !s.selected.connected
                        && !s.details.linked(), "Android moved to another network: this page stops showing details");
                return null;
            });
        } finally {
            onMain(test, () -> { wifi.close(); return null; });
        }
    }

    private static void wifiDetails(Context context) {
        FakeWifi fake = new FakeWifi();
        PodWifiController wifi = new PodWifiController(context, fake, () -> { });
        try {
            wifi.open();
            fake.networks.get(0).accept(list(true));
            require(fake.detailReads == 0, "No details read on the list");
            tap(wifi, PodWifiPanel.ROW);
            PodWifiBrowser.State s = wifi.snapshot();
            require(s.screen == PodWifiPanel.DETAIL && s.selected.connected && fake.detailReads == 1
                    && fake.details.equals(s.details), "The connected network's page reads its details");
            String[][] rows = PodWifiDetails.rows(s.details, s.selected.security);
            require(rows.length == 5 && "Signal".equals(rows[0][0]) && rows[0][1].startsWith("Excellent")
                    && rows[0][1].endsWith("-52 dBm"), "Signal: " + rows[0][1]);
            require("5 GHz · Wi-Fi 6".equals(rows[1][1]) && "866 Mbps".equals(rows[2][1])
                    && "192.168.1.20".equals(rows[3][1]) && "Security".equals(rows[4][0]), "Band, speed, IP, security");
            require(PodWifiDetails.rows(PodWifiDetails.Info.NONE, s.selected.security).length == 1,
                    "Unknown values are left out");
            require("".equals(PodWifiDetails.signal(-127)) && "2.4 GHz".equals(PodWifiDetails.band(2437, 0))
                    && "6 GHz · Wi-Fi 7".equals(PodWifiDetails.band(6115, 8)) && "".equals(PodWifiDetails.speed(-1)),
                    "Formatting");
            float fy = (PodWifiPanel.FORGET_CONNECTED_TOP + PodWifiPanel.FORGET_CONNECTED_BOTTOM) / 2f;
            require(tapAt(s, 208f, fy) == PodWifiPanel.FORGET, "Forget network under the details");
            tap(wifi, PodWifiPanel.BACK);
            require(wifi.snapshot().screen == PodWifiPanel.LIST && wifi.snapshot().details.equals(PodWifiDetails.Info.NONE),
                    "Back stops the details");
            tap(wifi, PodWifiPanel.ROW + 1);
            require(fake.detailReads == 1 && !wifi.snapshot().details.linked(), "Another network's page reads none");
        } finally {
            wifi.close();
        }
        require(PodWifiDetails.REFRESH_MS == 2000L, "Read again every 2 s while open");
    }

    private static void wifiPreviews(Context context, File folder) throws Exception {
        SafeBitmapText font = SafeBitmapText.get(context);
        PodWifiBrowser.State list = new PodWifiBrowser.State();
        list.open = true; list.enabled = true;
        list.networks = List.of(new PodWifiBrowser.Network("t1", "Home", 2, -52, true, true, true, 0),
                new PodWifiBrowser.Network("t2", "Office", 2, -70, false, false, true, 0));
        render(folder, "wifi-list", c -> PodWifiBrowser.draw(c, font, list));
        PodWifiBrowser.State armed = list.copy();
        armed.offArmed = true;
        render(folder, "wifi-armed", c -> PodWifiBrowser.draw(c, font, armed));
        PodWifiBrowser.State scanning = list.copy();
        scanning.scanning = true; scanning.busy = true; scanning.scanUntil = android.os.SystemClock.elapsedRealtime() + 5000;
        render(folder, "wifi-scanning", c -> PodWifiBrowser.draw(c, font, scanning));
        PodWifiBrowser.State off = new PodWifiBrowser.State();
        off.open = true; off.enabled = false;
        render(folder, "wifi-off", c -> PodWifiBrowser.draw(c, font, off));
        PodWifiBrowser.State detail = list.copy();
        detail.screen = PodWifiPanel.DETAIL; detail.selected = list.networks.get(0);
        detail.details = new PodWifiDetails.Info(true, -52, 866, 5180, 6, "192.168.1.20");
        Bitmap page = render(folder, "wifi-connected-details", c -> PodWifiBrowser.draw(c, font, detail));
        // The details sit between Connected and Forget network, inside the round screen.
        int rows = count(page, 80, (int) PodWifiPanel.DETAIL_FIRST_BASELINE - 14, 336,
                (int) (PodWifiPanel.DETAIL_FIRST_BASELINE + 4 * PodWifiPanel.DETAIL_STEP), c -> (c & 0xffffff) != 0);
        require(rows > 600, "Detail rows drawn: " + rows);
        page.recycle();
    }

    private static Bitmap render(File folder, String name, Consumer<Canvas> draw) throws Exception {
        Bitmap bitmap = Bitmap.createBitmap(416, 416, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.drawColor(0xff000000);
        draw.accept(canvas);
        save(bitmap, new File(folder, name + ".png"));
        return bitmap;
    }

    // ---- Voice -------------------------------------------------------------------------------------------------------
    private static void expect(String said, String id, boolean display) {
        VoiceCommands.State state = new VoiceCommands.State(display, false, !display, true, Set.of(), "");
        VoiceCommands.Match m = VoiceCommands.match(List.of(said), VoiceCommands.Names.none(), List.of(), state);
        require(m != null && m.exact() && m.command().id().equals(id),
                "“" + said + "” is " + id + ": " + (m == null ? "nothing" : m.command().id() + (m.exact() ? "" : " (close)")));
    }

    private static void voice() {
        for (String said : new String[]{"turn off wi-fi", "turn off wifi", "wi-fi off", "turn off the wi fi", "disable wifi"})
            expect(said, "wifi_off", false);
        for (String said : new String[]{"turn on wi-fi", "wifi on", "enable wi-fi"}) expect(said, "wifi_on", false);
        expect("turn off wifi", "wifi_off", true);
        for (String said : new String[]{"take a screenshot", "screenshot", "take a screen shot", "capture the screen"})
            expect(said, "screenshot", false);
        require(VoiceText.normalize("Turn off Wi-Fi").contains("wifi"), "Wi-Fi as one word");
    }

    // ---- Sound Meter -------------------------------------------------------------------------------------------------
    private static void soundResponse() {
        double[][] expect = {{125, -.3, .3}, {250, -.3, .3}, {500, -.3, .3}, {1000, -.1, .1}, {2000, 4.4, 5.6},
                {3000, 5.3, 6.3}, {4000, 4.8, 5.8}, {6000, 3.2, 4.2}, {8000, 2.0, 3.0}, {16000, -.2, 1.2}};
        for (double[] e : expect) {
            double gain = SoundTrebleBoost.gainDb(48000, e[0]);
            require(gain >= e[1] && gain <= e[2], "Correction at " + (int) e[0] + " Hz: " + gain);
        }
        double peak = 0;
        for (int hz = 500; hz <= 16000; hz += 50) peak = Math.max(peak, SoundTrebleBoost.gainDb(48000, hz));
        require(peak < 6.5, "A gentle lift (at most about 6 dB): " + peak);
        require(Math.abs(SoundTrebleBoost.gainDb(44100, 1000)) < .15 && SoundTrebleBoost.gainDb(44100, 4000) > 4.5,
                "The same at 44.1 kHz");
        require(SoundTrebleBoost.forRate(16000) == null && SoundTrebleBoost.forRate(48000) != null, "Only at 32 kHz and up");
        require(SoundTrebleBoost.amountFor(30f) == 0f && SoundTrebleBoost.amountFor(40f) == 0f
                && Math.abs(SoundTrebleBoost.amountFor(47.5f) - .5f) < .001f && SoundTrebleBoost.amountFor(55f) == 1f
                && SoundTrebleBoost.amountFor(80f) == 1f && SoundTrebleBoost.amountFor(Float.NaN) == 0f, "Auto's rule");
    }

    /** A steady tone through the meter's own measurement. */
    private static float[] level(int hz, double amplitude, boolean auto, int weighting, float offset) {
        SoundMeasurement measurement = new SoundMeasurement(weighting, SoundResponse.FAST);
        measurement.setTrebleBoost(auto);
        short[] buffer = new short[2048];
        long sample = 0;
        SoundMeasurement.Reading reading = null;
        for (int block = 0; block < 150; block++) {  // 6.4 s: Auto has faded in fully (1 s smoothing)
            for (int i = 0; i < buffer.length; i++, sample++)
                buffer[i] = (short) Math.round(amplitude * Math.sin(2d * Math.PI * hz * sample / 48000d) + 40d);
            reading = measurement.update(buffer, buffer.length, 48000, offset);
        }
        return new float[]{reading.db, measurement.highPitchAmount()};
    }

    private static void soundAuto() {
        require(!new SoundMeasurement().trebleBoost(), "The plain measurement stays IEC (off until the meter sets it)");
        float[] loudOff = level(4000, 3000, false, SoundWeighting.Z, 0f), loudAuto = level(4000, 3000, true, SoundWeighting.Z, 0f);
        require(Math.abs(loudAuto[0] - loudOff[0] - 5.3f) < .5f && loudAuto[1] > .99f,
                "A loud 4 kHz tone reads about 5.3 dB higher: " + loudOff[0] + " " + loudAuto[0] + " amount " + loudAuto[1]);
        float[] k1Off = level(1000, 3000, false, SoundWeighting.Z, 0f), k1Auto = level(1000, 3000, true, SoundWeighting.Z, 0f);
        require(Math.abs(k1Auto[0] - k1Off[0]) < .15f, "1 kHz unchanged (calibration still matches): " + k1Off[0] + " " + k1Auto[0]);
        float a = level(4000, 3000, true, SoundWeighting.A, 0f)[0] - level(4000, 3000, false, SoundWeighting.A, 0f)[0];
        require(Math.abs(a - 5.3f) < .5f, "Before A weighting too: " + a);
        float[] quietOff = level(4000, 30, false, SoundWeighting.Z, 0f), quietAuto = level(4000, 30, true, SoundWeighting.Z, 0f);
        require(quietAuto[1] == 0f && Math.abs(quietAuto[0] - quietOff[0]) < .15f,
                "A quiet room (about 30 dB) isn't lifted: " + quietOff[0] + " " + quietAuto[0] + " amount " + quietAuto[1]);
        float[] calibrated = level(4000, 30, true, SoundWeighting.Z, 25f);
        require(calibrated[1] > .99f, "Auto follows the calibrated level (+25 dB): amount " + calibrated[1]);
        float[] middle = level(4000, 30 * Math.pow(10, 17.5 / 20), true, SoundWeighting.Z, 0f);
        require(middle[1] > .35f && middle[1] < .65f, "In between: part of the lift: " + middle[1]);
        SoundMeasurement measurement = new SoundMeasurement(SoundWeighting.Z, SoundResponse.FAST);
        measurement.setTrebleBoost(true);
        short[] buffer = new short[2048];
        for (int i = 0; i < buffer.length; i++) buffer[i] = (short) Math.round(3000d * Math.sin(2d * Math.PI * 4000 * i / 48000d));
        require(Float.isFinite(measurement.update(buffer, buffer.length, 48000, 0f).maximumDb), "A reading");
        // A loud start (or a reset) fades the lift in over its 1 s smoothing instead of jumping straight to all of it.
        float firstAmount = measurement.highPitchAmount();
        require(firstAmount > 0f && firstAmount < .1f, "Auto fades in after a start: " + firstAmount);
        measurement.update(buffer, buffer.length, 48000, 0f);
        require(measurement.highPitchAmount() > firstAmount && measurement.highPitchAmount() < .2f,
                "Then keeps coming in: " + measurement.highPitchAmount());
        measurement.setTrebleBoost(false);
        require(measurement.highPitchAmount() == 0f, "Off: no lift");
        SoundMeasurement.Reading after = measurement.update(buffer, buffer.length, 48000, 0f);
        require(Math.abs(after.maximumDb - after.db) < .01f, "Switching starts min/max over");
    }

    private static void soundReadingText() {
        Locale was = Locale.getDefault();
        try {
            Locale.setDefault(Locale.US);
            String[] p = SoundReadingText.parts(65.34f);
            require("65".equals(p[0]) && ".3".equals(p[1]), "65.3: " + p[0] + "|" + p[1]);
            p = SoundReadingText.parts(9.96f);
            require("10".equals(p[0]) && ".0".equals(p[1]), "Rounding carries: " + p[0] + p[1]);
            require("—".equals(SoundReadingText.parts(Float.NaN)[0]) && "".equals(SoundReadingText.parts(Float.NaN)[1]),
                    "No reading");
            require("102.5".equals(SoundReadingText.text(102.5f)), "Three digits");
            Locale.setDefault(Locale.GERMANY);
            p = SoundReadingText.parts(65.34f);
            require("65".equals(p[0]) && ",3".equals(p[1]), "The locale's separator: " + p[0] + p[1]);
        } finally {
            Locale.setDefault(was);
        }
    }

    private static void soundSettings(Context app) throws Exception {
        float mid = (SoundMeterLayout.CHOICE_TOP + SoundMeterLayout.CHOICE_BOTTOM) / 2f;
        float rl = SoundMeterLayout.SOUND_RESPONSE_LEFT, rr = SoundMeterLayout.SOUND_RESPONSE_RIGHT;
        float pl = SoundMeterLayout.PITCH_LEFT, pr = SoundMeterLayout.PITCH_RIGHT;
        require(SoundMeterLayout.settingsActionAt(rl + (rr - rl) * .25f, mid) == SoundMeterLayout.ACTION_RESPONSE_SLOW
                && SoundMeterLayout.settingsActionAt(rl + (rr - rl) * .75f, mid) == SoundMeterLayout.ACTION_RESPONSE_FAST,
                "Slow / Fast on the left");
        require(SoundMeterLayout.settingsActionAt(pl + (pr - pl) * .25f, mid) == SoundMeterLayout.ACTION_PITCH_AUTO
                && SoundMeterLayout.settingsActionAt(pl + (pr - pl) * .75f, mid) == SoundMeterLayout.ACTION_PITCH_OFF,
                "Auto / Off on the right");
        require(SoundMeterLayout.settingsActionAt((rr + pl) / 2f, mid) == 0, "Nothing between them");
        require(SoundMeterLayout.isAction(SoundMeterLayout.ACTION_PITCH_AUTO) && SoundMeterLayout.isAction(SoundMeterLayout.ACTION_PITCH_OFF),
                "Meter Settings actions");
        require(rr <= pl && pr <= 356f && rl >= 60f, "The two choices fit side by side");
        boolean was = AppPreferences.isSoundMeterTrebleBoost(app);
        try {
            app.getSharedPreferences("inair_os_toolkit", Context.MODE_PRIVATE).edit()
                    .remove(AppPreferences.KEY_SOUND_METER_TREBLE_BOOST).commit();
            require(AppPreferences.isSoundMeterTrebleBoost(app), "Auto by default (and for a 1104 install that never chose)");
            AppPreferences.setSoundMeterTrebleBoost(app, false);
            String backup = new String(SettingsBackup.encode(SettingsBackup.capture(app)), StandardCharsets.UTF_8);
            require(backup.contains(AppPreferences.KEY_SOUND_METER_TREBLE_BOOST), "Backed up under 1104's key");
            AllSettingsCatalog.Row row = AllSettingsCatalog.rows().stream()
                    .filter(r -> "Sound Meter high-pitch correction".equals(r.name())).findFirst().orElse(null);
            require(row != null && "Auto".equals(row.value().defaultLabel()) && "Off".equals(row.current(app))
                    && row.changed(app) && !row.description().isEmpty(), "All settings: Auto / Off");
            AppPreferences.setSoundMeterTrebleBoost(app, true);
            require("Auto".equals(row.current(app)) && !row.changed(app), "Auto is the default");
            var found = SettingsSearch.search("high pitch correction");
            require(found.stream().anyMatch(e -> e.title().equals("Sound Meter high-pitch correction")) && row.foundIn(found),
                    "The main search and All settings find it");
            for (String word : new String[]{"treble", "high pitch boost", "whistle"})
                require(SettingsSearch.search(word).stream().anyMatch(e -> e.title().equals("Sound Meter high-pitch correction")),
                        "“" + word + "” finds it");
        } finally {
            AppPreferences.setSoundMeterTrebleBoost(app, was);
        }
        require(UtilitiesSettingsView.SOUND_NOTE.contains("high-pitched sounds")
                && UtilitiesSettingsView.SOUND_NOTE.contains("at the sound"), "The Utilities note");
        require("Whistles, hiss and beeps still read low".equals(SoundMeterLayout.PITCH_NOTE), "The Meter Settings note");
    }

    private static PodWidgetDeckActivity.DeckState sound(int mode, float db) {
        float nan = Float.NaN;
        return new PodWidgetDeckActivity.DeckState(0, 0L, false, 1, mode, nan, nan, nan,
                android.hardware.SensorManager.SENSOR_STATUS_UNRELIABLE, false, false, 0f, false,
                db, db - 4f, db + 6f, 0, true, false, nan, nan, nan, nan,
                android.hardware.SensorManager.SENSOR_STATUS_UNRELIABLE, nan, nan, nan);
    }

    private static void soundPreviews(Context app, File folder) throws Exception {
        PodWidgetDeckActivity.DeckState reading = sound(3, 65.34f);
        save(PodWidgetDeckActivity.renderPageBitmap(app, new String[0], "", reading, 3), new File(folder, "sound-reading.png"));
        for (boolean auto : new boolean[]{true, false}) {
            PodWidgetDeckActivity.DeckState settings = sound(PodWidgetDeckWindowView.MODE_SOUND_SETTINGS, 65.3f)
                    .withSoundSettings(SoundResponse.SLOW, 2f, 65.3f).withSoundHighPitch(auto);
            Bitmap page = PodWidgetDeckActivity.renderPageBitmap(app, new String[0], "", settings, 3);
            // The chosen cell of HIGH PITCH: Auto (left) or Off (right).
            int l = (int) SoundMeterLayout.PITCH_LEFT, r = (int) SoundMeterLayout.PITCH_RIGHT, m = (l + r) / 2;
            int t = (int) SoundMeterLayout.CHOICE_TOP, b = (int) SoundMeterLayout.CHOICE_BOTTOM;
            java.util.function.IntPredicate lit = c -> Color.blue(c) > 120 && Color.blue(c) > Color.red(c) + 30;
            int left = count(page, l + 4, t + 2, m - 2, b - 2, lit), right = count(page, m + 2, t + 2, r - 4, b - 2, lit);
            require(auto ? left > right : right > left, (auto ? "Auto" : "Off") + " shown chosen: " + left + " vs " + right);
            save(page, new File(folder, "meter-settings-" + (auto ? "auto" : "off") + ".png"));
        }
    }

    // ---- The app's Untested devices card -----------------------------------------------------------------------------
    private static void untestedLabels(Instrumentation test, Context app) throws Exception {
        Activity page = test.startActivitySync(new Intent(app, TvRemoteSetupActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            test.waitForIdleSync();
            String result = onMain(test, () -> {
                View root = page.getWindow().getDecorView();
                List<TextView> labels = new ArrayList<>();
                collect(root, labels);
                TextView card = null;
                List<String> found = new ArrayList<>();
                for (TextView t : labels) {
                    if (LgRemotePanel.UNTESTED.contentEquals(t.getText())) card = t;
                    if (t.isAccessibilityHeading()) found.add(t.getText().toString());
                }
                if (card == null) return "No Untested devices card";
                for (String name : new String[]{TvSetup.Brand.APPLE_TV.title, TvSetup.Brand.ROKU.title, TvSetup.Brand.VIZIO.title}) {
                    TextView label = null;
                    for (TextView t : labels) if (t.isAccessibilityHeading() && name.contentEquals(t.getText())) label = t;
                    if (label == null) return "No label for " + name + " in " + found;
                    if (label.getParent() != card.getParent()) return name + " isn't inside the Untested devices card";
                    if (!(label.getTextSize() < card.getTextSize())) return name + "'s label isn't smaller than the card's title";
                }
                return "";
            });
            require(result.isEmpty(), result);
        } finally {
            test.runOnMainSync(page::finish);
        }
    }

    private static void collect(View view, List<TextView> out) {
        if (view instanceof TextView t && !(view instanceof android.widget.Button)) out.add(t);
        if (view instanceof ViewGroup g) for (int i = 0; i < g.getChildCount(); i++) collect(g.getChildAt(i), out);
    }

    private static void save(Bitmap image, File file) throws Exception {
        try (FileOutputStream out = new FileOutputStream(file)) {
            require(image.compress(Bitmap.CompressFormat.PNG, 100, out), "PNG");
        }
    }
}
