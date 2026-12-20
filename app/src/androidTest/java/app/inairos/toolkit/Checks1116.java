package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 1116: IR remotes (the blaster protocol, storage and limits, learning on the Pod with a stand-in blaster, voice,
 * the Pod pages and the app card), Fan mode's Custom choice and the greyed row while an automation runs the fan,
 * backup, restore, reset and both searches, the Gesture Guide's Draw section. The emulator has no USB IR blaster.
 */
final class Checks1116 {
    private Checks1116() {}

    static String run(Instrumentation test) throws Exception {
        // First, so exact 1115 fails here: it has no IR remotes.
        try {
            Class.forName("app.inairos.toolkit.IrCodec");
        } catch (ClassNotFoundException older) {
            throw new AssertionError("No IR remotes");
        }
        Context app = test.getTargetContext();
        File folder = new File(app.getExternalFilesDir(null), "audit/checks1116");
        require(folder.isDirectory() || folder.mkdirs(), "Preview directory");
        android.content.SharedPreferences store = app.getSharedPreferences(IrRemotes.STORE, Context.MODE_PRIVATE);
        String before = store.getString(IrRemotes.KEY, null);
        boolean remoteControls = AppPreferences.areRemoteCastControlsEnabled(app);
        // Toolkit's controls stay stopped for the whole check (restore and reset need them stopped, and a saved
        // "on" from an earlier test would restart them when a page opens); the saved state comes back at the end.
        boolean requested = AppPreferences.isControllerRequested(app);
        AppPreferences.ControllerState state = AppPreferences.getControllerState(app);
        stopControls(app);
        try {
            store.edit().remove(IrRemotes.KEY).commit();
            int codec = codec();
            int stored = storage(app);
            int session = session();
            int voice = voice(app);
            int fan = fan(test, app, folder);
            int settings = settings(app);
            int pages = pages(test, app, folder);
            return codec + " IR code checks, " + stored + " storage checks, " + session + " learning checks, " + voice
                    + " voice checks, " + fan + " fan checks, " + settings + " settings checks, " + pages + " page checks";
        } finally {
            if (before == null) store.edit().remove(IrRemotes.KEY).commit();
            else store.edit().putString(IrRemotes.KEY, before).commit();
            AppPreferences.setRemoteCastControlsEnabled(app, remoteControls);
            AppPreferences.setControllerState(app, state);
            AppPreferences.setControllerRequested(app, requested);
        }
    }

    // ----- The blaster's protocol -----

    /** A 32-bit frame: lead, bits LSB first, stop. */
    static int[] frame(int leadMark, int leadSpace, int a, int a2, int c, int c2) {
        int[] d = new int[67];
        d[0] = leadMark;
        d[1] = leadSpace;
        long bits = (a & 0xFF) | ((long) (a2 & 0xFF) << 8) | ((long) (c & 0xFF) << 16) | ((long) (c2 & 0xFF) << 24);
        for (int i = 0; i < 32; i++) {
            d[2 + 2 * i] = 560;
            d[3 + 2 * i] = ((bits >> i) & 1) == 1 ? 1690 : 560;
        }
        d[66] = 560;
        return d;
    }

    private static int codec() {
        int n = 0;
        int[] samsung = frame(4500, 4500, 0x07, 0x07, 0x02, 0xFD), nec = frame(9000, 4500, 0x04, 0xFB, 0x08, 0xF7);
        require("Samsung 07·02".equals(IrCodec.describe(samsung)) && "NEC 04·08".equals(IrCodec.describe(nec)), "Names codes");
        int[] back = IrCodec.load(IrCodec.store(samsung));
        require(back != null && back.length == samsung.length && "Samsung 07·02".equals(IrCodec.describe(back)), "Stored code loads");
        for (String bad : new String[]{null, "", "1", "a,b", "0,5", "5,99999"})
            require(IrCodec.load(bad) == null, "Refuses " + bad);
        int[] parsed = IrCodec.parseLearn(new byte[]{(byte) 0xFF, 0x10, 0x20, 0x30}, 4);
        require(parsed.length == 3 && parsed[0] == 4080 + 256 && parsed[1] == 512, "Learn bytes: " + Arrays.toString(parsed));
        byte[] message = IrCodec.message(samsung, IrCodec.CARRIER, IrCodec.D552);
        int total = 0;
        for (byte[] f : IrCodec.frames(message)) total += Math.min(f.length, 62);
        require(message[0] == (byte) 0xFF && total == message.length, "Frames carry the message");
        require(IrCodec.supported(0x045C, 0x0132) && IrCodec.supported(0x045C, 0x02AA)
                && !IrCodec.supported(0x045C, 0x9999) && !IrCodec.supported(0x1234, 0x0132), "The blaster family");
        return n + 6 + 6;
    }

