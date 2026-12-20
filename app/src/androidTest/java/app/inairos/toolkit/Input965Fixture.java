package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.os.SystemClock;
import android.view.View;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The keys are always offered without letter
 * keys, a center tap acts at once, a device paired before 965 gets a Re-pair button on the key mode's screen, the Pod's
 * settings have Trackpad · Air mouse · Reader tabs (opening on the current mode's tab), and each paired device keeps
 * the mode last used with it. 964's keys switch and single-tap OK are retired (backups still import).
 */
final class Input965Fixture {
    private final Instrumentation inst;
    private final Context context;
    private int checks;

    private Input965Fixture(Instrumentation inst) {
        this.inst = inst;
        this.context = inst.getTargetContext();
    }

    static int run(Instrumentation inst) throws Exception {
        Input965Fixture f = new Input965Fixture(inst);
        f.descriptor();
        f.recognizer();
        f.retired();
        f.repairFace();
        f.otherPopups();
        SharedPreferences devices = f.context.getSharedPreferences(BluetoothMouseSettings.DEVICE_MODES, Context.MODE_PRIVATE);
        SharedPreferences prefs = f.context.getSharedPreferences(BluetoothMouseSettings.STORE, Context.MODE_PRIVATE);
        Map<String, ?> devicesBefore = new HashMap<>(devices.getAll());
        Map<String, ?> prefsBefore = new HashMap<>(prefs.getAll());
        try {
            f.deviceModes();
            java.util.concurrent.FutureTask<Void> reconnect = new java.util.concurrent.FutureTask<>(f::reconnectModes, null);
            inst.runOnMainSync(reconnect);
            reconnect.get();
            for (String query : List.of("paired receiver", "reconnect")) {
                var found = SettingsSearch.search(query);
                f.check(found.stream().anyMatch(e -> "Bluetooth Input start in".equals(e.title())),
                        "Main search finds the per-device setting");
                f.check(AllSettingsCatalog.rows().stream().anyMatch(r -> "Bluetooth Input start in".equals(r.name()) && r.foundIn(found)),
                        "All settings finds the per-device setting");
            }
            f.tabs();
        } finally {
            SharedPreferences.Editor edit = devices.edit().clear();
            for (Map.Entry<String, ?> e : devicesBefore.entrySet()) {
                if (e.getValue() instanceof Integer i) edit.putInt(e.getKey(), i);
                else if (e.getValue() instanceof String s) edit.putString(e.getKey(), s);
            }
            edit.commit();
            SharedPreferences.Editor p = prefs.edit();
            for (String key : new String[]{BluetoothMouseSettings.MODE, BluetoothMouseSettings.START, BluetoothMouseSettings.READER_KEYS,
                    BluetoothMouseSettings.RETIRED_KEYS, BluetoothMouseSettings.RETIRED_DPAD_OK}) {
                Object value = prefsBefore.get(key);
                if (value == null) p.remove(key);
                else if (value instanceof Integer i) p.putInt(key, i);
                else if (value instanceof Boolean b) p.putBoolean(key, b);
            }
            p.commit();
        }
        return f.checks;
    }

    private void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        checks++;
    }

    // ---- Keyboard report map ----

    private static int find(byte[] data, int[] pattern) {
        outer:
        for (int i = 0; i + pattern.length <= data.length; i++) {
            for (int j = 0; j < pattern.length; j++) if ((data[i + j] & 0xFF) != pattern[j]) continue outer;
            return i;
        }
        return -1;
    }

    private void descriptor() {
        byte[] mouse = BluetoothMouseAttributes.reportMap(false), keys = BluetoothMouseAttributes.reportMap(true);
        check(keys.length > mouse.length, "The key layout adds to the mouse's report map");
        for (int i = 0; i < mouse.length; i++) if (mouse[i] != keys[i]) throw new AssertionError("The mouse part is unchanged at " + i);
        checks++;
        check(BluetoothMouseAttributes.KEYBOARD_MIN_USAGE == 0x28 && BluetoothMouseAttributes.KEYBOARD_MAX_USAGE == 0x65,
                "965: the keyboard's keys are Enter (0x28) up to Menu (0x65)");
        check(find(keys, new int[]{0x15, 0x00, 0x25, 0x65, 0x05, 0x07, 0x19, 0x00, 0x29, 0x65}) > mouse.length,
                "The default keyboard advertises letters and digits from the first pairing");
        int K = BluetoothMouseReportQueue.KEYBOARD;
        check(!BluetoothMouseReportQueue.validKey(K, 0x04) && !BluetoothMouseReportQueue.validKey(K, 0x1D)
                && !BluetoothMouseReportQueue.validKey(K, 0x27), "A letter or digit key is refused");
        check(BluetoothMouseReportQueue.validKey(K, 0x28) && BluetoothMouseReportQueue.validKey(K, 0x65)
                && !BluetoothMouseReportQueue.validKey(K, 0x66), "Enter through Menu are accepted");
        for (int usage : new int[]{BluetoothKeyGestures.KEY_ENTER, BluetoothKeyGestures.KEY_PAGE_UP, BluetoothKeyGestures.KEY_PAGE_DOWN,
                BluetoothKeyGestures.KEY_RIGHT, BluetoothKeyGestures.KEY_LEFT, BluetoothKeyGestures.KEY_DOWN,
                BluetoothKeyGestures.KEY_UP, BluetoothKeyGestures.KEY_MENU})
            check(BluetoothMouseReportQueue.validKey(K, usage), "Every key a mode sends is declared: " + Integer.toHexString(usage));
    }

    // ---- One tap ----

    private void recognizer() {
        Input964Fixture.Rec r = new Input964Fixture.Rec();
        BluetoothKeyGestures g = new BluetoothKeyGestures(r);
        g.setMode(BluetoothInputMode.DPAD, 0L);
        g.configure(false);
        g.frame(10_000, new int[]{1}, new float[]{208}, new float[]{208});
        g.frame(10_700, new int[0], new float[0], new float[0]);
        check(g.armed(10_800) == BluetoothKeyGestures.ARMED_HOLD, "A first hold arms Back");
        g.frame(11_000, new int[]{1}, new float[]{208}, new float[]{208});
        g.frame(11_080, new int[0], new float[0], new float[0]);
        check(r.events.equals(List.of("K28")) && g.armed(11_100) == BluetoothKeyGestures.ARMED_NONE,
                "A tap after an armed hold is OK, and Back is no longer waiting: " + r.events);
        r.events.clear();
        g.frame(12_000, new int[]{1}, new float[]{208}, new float[]{208});
        g.frame(12_700, new int[0], new float[0], new float[0]);
        g.frame(13_000, new int[]{1}, new float[]{208}, new float[]{208});
        g.frame(13_700, new int[0], new float[0], new float[0]);
        check(r.events.equals(List.of("C224")), "Back stays hold, release, hold again (a single hold is easy to do by accident)");
        for (int mode = BluetoothInputMode.DPAD; mode <= BluetoothInputMode.READER; mode++) {
            Input964Fixture.Rec rec = new Input964Fixture.Rec();
            BluetoothKeyGestures one = new BluetoothKeyGestures(rec);
            one.setMode(mode, 0L);
            one.frame(10_000, new int[]{1}, new float[]{240}, new float[]{190});
            one.frame(10_090, new int[0], new float[0], new float[0]);
            check(rec.events.size() == 1 && rec.haptics == 1, "965: one tap anywhere in the center acts once: mode " + mode);
        }
    }

    // ---- 964's settings retired ----

    @SuppressWarnings("unchecked")
    private void retired() throws Exception {
        Field retiredField = SettingsBackup.class.getDeclaredField("RETIRED");
        retiredField.setAccessible(true);
        Set<String> retired = (Set<String>) retiredField.get(null);
        check(retired.contains(BluetoothMouseSettings.STORE + "/" + BluetoothMouseSettings.RETIRED_KEYS)
                && retired.contains(BluetoothMouseSettings.STORE + "/" + BluetoothMouseSettings.RETIRED_DPAD_OK),
                "A 964 backup with the keys switch or single-tap OK still imports (both skipped)");
        Field specsField = SettingsBackup.class.getDeclaredField("SPECS");
        specsField.setAccessible(true);
        Map<?, ?> specs = (Map<?, ?>) specsField.get(null);
        for (Object key : specs.keySet())
            check(!String.valueOf(key).startsWith(BluetoothMouseSettings.DEVICE_MODES + "/"),
                    "Each device's last mode stays on the Pod (addresses): " + key);
        check(specs.containsKey(BluetoothMouseSettings.STORE + "/" + BluetoothMouseSettings.READER_KEYS),
                "Reader's page keys are still backed up");
        SharedPreferences prefs = context.getSharedPreferences(BluetoothMouseSettings.STORE, Context.MODE_PRIVATE);
        boolean keys = prefs.contains(BluetoothMouseSettings.RETIRED_KEYS), ok = prefs.contains(BluetoothMouseSettings.RETIRED_DPAD_OK);
        boolean keysValue = prefs.getBoolean(BluetoothMouseSettings.RETIRED_KEYS, false);
        int okValue = prefs.getInt(BluetoothMouseSettings.RETIRED_DPAD_OK, 0);
        boolean pageKeys = BluetoothMouseSettings.readerPageKeys(context);
        prefs.edit().putBoolean(BluetoothMouseSettings.RETIRED_KEYS, true).putInt(BluetoothMouseSettings.RETIRED_DPAD_OK, 1).commit();
        BluetoothMouseSettings.setReaderPageKeys(context, true);
        SystemClock.sleep(150L);
        check(!prefs.contains(BluetoothMouseSettings.RETIRED_KEYS) && !prefs.contains(BluetoothMouseSettings.RETIRED_DPAD_OK)
                && BluetoothMouseSettings.readerPageKeys(context), "Saving Reader's setting clears 964's leftovers");
        SharedPreferences.Editor back = prefs.edit();
        if (keys) back.putBoolean(BluetoothMouseSettings.RETIRED_KEYS, keysValue);
        if (ok) back.putInt(BluetoothMouseSettings.RETIRED_DPAD_OK, okValue);
        back.putInt(BluetoothMouseSettings.READER_KEYS, pageKeys ? BluetoothMouseSettings.READER_PAGE_KEYS : BluetoothMouseSettings.READER_ARROWS);
        back.commit();
    }

    // ---- The Re-pair button ----

    private BluetoothMouseUiState connected(int mode) {
        return new BluetoothMouseUiState("Living room TV", "Connected", "", "Disconnect", true, false, false, true, false,
                new String[0], -1, false, false, 0, -1, false, 0, true, "", -1, BluetoothMouseUiState.RADIO_ON, false,
                false, BluetoothMainButtonPolicy.Kind.NONE, mode, false, false);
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
    private static boolean amber(int c) { return Color.red(c) > 170 && Color.green(c) > 110 && Color.blue(c) < 110; }
    /** The accent cyan (72,201,231), not the blue-grey secondary ink the greyed icon uses. */
    private static boolean cyan(int c) { return Color.blue(c) - Color.red(c) > 80 && Color.green(c) - Color.red(c) > 60; }
    private static boolean bright(int c) { return Color.red(c) + Color.green(c) + Color.blue(c) >= 480; }

    private void repairFace() throws Exception {
        float[] b = BluetoothMouseLayout.repairRect();
        for (float[] corner : new float[][]{{b[0], b[1]}, {b[2], b[1]}, {b[0], b[3]}, {b[2], b[3]}})
            check(BluetoothMouseLayout.insideSafeCircle(corner[0], corner[1]), "The Re-pair button is inside the round screen");
        check(b[1] > 262f && b[3] - b[1] >= 40f && b[2] - b[0] >= 140f, "...below the explanation, 40 px tall and wide");
        check(BluetoothMouseLayout.onRepair((b[0] + b[2]) / 2f, (b[1] + b[3]) / 2f) && !BluetoothMouseLayout.onRepair(208f, 212f),
                "Its tap area is the button, not the face's center");
        SafeBitmapText font = SafeBitmapText.get(context);
        check(font.width(BluetoothMouseArtwork.REPAIR_CONFIRM, 13f, true) <= b[2] - b[0] - 16f, "Tap again to re-pair fits the button");
        for (int mode = BluetoothInputMode.DPAD; mode <= BluetoothInputMode.READER; mode++) {
            BluetoothMouseUiState s = connected(mode).withInput(null, BluetoothMouseUiState.KEYS_REPAIR, 0, false);
            check(BluetoothMouseArtwork.REPAIR_HINT.contains("Re-pair") && font.width(BluetoothMouseArtwork.REPAIR_HINT, 13f, true) <= 300f
                            && font.width(BluetoothMouseArtwork.REPAIR_REASON, 11f, false) <= 280f,
                    "The face says why: mode " + mode);
            Bitmap face = render(s);
            check(count(face, (int) b[0] + 20, (int) b[1] + 10, (int) b[2] - 20, (int) b[3] - 10, Input965Fixture::bright) > 20,
                    "The button's label is drawn: mode " + mode);
            check(count(face, 168, 140, 248, 206, Input965Fixture::cyan) == 0, "...and the mode's icon is greyed: mode " + mode);
            check(count(face, 70, 224, 346, 244, Input965Fixture::amber) > 30, "...with one amber line: mode " + mode);
            if (mode == BluetoothInputMode.DPAD) save(face, "input-965-repair");
        }
        BluetoothMouseUiState confirm = connected(BluetoothInputMode.MEDIA).withInput(null, BluetoothMouseUiState.KEYS_REPAIR, 0, true);
        check(confirm.repairConfirm, "The first tap asks for a second");
        Bitmap c = render(confirm);
        check(count(c, (int) b[0], (int) b[1] + 2, (int) b[2], (int) b[1] + 6, Input965Fixture::amber) > 4,
                "...with an amber outline");
        save(c, "input-965-repair-confirm");
        check(!connected(BluetoothInputMode.MEDIA).withInput(null, BluetoothMouseUiState.KEYS_OK, 0, true).repairConfirm,
                "No confirmation when keys already work");
    }

    // ---- Each device's last mode ----

    private void deviceModes() {
        SharedPreferences devices = context.getSharedPreferences(BluetoothMouseSettings.DEVICE_MODES, Context.MODE_PRIVATE);
        devices.edit().clear().commit();
        String tv = "aa:bb:cc:dd:ee:01", pc = "AA:BB:CC:DD:EE:02";
        check(BluetoothMouseSettings.deviceMode(context, tv) == -1, "A new device has no saved mode");
        BluetoothMouseSettings.setDeviceMode(context, tv, BluetoothInputMode.DPAD);
        BluetoothMouseSettings.setDeviceMode(context, pc, BluetoothInputMode.TRACKPAD);
        check(BluetoothMouseSettings.deviceMode(context, "AA:BB:CC:DD:EE:01") == BluetoothInputMode.DPAD
                && BluetoothMouseSettings.deviceMode(context, pc) == BluetoothInputMode.TRACKPAD,
                "Each device keeps its own mode (a TV in D-pad, a PC in Trackpad)");
        BluetoothMouseSettings.setDeviceMode(context, "not an address", BluetoothInputMode.MEDIA);
        BluetoothMouseSettings.setDeviceMode(context, tv, BluetoothInputMode.COUNT);
        BluetoothMouseSettings.setDeviceMode(context, tv, -2);
        check(BluetoothMouseSettings.deviceMode(context, "not an address") == -1
                && BluetoothMouseSettings.deviceMode(context, tv) == BluetoothInputMode.DPAD, "Bad addresses and modes are ignored");
        devices.edit().putInt("AA:BB:CC:DD:EE:03", 99).commit();
        check(BluetoothMouseSettings.deviceMode(context, "AA:BB:CC:DD:EE:03") == -1, "A damaged saved mode reads as none");
        BluetoothMouseSettings.forgetDeviceMode(context, tv);
        check(BluetoothMouseSettings.deviceMode(context, tv) == -1, "Removing a device forgets its mode");
        devices.edit().clear().commit();
        for (int i = 0; i < 32; i++) BluetoothMouseSettings.setDeviceMode(context, String.format("AA:BB:CC:DD:%02X:00", i), i % 6);
        BluetoothMouseSettings.setDeviceMode(context, "AA:BB:CC:DD:00:00", BluetoothInputMode.READER);
        check(BluetoothMouseSettings.deviceMode(context, "AA:BB:CC:DD:00:00") == BluetoothInputMode.READER,
                "Updating a known device never drops the others");
        BluetoothMouseSettings.setDeviceMode(context, "AA:BB:CC:DD:EE:FF", BluetoothInputMode.VOLUME);
        check(BluetoothMouseSettings.deviceMode(context,"AA:BB:CC:DD:00:00")==BluetoothInputMode.READER,
                "A 33rd receiver retains the recently used receiver");
        check(BluetoothMouseSettings.deviceMode(context,"AA:BB:CC:DD:01:00")==-1 &&
                BluetoothMouseSettings.deviceMode(context,"AA:BB:CC:DD:EE:FF")==BluetoothInputMode.VOLUME,
                "Only the least recently used receiver is replaced");
        for (int i=2;i<32;i++)
            check(BluetoothMouseSettings.deviceMode(context,String.format(java.util.Locale.ROOT,"AA:BB:CC:DD:%02X:00",i))==i%6,
                    "The other receivers retain their choices");
        devices.edit().clear().commit();
    }

    private void reconnectModes() {
        String tv="AA:BB:CC:DD:EE:01", pc="AA:BB:CC:DD:EE:02";
        SharedPreferences devices=context.getSharedPreferences(BluetoothMouseSettings.DEVICE_MODES,Context.MODE_PRIVATE);
        devices.edit().putInt(tv,BluetoothInputMode.DPAD).putInt(pc,BluetoothInputMode.TRACKPAD).apply();
        BluetoothMouseSettings.setStartMode(context,BluetoothMouseSettings.START_LAST);
        Set<String> bonded=new java.util.HashSet<>(Set.of(tv,pc));
        BluetoothMouseController controller=new BluetoothMouseController(context,new BluetoothMouseController.Host(){
            public void changed() {}
            public void settings(boolean guide) { throw new AssertionError("Unexpected settings"); }
            public boolean prepareConnection() { throw new AssertionError("Unexpected radio request"); }
        }, state -> bonded.contains(state.host.address));
        try {
            Field selected=BluetoothMouseController.class.getDeclaredField("selectedAddress");
            selected.setAccessible(true);
            var host=BluetoothMouseTransport.Host.class.getDeclaredConstructor(String.class,String.class);
            var state=BluetoothMouseTransport.Snapshot.class.getDeclaredConstructor(long.class,
                    BluetoothMouseTransport.State.class,String.class,BluetoothMouseTransport.Host.class,boolean.class);
            host.setAccessible(true); state.setAccessible(true);
            var tvHost=host.newInstance(tv,"TV"); var pcHost=host.newInstance(pc,"Computer");
            var tvReady=state.newInstance(1L,BluetoothMouseTransport.State.READY,"",tvHost,false);
            var pcReady=state.newInstance(2L,BluetoothMouseTransport.State.READY,"",pcHost,false);
            selected.set(controller,tv);
            controller.acceptInputState(tvReady);
            check(controller.inputMode()==BluetoothInputMode.DPAD,"Restore the legacy TV choice on readiness");
            controller.setInputMode(BluetoothInputMode.READER);
            selected.set(controller,pc);
            controller.setInputMode(BluetoothInputMode.MEDIA);
            check(BluetoothMouseSettings.deviceMode(context,tv)==BluetoothInputMode.READER,"Selection changes stop writes to the previous receiver");
            controller.acceptInputState(pcReady);
            check(controller.inputMode()==BluetoothInputMode.TRACKPAD,"The second receiver opens its own mode immediately");
            selected.set(controller,tv);
            controller.acceptInputState(state.newInstance(3L,BluetoothMouseTransport.State.READY,"",tvHost,false));
            check(controller.inputMode()==BluetoothInputMode.READER,"Returning to the TV restores the new selection");
            BluetoothMouseSettings.setStartMode(context,BluetoothInputMode.MEDIA);
            controller.acceptInputState(state.newInstance(4L,BluetoothMouseTransport.State.READY,"",tvHost,false));
            check(controller.inputMode()==BluetoothInputMode.MEDIA && BluetoothMouseSettings.deviceMode(context,tv)==BluetoothInputMode.READER,
                    "A fixed start mode takes precedence without overwriting the remembered mode");
            controller.setInputMode(BluetoothInputMode.VOLUME);
            controller.acceptInputState(state.newInstance(4L,BluetoothMouseTransport.State.READY,"",tvHost,false));
            check(controller.inputMode()==BluetoothInputMode.VOLUME,"Repeated readiness leaves the user's selection alone");
            controller.acceptInputState(state.newInstance(5L,BluetoothMouseTransport.State.OFF,"",null,false));
            controller.setInputMode(BluetoothInputMode.DPAD);
            check(BluetoothMouseSettings.deviceMode(context,tv)==BluetoothInputMode.VOLUME,"Disconnected changes cannot affect the last receiver");
            BluetoothMouseSettings.setStartMode(context,BluetoothMouseSettings.START_LAST);
            controller.acceptInputState(state.newInstance(6L,BluetoothMouseTransport.State.READY,"",tvHost,false));
            bonded.remove(tv);
            BluetoothMouseSettings.forgetDeviceMode(context,tv);
            controller.setInputMode(BluetoothInputMode.READER);
            controller.acceptInputState(state.newInstance(7L,BluetoothMouseTransport.State.READY,"",tvHost,false));
            check(BluetoothMouseSettings.deviceMode(context,tv)==-1,"A stale ready state cannot recreate a removed receiver's preference");
            selected.set(controller,pc);
            bonded.remove(pc);
            var retryReady=state.newInstance(8L,BluetoothMouseTransport.State.READY,"",pcHost,false);
            controller.acceptInputState(retryReady);
            check(controller.inputMode()==BluetoothInputMode.READER,"Unverified readiness leaves the mode alone");
            bonded.add(pc);
            controller.acceptInputState(retryReady);
            check(controller.inputMode()==BluetoothInputMode.TRACKPAD,"Verified readiness in the same session restores the receiver's choice");
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        } finally { controller.close(); }
    }

    // ---- The Pod settings' tabs ----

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

    /** The pairing popup's Reject and Match, and Wireless debugging's drawn buttons, are compact too. */
    private void otherPopups() throws Exception {
        float[][] r = new float[2][];
        inst.runOnMainSync(() -> {
            Context visual = PodUi.podBitmapContext(PodWindowHost.podVisualContext(context));
            PodBluetoothPairingLayout pairing = new PodBluetoothPairingLayout(visual, true, "Desk PC", "123456", () -> { }, () -> { });
            int exact = View.MeasureSpec.makeMeasureSpec(416, View.MeasureSpec.EXACTLY);
            pairing.root.measure(exact, exact);
            pairing.root.layout(0, 0, 416, 416);
            r[0] = rectIn(pairing.root.findViewWithTag("bluetooth-pairing-reject"), pairing.root);
            r[1] = rectIn(pairing.root.findViewWithTag("bluetooth-pairing-accept"), pairing.root);
            Bitmap shot = Bitmap.createBitmap(416, 416, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(shot);
            canvas.drawColor(Color.BLACK);
            pairing.root.draw(canvas);
            try { save(shot, "input-965-pairing"); } catch (java.io.IOException e) { throw new RuntimeException(e); }
        });
        check(r[0][3] - r[0][1] <= 36 && r[1][3] - r[1][1] <= 36 && r[0][3] - r[0][1] >= 34,
                "Pairing's Reject and Match are 36 px: " + (r[0][3] - r[0][1]));
        check(r[0][3] <= 358, "...and stay inside the card");

        PodDebuggingWidget.State s = new PodDebuggingWidget.State();
        s.available = true; s.enabled = 1; s.ip = "192.168.1.20"; s.port = 37000; s.portKnown = true;
        Bitmap debugging = Bitmap.createBitmap(416, 416, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(debugging);
        canvas.drawColor(Color.BLACK);
        inst.runOnMainSync(() -> PodDebuggingWidget.draw(context, canvas, s));
        check(count(debugging, 186, 241, 200, 244, c -> c != Color.BLACK) == 0 && count(debugging, 186, 250, 200, 280, c -> c != Color.BLACK) > 20,
                "Wireless debugging's Pair code button is drawn 38 px tall");
        check(PodDebuggingWidget.at(s.shape(), 140, 241) == PodDebuggingWidget.START_PAIR
                && PodDebuggingWidget.at(s.shape(), 276, 289) == PodDebuggingWidget.DEVICES,
                "...with the same touch area as before");
        check(count(debugging, 160, 112, 250, 115, c -> c != Color.BLACK) == 0 && count(debugging, 160, 117, 250, 120, c -> c != Color.BLACK) > 50
                && PodDebuggingWidget.at(s.shape(), 208, 112) == PodDebuggingWidget.TOGGLE, "The Debugging switch row is drawn inside its touch area (966: 34 px), same touch area");
        save(debugging, "input-965-debugging");
    }

    /** 965 (Pod popup buttons were tall, and the tabs nearly touched Done). */
    private void compact(View root, int open, String name) {
        float[][] r = new float[6][];
        int[] heights = new int[4];
        inst.runOnMainSync(() -> {
            View done = root.findViewWithTag("bluetooth-settings-done"), tabs = root.findViewWithTag("bluetooth-settings-tabs");
            View grant = root.findViewWithTag("bluetooth-settings-grant");
            r[0] = rectIn(done, root);
            r[1] = rectIn(tabs, root);
            r[2] = grant.getVisibility() == View.VISIBLE ? rectIn(grant, root) : null;
            View panel = root.findViewWithTag(PodBluetoothSettingsPopup.TAB_TAGS[open] + "-panel");
            View reset = panel.findViewWithTag(open == 1 ? "bluetooth-air-reset" : "bluetooth-mouse-reset");
            View row = panel.findViewWithTag(open == 0 ? "bluetooth-mouse-precision" : open == 1 ? "bluetooth-air-touch" : "bluetooth-reader-pagekeys");
            heights[0] = reset == null || open == 2 ? -1 : reset.getHeight();
            heights[1] = row == null ? -1 : row.getHeight();
        });
        float doneHeight = r[0][3] - r[0][1], tabsHeight = r[1][3] - r[1][1], gap = r[0][1] - r[1][3];
        check(doneHeight >= 30 && doneHeight <= 34, "Done is compact (32 px): " + doneHeight + " " + name);
        check(tabsHeight >= 32 && tabsHeight <= 36, "The tabs are compact (34 px): " + tabsHeight + " " + name);
        check(gap >= 8, "The scrollable settings fit between the tabs and the fixed footer: " + gap + " " + name);
        if (r[2] != null) check(r[2][3] - r[2][1] <= 36, "Allow Nearby devices is compact: " + (r[2][3] - r[2][1]) + " " + name);
        if (heights[0] >= 0) check(heights[0] <= 36, "The reset button is compact: " + heights[0] + " " + name);
        check(heights[1] > 0 && heights[1] <= 42, "The switch row is compact: " + heights[1] + " " + name);
    }

    private static float[] centerIn(View view, View root) {
        float x = view.getWidth() / 2f, y = view.getHeight() / 2f;
        View v = view;
        while (v != root && v != null) {
            x += v.getLeft() - v.getScrollX();
            y += v.getTop() - v.getScrollY();
            v = (View) v.getParent();
        }
        return new float[]{x, y};
    }

    private void waitRender(FakeHost host, int after) {
        for (int i = 0; i < 40 && host.presents <= after; i++) { inst.waitForIdleSync(); SystemClock.sleep(50L); }
    }

    private void tabs() throws Exception {
        check(PodBluetoothSettingsPopup.openingTab(BluetoothInputMode.TRACKPAD) == 0
                && PodBluetoothSettingsPopup.openingTab(BluetoothInputMode.AIR_MOUSE) == 1
                && PodBluetoothSettingsPopup.openingTab(BluetoothInputMode.DPAD) == 0
                && PodBluetoothSettingsPopup.openingTab(BluetoothInputMode.MEDIA) == 0
                && PodBluetoothSettingsPopup.openingTab(BluetoothInputMode.VOLUME) == 0
                && PodBluetoothSettingsPopup.openingTab(BluetoothInputMode.READER) == 2,
                "Settings open on the current mode's tab; modes without settings open on Trackpad");
        SafeBitmapText font = SafeBitmapText.get(context);
        for (String label : PodBluetoothSettingsPopup.TAB_LABELS) check(font.width(label, 13f, true) <= 80f, "Tab label fits: " + label);
        int[] modes = {BluetoothInputMode.TRACKPAD, BluetoothInputMode.AIR_MOUSE, BluetoothInputMode.MEDIA, BluetoothInputMode.READER};
        String[] names = {"trackpad", "air", "media", "reader"};
        for (int m = 0; m < modes.length; m++) {
            int mode = modes[m];
            BluetoothMouseSettings.setInputMode(context, mode);
            FakeHost host = new FakeHost();
            PodBluetoothSettingsPopup[] popup = new PodBluetoothSettingsPopup[1];
            inst.runOnMainSync(() -> popup[0] = new PodBluetoothSettingsPopup(context, new Object(), 1L, 1L, false, host));
            try {
                waitRender(host, 0);
                check(host.png != null, "The settings render: " + names[m]);
                View root = root(popup[0]);
                int open = PodBluetoothSettingsPopup.openingTab(mode);
                boolean[] ok = new boolean[3];
                inst.runOnMainSync(() -> {
                    View tabs = root.findViewWithTag("bluetooth-settings-tabs");
                    ok[0] = tabs instanceof WidgetVisibilityFilter filter && filter.selected() == open;
                    boolean panels = true;
                    for (int i = 0; i < 3; i++) {
                        View panel = root.findViewWithTag(PodBluetoothSettingsPopup.TAB_TAGS[i] + "-panel");
                        panels &= panel != null && (panel.getVisibility() == View.VISIBLE) == (i == open);
                    }
                    ok[1] = panels;
                    View title = root.findViewWithTag("bluetooth-settings-title");
                    ok[2] = title instanceof android.widget.TextView t
                            && PodBluetoothSettingsPopup.SETTINGS_TITLE.equals(String.valueOf(t.getText()).replace(' ', ' '));
                });
                check(ok[0], "Opens on tab " + open + ": " + names[m]);
                check(ok[1], "Only that tab's settings show: " + names[m]);
                check(ok[2], "The title is Settings: " + names[m]);
                compact(root, open, names[m]);
                saveBytes(host.png, "input-965-tabs-" + names[m]);
                if (mode == BluetoothInputMode.MEDIA) tapTab(popup[0], root, host, 2);  // a Pod tap on Reader
            } finally {
                inst.runOnMainSync(() -> popup[0].close());
            }
        }
        // The guide has no tabs and keeps the mode's own title.
        BluetoothMouseSettings.setInputMode(context, BluetoothInputMode.VOLUME);
        FakeHost host = new FakeHost();
        PodBluetoothSettingsPopup[] guide = new PodBluetoothSettingsPopup[1];
        inst.runOnMainSync(() -> guide[0] = new PodBluetoothSettingsPopup(context, new Object(), 1L, 1L, true, host));
        try {
            waitRender(host, 0);
            View root = root(guide[0]);
            boolean[] ok = new boolean[1];
            inst.runOnMainSync(() -> {
                View title = root.findViewWithTag("bluetooth-settings-title");
                ok[0] = root.findViewWithTag("bluetooth-settings-tabs") == null && title instanceof android.widget.TextView t
                        && PodBluetoothSettingsPopup.GUIDE_TITLE.equals(String.valueOf(t.getText()).replace((char) 0xa0, ' '))
                        && guide[0].guideMode() == BluetoothInputMode.VOLUME;  // The mode is in the pill under the title
            });
            check(ok[0], "The guide shows the current mode's gestures, without tabs");
            saveBytes(host.png, "input-965-guide-volume");
        } finally {
            inst.runOnMainSync(() -> guide[0].close());
        }
    }

    /** Drives a tap through the Pod's own touch path (raw frames, as the helper sends them). */
    private void tapTab(PodBluetoothSettingsPopup popup, View root, FakeHost host, int tab) throws Exception {
        float[] at = new float[2];
        inst.runOnMainSync(() -> {
            float[] c = centerIn(root.findViewWithTag(PodBluetoothSettingsPopup.TAB_TAGS[tab]), root);
            at[0] = c[0]; at[1] = c[1];
        });
        check(at[1] > 90f && at[1] < 150f && at[0] > 60f && at[0] < 356f, "The tabs sit under the header: " + at[0] + "," + at[1]);
        int before = host.presents;
        long now = SystemClock.uptimeMillis();
        popup.offer(7, 1, now, true, false, new int[]{3}, new float[]{at[0]}, new float[]{at[1]});
        SystemClock.sleep(40L);
        popup.offer(7, 2, SystemClock.uptimeMillis(), true, false, new int[0], new float[0], new float[0]);
        waitRender(host, before);
        SystemClock.sleep(120L);
        inst.waitForIdleSync();
        boolean[] ok = new boolean[2];
        inst.runOnMainSync(() -> {
            View tabs = root.findViewWithTag("bluetooth-settings-tabs");
            ok[0] = tabs instanceof WidgetVisibilityFilter filter && filter.selected() == tab;
            View panel = root.findViewWithTag(PodBluetoothSettingsPopup.TAB_TAGS[tab] + "-panel");
            View first = root.findViewWithTag(PodBluetoothSettingsPopup.TAB_TAGS[0] + "-panel");
            ok[1] = panel != null && panel.getVisibility() == View.VISIBLE && first != null && first.getVisibility() == View.GONE
                    && root.findViewWithTag("bluetooth-reader-pagekeys") != null;
        });
        check(ok[0], "A tap on the Pod switches tabs");
        check(ok[1], "...and shows that tab's settings (Reader's page keys)");
        saveBytes(host.png, "input-965-tabs-tapped-reader");
    }

    private void save(Bitmap bitmap, String name) throws java.io.IOException {
        int width = context.getResources().getDisplayMetrics().widthPixels;
        try (java.io.FileOutputStream out = new java.io.FileOutputStream(
                new java.io.File(context.getExternalFilesDir(null), name + "-" + width + ".png"))) {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
    }

    private void saveBytes(byte[] png, String name) throws java.io.IOException {
        if (png == null) return;
        int width = context.getResources().getDisplayMetrics().widthPixels;
        try (java.io.FileOutputStream out = new java.io.FileOutputStream(
                new java.io.File(context.getExternalFilesDir(null), name + "-" + width + ".png"))) {
            out.write(png);
        }
    }
}
