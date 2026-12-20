package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 1118: AC remotes (Midea-family codes made by Toolkit, recognizing a remote, Copy from your remote, Modes and Buttons,
 * the AC and More pages), the IR hub link on Choose a template, device groups (store, the Pod's group menus in Remotes
 * and Bluetooth Input, the app card, backup), and the typing keypad's Prev and Next. The emulator has no blaster or hub.
 */
final class Checks1118 {
    private Checks1118() {}

    static String run(Instrumentation test) throws Exception {
        // First, so exact 1117 fails here: it has no AC codes.
        try {
            Class.forName("app.inairos.toolkit.AcCodes");
        } catch (ClassNotFoundException older) {
            throw new AssertionError("No AC codes");
        }
        Context app = test.getTargetContext();
        File folder = new File(app.getExternalFilesDir(null), "audit/checks1118");
        require(folder.isDirectory() || folder.mkdirs(), "Preview directory");
        SharedPreferences ir = app.getSharedPreferences(IrRemotes.STORE, Context.MODE_PRIVATE);
        SharedPreferences groups = app.getSharedPreferences(DeviceGroups.STORE, Context.MODE_PRIVATE);
        SharedPreferences views = app.getSharedPreferences(DeviceGroups.VIEW_STORE, Context.MODE_PRIVATE);
        SharedPreferences acs = app.getSharedPreferences(IrRemotes.AC_STORE, Context.MODE_PRIVATE);
        String irBefore = ir.getString(IrRemotes.KEY, null);
        Map<String, ?> groupsBefore = groups.getAll(), viewsBefore = views.getAll(), acsBefore = acs.getAll();
        boolean remoteControls = AppPreferences.areRemoteCastControlsEnabled(app);
        boolean requested = AppPreferences.isControllerRequested(app);
        AppPreferences.ControllerState state = AppPreferences.getControllerState(app);
        stopControls(app);
        try {
            ir.edit().remove(IrRemotes.KEY).commit();
            groups.edit().clear().commit();
            views.edit().clear().commit();
            acs.edit().clear().commit();
            int codes = codes();
            int session = session();
            int storage = storage(app);
            int store = groupStore(app);
            int pages = pages(test, app, folder);
            int grouped = groupPages(test, app, folder);
            int bt = bluetooth(test, app, folder);
            int keypad = keypad(test, app, folder);
            int settings = settings(app);
            int card = appCard(test, app, folder);
            return card + " app card checks, " + codes + " AC code checks, " + session + " AC session checks, " + storage + " storage checks, " + store
                    + " group store checks, " + pages + " AC and template page checks, " + grouped + " Pod group checks, "
                    + bt + " Bluetooth group checks, " + keypad + " keypad checks, " + settings + " settings checks";
        } finally {
            if (irBefore == null) ir.edit().remove(IrRemotes.KEY).commit();
            else ir.edit().putString(IrRemotes.KEY, irBefore).commit();
            restore(groups, groupsBefore);
            restore(views, viewsBefore);
            restore(acs, acsBefore);
            AppPreferences.setRemoteCastControlsEnabled(app, remoteControls);
            AppPreferences.setControllerState(app, state);
            AppPreferences.setControllerRequested(app, requested);
        }
    }

    private static void restore(SharedPreferences prefs, Map<String, ?> before) {
        SharedPreferences.Editor e = prefs.edit().clear();
        for (Map.Entry<String, ?> v : before.entrySet()) if (v.getValue() instanceof String s) e.putString(v.getKey(), s);
        e.commit();
    }

    // ----- AC codes -----

    private static int codes() {
        AcCodes.State s = AcCodes.defaults(false);
        require(s.temp() == 24 && s.inUnit(true).temp() == 75, "AC units");
        require(AcCodes.clampTemp(0, false)==16 && AcCodes.clampTemp(90,true)==86, "AC limits");
        require(s.withFan(AcCodes.LOW).withMode(AcCodes.DRY).shownFan().equals(AcCodes.AUTO), "Dry adjusts fan");
        return 3;
    }

    // ----- The AC on a remote page (a fake blaster) -----

