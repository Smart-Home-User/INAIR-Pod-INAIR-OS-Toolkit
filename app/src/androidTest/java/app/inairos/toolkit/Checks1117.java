package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.graphics.Bitmap;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 1117: the AnyMote Home IR hub's code format and damage check, Send an IR button (targets, choices, backup), each IR
 * remote's Flip page, the Remotes name in both searches, Reconnect Toolkit's repeated Shizuku openings, the quiet
 * Shizuku start after an update with root, and the IR tab's hub row and page. The emulator has no hub or blaster.
 */
final class Checks1117 {
    private Checks1117() {}

    static String run(Instrumentation test) throws Exception {
        // First, so exact 1116 fails here: it has no IR hub.
        try {
            Class.forName("app.inairos.toolkit.IrHub");
        } catch (ClassNotFoundException older) {
            throw new AssertionError("No IR hub");
        }
        Context app = test.getTargetContext();
        File folder = new File(app.getExternalFilesDir(null), "audit/checks1117");
        require(folder.isDirectory() || folder.mkdirs(), "Preview directory");
        android.content.SharedPreferences store = app.getSharedPreferences(IrRemotes.STORE, Context.MODE_PRIVATE);
        String before = store.getString(IrRemotes.KEY, null);
        boolean remoteControls = AppPreferences.areRemoteCastControlsEnabled(app);
        boolean requested = AppPreferences.isControllerRequested(app);
        AppPreferences.ControllerState state = AppPreferences.getControllerState(app);
        stopControls(app);
        try {
            store.edit().remove(IrRemotes.KEY).commit();
            require(!IrBlaster.get(app).hubPaired(), "No hub paired on the test device");
            int hub = hubCodes();
            int send = sendTargets(app);
            int choices = choices();
            int flip = flip(app);
            int settings = settings(app);
            int shizuku = shizuku();
            int pages = pages(test, app, folder);
            return hub + " hub code checks, " + send + " IR button checks, " + choices + " action list checks, " + flip
                    + " flip checks, " + settings + " settings checks, " + shizuku + " Shizuku checks, " + pages
                    + " page checks";
        } finally {
            if (before == null) store.edit().remove(IrRemotes.KEY).commit();
            else store.edit().putString(IrRemotes.KEY, before).commit();
            AppPreferences.setRemoteCastControlsEnabled(app, remoteControls);
            AppPreferences.setControllerState(app, state);
            AppPreferences.setControllerRequested(app, requested);
        }
    }

    // ----- The hub's code layout -----

    private static int hubCodes() {
        int n = 0;
        // A Samsung-style frame (as the USB blaster records it), then a 40 ms gap.
        int[] frame = Checks1116.frame(4500, 4500, 0x07, 0x07, 0x02, 0xFD);
        int[] micros = Arrays.copyOf(frame, frame.length + 1);
        micros[frame.length] = 40_000;
        byte[] bytes = HubCodes.fromMicros(micros);
        require(bytes != null && (bytes[0] & 0xFF) == HubCodes.CARRIER_38K, "Hub bytes at 38 kHz");
        require(bytes[bytes.length - 1] == 0 && bytes[bytes.length - 2] == 0, "Ends with 00 00");
        HubCodes.Parsed parsed = HubCodes.parse(bytes);
        require(parsed != null && parsed.cleanEnd() && HubCodes.damage(parsed) == null, "Clean: " + HubCodes.damage(parsed));
        int[] back = HubCodes.toMicros(bytes);
        require(back != null && back.length == micros.length, "Same length back: " + (back == null ? -1 : back.length));
        for (int i = 0; i < micros.length - 1; i++) {
            int tolerance = Math.max(30, micros[i] * 3 / 100);
            require(Math.abs(back[i] - micros[i]) <= tolerance, "Duration " + i + ": " + back[i] + " vs " + micros[i]);
        }
        require(back[back.length - 1] >= 20_000, "The final silence stays a silence");
        n += 5;
        // Two-byte values: the escapes the hub's own codes use (lined up with the USB blaster's recording).
        int[] cycles = {171, 1268, 1382, 281, 20, 60};
        HubCodes.Parsed round = HubCodes.parse(HubCodes.build(HubCodes.CARRIER_38K, cycles));
        require(round != null && Arrays.equals(round.cycles(), cycles), "Escapes round trip: " + (round == null ? null : Arrays.toString(round.cycles())));
        // The hub's real codes start with a short first leader; that's not damage.
        int[] shortLeader = {105, 171, 21, 64, 21, 21, 21, 64, 21, 1268, 171, 171, 21, 64, 21};
        require(HubCodes.damage(HubCodes.parse(HubCodes.build(154, shortLeader))) == null, "A short first leader is fine");
        // Damaged recordings: a zero inside, a burst before the code, a broken later leader, too short.
        byte[] stops = {(byte) 152, 50, 50, 20, 20, 0, 0, 10, 10, 0, 0};
        require("stops early".equals(HubCodes.damage(HubCodes.parse(stops))), "A zero inside: " + HubCodes.damage(HubCodes.parse(stops)));
        int[] stray = {1000, 50, 20, 20, 20, 20};
        require("stray signal before the code".equals(HubCodes.damage(HubCodes.parse(HubCodes.build(152, stray)))), "A burst first");
        int[] broken = {170, 170, 20, 60, 20, 1268, 170, 50, 20, 20};
        require("a later leader is broken".equals(HubCodes.damage(HubCodes.parse(HubCodes.build(152, broken)))), "Broken leader");
        require("too short".equals(HubCodes.damage(HubCodes.parse(HubCodes.build(152, new int[]{20, 20})))), "Too short");
        require(HubCodes.toMicros(stops) == null, "Damaged codes aren't stored");
        require(HubCodes.parse(null) == null && HubCodes.parse(new byte[]{0, 1, 2}) == null && HubCodes.fromMicros(new int[]{5}) == null,
                "Refuses nonsense");
        return n + 8;
    }