    // ----- Stored remotes -----

    private static int storage(Context app) {
        int n = 0;
        require(!IrRemotes.any(app), "Starts empty");
        IrRemotes.Remote tv = IrRemotes.add(app, "  Living\nroom TV ", IrRemotes.Kind.TV);
        require(tv != null && tv.id.equals("ir:1") && tv.name.equals("Living room TV") && IrRemotes.isId(tv.id), "Added: " + (tv == null ? null : tv.id));
        IrRemotes.Remote ac = IrRemotes.add(app, "", IrRemotes.Kind.AC);
        require(ac != null && ac.id.equals("ir:2") && ac.name.equals(IrRemotes.Kind.AC.label), "Unnamed takes the template's name");
        int[] code = frame(4500, 4500, 0x07, 0x07, 0x02, 0xFD);
        require(IrRemotes.setCode(app, tv.id, IrRemotes.VOL_UP, code) && IrRemotes.find(app, tv.id).has(IrRemotes.VOL_UP), "Learned code saved");
        require(IrRemotes.setCode(app, ac.id, IrRemotes.POWER + IrRemotes.HOLD, code), "AC hold code saved");
        require(IrRemotes.rename(app, tv.id, "Bedroom TV") && "Bedroom TV".equals(IrRemotes.find(app, tv.id).name), "Renamed");
        // Unknown buttons and hold codes on one-code buttons don't survive a reload.
        String text = app.getSharedPreferences(IrRemotes.STORE, Context.MODE_PRIVATE).getString(IrRemotes.KEY, "");
        require(IrRemotes.validEncoded(text) && IrRemotes.validEncoded(""), "Stored text is valid");
        require(!IrRemotes.validEncoded("[{\"id\":\"x\",\"kind\":\"TV\"}]") && !IrRemotes.validEncoded("{") && !IrRemotes.validEncoded(null),
                "Refuses bad backups");
        // Storage limit: codes stop being saved before a backup could overflow.
        int[] huge = new int[IrCodec.MAX_DURATIONS];
        Arrays.fill(huge, 16000);
        // Two AC remotes with every mode at many temperatures (valid keys; unknown ones are dropped on reload).
        IrRemotes.Remote ac2 = IrRemotes.add(app, "Office AC", IrRemotes.Kind.AC);
        int saved = 0, refused = 0;
        for (IrRemotes.Remote r : new IrRemotes.Remote[]{ac, ac2})
            for (String mode : IrRemotes.AC_MODES)
                for (int t = 16; t < 16 + IrRemotes.MAX_CODES / IrRemotes.AC_MODES.length; t++) {
                    if (IrRemotes.setCode(app, r.id, IrRemotes.ac(mode, t), huge)) saved++;
                    else refused++;
                }
        IrRemotes.delete(app, ac2.id);
        String after = app.getSharedPreferences(IrRemotes.STORE, Context.MODE_PRIVATE).getString(IrRemotes.KEY, "");
        require(saved > 100 && refused > 0 && after.length() <= IrRemotes.MAX_STORED,
                "Stays under the cap: saved " + saved + ", refused " + refused + ", " + after.length() + " characters");
        require(IrRemotes.delete(app, ac.id) && IrRemotes.find(app, ac.id) == null, "Deleted");
        require(IrRemotes.delete(app, tv.id) && !IrRemotes.any(app), "All deleted");
        return n + 11;
    }