    private static final class FakeHost implements IrSession.Host {
        IrRemotes.Remote remote;
        final List<int[]> sent = new ArrayList<>();
        final List<Runnable> delayed = new ArrayList<>();
        IrBlaster.LearnResult learning;
        AcCodes.State saved;
        long now = 1000;
        @Override public IrRemotes.Remote remote() { return remote; }
        @Override public boolean save(IrRemotes.Remote expected, String key, IrCapture capture) {
            remote.codes.put(key, IrCodec.store(capture.pulses())); return true;
        }
        @Override public void send(IrCapture capture) { sent.add(capture.pulses()); }
        @Override public void review(IrRemotes.Remote expected, String key, IrCapture capture, boolean suspect,
                java.util.function.Consumer<IrCapture> decision) { throw new AssertionError("Unexpected replacement"); }
        @Override public void learn(IrBlaster.LearnResult result) { learning = result; }
        @Override public void cancelLearn() { learning = null; }
        @Override public boolean blasterReady() { return true; }
        @Override public String blasterStatus() { return ""; }
        @Override public void redraw() {}
        @Override public void postDelayed(Runnable r, long ms) { delayed.add(r); }
        @Override public void cancel(Runnable r) { delayed.remove(r); }
        @Override public long now() { return now; }
        @Override public AcCodes.State loadAc() { return saved; }
        @Override public void saveAc(AcCodes.State s) { saved = s; }
    }

    private static int session() {
        FakeHost h = new FakeHost();
        h.remote = new IrRemotes.Remote("ir:8", "Bedroom", IrRemotes.Kind.AC);
        IrSession s = new IrSession(h);
        s.down(IrFace.AC_PLUS);
        require(h.sent.isEmpty() && s.view().acNote().contains("isn’t learned yet"), "Unrecorded setting");
        int[] frame = Checks1116.frame(9000, 4500, 1, 2, 3, 4);
        s.link();
        s.down(IrRemotes.POWER);
        h.learning.learned(frame);
        if (s.phase() == IrSession.Phase.WAIT_HOLD) s.link();
        s.link();
        s.down(IrRemotes.POWER);
        s.up(IrRemotes.POWER);
        require(h.sent.size() == 1 && Arrays.equals(h.sent.get(0), h.remote.code(IrRemotes.POWER)), "Recorded Power");
        s.down(IrFace.AC_MINUS);
        require(h.sent.size() == 1, "Power never fills another setting");
        return 3;
    }

    private static int storage(Context app) {
        int n = 0;
        IrRemotes.Remote ac = IrRemotes.add(app, "Bedroom AC", IrRemotes.Kind.AC);
        try {
            require(ac != null, "New AC");
            require(ac.acExtras().isEmpty(), "No buttons shown before any are learned");
            IrRemotes.setCode(app, ac.id, AcCodes.SWING, Checks1116.frame(9000, 4500, 1, 2, 3, 4));
            require(IrRemotes.find(app, ac.id).acExtras().equals(List.of(AcCodes.SWING)), "A learned Swing shows");
            IrRemotes.update(app, ac.id, x -> { x.acModes = 0b01011; x.acExtras = 0b101; });
            IrRemotes.Remote back = IrRemotes.find(app, ac.id);
            require(back.acModes == 0b01011 && back.acExtrasMask() == 0b101, "Modes and buttons saved");
            require(IrRemotes.validEncoded(app.getSharedPreferences(IrRemotes.STORE, Context.MODE_PRIVATE).getString(IrRemotes.KEY, "")),
                    "The stored list is valid for backups");
            n += 5;
            require(IrRemotes.sendable(app, back, IrRemotes.POWER) == null, "No generated shortcut");
            require(Arrays.equals(IrRemotes.sendable(app, back, AcCodes.SWING), back.code(AcCodes.SWING)), "Recorded Swing");
            n += 2;
        } finally {
            IrRemotes.delete(app, ac.id);
        }
        require(IrRemotes.loadAc(app, ac.id) == null, "Deleting the remote forgets its setting");
        IrRemotes.Remote again = IrRemotes.add(app, "Again", IrRemotes.Kind.AC);
        try {
            require(again.id.equals(ac.id) && IrRemotes.loadAc(app, again.id) == null, "A reused ID starts fresh");
        } finally {
            IrRemotes.delete(app, again.id);
        }
        return n + 2;
    }

    // ----- Device groups: the store -----