    // ----- Send an IR button: its target -----

    private static int sendTargets(Context app) throws Exception {
        int n = 0;
        require(IrSend.valid("ir:3|power") && IrSend.valid("ir:12|ac.cool.24") && IrSend.valid("ir:1|power.hold"), "Valid targets");
        for (String bad : new String[]{null, "", "ir:3", "ir:3|", "x|power", "ir:3|POWER!", "com.example|power",
                "ir:3|" + "a".repeat(70)})
            require(!IrSend.valid(bad), "Refuses " + bad);
        require("ir:3".equals(IrSend.id("ir:3|power")) && "power".equals(IrSend.key("ir:3|power")), "Splits a target");
        n += 3;
        IrRemotes.Remote tv = IrRemotes.add(app, "Den TV", IrRemotes.Kind.TV);
        require(tv != null && IrRemotes.setCode(app, tv.id, IrRemotes.POWER, Checks1116.frame(4500, 4500, 7, 7, 2, 0xFD)), "A TV with Power");
        String power = IrSend.target(tv.id, IrRemotes.POWER), volume = IrSend.target(tv.id, IrRemotes.VOL_UP);
        require("Den TV · Power".equals(IrSend.title(app, power)), "Title: " + IrSend.title(app, power));
        require("Volume up isn't learned yet".equals(IrSend.sendNow(app, volume, () -> true)), "Not learned");
        // No blaster or hub on the emulator: it says what the blaster needs.
        String problem = IrSend.sendNow(app, power, () -> true);
        require(IrBlaster.NEEDS.equals(problem), "Without a blaster: " + problem);
        IrRemotes.delete(app, tv.id);
        require("A deleted IR remote".equals(IrSend.title(app, power))
                && "That IR remote was deleted".equals(IrSend.sendNow(app, power, () -> true)), "A deleted remote");
        return n + 5;
    }

    // ----- The shared action list -----

