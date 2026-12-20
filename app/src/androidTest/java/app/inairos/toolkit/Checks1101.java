package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.view.View;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * 1101 emulator checks. The startup screen gets one more try at opening the widgets when only a focus loss (a
 * notification pop-up, as seen on the Pod after a reboot) ended the first; Pod Wi-Fi's Connect reads Cancel while
 * connecting and stops waiting; each paired Android TV remembers which key its Settings button sends; things you can
 * tap are cyan (the A–Z rail's letters muted cyan, Wi-Fi's Rescan cyan).
 */
final class Checks1101 {
    private Checks1101() { }

    private static void check(boolean ok, String text) { if (!ok) throw new AssertionError(text); }

    static String run(Instrumentation test) {
        Context context = test.getTargetContext().getApplicationContext();
        Throwable[] failure = new Throwable[1];
        test.runOnMainSync(() -> {
            try {
                startupRetry();
                wifiCancel(context);
                settingsButton(context);
                railColors(context);
                rescanColor(context);
                previews(context);
            } catch (Throwable t) { failure[0] = t; }
        });
        if (failure[0] instanceof AssertionError a) throw a;
        if (failure[0] != null) throw new AssertionError(failure[0].toString(), failure[0]);
        return "a focus-only cancel of the startup opening arms one retry for 10 s (not after a touch, not twice, not "
                + "when the screen was left); Wi-Fi's Connect reads Cancel while connecting and Cancel stops waiting; "
                + "the Settings button key is kept per paired TV and forgotten; rail letters muted cyan, Rescan cyan";
    }

    // ---- Startup: one retry after a focus-only cancel ----