    private static int groupStore(Context app) {
        int n = 0;
        DeviceGroups.Group living = DeviceGroups.add(app, "  Living   Room ");
        DeviceGroups.Group bedroom = DeviceGroups.add(app, "Bedroom");
        require(living != null && living.name().equals("Living Room") && bedroom != null, "Groups made, names tidied");
        require(DeviceGroups.add(app, "living room") == null && DeviceGroups.add(app, "All groups") == null
                && DeviceGroups.add(app, " ") == null, "Taken, reserved and blank names refused");
        n += 2;
        DeviceGroups.setGroup(app, "ir:1", living.id());
        DeviceGroups.setGroup(app, DeviceGroups.bt("AA:BB:CC:DD:EE:FF"), bedroom.id());
        require(DeviceGroups.groupOf(app, "ir:1").equals(living.id()) && DeviceGroups.shows(app, living.id(), "ir:1")
                && !DeviceGroups.shows(app, DeviceGroups.NONE, "ir:1") && DeviceGroups.shows(app, DeviceGroups.NONE, "ir:2"),
                "Members and views");
        require(DeviceGroups.count(app, living.id(), List.of("ir:1", "ir:2")) == 1, "Counts");
        require(DeviceGroups.rename(app, living.id(), "Lounge") && DeviceGroups.name(app, living.id()).equals("Lounge"), "Renamed");
        n += 3;
        DeviceGroups.setView(app, DeviceGroups.REMOTES, bedroom.id());
        DeviceGroups.delete(app, bedroom.id());
        require(DeviceGroups.groupOf(app, DeviceGroups.bt("AA:BB:CC:DD:EE:FF")).isEmpty()
                && DeviceGroups.view(app, DeviceGroups.REMOTES).equals(DeviceGroups.ALL), "Deleting a group frees its devices");
        SharedPreferences store = app.getSharedPreferences(DeviceGroups.STORE, Context.MODE_PRIVATE);
        require(DeviceGroups.validGroups(store.getString(DeviceGroups.GROUPS, "")) && DeviceGroups.validMembers(store.getString(DeviceGroups.MEMBERS, "")),
                "Stored groups and members are valid for backups");
        require(!DeviceGroups.validGroups("[{\"id\":\"x\",\"name\":\"A\"}]") && !DeviceGroups.validMembers("{\"ir:1\":\"bad\"}"),
                "Bad backups are refused");
        DeviceGroups.delete(app, living.id());
        return n + 3;
    }

    // ----- The AC page, its More page, and Choose a template's hub link -----

    private static int pages(Instrumentation test, Context app, File folder) throws Exception {
        int n = 0;
        AppPreferences.setRemoteCastControlsEnabled(app, true);
        IrRemotes.Remote ac = IrRemotes.add(app, "Bedroom AC", IrRemotes.Kind.AC);
        IrRemotes.update(app, ac.id, x -> { x.acExtras = 511; x.fahrenheit = false; });
        IrRemotes.saveAc(app, ac.id, new AcCodes.State(true, AcCodes.COOL, 24, AcCodes.AUTO, false, false));
        AtomicReference<LgRemoteController> remote = new AtomicReference<>();
        try {
            open(test, app, remote);
            openRow(test, remote.get(), "Bedroom AC");
            LgRemotePanel.Frame page = remote.get().frame();
            int[] k = page.keys();
            require(k[0] == LgRemotePanel.IR_AC && LgRemotePanel.valid(k), "AC page: " + k[0]);
            require(LgRemotePanel.slot(k, 208, 250) == IrFace.AC_POWER && LgRemotePanel.slot(k, 116, 250) == IrFace.AC_DOWN
                    && LgRemotePanel.slot(k, 300, 250) == IrFace.AC_UP && LgRemotePanel.slot(k, 108, 315) == IrFace.AC_MODE_SLOT
                    && LgRemotePanel.slot(k, 208, 315) == IrFace.AC_FAN_SLOT, "Power, Temp, Mode and Fan speed where they're drawn");
            require(k[IrFace.AC_EXTRA] != 0 && k[IrFace.AC_MORE_SLOT] != 0, "Swing and More on an AC");
            shot(test, app, folder, page, "ac-main");
            n += 3;
            act(test, remote.get(), IrFace.AC_UP);
            require(IrRemotes.loadAc(app, ac.id).temp() == 25, "Temp up is remembered");
            act(test, remote.get(), IrFace.AC_FAN_SLOT);
            require(!IrRemotes.loadAc(app, ac.id).fan().equals(AcCodes.AUTO), "Fan speed steps");
            shot(test, app, folder, remote.get().frame(), "ac-main-changed");
            act(test, remote.get(), IrFace.AC_POWER);
            require(IrRemotes.loadAc(app, ac.id).on(), "No pretend Power change");
            shot(test, app, folder, remote.get().frame(), "ac-power-missing");
            n += 3;
            act(test, remote.get(), IrFace.AC_MORE_SLOT);
            LgRemotePanel.Frame more = remote.get().frame();
            require(more.keys()[0] == LgRemotePanel.IR_AC_MORE && LgRemotePanel.valid(more.keys())
                    && more.keys()[8] == 0, "No generated AC action");
            shot(test, app, folder, more, "ac-more");
            act(test, remote.get(), LgRemotePanel.NAVIGATE);
            require(remote.get().frame().keys()[0] == LgRemotePanel.IR_AC, "Back to the AC page");
            n += 2;
            // Learning an AC: the display learns the setting it shows.
            test.runOnMainSync(() -> remote.get().visible(false));
            open(test, app, remote);
            openRow(test, remote.get(), "Bedroom AC");
            act(test, remote.get(), LgRemotePanel.IR_LINK);
            act(test, remote.get(), LgRemotePanel.FIRST);
            LgRemotePanel.Frame learning = remote.get().frame();
            require(learning.ir() != null && learning.ir().learning() && learning.keys()[IrFace.AC_PANEL_SLOT] != 0
                    && LgRemotePanel.slot(learning.keys(), 208, 166) == IrFace.AC_PANEL_SLOT, "Learning: the display is a button");
            shot(test, app, folder, learning, "ac-learning");
            n++;
            // Choose a template: the hub link above its title, and no hub row on the IR tab.
            test.runOnMainSync(() -> remote.get().visible(false));
            open(test, app, remote);
            act(test, remote.get(), LgRemotePanel.IR_TAB);
            require(!Arrays.asList(remote.get().frame().rows()).contains("Pair an IR hub ›"), "No hub row on the IR tab");
            test.runOnMainSync(() -> {
                try {
                    java.lang.reflect.Method add = LgRemoteController.class.getDeclaredMethod("irAdd");
                    add.setAccessible(true);
                    add.invoke(remote.get());
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError("irAdd", e);
                }
            });
            LgRemotePanel.Frame templates = remote.get().frame();
            require(templates.keys()[0] == LgRemotePanel.PLATFORMS && DeviceListScroll.raised(templates.keys())
                    && LgRemotePanel.valid(templates.keys()) && "Choose a template".equals(templates.title())
                    && "Pair an IR hub".equals(templates.input()), "Template page with the hub link: " + templates.input());
            require(LgRemotePanel.slot(templates.keys(), 208, 68) == LgRemotePanel.DEVICE, "The link is tappable");
            require(templates.rows().length == IrRemotes.Kind.values().length, "Every template listed");
            shot(test, app, folder, templates, "ir-template-hub");
            act(test, remote.get(), LgRemotePanel.DEVICE);
            require(LgRemoteController.IR_HUB.equals(remote.get().frame().title()), "The link opens the hub page");
            act(test, remote.get(), LgRemotePanel.NAVIGATE);
            require("Choose a template".equals(remote.get().frame().title()), "Its back returns to the templates");
            n += 5;
        } finally {
            test.runOnMainSync(() -> { if (remote.get() != null) remote.get().visible(false); });
            IrRemotes.delete(app, ac.id);
        }
        return n;
    }