    private static int choices() {
        int n = 0;
        AppPreferences.ShortcutAction send = AppPreferences.ShortcutAction.SEND_IR;
        require(send.code == 29 && AppPreferences.ShortcutAction.fromCode(29) == send
                && AppPreferences.HomeAction.fromCode(29) == AppPreferences.HomeAction.SEND_IR, "Code 29 both ways");
        for (int mode : new int[]{ExternalShortcutPolicy.SINGLE, ExternalShortcutPolicy.MULTI}) {
            for (int source : new int[]{0, 1, 2, 3, 4, 5, 6, ShortcutActionChoices.DRAW})
                require(ShortcutActionChoices.offered(true, mode, source, send.code), "Offered with a display, source " + source);
            require(ShortcutActionChoices.choices(true, mode, 1).indexOf(send)
                    == ShortcutActionChoices.choices(true, mode, 1).indexOf(AppPreferences.ShortcutAction.RUN_AUTOMATION) + 1,
                    "Right after Run automation");
            for (int source = 3; source <= 6; source++)
                require(ExternalShortcutPolicy.safeAction(mode, source, send.code) == send.code, "Edge hold keeps it");
            require(ExternalShortcutPolicy.safeAction(mode, 0, send.code) == send.code, "Long Home keeps it");
        }
        for (int source = 0; source <= 6; source++)
            require(!ShortcutActionChoices.offered(false, ExternalShortcutPolicy.SINGLE, source, send.code), "Not without a display");
        require(ShortcutActionChoices.section(send) == ShortcutActionMenu.SECTION_LAUNCH
                && ShortcutActionChoices.detail(send, 1).contains("IR remotes"), "Grouped and described");
        require(DrawActions.runsInApp(DrawActions.SEND_IR) && !DrawActions.runsInHelper(DrawActions.SEND_IR), "Drawn gestures send it in the app");
        return n + 6;
    }

    // ----- Flip page -----

    private static int flip(Context app) {
        int n = 0;
        require(IrPageFlip.tilted(false, -5f) && !IrPageFlip.tilted(true, 5f), "Turns over and back");
        require(IrPageFlip.tilted(true, 0f) && !IrPageFlip.tilted(false, 0f), "Lying flat keeps its way up");
        require(IrPageFlip.decide(IrRemotes.FLIP_AUTO, true, true) && !IrPageFlip.decide(IrRemotes.FLIP_AUTO, true, false),
                "Automatic follows tilt");
        require(IrPageFlip.decide(IrRemotes.FLIP_ALWAYS, true, false) && !IrPageFlip.decide(IrRemotes.FLIP_NEVER, true, true),
                "Always and Never");
        require(!IrPageFlip.decide(IrRemotes.FLIP_ALWAYS, false, true), "No active IR remote resets the page");
        n += 5;
        IrRemotes.Remote tv = IrRemotes.add(app, "Flip TV", IrRemotes.Kind.TV);
        require(tv != null && tv.flip == IrRemotes.FLIP_AUTO, "New remotes start Automatic");
        require(IrRemotes.update(app, tv.id, r -> r.flip = IrRemotes.FLIP_NEVER) && IrRemotes.find(app, tv.id).flip == IrRemotes.FLIP_NEVER,
                "Never is saved");
        String text = app.getSharedPreferences(IrRemotes.STORE, Context.MODE_PRIVATE).getString(IrRemotes.KEY, "");
        require(text.contains("\"flipMode\":2") && text.contains("\"flip\":false"), "Stored for this and older builds: " + text);
        // A backup from an older build has only "flip".
        List<IrRemotes.Remote> old = IrRemotes.parse("[{\"id\":\"ir:7\",\"name\":\"Old\",\"kind\":\"TV\",\"flip\":false,\"codes\":{}},"
                + "{\"id\":\"ir:8\",\"name\":\"Old2\",\"kind\":\"TV\",\"flip\":true,\"codes\":{}},"
                + "{\"id\":\"ir:9\",\"name\":\"Bad\",\"kind\":\"TV\",\"flipMode\":7,\"codes\":{}}]");
        require(old.size() == 3 && old.get(0).flip == IrRemotes.FLIP_NEVER && old.get(1).flip == IrRemotes.FLIP_AUTO
                && old.get(2).flip == IrRemotes.FLIP_AUTO, "Older and odd values");
        IrRemotes.delete(app, tv.id);
        return n + 4;
    }

    // ----- Backup, search, All settings -----