    private static Field field(Class<?> type, String name) throws Exception {
        Field f = type.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    private static void startupRetry() throws Exception {
        Class<?> type = Class.forName("app.inairos.toolkit.RootlessWidgetActivity");
        Field cancelling;
        try { cancelling = field(type, "cancellingForFocus"); }
        catch (NoSuchFieldException missing) { throw new AssertionError("No focus retry after a pop-up"); }
        Object screen = type.getDeclaredConstructor().newInstance();
        Field active = field(type, "active"), attempted = field(type, "handoffAttempted"), pending = field(type, "handoffPending");
        Field waiting = field(type, "focusRetryWaiting"), used = field(type, "focusRetryUsed");
        Field ended = field(type, "focusRetryEnded"), main = field(type, "main");
        Method complete = type.getMethod("complete", boolean.class);
        Method endRetry = type.getDeclaredMethod("endFocusRetry");
        endRetry.setAccessible(true);
        try {
            // A focus loss alone ended the opening: one retry waits for focus.
            active.setBoolean(screen, true); attempted.setBoolean(screen, true); pending.setBoolean(screen, true);
            cancelling.setBoolean(screen, true);
            complete.invoke(screen, false);
            check(waiting.getBoolean(screen) && !attempted.getBoolean(screen) && !pending.getBoolean(screen),
                    "A focus-only cancel arms one retry");
            // Focus doesn't come back in time: the window ends and the failure shows.
            ((Runnable) ended.get(screen)).run();
            check(!waiting.getBoolean(screen) && attempted.getBoolean(screen), "The retry window ends without focus");
            // A touch or a volume key ended it: no retry.
            pending.setBoolean(screen, true); cancelling.setBoolean(screen, false);
            complete.invoke(screen, false);
            check(!waiting.getBoolean(screen) && attempted.getBoolean(screen), "No retry after a touch or volume key");
            // The retry was used already: no second one.
            used.setBoolean(screen, true); pending.setBoolean(screen, true); cancelling.setBoolean(screen, true);
            complete.invoke(screen, false);
            check(!waiting.getBoolean(screen) && attempted.getBoolean(screen), "Only one retry");
            // The screen was left (paused): no retry, and a waiting retry is dropped.
            used.setBoolean(screen, false); active.setBoolean(screen, false); pending.setBoolean(screen, true);
            complete.invoke(screen, false);
            check(!waiting.getBoolean(screen) && attempted.getBoolean(screen), "No retry for a screen that was left");
            active.setBoolean(screen, true); pending.setBoolean(screen, true);
            complete.invoke(screen, false);
            check(waiting.getBoolean(screen), "Retry armed again for a fresh focus loss");
            endRetry.invoke(screen);
            check(!waiting.getBoolean(screen) && attempted.getBoolean(screen), "Leaving the screen drops the retry");
            // A touch or volume press while it waits: someone is using the screen, so no retry either.
            pending.setBoolean(screen, true); cancelling.setBoolean(screen, true);
            complete.invoke(screen, false);
            check(waiting.getBoolean(screen), "Retry armed for another focus loss");
            Method input = type.getDeclaredMethod("inputDuringRetryWait");
            input.setAccessible(true);
            input.invoke(screen);
            check(!waiting.getBoolean(screen) && attempted.getBoolean(screen), "A touch or volume key while waiting drops the retry");
            // The focus-loss handler only marks the cancel as focus-only while it runs.
            pending.setBoolean(screen, true); cancelling.setBoolean(screen, false);
            type.getMethod("onWindowFocusChanged", boolean.class).invoke(screen, false);
            check(!cancelling.getBoolean(screen), "The focus-only mark is cleared after the cancel");
        } finally {
            ((android.os.Handler) main.get(screen)).removeCallbacksAndMessages(null);
        }
        check(field(type, "FOCUS_RETRY_MS").getLong(null) == 10_000L, "The retry waits up to 10 s for focus");
    }

    // ---- Pod Wi-Fi: Cancel while connecting ----

    private static void wifiCancel(Context context) {
        List<Consumer<String>> networks = new ArrayList<>(), connects = new ArrayList<>();
        PodWifiController.Access access = new PodWifiController.Access() {
            public void enable(Consumer<String> callback) { }
            public void networks(boolean scan, Consumer<String> callback) { networks.add(callback); }
            public void connect(String token, String password, Consumer<String> callback) { connects.add(callback); }
            public void forget(String token, Consumer<String> callback) { }
        };
        PodWifiController wifi = new PodWifiController(context, access, () -> { });
        try {
            wifi.open();
            check(networks.size() == 1, "Wi-Fi reads its networks");
            networks.get(0).accept("{\"enabled\":true,\"networks\":[{\"token\":\"t1\",\"name\":\"Home\",\"security\":0,"
                    + "\"level\":-50,\"saved\":true,\"connected\":false,\"nearby\":true}]}");
            tap(wifi, PodWifiPanel.ROW);
            check(wifi.snapshot().screen == PodWifiPanel.DETAIL, "A network row opens its page");
            tap(wifi, PodWifiPanel.CONNECT);
            check(wifi.snapshot().screen == PodWifiPanel.CONFIRM, "Connect asks to confirm");
            tap(wifi, PodWifiPanel.CONNECT);
            PodWifiBrowser.State s = wifi.snapshot();
            check(s.connecting && s.busy && s.screen == PodWifiPanel.DETAIL && connects.size() == 1, "Connecting");
            // The Connect button (a saved network's: 100..316 x 235..279) is Cancel now.
            int action = PodWifiPanel.tapAction(s.shape(), 208f, 257f, 208f, 257f);
            check(action == PodWifiPanel.encode(s.revision, PodWifiPanel.CANCEL), "Connect reads Cancel while connecting");
            check(PodWifiPanel.tapAction(s.shape(), 208f, 316f, 208f, 316f) == 0, "Forget can't be tapped while connecting");
            connects.get(0).accept("requested");
            check(wifi.snapshot().connecting, "Still waiting after the request went out");
            // A poll reply that moves no button keeps the revision, so a Cancel in flight still counts.
            PodWifiBrowser.State poll = s.copy();
            int[] shape = poll.shape();
            poll.message = "Waiting for connection…";
            poll.newLayoutUnlessSame(shape);
            check(poll.revision == s.revision, "A reply that moves nothing keeps a press in flight valid");
            poll.networks = List.of();
            poll.newLayoutUnlessSame(shape);
            check(poll.revision == s.revision, "A changed network count doesn't move a details page's buttons");
            poll.connecting = false;
            poll.newLayoutUnlessSame(shape);
            check(poll.revision != s.revision, "A reply that changes the buttons moves on");
            PodWifiBrowser.State rows = s.copy();
            rows.screen = PodWifiPanel.LIST;
            rows.newLayoutUnlessSame(rows.shape());
            check(rows.revision != s.revision, "A list always moves on (its rows can name other networks)");
            wifi.action(action);
            s = wifi.snapshot();
            check(!s.connecting && !s.busy && s.screen == PodWifiPanel.DETAIL && s.message.startsWith("Stopped waiting"),
                    "Cancel stops waiting and says it may still connect");
            int connect = PodWifiPanel.tapAction(s.shape(), 208f, 257f, 208f, 257f);
            check(connect == PodWifiPanel.encode(s.revision, PodWifiPanel.CONNECT), "Connect is back after Cancel");
            // A reply from before the Cancel changes nothing.
            int before = networks.size();
            for (int i = 1; i < before; i++) networks.get(i).accept("{\"enabled\":true,\"networks\":[]}");
            check(wifi.snapshot().message.startsWith("Stopped waiting"), "A late reply is ignored");
        } finally {
            wifi.close();
        }
    }

    private static void tap(PodWifiController wifi, int operation) {
        wifi.action(PodWifiPanel.encode(wifi.snapshot().revision, operation));
    }

    // ---- Settings button key per paired Android TV ----

    private static void settingsButton(Context context) {
        // A fresh device each run: forget() writes in the background and an ended test process can drop that write.
        String key = "tv:checks1101:" + System.nanoTime();
        try {
            check(!TvSettingsButton.sendsMenu(context, key), "Settings key by default");
            check(TvSettingsButton.setSendsMenu(context, key, true) && TvSettingsButton.sendsMenu(context, key),
                    "The Menu key choice is saved");
            check(!TvSettingsButton.sendsMenu(context, "tv:other"), "The choice is per device");
            check(TvSettingsButton.setSendsMenu(context, key, false) && !TvSettingsButton.sendsMenu(context, key),
                    "Back to the Settings key");
            TvSettingsButton.setSendsMenu(context, key, true);
            TvSettingsButton.forget(context, key);
            check(!TvSettingsButton.sendsMenu(context, key), "Forget removes the choice");
            check("Settings key".equals(TvSettingsButton.keyName(false)) && "Menu key".equals(TvSettingsButton.keyName(true)),
                    "Key names");
        } finally {
            TvSettingsButton.setSendsMenu(context, key, false);
            // Leftovers from runs before the fresh key.
            context.getSharedPreferences(TvSettingsButton.STORE, 0).edit().remove("tv:checks1101").commit();
        }
    }

    // ---- Colors: the A–Z rail and Wi-Fi's Rescan ----

    /** Average color of the opaque-enough pixels in a band; {r, g, b, count}. */
    private static int[] average(Bitmap bitmap, int top, int bottom) {
        return average(bitmap, 0, top, bitmap.getWidth(), bottom);
    }

    private static int[] average(Bitmap bitmap, int left, int top, int right, int bottom) {
        long r = 0, g = 0, b = 0; int n = 0;
        for (int y = Math.max(0, top); y < Math.min(bitmap.getHeight(), bottom); y++)
            for (int x = Math.max(0, left); x < Math.min(bitmap.getWidth(), right); x++) {
                int c = bitmap.getPixel(x, y);
                if (Color.alpha(c) < 200) continue;
                r += Color.red(c); g += Color.green(c); b += Color.blue(c); n++;
            }
        return n == 0 ? new int[]{0, 0, 0, 0} : new int[]{(int) (r / n), (int) (g / n), (int) (b / n), n};
    }

    private static void railColors(Context context) {
        DrawerLetterRail rail = new DrawerLetterRail(context, letter -> { });
        rail.setLetters(List.of("#", "A", "B"), List.of("A"), null);
        rail.measure(View.MeasureSpec.makeMeasureSpec(48, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY));
        rail.layout(0, 0, 48, 300);
        Bitmap bitmap = Bitmap.createBitmap(48, 300, Bitmap.Config.ARGB_8888);
        try {
            rail.draw(new Canvas(bitmap));
            int a = (int) rail.centreOf(1), b = (int) rail.centreOf(2);
            int[] withApps = average(bitmap, a - 9, a + 9), without = average(bitmap, b - 9, b + 9);
            check(withApps[3] > 0 && without[3] > 0, "Rail letters drawn");
            check(withApps[2] - withApps[0] > 50 && withApps[1] - withApps[0] > 40, "A letter with apps is muted cyan");
            check(withApps[2] < 200, "Muted, not full cyan");
            check(Math.abs(without[2] - without[0]) < 20, "A letter without apps stays grey");
            // Hovering a letter without apps doesn't light it (tapping it does nothing); a letter with apps lights up.
            hover(rail, b);
            bitmap.eraseColor(0);
            rail.draw(new Canvas(bitmap));
            int[] hoveredWithout = average(bitmap, b - 9, b + 9);
            check(Math.abs(hoveredWithout[2] - hoveredWithout[0]) < 20, "Hovering a letter without apps keeps it grey");
            hover(rail, a);
            bitmap.eraseColor(0);
            rail.draw(new Canvas(bitmap));
            int[] hoveredWith = average(bitmap, a - 9, a + 9);
            check(hoveredWith[2] > withApps[2] + 20, "Hovering a letter with apps lights it cyan");
        } finally {
            bitmap.recycle();
        }
    }

    private static void hover(View view, int y) {
        android.view.MotionEvent event = android.view.MotionEvent.obtain(0, 0, android.view.MotionEvent.ACTION_HOVER_MOVE, 24, y, 0);
        try { view.onHoverEvent(event); } finally { event.recycle(); }
    }

    /** Pictures for review (files/audit/checks1101): Wi-Fi list and connecting, Debugging, the rail. */
    private static void previews(Context context) throws Exception {
        java.io.File folder = new java.io.File(context.getExternalFilesDir(null), "audit/checks1101");
        check(folder.isDirectory() || folder.mkdirs(), "Preview folder");
        SafeBitmapText font = SafeBitmapText.get(context);
        PodWifiBrowser.State list = new PodWifiBrowser.State();
        list.open = true; list.enabled = true;
        list.networks = List.of(new PodWifiBrowser.Network("t1", "Home", 0, -50, true, false, true, 0));
        save(folder, "wifi-list", c -> PodWifiBrowser.draw(c, font, list));
        // Drawn chevrons: the top-left back and the list's page arrows (a second page to go to).
        PodWifiBrowser.State paged = list.copy();
        paged.networks = List.of(list.networks.get(0),
                new PodWifiBrowser.Network("t2", "Office", 3, -60, false, false, true, 0),
                new PodWifiBrowser.Network("t3", "Guest", 0, -70, false, false, true, 0),
                new PodWifiBrowser.Network("t4", "Studio", 3, -75, false, false, true, 0));
        save(folder, "wifi-pages", c -> PodWifiBrowser.draw(c, font, paged));
        PodAccessState access = new PodAccessState();
        access.ready = true; access.running = true; access.authorized = true; access.keySaved = true;
        access.controllerRequested = true; access.position = 2; access.count = 3; access.status = "Shizuku running";
        PodAccessView accessView = new PodAccessView(context, action -> { });
        accessView.setState(access);
        accessView.measure(View.MeasureSpec.makeMeasureSpec(416, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(416, View.MeasureSpec.EXACTLY));
        accessView.layout(0, 0, 416, 416);
        save(folder, "pod-access-pages", accessView::draw);
        PodWifiBrowser.State connecting = list.copy();
        connecting.screen = PodWifiPanel.DETAIL; connecting.selected = list.networks.get(0);
        connecting.busy = true; connecting.connecting = true; connecting.message = "Connecting…";
        save(folder, "wifi-connecting", c -> PodWifiBrowser.draw(c, font, connecting));
        PodDebuggingWidget.State debugging = new PodDebuggingWidget.State();
        debugging.available = true; debugging.enabled = 1; debugging.ip = "192.168.1.20"; debugging.port = 37000;
        save(folder, "debugging", c -> PodDebuggingWidget.draw(context, c, debugging));
        DrawerLetterRail rail = new DrawerLetterRail(context, letter -> { });
        List<String> letters = new ArrayList<>(List.of("#"));
        for (char l = 'A'; l <= 'Z'; l++) letters.add(String.valueOf(l));
        rail.setLetters(letters, List.of("A", "C", "G", "M", "S", "Y"), "M");
        rail.measure(View.MeasureSpec.makeMeasureSpec(48, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(416, View.MeasureSpec.EXACTLY));
        rail.layout(0, 0, 48, 416);
        Bitmap railShot = Bitmap.createBitmap(48, 416, Bitmap.Config.ARGB_8888);
        Canvas railCanvas = new Canvas(railShot);
        railCanvas.drawColor(0xff0b0f14);
        rail.draw(railCanvas);
        write(folder, "rail", railShot);
    }

    private static void save(java.io.File folder, String name, java.util.function.Consumer<Canvas> draw) throws Exception {
        Bitmap bitmap = Bitmap.createBitmap(416, 416, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.drawColor(0xff000000);
        draw.accept(canvas);
        write(folder, name, bitmap);
    }

    private static void write(java.io.File folder, String name, Bitmap bitmap) throws Exception {
        try (java.io.FileOutputStream out = new java.io.FileOutputStream(new java.io.File(folder, name + ".png"))) {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
        } finally {
            bitmap.recycle();
        }
    }

    private static void rescanColor(Context context) {
        PodWifiBrowser.State state = new PodWifiBrowser.State();
        state.open = true; state.enabled = true;
        Bitmap bitmap = Bitmap.createBitmap(416, 416, Bitmap.Config.ARGB_8888);
        try {
            PodWifiBrowser.draw(new Canvas(bitmap), SafeBitmapText.get(context), state);
            // The Rescan word only: since 1105 right-aligned on the status line under the title.
            int r = (int) PodWifiPanel.RESCAN_RIGHT, y = (int) PodWifiPanel.RESCAN_BASELINE;
            int[] rescan = average(bitmap, r - 46, y - 10, r - 2, y);
            check(rescan[3] > 0 && rescan[2] > 200 && rescan[1] > 190 && rescan[0] < 160, "Rescan is cyan");
        } finally {
            bitmap.recycle();
        }
    }
}