    // ----- Device groups on the Pod's Remotes pages -----

    private static int groupPages(Instrumentation test, Context app, File folder) throws Exception {
        int n = 0;
        IrRemotes.Remote tv = IrRemotes.add(app, "Living room TV", IrRemotes.Kind.TV);
        IrRemotes.Remote ac = IrRemotes.add(app, "Bedroom AC", IrRemotes.Kind.AC);
        IrRemotes.Remote fan = IrRemotes.add(app, "Desk fan", IrRemotes.Kind.FAN);
        DeviceGroups.Group living = DeviceGroups.add(app, "Living Room");
        DeviceGroups.Group bedroom = DeviceGroups.add(app, "Bedroom");
        DeviceGroups.setGroup(app, tv.id, living.id());
        DeviceGroups.setGroup(app, ac.id, bedroom.id());
        AtomicReference<LgRemoteController> remote = new AtomicReference<>();
        try {
            open(test, app, remote);
            act(test, remote.get(), LgRemotePanel.IR_TAB);
            LgRemotePanel.Frame all = remote.get().frame();
            List<String> rows = Arrays.asList(all.rows());
            require(all.keys()[LgRemotePanel.GROUP] != 0 && DeviceGroups.ALL_NAME.equals(all.title()), "Group menu in the title: " + all.title());
            require(rows.contains(DeviceListScroll.HEADER + "Living Room") && rows.contains(DeviceListScroll.HEADER + "Bedroom")
                    && rows.contains(DeviceListScroll.HEADER + DeviceGroups.NONE_NAME)
                    && rows.indexOf("Living room TV") > rows.indexOf(DeviceListScroll.HEADER + "Living Room"), "Group headings: " + rows);
            require(LgRemotePanel.slot(all.keys(), 208, 163) == LgRemotePanel.GROUP, "The menu is tappable");
            shot(test, app, folder, all, "groups-all");
            n += 3;
            act(test, remote.get(), LgRemotePanel.GROUP);
            LgRemotePanel.Frame menu = remote.get().frame();
            List<String> options = Arrays.asList(menu.rows());
            require(menu.keys()[0] == LgRemotePanel.PLATFORMS && DeviceListScroll.raised(menu.keys()) && LgRemotePanel.valid(menu.keys())
                    && "Groups".equals(menu.title()) && "New group".equals(menu.input()) && options.get(0).equals(DeviceGroups.ALL_NAME)
                    && options.contains("Living Room · 1") && options.contains(DeviceGroups.NONE_NAME + " · 1"), "Group menu: " + options);
            shot(test, app, folder, menu, "groups-menu");
            n++;
            // Hold a group: rename or delete.
            act(test, remote.get(), LgRemotePanel.HOLD_FIRST + options.indexOf("Living Room · 1") % DeviceListScroll.SLOTS);
            require("Living Room".equals(remote.get().frame().title())
                    && Arrays.asList(remote.get().frame().rows()).contains("Delete group"), "Hold opens the group's options");
            act(test, remote.get(), LgRemotePanel.NAVIGATE);
            n++;
            // Tap a group: only its devices.
            test.runOnMainSync(() -> {
                LgRemotePanel.Frame f = remote.get().frame();
                remote.get().act(f.keys()[DeviceListScroll.slot(Arrays.asList(f.rows()).indexOf("Living Room · 1"))]);
            });
            LgRemotePanel.Frame one = remote.get().frame();
            List<String> shown = Arrays.asList(one.rows());
            require("Living Room".equals(one.title()) && shown.contains("Living room TV") && !shown.contains("Bedroom AC")
                    && !shown.contains("Desk fan"), "Only Living Room: " + shown);
            require(DeviceGroups.view(app, DeviceGroups.REMOTES).equals(living.id()), "The choice is remembered");
            shot(test, app, folder, one, "groups-one");
            n += 2;
            // Hold a device: Group moves it.
            act(test, remote.get(), LgRemotePanel.HOLD_FIRST + shown.indexOf("Living room TV") % DeviceListScroll.SLOTS);
            LgRemotePanel.Frame options2 = remote.get().frame();
            require(Arrays.asList(options2.rows()).contains("Group: Living Room ›"), "The remote's options show its group");
            test.runOnMainSync(() -> {
                // 1119 adds Send through above Group, so scroll Group into view first.
                LgRemotePanel.Frame f = remote.get().frame();
                int row = Arrays.asList(f.rows()).indexOf("Group: Living Room ›");
                int[] keys = f.keys();
                int position = Math.min(DeviceListScroll.limit(DeviceListScroll.geometry(keys), f.rows().length), DeviceListScroll.rowTop(row));
                if (DeviceListScroll.enabled(keys) && keys[DeviceListScroll.POS] - keys[DeviceListScroll.BASE] != position) {
                    remote.get().act(keys[DeviceListScroll.BASE] + position);
                    keys = remote.get().frame().keys();
                }
                remote.get().act(keys[DeviceListScroll.slot(row)]);
            });
            LgRemotePanel.Frame choose = remote.get().frame();
            require("Group".equals(choose.title()) && DeviceListScroll.raised(choose.keys())
                    && Arrays.asList(choose.rows()).contains(DeviceListScroll.check(true) + "Living Room"), "Move to group: " + Arrays.toString(choose.rows()));
            shot(test, app, folder, choose, "groups-move");
            test.runOnMainSync(() -> {
                LgRemotePanel.Frame f = remote.get().frame();
                remote.get().act(f.keys()[DeviceListScroll.slot(Arrays.asList(f.rows()).indexOf(DeviceListScroll.check(false) + "Bedroom"))]);
            });
            require(DeviceGroups.groupOf(app, tv.id).equals(bedroom.id()), "Moved to Bedroom");
            n += 3;
            // A group with none of this tab's devices keeps the menu and says how to move one in.
            DeviceGroups.setView(app, DeviceGroups.REMOTES, living.id());
            test.runOnMainSync(() -> remote.get().visible(false));
            open(test, app, remote);
            act(test, remote.get(), LgRemotePanel.IR_TAB);
            LgRemotePanel.Frame empty = remote.get().frame();
            // On the IR tab with no blaster (the emulator), the note is what it needs; its link opens the blasters.
            require(empty.keys()[LgRemotePanel.GROUP] != 0 && empty.rows().length == 0
                    && (IrBlaster.get(app).present() ? LgRemoteController.GROUP_EMPTY : IrBlaster.NEEDS).equals(empty.hint()),
                    "Empty group: " + empty.hint());
            shot(test, app, folder, empty, "groups-empty");
            n++;
        } finally {
            test.runOnMainSync(() -> { if (remote.get() != null) remote.get().visible(false); });
            for (IrRemotes.Remote r : new IrRemotes.Remote[]{tv, ac, fan}) IrRemotes.delete(app, r.id);
            DeviceGroups.delete(app, living.id());
            DeviceGroups.delete(app, bedroom.id());
            DeviceGroups.setView(app, DeviceGroups.REMOTES, DeviceGroups.ALL);
        }
        return n;
    }