    private static int settings(Context app) throws Exception {
        int n = 0;
        stopControls(app);
        SettingsBackup.Snapshot original = SettingsBackup.capture(app);
        IrRemotes.Remote tv = IrRemotes.add(app, "Backup TV", IrRemotes.Kind.TV);
        IrRemotes.setCode(app, tv.id, IrRemotes.POWER, Checks1116.frame(4500, 4500, 7, 7, 2, 0xFD));
        String target = IrSend.target(tv.id, IrRemotes.POWER);
        try {
            AppPreferences.setExternalAssignments(app, ExternalShortcutPolicy.CENTER_HOME,
                    AppPreferences.ShortcutAction.SEND_IR.code, target, true,
                    AppPreferences.ShortcutAction.SEND_IR.code, target, true);
            require(AppPreferences.getExternalActionCode(app, ExternalShortcutPolicy.SINGLE, ExternalShortcutPolicy.CENTER_HOME)
                    == AppPreferences.ShortcutAction.SEND_IR.code
                    && target.equals(AppPreferences.getExternalAppPackage(app, ExternalShortcutPolicy.SINGLE, ExternalShortcutPolicy.CENTER_HOME)),
                    "Saved on Center + Home");
            SettingsBackup.Snapshot with = SettingsBackup.capture(app);
            String exported = new String(SettingsBackup.encode(with), StandardCharsets.UTF_8);
            require(exported.contains("SEND_IR") && exported.contains(target), "The backup has the action and its button");
            SettingsBackup.resetPortable(app);
            SettingsBackup.restore(app, SettingsBackup.decode(SettingsBackup.encode(with)));
            require(AppPreferences.getExternalActionCode(app, ExternalShortcutPolicy.MULTI, ExternalShortcutPolicy.CENTER_HOME)
                    == AppPreferences.ShortcutAction.SEND_IR.code
                    && target.equals(AppPreferences.getExternalAppPackage(app, ExternalShortcutPolicy.MULTI, ExternalShortcutPolicy.CENTER_HOME)),
                    "Restore brings it back");
            n += 3;
        } finally {
            SettingsBackup.restore(app, original);
            IrRemotes.delete(app, tv.id);
        }
        String plain = new String(SettingsBackup.encode(SettingsBackup.capture(app)), StandardCharsets.UTF_8);
        require(SettingsBackup.EXCLUSIONS.contains("the IR hub") && !plain.contains(IrHub.STORE), "The hub's pairing stays on the Pod");
        String[][] searches = {{"tv remote", "Remotes"}, {"remotes", "Remotes"}, {"anymote", "IR hub"}, {"ir hub", "IR hub"},
                {"send ir", AppPreferences.ShortcutAction.SEND_IR.label}, {"upside down", "Flip page"}};
        for (String[] search : searches) {
            List<SettingsSearch.Entry> found = SettingsSearch.search(search[0]);
            require(found.stream().anyMatch(e -> search[1].equals(e.title())), "Search \"" + search[0] + "\" finds " + search[1]);
            n++;
        }
        for (String title : new String[]{"Remotes", "IR hub", "Flip page", AppPreferences.ShortcutAction.SEND_IR.label}) {
            AllSettingsCatalog.Row row = AllSettingsCatalog.rows().stream().filter(r -> title.equals(r.name())).findFirst().orElse(null);
            require(row != null && row.description() != null && !row.description().isEmpty(), "All settings: " + title);
            n++;
        }
        require(AllSettingsCatalog.rows().stream().noneMatch(r -> "TV Remote".equals(r.name())), "No old name left in All settings");
        return n + 2;
    }

    // ----- Shizuku -----

    private static int shizuku() {
        int n = 0;
        // Reconnect Toolkit opens Shizuku again when Shizuku's server closes it, up to three times.
        ShizukuAttachRecovery r = new ShizukuAttachRecovery();
        r.begin(0L);
        require(r.next(3_000L, true, true, true, false, true, true, false) == ShizukuAttachRecovery.Action.OPEN, "First opening");
        require(r.next(4_000L, true, true, true, false, true, true, false) == ShizukuAttachRecovery.Action.WAIT, "Waits before another");
        require(r.next(5_600L, true, true, true, false, true, true, false) == ShizukuAttachRecovery.Action.OPEN && r.opens() == 2,
                "Opens again once Toolkit is in front");
        require(r.next(8_200L, true, true, true, false, true, true, false) == ShizukuAttachRecovery.Action.OPEN && r.opens() == 3, "Third");
        require(r.next(11_000L, true, true, true, false, true, true, false) == ShizukuAttachRecovery.Action.WAIT, "No fourth");
        require(r.next(12_000L, true, true, true, true, false, true, false) == ShizukuAttachRecovery.Action.RETURN, "Connected: back");
        n += 6;
        // The quiet start after an update: Shizuku without root (2000) or with root (0), not Sui.
        require(ShizukuManagerWake.serverUidAllowed(2000, false) && ShizukuManagerWake.serverUidAllowed(0, false)
                && !ShizukuManagerWake.serverUidAllowed(0, true) && !ShizukuManagerWake.serverUidAllowed(10_200, false),
                "Which Shizuku servers it wakes");
        return n + 1;
    }

