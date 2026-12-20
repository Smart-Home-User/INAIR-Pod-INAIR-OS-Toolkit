package app.inairos.toolkit;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** Manual external shortcuts retain action 29. IR keeps its original target and transport.
 * A network target is a local reference, never an address, user-supplied key or last-used TV. */
final class RemoteShortcut {
    static final String LABEL = "Send remote command";
    static final String CHOOSE = "Choose a remote command";
    static final String MISSING = "Choose this remote again";
    static final String DISABLED = "Turn on Remote Controls in Widget Deck";
    static final String STORE = "toolkit_remote_shortcuts";
    private RemoteShortcut() {}

    enum Kind { LG, SAMSUNG, ROKU, FIRE_TV, APPLE_TV, VIZIO, ANDROID, ADB }
    record Device(String id, String label, String type, Kind kind) {}
    record Option(String command, String text) {}
    record Binding(String id, String command, String channel) {
        boolean allowed() {
            return !id.isEmpty() && !IrRemotes.isId(id) && VoiceTv.COMMANDS.contains(command)
                    && ("tv_channel".equals(command) ? VoiceText.validChannel(channel) : channel.isEmpty());
        }
        String encode() { return command + "\n" + channel + "\n" + id; }
    }

    static List<Option> options(Kind kind, boolean wake, boolean approved, boolean off) {
        boolean lg = kind == Kind.LG, samsung = kind == Kind.SAMSUNG, roku = kind == Kind.ROKU;
        boolean togglePlay = roku || kind == Kind.FIRE_TV;
        List<Option> items = new ArrayList<>();
        if (!lg || approved) {
            String suffix = roku ? " (Roku TV only)" : "";
            items.add(new Option("tv_volume_up", "Volume up" + suffix));
            items.add(new Option("tv_volume_down", "Volume down" + suffix));
            if (samsung || togglePlay || kind == Kind.ADB)
                items.add(new Option("tv_mute", "Mute / unmute" + suffix));
            else if (kind != Kind.APPLE_TV) {
                items.add(new Option("tv_mute", "Mute"));
                items.add(new Option("tv_unmute", "Unmute"));
            }
        }
        items.add(new Option("tv_play", togglePlay ? "Play / pause" : "Play"));
        if (!togglePlay) items.add(new Option("tv_pause", "Pause"));
        if ((lg && approved) || samsung || roku || kind == Kind.VIZIO) {
            String suffix = roku ? " (Roku TV only)" : "";
            items.add(new Option("tv_channel_up", "Channel up" + suffix));
            items.add(new Option("tv_channel_down", "Channel down" + suffix));
            if (kind != Kind.VIZIO) items.add(new Option("tv_channel", "Channel number" + suffix));
            if (!roku) items.add(new Option("tv_input", samsung ? "Open source menu" : "Next input"));
        }
        if (!(lg || samsung) || wake) items.add(new Option("tv_on", "Power on"));
        if (!lg || off) items.add(new Option("tv_off", "Power off"));
        return items;
    }

    static List<Option> options(Context c, Device d) {
        boolean lg = d.kind == Kind.LG;
        boolean wake = (lg || d.kind == Kind.SAMSUNG) && TvWake.configured(c, d.id);
        boolean off = false;
        if (lg) try { off = WebOsDevices.record(c, d.id).has("power"); }
        catch (Exception unavailable) { return List.of(); }
        return options(d.kind, wake, lg && WebOsDevices.remoteApproved(c, d.id), off);
    }

    /** Saved records only. No discovery, network connection or change to Voice's preferred device. */
    static List<Device> devices(Context c) {
        List<Device> out = new ArrayList<>();
        if (!AppPreferences.areRemoteCastControlsEnabled(c)) return out;
        TvRemoteDevices.init(c);
        AdbMediaDevices.init(c);
        for (String id : WebOsDevices.keys(c))
            out.add(new Device(id, WebOsDevices.label(c,id), "LG TV", Kind.LG));
        for (TvSetup.Brand brand : TvSetup.Brand.values()) {
            Kind kind = switch (brand) {
                case APPLE_TV -> Kind.APPLE_TV;
                case FIRE_TV -> Kind.FIRE_TV;
                case VIZIO -> Kind.VIZIO;
                case ROKU -> Kind.ROKU;
                case SAMSUNG -> Kind.SAMSUNG;
            };
            for (String id : brand.keys(c)) out.add(new Device(id, brand.label(c,id), brand.brief, kind));
        }
        for (var d : TvRemoteDevices.devices()) out.add(new Device(d.key(), d.name, "Android TV", Kind.ANDROID));
        for (var d : AdbMediaDevices.devices()) out.add(new Device(d.key(), d.name, "ADB · Unencrypted", Kind.ADB));
        return out;
    }