    // ----- Learning and sending on the Pod (a stand-in blaster) -----

    static final class FakeHost implements IrSession.Host {
        IrRemotes.Remote remote;
        final List<int[]> sent = new ArrayList<>();
        final List<Runnable> delayed = new ArrayList<>();
        IrBlaster.LearnResult learning;
        long now = 1000;
        @Override public IrRemotes.Remote remote() { return remote; }
        @Override public boolean save(IrRemotes.Remote expected, String key, IrCapture capture) {
            remote.codes.put(key, IrCodec.store(capture.pulses())); return true;
        }
        int holds;
        @Override public void holdFeedback() { holds++; }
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
        void runDelayed() { for (Runnable r : new ArrayList<>(delayed)) { delayed.remove(r); r.run(); } }
    }

    private static int session() {
        int n = 0;
        FakeHost host = new FakeHost();
        host.remote = new IrRemotes.Remote("ir:9", "Test TV", IrRemotes.Kind.TV);
        IrSession s = new IrSession(host);
        int[] code = frame(4500, 4500, 0x07, 0x07, 0x02, 0xFD), off = frame(4500, 4500, 0x07, 0x07, 0x98, 0x67);
        // Normal use: an unlearned button says so and sends nothing.
        s.down(IrRemotes.VOL_UP);
        require(host.sent.isEmpty() && s.view().note().startsWith("Not learned yet"), "Unlearned: " + s.view().note());
        // Learn: the link, a button, the real remote's code.
        s.link();
        IrFace.View idle = s.view();
        require(s.learning() && idle.line1().equals("Tap a button here,") && idle.line2().equals("then press it on your remote")
                && idle.link().equals("Done"), "Learning header: " + idle.line1() + " / " + idle.line2());
        s.down(IrRemotes.VOL_UP);
        require(s.phase() == IrSession.Phase.WAIT && host.learning != null && s.view().line1().startsWith("Press ")
                && s.view().link().equals("Cancel"), "Waiting for the remote: " + s.view().line1());
        host.learning.learned(code);
        IrFace.View learned = s.view();
        require(host.remote.has(IrRemotes.VOL_UP) && learned.line1().endsWith(" learned")
                && learned.line2().equals("Tap any button to learn it"), "Learned: " + learned.line1() + " / " + learned.line2());
        // Power learns a second code (its hold) right after; Skip keeps the tap's code alone.
        s.down(IrRemotes.POWER);
        host.learning.learned(code);
        require(s.phase() == IrSession.Phase.WAIT_HOLD && s.view().link().equals("Skip")
                && s.view().line1().startsWith("Now hold "), "Then its hold: " + s.view().line1());
        host.learning.learned(off);
        require(host.remote.has(IrRemotes.POWER) && host.remote.has(IrRemotes.POWER + IrRemotes.HOLD), "Both power codes");
        // Re-learning keeps the old code until the new one arrives.
        s.down(IrRemotes.VOL_UP);
        host.learning.failed("NO_SIGNAL");
        require(host.remote.has(IrRemotes.VOL_UP) && s.view().line1().equals("Nothing heard"), "A miss keeps the old code");
        s.link();  // Done
        require(!s.learning(), "Done leaves learning");
        // Sending: volume repeats while held; power sends the tap code on release, the hold code after a hold.
        host.sent.clear();
        host.delayed.clear();
        s.down(IrRemotes.VOL_UP);
        require(host.sent.size() == 1, "Volume sends at once");
        host.runDelayed();
        require(host.sent.size() == 2 && host.holds == 1, "and repeats while held");
        host.runDelayed();
        require(host.sent.size() == 3 && host.holds == 1, "No per-repeat buzz");
        s.release();
        require(host.delayed.isEmpty(), "Lifting stops the repeat");
        host.sent.clear();
        s.down(IrRemotes.POWER);
        require(host.sent.isEmpty(), "Power waits to see if it's a hold");
        s.release();
        require(host.sent.size() == 1 && Arrays.equals(host.sent.get(0), host.remote.code(IrRemotes.POWER)), "A tap sends On");
        host.sent.clear();
        s.down(IrRemotes.POWER);
        host.runDelayed();
        require(host.sent.size() == 1 && Arrays.equals(host.sent.get(0), host.remote.code(IrRemotes.POWER + IrRemotes.HOLD)), "A hold sends Off");
        host.runDelayed();
        s.release();
        require(host.sent.size() == 1 && host.holds == 2, "one hold feedback and never repeats");
        // A wandering touch sends nothing more.
        host.sent.clear();
        s.down(IrRemotes.POWER);
        s.cancelHold();
        host.runDelayed();
        require(host.sent.isEmpty(), "A cancelled touch sends nothing");
        return n + 16;
    }

