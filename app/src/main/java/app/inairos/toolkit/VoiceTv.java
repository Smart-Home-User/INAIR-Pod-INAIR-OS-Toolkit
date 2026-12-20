package app.inairos.toolkit;

import android.content.Context;
import android.content.SharedPreferences;
import android.view.KeyEvent;

import org.json.JSONObject;

import java.util.function.BooleanSupplier;

/**
 * Voice commands for the TV or streaming device whose remote was opened last in Remotes: volume, mute, power,
 * playback, channels and the input, each on its own short connection, with the saved pairing the remote uses.
 * Only the device's ID is remembered, on this Pod (not backed up: a restored Pod has its own pairings).
 */
final class VoiceTv {
    static final String STORE = "toolkit_voice_tv", KEY_ID = "last_id";
    static final String ALREADY_OFF = "It's already off", ALREADY_ON = "It's already on", STOPPED = "Stopped";
    /** Sent, on a device whose remote has one key for both (so it switches rather than sets). */
    static final String MUTE_SWITCHED = "Sent · its one mute key switches mute",
            PLAY_SWITCHED = "Sent · its one key switches play and pause";
    /** How an LG connection is made: to the saved TV (tests point it at a simulated TV, as TV Remote's tests do). */
    static volatile LgRemoteController.Connector lgConnector = (wire, context, host, pin) -> wire.connect(context, host, pin);
    /** No command keeps a connection longer than this, so a slow device can't hold the voice worker. */
    static final long LIMIT_MS = 10_000L;
    private static final java.util.concurrent.ScheduledExecutorService WATCH =
            java.util.concurrent.Executors.newSingleThreadScheduledExecutor(work -> {
                Thread thread = new Thread(work, "ToolkitVoiceTvWatch");
                thread.setDaemon(true);
                return thread;
            });
    /** The command ids this class runs (VoiceCommands). */
    static final java.util.Set<String> COMMANDS = java.util.Set.of("tv_volume_up", "tv_volume_down", "tv_mute",
            "tv_unmute", "tv_off", "tv_on", "tv_play", "tv_pause", "tv_channel", "tv_channel_up", "tv_channel_down",
            "tv_input");
    /** Sent: Samsung's Source key opens its source menu, where the input is chosen on the TV. */
    static final String SOURCE_MENU = "Opened its source menu · Choose one on the TV";
    static final String NO_CHANNELS = "Streaming devices have no channel keys · Use its live TV app",
            NO_INPUTS = "Streaming devices have no inputs",
            NO_NUMBERS = "Its remote has no number keys · Say “channel up” or “channel down”",
            LIVE_TV_FIRST = "Switch it to Live TV first",
            CHOOSE_INPUT = "Choose an input on its remote page";