    static boolean network(String target) {
        return target != null && target.length() == 35 && target.matches("rc:[a-f0-9]{32}");
    }
    static boolean valid(String target) { return network(target) || IrSend.valid(target); }

    // Only the random reference travels in settings backups. Forgetting invalidates old references
    // even if another device later uses the same name or a previous ID is paired again.
    private static SharedPreferences store(Context c) {
        return c.getSharedPreferences(STORE, Context.MODE_PRIVATE);
    }
    static Binding get(Context c, String key) {
        if (!network(key)) return null;
        String[] p = store(c).getString(key,"").split("\n",3);
        if (p.length != 3) return null;
        Binding b = new Binding(p[2],p[0],p[1]);
        return b.allowed() ? b : null;
    }
    static synchronized String bind(Context c, Binding b) {
        if (!b.allowed() || !enabled(c,b)) return "";
        String value = b.encode();
        SharedPreferences prefs = store(c);
        var all = prefs.getAll();
        for (var entry : all.entrySet())
            if (value.equals(entry.getValue()) && network(entry.getKey())) return entry.getKey();
        String key = "rc:" + UUID.randomUUID().toString().replace("-","");
        prefs.edit().putString(key, value).apply();
        return key;
    }
    static synchronized void forget(Context c, String id) {
        if (id == null || id.isEmpty() || IrRemotes.isId(id)) return;
        var prefs = store(c);
        var edit = prefs.edit();
        for (String key : prefs.getAll().keySet()) {
            Binding b = get(c,key);
            if (b != null && b.id.equals(id)) edit.remove(key);
        }
        edit.apply();
    }
    static synchronized void clear(Context c) { store(c).edit().clear().apply(); }
    private static boolean enabled(Context c, Binding b) {
        return AppPreferences.areRemoteCastControlsEnabled(c) && VoiceTv.saved(c,b.id);
    }
    static String title(Context c, String key) {
        if (!network(key)) return IrSend.title(c,key);
        Binding b = get(c,key);
        if (b == null || !VoiceTv.saved(c,b.id)) return MISSING;
        for (Device d : devices(c)) if (b.id.equals(d.id)) {
            for (Option o : options(c,d)) if (b.command.equals(o.command))
                return d.label + " · " + (b.channel.isEmpty() ? o.text : "Channel " + b.channel);
            return d.label + " · Command unavailable";
        }
        return AppPreferences.areRemoteCastControlsEnabled(c) ? MISSING : "Remote Controls off";
    }

    private static final ThreadPoolExecutor SEND = new ThreadPoolExecutor(1,1,30,TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(4), r -> { Thread t = new Thread(r,"RemoteShortcut"); t.setDaemon(true); return t; });
    static void send(Context c, String key, BooleanSupplier scene, BooleanSupplier current, Consumer<String> result) {
        long queued = android.os.SystemClock.elapsedRealtime();
        Handler main = new Handler(Looper.getMainLooper());
        try {
            SEND.execute(() -> {
                String note;
                try {
                    if (!scene.getAsBoolean()) return;
                    note = RemoteTap.fresh(queued) ? run(c,key,current) : "Remote request expired";
                } catch (RuntimeException unavailable) { note = "Remote command unavailable"; }
                String message = note;
                main.post(() -> { if (current.getAsBoolean()) result.accept(message); });
            });
        } catch (java.util.concurrent.RejectedExecutionException busy) {
            result.accept("Remote busy");
        }
    }

    static String run(Context c, String key, BooleanSupplier current) {
        Binding b = get(c,key);
        if (b == null) return MISSING;
        if (!current.getAsBoolean()) return VoiceTv.STOPPED;
        if (!AppPreferences.areRemoteCastControlsEnabled(c)) return DISABLED;
        for (Device d : devices(c)) if (b.id.equals(d.id)) {
            if (options(c,d).stream().noneMatch(o -> o.command.equals(b.command)))
                return "Check permissions and commands in Paired devices";
            String note = VoiceTv.run(c,b.id,b.command,b.channel, () -> current.getAsBoolean()
                    && b.equals(get(c,key)) && AppPreferences.areRemoteCastControlsEnabled(c));
            if (VoiceTv.MUTE_SWITCHED.equals(note) || VoiceTv.PLAY_SWITCHED.equals(note)) return null;
            return note;
        }
        return MISSING;
    }
}