    // ----- Voice -----

    private static int voice(Context app) {
        int n = 0;
        AppPreferences.setRemoteCastControlsEnabled(app, true);
        IrRemotes.Remote tv = IrRemotes.add(app, "Den TV", IrRemotes.Kind.TV);
        require(tv != null, "Remote for voice");
        try {
            VoiceTv.remember(app, tv.id);
            require(tv.id.equals(VoiceTv.last(app)) && "Den TV".equals(VoiceTv.label(app, tv.id)), "Voice uses the last remote");
            // The emulator has no blaster: the command says what's missing (after waiting up to 3 s for one).
            String why = VoiceTv.run(app, tv.id, "tv_volume_up", () -> true);
            require(IrBlaster.get(app).status().equals(why), "No blaster: " + why);
            IrRemotes.delete(app, tv.id);
            VoiceTv.forget(app, tv.id);
            require(VoiceTv.last(app).isEmpty(), "Deleted remotes are forgotten");
        } finally {
            IrRemotes.delete(app, tv.id);
        }
        return n + 4;
    }

    // ----- Fan mode with Custom, greyed while an automation runs it -----

    private static int fan(Instrumentation test, Context app, File folder) throws Exception {
        int n = 0;
        // 1120: INAIR's Default is called Auto (the list says "Auto (INAIR default)").
        require(Arrays.equals(SettingsHubActivity.FAN_CHOICES, new String[]{"Auto (INAIR default)", "Silent", "Custom", "Off"}),
                "Custom between Silent and Off");
        require("Auto".equals(SettingsHubActivity.fanModeLabel(0, -1)) && "Custom 30%".equals(SettingsHubActivity.fanModeLabel(0, 30))
                && "Silent".equals(SettingsHubActivity.fanModeLabel(1, 30)) && "Off".equals(SettingsHubActivity.fanModeLabel(2, -1))
                && "Unknown".equals(SettingsHubActivity.fanModeLabel(-1, 30)), "Row values");
        require(SettingsHubActivity.fanChoice(0, 30) == SettingsHubActivity.CHOICE_CUSTOM
                && SettingsHubActivity.fanChoice(0, 0) == SettingsHubActivity.CHOICE_DEFAULT
                && SettingsHubActivity.fanChoice(1, 30) == SettingsHubActivity.CHOICE_SILENT
                && SettingsHubActivity.fanChoice(2, 30) == SettingsHubActivity.CHOICE_OFF, "Checked choice");
        require(new PrivilegeBridge.FanController(FanHeatRule.KEY, 0).heat()
                && !new PrivilegeBridge.FanController("com.example", 1).heat(), "Heat rule or app");
        require(PrivilegedSetupGate.SETUP_SETTLE_MS == 4000, "Setup waits out reconnect gaps");
        n += 5;
        Activity settings = test.startActivitySync(new Intent(app, SettingsHubActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        AtomicReference<Throwable> failure = new AtomicReference<>();
        try {
            test.waitForIdleSync();
            for (boolean running : new boolean[]{false, true}) {
                AtomicReference<View> card = new AtomicReference<>();
                test.runOnMainSync(() -> {
                    try {
                        set(settings, "fanStatus", new int[]{1, 30, 30, 21000, 1});
                        set(settings, "fanController", running ? new PrivilegeBridge.FanController("com.android.settings", 1) : null);
                        java.lang.reflect.Method build = SettingsHubActivity.class.getDeclaredMethod("inairSettingsCard",
                                InairSettings.Snapshot.class, boolean.class);
                        build.setAccessible(true);
                        View view = (View) build.invoke(settings, new InairSettings.Snapshot(0, false, false, false, true, 1), true);
                        View row = view.findViewWithTag("inair-fan-mode");
                        require(row != null && view.findViewWithTag("inair-fan-speed") == null, "One Fan mode row");
                        String said = String.valueOf(row.getContentDescription());
                        require(row.isClickable() == !running, "Tappable only when nothing runs the fan: " + said);
                        require(running == text(row).contains("automation until the app closes"), "Says what runs it: " + text(row));
                        if (running) require(noteColor(row) == PodUi.WARNING, "The note is amber");
                        card.set(view);
                    } catch (Throwable t) { failure.set(t instanceof java.lang.reflect.InvocationTargetException e ? e.getCause() : t); }
                });
                if (failure.get() != null) throw new AssertionError(failure.get());
                saveView(test, settings, card.get(), folder, running ? "fan-mode-automation" : "fan-mode-custom");
                n += 3;
            }
        } finally {
            test.runOnMainSync(settings::finish);
        }
        return n;
    }

    // ----- Backup, restore, reset, both searches, the guide -----

    private static int settings(Context app) throws Exception {
        // Restore and reset need Toolkit's controls stopped (as the app asks). Stopped again here: a start that an
        // earlier test left scheduled (boot recovery) can land after run() stopped them.
        stopControls(app);
        require(!ControlOverlayService.isRunning() && !AppPreferences.isControllerRequested(app),
                "Toolkit's controls are stopped for restore and reset");
        return backups(app);
    }

    private static int backups(Context app) throws Exception {
        int n = 0;
        SettingsBackup.Snapshot original = SettingsBackup.capture(app);
        IrRemotes.Remote ac = IrRemotes.add(app, "Bedroom AC", IrRemotes.Kind.AC);
        require(ac != null && IrRemotes.setCode(app, ac.id, IrRemotes.ac("cool", 24), frame(9000, 4500, 1, 2, 3, 4)), "AC with a code");
        try {
            SettingsBackup.Snapshot with = SettingsBackup.capture(app);
            String exported = new String(SettingsBackup.encode(with), StandardCharsets.UTF_8);
            require(exported.contains("Bedroom AC") && exported.contains("ac.cool.24"), "Backups have IR remotes");
            require(SettingsBackup.decode(SettingsBackup.encode(with)).summary().contains("IR remotes and their learned buttons"),
                    "The review names them");
            require(SettingsBackup.MAX_BYTES == 2 * 1024 * 1024, "Backups can hold learned codes");
            SettingsBackup.resetPortable(app);
            require(!IrRemotes.any(app), "Reset clears IR remotes");
            SettingsBackup.restore(app, SettingsBackup.decode(SettingsBackup.encode(with)));
            IrRemotes.Remote back = IrRemotes.find(app, ac.id);
            require(back != null && back.has(IrRemotes.ac("cool", 24)) && back.name.equals("Bedroom AC"), "Restore brings them back");
            n += 6;
        } finally {
            SettingsBackup.restore(app, original);
        }
        require(!IrRemotes.any(app), "Back to before");
        String[][] searches = {{"ir remote", TvRemoteSetupActivity.IR_TITLE}, {"infrared", TvRemoteSetupActivity.IR_TITLE},
                {"air conditioner", TvRemoteSetupActivity.IR_TITLE}, {"custom fan", FanSpeed.TITLE},
                {"fan mode", FanSpeed.TITLE}, {"drawn gestures", "Gesture guides"}};  // INAIR settings itself shows only on INAIR firmware
        for (String[] search : searches) {
            List<SettingsSearch.Entry> found = SettingsSearch.search(search[0]);
            require(found.stream().anyMatch(e -> search[1].equals(e.title())), "Search \"" + search[0] + "\" finds " + search[1]);
            n++;
        }
        for (String title : new String[]{TvRemoteSetupActivity.IR_TITLE, FanSpeed.TITLE}) {
            AllSettingsCatalog.Row row = AllSettingsCatalog.rows().stream().filter(r -> title.equals(r.name())).findFirst().orElse(null);
            require(row != null && row.description() != null && !row.description().isEmpty(), "All settings: " + title);
            n++;
        }
        require(GuideActivity.SECTIONS[GuideActivity.SECTIONS.length - 1].equals("Draw") && GuideActivity.sectionFor("DRAW") == 11
                && GuideActivity.sectionFor("READER") == 10, "Gesture Guide ends with Draw");
        require(SettingsBackup.EXCLUSIONS.contains("IR remotes are backed up"), "Exclusions say IR remotes are backed up");
        return n + 3;
    }

    // ----- The Pod pages and the app card -----

    private static int pages(Instrumentation test, Context app, File folder) throws Exception {
        int n = 0;
        AppPreferences.setRemoteCastControlsEnabled(app, true);
        IrRemotes.Remote tv = IrRemotes.add(app, "Living room TV", IrRemotes.Kind.TV);
        IrRemotes.Remote ac = IrRemotes.add(app, "Bedroom AC", IrRemotes.Kind.AC);
        int[] code = frame(4500, 4500, 0x07, 0x07, 0x02, 0xFD);
        IrRemotes.setCode(app, tv.id, IrRemotes.VOL_UP, code);
        IrRemotes.setCode(app, tv.id, IrRemotes.POWER, code);
        IrRemotes.setCode(app, ac.id, IrRemotes.ac("cool", 24), code);
        AtomicReference<LgRemoteController> remote = new AtomicReference<>();
        try {
            test.runOnMainSync(() -> {
                LgRemoteController r = new LgRemoteController(app, () -> {}, (wire, c, host, pin) -> { throw new java.io.IOException(); });
                r.visible(true);
                remote.set(r);
            });
            LgRemotePanel.Frame list = remote.get().frame();
            require(list.keys()[0] == LgRemotePanel.PAIRED && Arrays.asList(list.rows()).contains("Living room TV"), "IR remotes listed");
            // The IR tab: the blaster's state instead of an Add link while none is plugged in.
            act(test, remote.get(), LgRemotePanel.IR_TAB);
            LgRemotePanel.Frame ir = remote.get().frame();
            require(ir.title().equals("IR remotes") && ir.keys()[LgRemotePanel.ADD] != 0
                    && ir.hint().equals(IrBlaster.NEEDS), "IR tab without a blaster: " + ir.title() + " / " + ir.hint());
            shot(test, app, folder, ir, "ir-tab");
            // Its link: the compatible blasters, then back to the IR tab.
            act(test, remote.get(), LgRemotePanel.ADD);
            LgRemotePanel.Frame blasters = remote.get().frame();
            require(blasters.keys()[0] == LgRemotePanel.GUIDE && blasters.title().equals(TvDevicePickerFace.IR_BLASTERS)
                    && Arrays.asList(blasters.rows()).contains(IrBlaster.TESTED), "Compatible IR blasters page");
            shot(test, app, folder, blasters, "ir-blasters");
            act(test, remote.get(), LgRemotePanel.NAVIGATE);  // The chevron (1117: the bottom button pairs the IR hub)
            require(remote.get().frame().title().equals("IR remotes"), "Back to the IR tab");
            n += 4;
            // Open the TV remote: its name with Learn beside it.
            test.runOnMainSync(() -> {
                LgRemotePanel.Frame f = remote.get().frame();
                int row = Arrays.asList(f.rows()).indexOf("Living room TV");
                remote.get().act(f.keys()[DeviceListScroll.slot(row)]);
            });
            LgRemotePanel.Frame controls = remote.get().frame();
            require(controls.keys()[0] == LgRemotePanel.CONTROLS && controls.ir() != null && controls.keys()[LgRemotePanel.IR_LINK] != 0
                    && controls.ir().link().equals("Learn"), "TV remote with Learn");
            require(controls.keys()[LgRemotePanel.MEDIA] != 0 && controls.keys()[LgRemotePanel.NAVIGATE] != 0, "Media and Navigate pages");
            shot(test, app, folder, controls, "tv-remote");
            act(test, remote.get(), LgRemotePanel.IR_LINK);
            act(test, remote.get(), LgRemotePanel.FIRST);
            LgRemotePanel.Frame learning = remote.get().frame();
            require(learning.ir().learning() && learning.ir().line1().equals("Tap a button here,"), "Learning header on the Pod");
            shot(test, app, folder, learning, "tv-learning");
            act(test, remote.get(), LgRemotePanel.MEDIA);
            require(remote.get().frame().keys()[0] == LgRemotePanel.IR_MEDIA, "IR Media page");
            shot(test, app, folder, remote.get().frame(), "tv-media-learning");
            act(test, remote.get(), LgRemotePanel.NAVIGATE);
            act(test, remote.get(), LgRemotePanel.NUMBERS);
            require(remote.get().frame().title().equals("Learning"), "123 keypad while learning");
            shot(test, app, folder, remote.get().frame(), "tv-keypad-learning");
            n += 5;
            // The AC face.
            test.runOnMainSync(() -> {
                remote.get().visible(false);
                LgRemoteController r = new LgRemoteController(app, () -> {}, (wire, c, host, pin) -> { throw new java.io.IOException(); });
                r.visible(true);
                remote.set(r);
            });
            act(test, remote.get(), LgRemotePanel.DEVICE);
            test.runOnMainSync(() -> {
                LgRemotePanel.Frame f = remote.get().frame();
                int row = Arrays.asList(f.rows()).indexOf("Bedroom AC");
                if (row >= 0) remote.get().act(f.keys()[DeviceListScroll.slot(row)]);
            });
            LgRemotePanel.Frame acFace = remote.get().frame();
            require(acFace.keys()[0] == LgRemotePanel.IR_AC && LgRemotePanel.valid(acFace.keys()), "AC face: " + acFace.keys()[0]);
            shot(test, app, folder, acFace, "ac-remote");
            n++;
        } finally {
            test.runOnMainSync(() -> { if (remote.get() != null) remote.get().visible(false); });
            IrRemotes.delete(app, tv.id);
            IrRemotes.delete(app, ac.id);
        }
        // No IR remotes and no blaster: the tab's message is the link to the compatible blasters.
        try {
            test.runOnMainSync(() -> {
                LgRemoteController r = new LgRemoteController(app, () -> {}, (wire, c, host, pin) -> { throw new java.io.IOException(); });
                r.visible(true);
                remote.set(r);
            });
            if (remote.get().frame().keys()[0] != LgRemotePanel.PAIRED) act(test, remote.get(), LgRemotePanel.DEVICE);
            act(test, remote.get(), LgRemotePanel.IR_TAB);
            LgRemotePanel.Frame empty = remote.get().frame();
            require(empty.title().equals("No IR remotes yet") && empty.hint().equals(IrBlaster.NEEDS)
                    && empty.keys()[LgRemotePanel.ADD] != 0, "Empty IR tab: " + empty.title());
            shot(test, app, folder, empty, "ir-tab-empty");
            n++;
        } finally {
            test.runOnMainSync(() -> remote.get().visible(false));
        }
        // The app's IR remotes card.
        IrRemotes.Remote card = IrRemotes.add(app, "Den TV", IrRemotes.Kind.TV);
        Activity setup = test.startActivitySync(new Intent(app, TvRemoteSetupActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            test.waitForIdleSync();
            AtomicReference<View> cardView = new AtomicReference<>();
            test.runOnMainSync(() -> {
                View root = setup.getWindow().getDecorView();
                View row = root.findViewWithTag("tv-setup-ir-row:" + card.id);
                View add = root.findViewWithTag("tv-setup-ir-add");
                if (root.findViewWithTag("tv-setup-ir-blasters") == null) throw new AssertionError("Compatible IR blasters link");
                TextView status = root.findViewWithTag("tv-setup-ir-status");
                if (row == null || add == null || status == null || status.getVisibility() != View.VISIBLE)
                    throw new AssertionError("IR remotes card with its remote, Add and the blaster's state");
                cardView.set((View) row.getParent().getParent());
            });
            saveView(test, setup, cardView.get(), folder, "app-ir-card");
            n++;
        } finally {
            test.runOnMainSync(setup::finish);
            IrRemotes.delete(app, card.id);
        }
        return n;
    }

    private static void act(Instrumentation test, LgRemoteController remote, int slot) {
        test.runOnMainSync(() -> {
            int token = remote.frame().keys()[slot];
            if (token == 0) throw new AssertionError("Nothing at slot " + slot + " on " + remote.frame().title());
            remote.act(token);
        });
    }

    private static void shot(Instrumentation test, Context app, File folder, LgRemotePanel.Frame frame, String name) {
        test.runOnMainSync(() -> {
            PodWidgetDeckActivity.DeckState state = PodWidgetDeckActivity.DeckState.empty();
            state.tvRemote = frame;
            Bitmap image = PodWidgetDeckActivity.renderPageBitmap(app, new String[0], "", state, WidgetPages.TV_REMOTE);
            save(image, folder, name);
        });
    }

    private static void saveView(Instrumentation test, Activity activity, View view, File folder, String name) {
        test.runOnMainSync(() -> {
            int width = Math.max(1, view.getWidth() > 0 ? view.getWidth() : 900);
            if (view.getWidth() == 0) {
                view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
                view.layout(0, 0, view.getMeasuredWidth(), view.getMeasuredHeight());
            }
            Bitmap image = Bitmap.createBitmap(Math.max(1, view.getWidth()), Math.max(1, view.getHeight()), Bitmap.Config.ARGB_8888);
            image.eraseColor(PodUi.BG);
            view.draw(new android.graphics.Canvas(image));
            save(image, folder, name);
        });
    }

    private static void save(Bitmap image, File folder, String name) {
        try (FileOutputStream out = new FileOutputStream(new File(folder, name + ".png"))) {
            if (!image.compress(Bitmap.CompressFormat.PNG, 100, out)) throw new AssertionError("PNG " + name);
        } catch (java.io.IOException failed) {
            throw new AssertionError(failed);
        } finally {
            image.recycle();
        }
    }

    private static String text(View view) {
        StringBuilder out = new StringBuilder();
        if (view instanceof TextView t) out.append(t.getText().toString().replace(' ', ' ')).append(' ');
        if (view instanceof ViewGroup g) for (int i = 0; i < g.getChildCount(); i++) out.append(text(g.getChildAt(i)));
        return out.toString();
    }

    /** Stops Toolkit's controls the way Stop does, and waits until they stay stopped. */
    static void stopControls(Context app) throws InterruptedException {
        for (int attempt = 0; attempt < 3; attempt++) {
            AppPreferences.setControllerRequested(app, false);
            AppPreferences.setControllerState(app, AppPreferences.ControllerState.STOPPED);
            if (ControlOverlayService.isRunning()) ControlOverlayService.stopController(app);
            long until = android.os.SystemClock.uptimeMillis() + 5000;
            while (ControlOverlayService.isRunning() && android.os.SystemClock.uptimeMillis() < until) Thread.sleep(50);
            Thread.sleep(400);  // A start already on its way lands here
            if (!ControlOverlayService.isRunning() && !AppPreferences.isControllerRequested(app)) return;
        }
    }

    /** The color of the line that says what runs the fan. */
    private static int noteColor(View view) {
        if (view instanceof TextView t && t.getText().toString().startsWith("Set by ")) return t.getCurrentTextColor();
        if (view instanceof ViewGroup g) for (int i = 0; i < g.getChildCount(); i++) {
            int color = noteColor(g.getChildAt(i));
            if (color != 0) return color;
        }
        return 0;
    }

    private static void set(Object target, String name, Object value) throws Exception {
        java.lang.reflect.Field f = target.getClass().getDeclaredField(name);
        f.setAccessible(true);
        f.set(target, value);
    }

    private static void require(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }
}