    // ----- Bluetooth Input's group menu -----

    private static int bluetooth(Instrumentation test, Context app, File folder) {
        int n = 0;
        int rows = BluetoothMouseLayout.GROUPED + 3;
        require(BluetoothMouseLayout.validRowCount(rows) && BluetoothMouseLayout.listRows(rows) == 3, "Grouped row counts");
        require(BluetoothMouseLayout.actionAt(false, true, rows, 208, 70) == BluetoothMouseLayout.GROUP_MENU
                && BluetoothMouseLayout.actionAt(false, true, 3, 208, 70) != BluetoothMouseLayout.GROUP_MENU, "The menu only with groups");
        require(BluetoothMouseLayout.actionAt(false, true, rows, 208, 150) == BluetoothMouseLayout.ROW_BASE, "Rows still tappable");
        require(BluetoothMouseLayout.deliverable(BluetoothMouseLayout.GROUP_MENU, true, rows)
                && !BluetoothMouseLayout.deliverable(BluetoothMouseLayout.GROUP_MENU, true, 3)
                && BluetoothMouseLayout.deliverable(BluetoothMouseLayout.ROW_BASE + 2, true, rows), "The app takes the menu's taps");
        n += 4;
        BluetoothMouseUiState state = new BluetoothMouseUiState("Galaxy S24", "Connected", "", "Disconnect", true, false, true,
                true, true, new String[]{"Galaxy S24", "iPad"}, 0, false, false, 0, 0, false, 0, false, "", -1,
                BluetoothMouseUiState.RADIO_ON, false, false, BluetoothMainButtonPolicy.Kind.NONE, BluetoothInputMode.TRACKPAD,
                false, false).withGroup("Phones");
        require(state.groupMenu() && "Phones".equals(state.groupLabel), "The list's state has the group");
        Bitmap image = Bitmap.createBitmap(416, 416, Bitmap.Config.ARGB_8888);
        android.graphics.Canvas canvas = new android.graphics.Canvas(image);
        canvas.drawColor(android.graphics.Color.BLACK);
        test.runOnMainSync(() -> BluetoothMouseArtwork.draw(app, canvas, state));
        save(image, folder, "bt-groups");
        return n + 1;
    }