    // ----- The IR tab's hub row and page -----

    private static int pages(Instrumentation test, Context app, File folder) throws Exception {
        int n = 0;
        AppPreferences.setRemoteCastControlsEnabled(app, true);
        IrRemotes.Remote tv = IrRemotes.add(app, "Hub TV", IrRemotes.Kind.TV);
        AtomicReference<LgRemoteController> remote = new AtomicReference<>();
        try {
            test.runOnMainSync(() -> {
                LgRemoteController c = new LgRemoteController(app, () -> {}, (wire, ctx, host, pin) -> { throw new java.io.IOException(); });
                c.visible(true);
                remote.set(c);
            });
            if (remote.get().frame().keys()[0] != LgRemotePanel.PAIRED) act(test, remote.get(), LgRemotePanel.DEVICE);
            act(test, remote.get(), LgRemotePanel.IR_TAB);
            LgRemotePanel.Frame ir = remote.get().frame();
            List<String> rows = Arrays.asList(ir.rows());
            // 1118 moved the hub from the IR tab's last row to Choose a template (Checks1118); the hub page is the same.
            require(rows.contains("Hub TV") && !rows.contains("Pair an IR hub ›"), "No hub row on the IR tab: " + rows);
            shot(test, app, folder, ir, "ir-tab-hub-row");
            test.runOnMainSync(() -> {
                try {
                    java.lang.reflect.Method hubPage = LgRemoteController.class.getDeclaredMethod("irHub");
                    hubPage.setAccessible(true);
                    hubPage.invoke(remote.get());
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError("irHub", e);
                }
            });
            LgRemotePanel.Frame hub = remote.get().frame();
            require(LgRemoteController.IR_HUB.equals(hub.title()) && hub.keys()[0] == LgRemotePanel.GUIDE && "Pair".equals(hub.input())
                    && Arrays.asList(hub.rows()).contains("Press the hub's pair button,"), "Hub page: " + Arrays.toString(hub.rows()));
            shot(test, app, folder, hub, "ir-hub-page");
            n += 2;
            // The compatible devices page names the hub.
            act(test, remote.get(), LgRemotePanel.DEVICE);
            test.runOnMainSync(() -> { remote.get().visible(false); });
            IrRemotes.delete(app, tv.id);
            test.runOnMainSync(() -> {
                LgRemoteController c = new LgRemoteController(app, () -> {}, (wire, ctx, host, pin) -> { throw new java.io.IOException(); });
                c.visible(true);
                remote.set(c);
            });
            if (remote.get().frame().keys()[0] != LgRemotePanel.PAIRED) act(test, remote.get(), LgRemotePanel.DEVICE);
            act(test, remote.get(), LgRemotePanel.IR_TAB);
            LgRemotePanel.Frame empty = remote.get().frame();
            // 1118: the empty IR tab offers the hub through Compatible IR blasters (below), not a row.
            require(empty.title().equals("No IR remotes yet") && !Arrays.asList(empty.rows()).contains("Pair an IR hub ›"),
                    "Empty IR tab: " + Arrays.toString(empty.rows()));
            act(test, remote.get(), LgRemotePanel.ADD);
            LgRemotePanel.Frame blasters = remote.get().frame();
            require(Arrays.asList(blasters.rows()).contains(IrHub.MODEL) && "Pair IR hub".equals(blasters.input()), "Compatible devices name the hub");
            shot(test, app, folder, blasters, "ir-blasters-hub");
            act(test, remote.get(), LgRemotePanel.DEVICE);  // Its button opens the hub page
            require(LgRemoteController.IR_HUB.equals(remote.get().frame().title()), "Pair IR hub opens the hub page");
            n += 2;
        } finally {
            test.runOnMainSync(() -> { if (remote.get() != null) remote.get().visible(false); });
            IrRemotes.delete(app, tv.id);
        }
        return n;
    }

    // ----- Helpers -----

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
            try (FileOutputStream out = new FileOutputStream(new File(folder, name + ".png"))) {
                image.compress(Bitmap.CompressFormat.PNG, 100, out);
            } catch (java.io.IOException failed) {
                throw new AssertionError("Couldn't save " + name, failed);
            }
        });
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