    private VoiceTv() {}

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(STORE, Context.MODE_PRIVATE);
    }

    /** TV Remote opened this saved device's remote. */
    static void remember(Context c, String id) {
        if (c == null || id == null || id.isEmpty() || id.length() > 200) return;
        if (!id.equals(prefs(c).getString(KEY_ID, ""))) prefs(c).edit().putString(KEY_ID, id).apply();
    }

    /** A saved device was forgotten: it stops being the last-used TV, also if it's paired again later. */
    static void forget(Context c, String id) {
        if (c == null || id == null || id.isEmpty()) return;
        RemoteShortcut.forget(c, id);
        if (id.equals(prefs(c).getString(KEY_ID, ""))) prefs(c).edit().remove(KEY_ID).apply();
    }

    /** The last-used saved IR remote or an enabled network remote; "" otherwise. */
    static String last(Context c) {
        String id = prefs(c).getString(KEY_ID, "");
        if (id.isEmpty() || (!IrRemotes.isId(id) && !AppPreferences.areRemoteCastControlsEnabled(c))) return "";
        return saved(c, id) ? id : "";
    }

    static boolean saved(Context c, String id) {
        TvRemoteDevices.init(c);
        AdbMediaDevices.init(c);
        return WebOsDevices.keys(c).contains(id) || TvSetup.Brand.saved(c, id) || TvRemoteDevices.device(id) != null
                || AdbMediaDevices.device(id) != null || IrRemotes.isId(id) && IrRemotes.find(c, id) != null;
    }

    /** The name TV Remote shows for it. */
    static String label(Context c, String id) {
        if (IrRemotes.isId(id)) {
            IrRemotes.Remote ir = IrRemotes.find(c, id);
            return ir == null ? "IR remote" : ir.name;
        }
        TvRemoteDevices.Device android = TvRemoteDevices.device(id);
        if (android != null) return android.name;
        TvSetup.Brand brand = TvSetup.Brand.of(id);
        if (brand != null) return brand.label(c, id);
        AdbMediaDevices.Device adb = AdbMediaDevices.device(id);
        if (adb != null) return adb.name;
        return WebOsDevices.label(c, id);
    }

    /**
     * Runs one command on the device ({@link #COMMANDS}). Blocks: off the main thread only. {@code valid} is checked
     * right before anything is sent. Null when it was sent, otherwise why not (never the device's address).
     */
    static String run(Context c, String id, String command, BooleanSupplier current) {
        return run(c, id, command, "", current);
    }

    /** {@code channel}: for "tv_channel", as {@link VoiceText#channel} writes it ("7", "11-1"). */
    static String run(Context c, String id, String command, String channel, BooleanSupplier current) {
        if (!COMMANDS.contains(command) || !current.getAsBoolean()) return STOPPED;
        // A channel only for the channel command, and a valid one; nothing extra for the others.
        if (channel == null) channel = "";
        if (command.equals("tv_channel") ? !VoiceText.validChannel(channel) : !channel.isEmpty())
            return "Say a channel number, like 7 or 11-1";
        if (!saved(c, id)) return "Open a TV's remote in Remotes once";
        // Ten seconds from now, connecting included; forgetting the device or turning Remote Controls off stops it too.
        // Time and the press come first, so an expired command never waits on the saved-device lists.
        long end = android.os.SystemClock.elapsedRealtime() + LIMIT_MS;
        BooleanSupplier inTime = () -> android.os.SystemClock.elapsedRealtime() < end;
        BooleanSupplier kept = () -> (IrRemotes.isId(id) || AppPreferences.areRemoteCastControlsEnabled(c)) && saved(c, id);
        BooleanSupplier valid = () -> inTime.getAsBoolean() && current.getAsBoolean() && kept.getAsBoolean();
        String why;
        try {
            why = send(c, id, command, channel, valid);
        } catch (Exception failed) {
            why = problem(failed);
        }
        if (!current.getAsBoolean()) return STOPPED;  // A new press or a cancel: nothing to show
        if (why == null) return null;
        if (!kept.getAsBoolean()) return GONE;
        if (APPROVAL.equals(why)) return why;  // Its own wait ends with the command's
        if (!inTime.getAsBoolean()) return LATE;
        return STOPPED.equals(why) ? LATE : why;
    }

    /** A Samsung TV is showing its Allow prompt. */
    static final String APPROVAL = "No answer on the TV · Choose Allow there";

    /** It took longer than {@link #LIMIT_MS}. */
    static final String LATE = "It didn't answer in time · Make sure it's on and on this Wi-Fi";

    /** Remote Controls was turned off or the device forgotten while the command ran. */
    static final String GONE = "Remote Controls is off, or the TV was forgotten";

    private static String send(Context c, String id, String command, String channel, BooleanSupplier valid)
            throws Exception {
        if (IrRemotes.isId(id)) return ir(c, id, command, channel, valid);
        if (command.equals("tv_on") && (WebOsDevices.keys(c).contains(id) || id.startsWith(SamsungTv.PREFIX)))
            return wake(c, id, valid);
        TvRemoteDevices.Device android = TvRemoteDevices.device(id);
        boolean streaming = android != null || id.startsWith(FireTv.PREFIX) || id.startsWith(AppleTv.PREFIX)
                || id.startsWith(AdbMediaDevices.PREFIX);
        // Streaming devices have no channel keys or inputs (their TV Remote page sends D-pad up and down instead).
        if (streaming && command.startsWith("tv_channel")) return NO_CHANNELS;
        if (streaming && command.equals("tv_input")) return NO_INPUTS;
        WebOsDiscovery.lan(c);  // A paused or missing network says so before any connection
        if (WebOsDevices.keys(c).contains(id)) return lg(c, id, command, channel, valid);
        if (id.startsWith(SamsungTv.PREFIX)) return samsung(c, id, command, channel, valid);
        if (android != null) return androidTv(android, command, valid);
        return keyRemote(c, id, command, channel, valid);
    }

    /** Why a command failed, as a card line. */
    static String problem(Exception failed) {
        if (failed instanceof WebOsDiscovery.SearchFailure network)
            return network.stage == WebOsDiscovery.Stage.BLOCKED ? "Network access paused · Open Remotes on the Pod"
                    : network.stage.title;
        String samsung = SamsungTv.category(failed);
        if ("approval_timeout".equals(samsung)) return APPROVAL;
        if (failed instanceof WebOsWire.ApprovalNeeded || failed instanceof WebOsWire.CommandDenied
                || "refused".equals(samsung))
            return "The TV refused · Allow it on its remote page";
        if (failed instanceof FireTv.PairAgain || failed instanceof CompanionWire.PairAgain
                || failed instanceof VizioTv.PairAgain) return "Pair it again in Remotes";
        if (failed instanceof RokuTv.ControlOff) return RokuSetup.CONTROL_OFF;
        if (failed instanceof AdbMediaNetwork.ConsentRequired) return "Trust this network in ADB devices first";
        if (TvRemoteDevices.pairingFailure(failed) || failed instanceof javax.net.ssl.SSLHandshakeException)
            return "Its identity changed · Pair it again in Remotes";
        if (failed instanceof YouTubeTvWire.Rejected || failed instanceof UnsupportedOperationException)
            return "The device declined that";
        return "It didn't answer · Make sure it's on and on this Wi-Fi";
    }

    /**
     * Closes {@code connection} once the command stops being valid or after {@link #LIMIT_MS}, so a blocked read or
     * a device that answers slowly ends the command. Cancel the result when the command is done.
     */
    static java.util.concurrent.Future<?> guard(AutoCloseable connection, BooleanSupplier valid) {
        // A backstop: the command's own check already holds its deadline, counted from before it connected.
        long end = android.os.SystemClock.elapsedRealtime() + LIMIT_MS;
        java.util.concurrent.atomic.AtomicBoolean closed = new java.util.concurrent.atomic.AtomicBoolean();
        return WATCH.scheduleWithFixedDelay(() -> {
            if (closed.get() || valid.getAsBoolean() && android.os.SystemClock.elapsedRealtime() < end) return;
            closed.set(true);
            try { connection.close(); } catch (Exception ignored) { /* It's closing anyway. */ }
        }, 200L, 200L, java.util.concurrent.TimeUnit.MILLISECONDS);
    }

    private static String wake(Context c, String id, BooleanSupplier valid) throws Exception {
        if (!TvWake.configured(c, id)) return "Set up Wake-on-LAN on its remote page first";
        TvWake.send(c, id, valid);
        return null;
    }

    private static String lg(Context c, String id, String command, String channel, BooleanSupplier valid)
            throws Exception {
        JSONObject record = WebOsDevices.record(c, id);
        boolean power = command.equals("tv_off"), media = command.equals("tv_play") || command.equals("tv_pause");
        if (power && !record.has("power")) return "Turn it off once from its remote page to allow this";
        if (!power && !media && !WebOsDevices.remoteApproved(c, id)) return "Allow TV controls on its remote page first";
        try (WebOsWire wire = new WebOsWire()) {
            WebOsDevices.beginRemote(c, id, wire);
            java.util.concurrent.Future<?> watch = guard(wire, valid);
            try {
                lgConnector.connect(wire, c, record.getString("host"), record.getString("pin"));
                if (!valid.getAsBoolean()) return STOPPED;
                if (media) {
                    WebOsDevices.registerMedia(wire, id, record);
                    if (!valid.getAsBoolean()) return STOPPED;
                    wire.playback(command.equals("tv_play") ? "play" : "pause");
                } else if (power) {
                    wire.register(WebOsDevices.grantKey(id, record, true), true, true);
                    if (LgRemoteStatus.power(wire) == LgRemotePanel.PowerState.STANDBY) return ALREADY_OFF;
                    wire.request(WebOsWire.RemoteRequest.POWER_OFF, null, valid);
                } else if (command.startsWith("tv_channel")) {
                    return lgChannel(c, id, record, wire, command, channel, valid);
                } else if (command.equals("tv_input")) {
                    return lgInput(id, record, wire, valid);
                } else {
                    WebOsDevices.registerRemote(wire, id, record);
                    switch (command) {
                        case "tv_volume_up" -> wire.request(WebOsWire.RemoteRequest.UP, null, valid);
                        case "tv_volume_down" -> wire.request(WebOsWire.RemoteRequest.DOWN, null, valid);
                        default -> wire.request(WebOsWire.RemoteRequest.MUTE,
                                new JSONObject().put("mute", command.equals("tv_mute")), valid);
                    }
                }
            } finally {
                watch.cancel(false);
                WebOsDevices.endRemote(wire);
            }
        }
        return null;
    }

    /** LG channels, on Live TV only, as the remote's channel buttons and 123 keypad send them. */
    private static String lgChannel(Context c, String id, JSONObject record, WebOsWire wire, String command,
            String channel, BooleanSupplier valid) throws Exception {
        WebOsDevices.registerRemote(wire, id, record);
        if (!valid.getAsBoolean()) return STOPPED;
        String foreground = wire.request(WebOsWire.RemoteRequest.FOREGROUND, null, valid).optString("appId");
        if (!LgRemoteStatus.LIVE_TV.equalsIgnoreCase(foreground)) return LIVE_TV_FIRST;
        switch (command) {
            case "tv_channel_up" -> wire.request(WebOsWire.RemoteRequest.CHANNEL_UP, null, valid);
            case "tv_channel_down" -> wire.request(WebOsWire.RemoteRequest.CHANNEL_DOWN, null, valid);
            default -> {
                try {
                    wire.request(WebOsWire.RemoteRequest.OPEN_CHANNEL, new JSONObject().put("channelNumber", channel), valid);
                } catch (UnsupportedOperationException byIdOnly) {
                    // A TV that opens a channel only by its own ID gets the number typed, as on its remote.
                    String endpoint = wire.request(WebOsWire.RemoteRequest.POINTER, null, valid).getString("socketPath");
                    try (WebOsWire keys = new WebOsWire()) {
                        WebOsDevices.beginRemote(c, id, keys);
                        java.util.concurrent.Future<?> watch = guard(keys, valid);
                        try {
                            lgConnector.pointer(keys, c, record.getString("host"), record.getString("pin"), endpoint);
                            if (!valid.getAsBoolean()) return STOPPED;
                            // Typed digits go to whatever is in front: it must still be Live TV before every key.
                            keys.typeChannel(channel, valid, () -> {
                                try {
                                    return LgRemoteStatus.LIVE_TV.equalsIgnoreCase(wire.request(
                                            WebOsWire.RemoteRequest.FOREGROUND, null, valid).optString("appId"));
                                } catch (Exception unknown) {
                                    return false;
                                }
                            });
                        } catch (WebOsWire.LeftLiveTv left) {
                            return LIVE_TV_FIRST;
                        } finally {
                            watch.cancel(false);
                            WebOsDevices.endRemote(keys);
                        }
                    }
                }
            }
        }
        return null;
    }

    /** The LG remote's Source tap: the next connected input. */
    private static String lgInput(String id, JSONObject record, WebOsWire wire, BooleanSupplier valid) throws Exception {
        WebOsDevices.registerRemote(wire, id, record);
        if (!valid.getAsBoolean()) return STOPPED;
        LgRemoteStatus.Input next = LgRemoteStatus.inputsOnly(wire).next();
        if (next == null) return CHOOSE_INPUT;
        if (!valid.getAsBoolean()) return STOPPED;
        try {
            wire.request(WebOsWire.RemoteRequest.INPUT, new JSONObject().put("inputId", next.id()), valid);
        } catch (WebOsWire.CommandDenied denied) {
            // The same approval can open the input's own app.
            if (!next.app().matches("com\\.webos\\.app\\.[A-Za-z0-9.]{1,64}")) throw denied;
            wire.request(WebOsWire.RemoteRequest.OPEN, new JSONObject().put("id", next.app()), valid);
        }
        return null;
    }

    private static String samsung(Context c, String id, String command, String channel, BooleanSupplier valid)
            throws Exception {
        if (command.equals("tv_off")) {
            // Samsung's power key switches: a TV that reports standby isn't switched back on.
            SamsungTv.Info info = SamsungTv.Info.UNKNOWN;
            try (YouTubeTvWire.Call call = new YouTubeTvWire.Call(3200, valid)) {
                info = SamsungTv.readInfo(c, id, call);
            } catch (Exception unavailable) { /* Optional: the key still goes to a TV that answers. */ }
            if (info.power() == LgRemotePanel.PowerState.STANDBY) return ALREADY_OFF;
        }
        SamsungTv tv = new SamsungTv();
        java.util.concurrent.Future<?> watch = guard(tv, valid);
        try {
            try {
                tv.connectSaved(c, id);
            } catch (Exception failed) {
                // Connected, then no answer until the command's time ran out: the TV is showing its Allow prompt.
                // A TV that went away meanwhile reports as not answering.
                if (tv.stoppedAwaitingApproval()) return APPROVAL;
                throw failed;
            }
            if (!valid.getAsBoolean()) return STOPPED;
            boolean mute = command.equals("tv_mute") || command.equals("tv_unmute");
            // A channel number is typed as on its remote: the digits, its dash key, then Enter.
            if (command.equals("tv_channel")) tv.typeChannel(channel, valid);
            else tv.click(switch (command) {
                case "tv_volume_up" -> SamsungTv.Key.VOLUP;
                case "tv_volume_down" -> SamsungTv.Key.VOLDOWN;
                case "tv_mute", "tv_unmute" -> SamsungTv.Key.MUTE;
                case "tv_off" -> SamsungTv.Key.POWER;
                case "tv_play" -> SamsungTv.Key.PLAY;
                case "tv_channel_up" -> SamsungTv.Key.CHUP;
                case "tv_channel_down" -> SamsungTv.Key.CHDOWN;
                case "tv_input" -> SamsungTv.Key.SOURCE;
                default -> SamsungTv.Key.PAUSE;
            }, valid);
            // The key leaves on the connection's own thread: closing before it's sent would drop it.
            if (!tv.drained(1500L)) return valid.getAsBoolean() ? "It didn't answer · Make sure it's on and on this Wi-Fi"
                    : STOPPED;
            if (command.equals("tv_input")) return SOURCE_MENU;
            return mute ? MUTE_SWITCHED : null;  // Samsung TVs have one mute key
        } finally {
            watch.cancel(false);
            tv.close();
        }
    }

    private static String androidTv(TvRemoteDevices.Device device, String command, BooleanSupplier valid)
            throws Exception {
        try (TvRemoteWire wire = TvRemoteDevices.openSavedRemote(device)) {
            java.util.concurrent.Future<?> watch = guard(wire, valid);
            wire.sendOnlyWhile(valid);
            try {
                wire.startVisibleRemote();
                if (!valid.getAsBoolean()) return STOPPED;
                LgRemotePanel.PowerState power = wire.power();
                switch (command) {
                    case "tv_volume_up", "tv_volume_down", "tv_mute", "tv_unmute" -> {
                        if (!wire.hasVolumeControls()) return "Its volume is on another device";
                        boolean mute = command.equals("tv_mute") || command.equals("tv_unmute");
                        // Its mute key switches, so mute and unmute wait for the TV to say which it is.
                        if (mute && !wire.awaitSound(1500L))
                            return valid.getAsBoolean() ? "Couldn't tell if it's muted · Use its remote page" : STOPPED;
                        if (command.equals("tv_mute") && wire.muted()) return null;
                        if (command.equals("tv_unmute") && !wire.muted()) return null;
                        if (!valid.getAsBoolean()) return STOPPED;
                        wire.volumeKey(command.equals("tv_volume_up") ? KeyEvent.KEYCODE_VOLUME_UP
                                : command.equals("tv_volume_down") ? KeyEvent.KEYCODE_VOLUME_DOWN
                                : KeyEvent.KEYCODE_VOLUME_MUTE);
                    }
                    case "tv_off" -> {
                        if (power == LgRemotePanel.PowerState.STANDBY) return ALREADY_OFF;
                        wire.pressPower();
                    }
                    case "tv_on" -> {
                        if (power == LgRemotePanel.PowerState.ON) return ALREADY_ON;
                        if (power != LgRemotePanel.PowerState.STANDBY)
                            return "Couldn't tell if it's on · Use its remote page";
                        wire.pressPower();
                    }
                    default -> wire.playback(command.equals("tv_play"));
                }
                Thread.sleep(150L);  // The key reaches the device before the connection closes
            } finally {
                watch.cancel(false);
            }
        }
        return null;
    }

    static final String NOT_LEARNED = "That button isn't learned yet · Learn it on the Pod",
            POWER_SWITCHED = "Sent · its one power button switches it";
    /** Between a channel's digits, as the Pod's 123 keypad sends them. */
    static final long IR_DIGIT_GAP_MS = 350L;

    /** An IR remote: its learned codes go out through the USB-C IR blaster. */
    private static String ir(Context c, String id, String command, String channel, BooleanSupplier valid)
            throws InterruptedException {
        IrRemotes.Remote r = IrRemotes.find(c, id);
        if (r == null) return GONE;
        IrBlaster blaster = IrBlaster.get(c);
        String problem = IrSend.waitReady(blaster, r.via, valid);
        if (problem != null) return problem;
        String note = null;
        String key;
        switch (command) {
            case "tv_volume_up" -> key = IrRemotes.VOL_UP;
            case "tv_volume_down" -> key = IrRemotes.VOL_DOWN;
            case "tv_mute", "tv_unmute" -> { key = IrRemotes.MUTE; note = MUTE_SWITCHED; }
            case "tv_channel_up" -> key = IrRemotes.CH_UP;
            case "tv_channel_down" -> key = IrRemotes.CH_DOWN;
            case "tv_input" -> key = IrRemotes.INPUT;
            case "tv_on", "tv_off" -> {
                // A learned hold (an AC's Off) gives each its own code; otherwise its one button switches.
                boolean off = command.equals("tv_off") && r.has(IrRemotes.POWER + IrRemotes.HOLD);
                key = off ? IrRemotes.POWER + IrRemotes.HOLD : IrRemotes.POWER;
                if (!off && !(command.equals("tv_on") && r.has(IrRemotes.POWER + IrRemotes.HOLD))) note = POWER_SWITCHED;
            }
            case "tv_play", "tv_pause" -> {
                boolean pause = command.equals("tv_pause") && r.has(IrRemotes.PLAY + IrRemotes.HOLD);
                key = pause ? IrRemotes.PLAY + IrRemotes.HOLD : IrRemotes.PLAY;
                if (!pause && !(command.equals("tv_play") && r.has(IrRemotes.PLAY + IrRemotes.HOLD))) note = PLAY_SWITCHED;
            }
            case "tv_channel" -> {
                java.util.List<IrCapture> codes = new java.util.ArrayList<>();
                for (char ch : channel.toCharArray()) {
                    IrCapture code = r.signal(ch == '-' ? IrRemotes.DASH : IrRemotes.digit(ch - '0'));
                    if (code == null) return ch == '-' ? NO_NUMBERS : NOT_LEARNED;
                    codes.add(code);
                }
                for (int i = 0; i < codes.size(); i++) {
                    if (!valid.getAsBoolean()) return STOPPED;
                    if (i > 0) Thread.sleep(IR_DIGIT_GAP_MS);
                    blaster.send(codes.get(i), r.via);
                }
                return null;
            }
            default -> { return "The device declined that"; }
        }
        IrCapture code = r.signal(key);
        if (code == null) return NOT_LEARNED;
        if (!valid.getAsBoolean()) return STOPPED;
        blaster.send(code, r.via);
        return note;
    }

    private static String keyRemote(Context c, String id, String command, String channel, BooleanSupplier valid)
            throws Exception {
        try (KeyRemote remote = KeyRemote.forDevice(c, id, valid, () -> { })) {
            java.util.concurrent.Future<?> watch = guard(remote, valid);
            try {
                return keys(remote, command, channel, valid);
            } finally {
                watch.cancel(false);
            }
        }
    }

    private static String keys(KeyRemote remote, String command, String channel, BooleanSupplier valid)
            throws Exception {
        LgRemotePanel.PowerState power = remote.open();
        if (!valid.getAsBoolean()) return STOPPED;
        RokuTv.Remote roku = remote instanceof RokuTv.Remote r ? r : null;
        VizioTv.Remote vizioTv = remote instanceof VizioTv.Remote v ? v : null;
        boolean play = command.equals("tv_play");
        switch (command) {
            case "tv_channel_up", "tv_channel_down" -> {
                boolean up = command.equals("tv_channel_up");
                if (roku != null && roku.tv) roku.press(up ? "ChannelUp" : "ChannelDown");
                else if (vizioTv != null) vizioTv.channel(up);
                else return NO_CHANNELS;  // A Roku streaming stick
                return null;
            }
            case "tv_channel" -> {
                // Roku writes a sub-channel with a period (11.1), as its 123 keypad does.
                if (roku != null && roku.tv) roku.channel(channel.replace('-', '.'));
                else if (vizioTv != null) return NO_NUMBERS;
                else return NO_CHANNELS;
                return null;
            }
            case "tv_input" -> {
                if (vizioTv != null) vizioTv.nextInput();
                else if (roku != null && roku.tv) return CHOOSE_INPUT;  // Roku TVs list inputs, with no next-input key
                else return NO_INPUTS;
                return null;
            }
            case "tv_volume_up", "tv_volume_down", "tv_mute", "tv_unmute" -> {
                boolean mute = command.equals("tv_mute") || command.equals("tv_unmute");
                if (roku != null) {
                    if (!roku.tv) return "Its volume is on the TV's own remote";
                    roku.press(mute ? "VolumeMute" : command.equals("tv_volume_up") ? "VolumeUp" : "VolumeDown");
                } else if (mute && remote instanceof AppleTv.Remote) {
                    return "Apple TV has no mute";
                } else if (mute && remote instanceof VizioTv.Remote vizio) {
                    vizio.mute(command.equals("tv_mute"));
                    return null;
                } else {
                    remote.volume(mute ? KeyEvent.KEYCODE_VOLUME_MUTE : command.equals("tv_volume_up")
                            ? KeyEvent.KEYCODE_VOLUME_UP : KeyEvent.KEYCODE_VOLUME_DOWN);
                }
                return mute ? MUTE_SWITCHED : null;  // Roku, Fire TV and Android's mute key switch
            }
            case "tv_off" -> {
                if (power == LgRemotePanel.PowerState.STANDBY) return ALREADY_OFF;
                if (roku != null) roku.press("PowerOff");
                else if (remote instanceof FireTv.Remote fire) fire.power(false);
                // An Apple TV sleeps when it isn't known to be asleep; others need to say they're on.
                else if (power == LgRemotePanel.PowerState.ON || remote instanceof AppleTv.Remote) remote.power();
                else return "Couldn't tell if it's on · Use its remote page";
                return null;
            }
            case "tv_on" -> {
                if (power == LgRemotePanel.PowerState.ON) return ALREADY_ON;
                if (roku != null) roku.press("PowerOn");
                else if (remote instanceof FireTv.Remote fire) fire.power(true);
                else if (power == LgRemotePanel.PowerState.STANDBY) remote.power();
                else return "Couldn't tell if it's on · Use its remote page";
                return null;
            }
            default -> {
                if (remote instanceof AppleTv.Remote apple) apple.playback(play);
                else if (remote instanceof VizioTv.Remote vizio)
                    vizio.media(play ? MediaWidgetLayout.PLAY : MediaWidgetLayout.PAUSE);
                else if (remote instanceof AdbRemote adb) adb.playback(play);
                else {
                    // Roku and Fire TV have one key for both.
                    if (roku != null) roku.press("Play");
                    else if (remote instanceof FireTv.Remote fire) fire.media(1);
                    else remote.volume(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE);
                    return PLAY_SWITCHED;
                }
                return null;
            }
        }
    }
}