    // ----- The typing keypad -----

    private static int keypad(Instrumentation test, Context app, File folder) throws Exception {
        int n = 0;
        IrRemotes.Remote tv = IrRemotes.add(app, "Kitchen TV", IrRemotes.Kind.TV);
        AtomicReference<LgRemoteController> remote = new AtomicReference<>();
        try {
            open(test, app, remote);
            act(test, remote.get(), LgRemotePanel.IR_TAB);
            act(test, remote.get(), LgRemotePanel.HOLD_FIRST + Arrays.asList(remote.get().frame().rows()).indexOf("Kitchen TV") % DeviceListScroll.SLOTS);
            test.runOnMainSync(() -> {
                LgRemotePanel.Frame f = remote.get().frame();
                remote.get().act(f.keys()[DeviceListScroll.slot(Arrays.asList(f.rows()).indexOf("Rename remote"))]);
            });
            LgRemotePanel.Frame pad = remote.get().frame();
            int[] k = pad.keys();
            require(k[0] == LgRemotePanel.NAME_ENTRY && k[LgRemotePanel.KEYPAD_PREV] != 0 && k[LgRemotePanel.KEYPAD_NEXT] != 0
                    && pad.rows().length >= 15, "Prev and Next on the keypad");
            require("0-.".equals(pad.rows()[13]) && "jkl".equals(pad.rows()[14]) && "Space".equals(pad.rows()[10]),
                    "Labels: " + pad.rows()[13] + " / " + pad.rows()[14] + " / " + pad.rows()[10]);
            require(LgRemotePanel.slot(k, 104, 344) == LgRemotePanel.KEYPAD_PREV && LgRemotePanel.slot(k, 312, 344) == LgRemotePanel.KEYPAD_NEXT
                    && LgRemotePanel.slot(k, 208, 344) == LgRemotePanel.SUBMIT, "Prev, Save and Next where they're drawn");
            shot(test, app, folder, pad, "keypad");
            n += 3;
            act(test, remote.get(), LgRemotePanel.KEYPAD_PREV);
            require("0".equals(remote.get().frame().rows()[1]), "Prev from the first page goes round to the last");
            act(test, remote.get(), LgRemotePanel.KEYPAD_NEXT);
            require("a".equals(remote.get().frame().rows()[1]), "Next from the last page goes round to the first");
            act(test, remote.get(), LgRemotePanel.KEYPAD_NEXT);
            act(test, remote.get(), LgRemotePanel.KEYPAD_NEXT);
            require("'".equals(remote.get().frame().rows()[9]), "The apostrophe took Space's old place");
            n += 3;
        } finally {
            test.runOnMainSync(() -> { if (remote.get() != null) remote.get().visible(false); });
            IrRemotes.delete(app, tv.id);
        }
        return n;
    }

    // ----- Backup, reset and search -----

    private static int settings(Context app) throws Exception {
        int n = 0;
        stopControls(app);
        SettingsBackup.Snapshot original = SettingsBackup.capture(app);
        DeviceGroups.Group g = DeviceGroups.add(app, "Phones");
        DeviceGroups.setGroup(app, DeviceGroups.bt("11:22:33:44:55:66"), g.id());
        try {
            SettingsBackup.Snapshot with = SettingsBackup.capture(app);
            String exported = new String(SettingsBackup.encode(with), StandardCharsets.UTF_8);
            require(exported.contains("Phones") && exported.contains("11:22:33:44:55:66"), "Backups have device groups");
            SettingsBackup.resetPortable(app);
            require(DeviceGroups.all(app).isEmpty(), "Reset clears groups");
            SettingsBackup.restore(app, SettingsBackup.decode(SettingsBackup.encode(with)));
            require(DeviceGroups.all(app).size() == 1 && DeviceGroups.groupOf(app, DeviceGroups.bt("11:22:33:44:55:66")).equals(g.id()),
                    "Restore brings them back");
            n += 3;
        } finally {
            SettingsBackup.restore(app, original);
        }
        require(SettingsBackup.EXCLUSIONS.contains("which group each device list shows")
                && SettingsBackup.EXCLUSIONS.contains("each AC remote's last sent setting"), "Device-only parts named");
        String[][] searches = {{"device groups", DeviceGroupsCard.TITLE}, {"living room", DeviceGroupsCard.TITLE},
                {"air conditioner", "AC remote"}, {"learn temperature", "AC remote"}, {"swing", "AC remote"}};
        for (String[] search : searches) {
            List<SettingsSearch.Entry> found = SettingsSearch.search(search[0]);
            require(found.stream().anyMatch(e -> search[1].equals(e.title())), "Search \"" + search[0] + "\" finds " + search[1]);
            n++;
        }
        for (String title : new String[]{DeviceGroupsCard.TITLE, "AC remote", "IR hub"}) {
            AllSettingsCatalog.Row row = AllSettingsCatalog.rows().stream().filter(r -> title.equals(r.name())).findFirst().orElse(null);
            require(row != null && row.description() != null && !row.description().isEmpty(), "All settings: " + title);
            n++;
        }
        return n + 1;
    }

    // ----- The app's Device groups card and Edit group -----

    private static int appCard(Instrumentation test, Context app, File folder) throws Exception {
        IrRemotes.Remote tv = IrRemotes.add(app, "Den TV", IrRemotes.Kind.TV);
        IrRemotes.Remote ac = IrRemotes.add(app, "Den AC", IrRemotes.Kind.AC);
        DeviceGroups.Group den = DeviceGroups.add(app, "Den");
        DeviceGroups.setGroup(app, tv.id, den.id());
        android.app.Activity setup = test.startActivitySync(new android.content.Intent(app, TvRemoteSetupActivity.class)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            test.waitForIdleSync();
            AtomicReference<android.view.View> card = new AtomicReference<>();
            test.runOnMainSync(() -> {
                android.view.View root = setup.getWindow().getDecorView();
                android.view.View view = root.findViewWithTag("device-groups-card");
                if (view == null || root.findViewWithTag("device-group:" + den.id()) == null || root.findViewWithTag("device-groups-add") == null)
                    throw new AssertionError("Device groups card with Den and + New group");
                card.set(view);
            });
            saveView(test, card.get(), folder, "app-groups-card");
            // Edit group: its devices with checkboxes, Den TV ticked.
            test.runOnMainSync(() -> setup.getWindow().getDecorView().findViewWithTag("device-group:" + den.id()).performClick());
            test.waitForIdleSync();
            AtomicReference<android.view.View> dialog = new AtomicReference<>();
            test.runOnMainSync(() -> {
                for (android.view.View root : rootViews()) {
                    android.view.View box = root.findViewWithTag("device-group-device:" + tv.id);
                    if (box instanceof android.widget.CheckBox check) {
                        if (!check.isChecked()) throw new AssertionError("Den TV is ticked");
                        android.widget.CheckBox other = root.findViewWithTag("device-group-device:" + ac.id);
                        if (other == null || other.isChecked()) throw new AssertionError("Den AC is listed, not ticked");
                        dialog.set(root);
                    }
                }
                if (dialog.get() == null) throw new AssertionError("Edit group opened");
            });
            saveView(test, dialog.get(), folder, "app-group-editor");
            return 2;
        } finally {
            test.runOnMainSync(setup::finish);
            IrRemotes.delete(app, tv.id);
            IrRemotes.delete(app, ac.id);
            DeviceGroups.delete(app, den.id());
        }
    }

    /** Every window's root view (the page and any popup over it). */
    @SuppressWarnings("unchecked")
    private static List<android.view.View> rootViews() {
        try {
            Class<?> global = Class.forName("android.view.WindowManagerGlobal");
            Object instance = global.getMethod("getInstance").invoke(null);
            java.lang.reflect.Field views = global.getDeclaredField("mViews");
            views.setAccessible(true);
            return new ArrayList<>((List<android.view.View>) views.get(instance));
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("Window list", e);
        }
    }

    private static void saveView(Instrumentation test, android.view.View view, File folder, String name) {
        test.runOnMainSync(() -> {
            Bitmap image = Bitmap.createBitmap(Math.max(1, view.getWidth()), Math.max(1, view.getHeight()), Bitmap.Config.ARGB_8888);
            image.eraseColor(PodUi.BG);
            view.draw(new android.graphics.Canvas(image));
            save(image, folder, name);
        });
    }

    // ----- Helpers -----

    static void open(Instrumentation test, Context app, AtomicReference<LgRemoteController> remote) {
        test.runOnMainSync(() -> {
            LgRemoteController c = new LgRemoteController(app, () -> {}, (wire, ctx, host, pin) -> { throw new java.io.IOException(); });
            c.visible(true);
            remote.set(c);
        });
        if (remote.get().frame().keys()[0] != LgRemotePanel.PAIRED) act(test, remote.get(), LgRemotePanel.DEVICE);
    }

    static void openRow(Instrumentation test, LgRemoteController remote, String name) {
        // The IR tab: only IR remotes, so other saved devices can't push the row out of view.
        if (remote.frame().keys()[LgRemotePanel.IR_TAB] != 0) act(test, remote, LgRemotePanel.IR_TAB);
        test.runOnMainSync(() -> {
            LgRemotePanel.Frame f = remote.frame();
            int row = Arrays.asList(f.rows()).indexOf(name);
            if (row < 0) throw new AssertionError("No row " + name + " in " + Arrays.toString(f.rows()));
            remote.act(f.keys()[DeviceListScroll.slot(row)]);
        });
    }

    static void act(Instrumentation test, LgRemoteController remote, int slot) {
        test.runOnMainSync(() -> {
            int token = remote.frame().keys()[slot];
            if (token == 0) throw new AssertionError("Nothing at slot " + slot + " on " + remote.frame().title());
            remote.act(token);
        });
    }

    static void shot(Instrumentation test, Context app, File folder, LgRemotePanel.Frame frame, String name) {
        test.runOnMainSync(() -> {
            PodWidgetDeckActivity.DeckState state = PodWidgetDeckActivity.DeckState.empty();
            state.tvRemote = frame;
            save(PodWidgetDeckActivity.renderPageBitmap(app, new String[0], "", state, WidgetPages.TV_REMOTE), folder, name);
        });
    }

    private static void save(Bitmap image, File folder, String name) {
        try (FileOutputStream out = new FileOutputStream(new File(folder, name + ".png"))) {
            image.compress(Bitmap.CompressFormat.PNG, 100, out);
        } catch (java.io.IOException failed) {
            throw new AssertionError("Couldn't save " + name, failed);
        }
    }

    private static void stopControls(Context app) throws InterruptedException {
        for (int attempt = 0; attempt < 3; attempt++) {
            AppPreferences.setControllerRequested(app, false);
            AppPreferences.setControllerState(app, AppPreferences.ControllerState.STOPPED);
            if (ControlOverlayService.isRunning()) ControlOverlayService.stopController(app);
            long until = android.os.SystemClock.uptimeMillis() + 5000;
            while (ControlOverlayService.isRunning() && android.os.SystemClock.uptimeMillis() < until) Thread.sleep(50);
            Thread.sleep(400);
            if (!ControlOverlayService.isRunning() && !AppPreferences.isControllerRequested(app)) return;
        }
    }

    private static void require(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }
}
