package app.inairos.toolkit;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * IR remotes the owner set up: a name, a template and the codes learned for its buttons. Stored in Toolkit's private
 * preferences (portable: included in settings backups). A button's hold code, when learned, is its key plus ".hold".
 */
final class IrRemotes {
    private IrRemotes() {}

    static final String STORE = "toolkit_ir_remotes", KEY = "remotes", LAST = "last_used";
    static final int MAX_REMOTES = 16, MAX_CODES = 160, MAX_NAME = 32;
    static final String HOLD = ".hold";
    static final int FLIP_AUTO = 0, FLIP_ALWAYS = 1, FLIP_NEVER = 2;
    static final String[] FLIP_NAMES = {"Automatic", "Always", "Never"};
    /** Which blaster a remote sends and learns through: IrBlaster.VIA_AUTO, VIA_USB or VIA_HUB. */
    static final String[] VIA_NAMES = {"Automatic", "USB IR", "IR hub"};
    /** IR remote IDs: "ir:1", "ir:2"... */
    static final String PREFIX = "ir:";

    static boolean isId(String id) { return id != null && id.startsWith(PREFIX); }

    enum Kind {
        TV("TV"), SET_TOP("Set-top box"), PROJECTOR("Projector"), SOUNDBAR("Soundbar or speaker"),
        AC("AC"), LIGHT("Light"), FAN("Fan"), CUSTOM("Custom");
        final String label;
        Kind(String label) { this.label = label; }
        /** Uses the TV Remote, Navigate, Media and 123 pages. */
        boolean tvPages() { return this == TV || this == SET_TOP || this == PROJECTOR || this == SOUNDBAR; }
        static Kind of(String name) {
            for (Kind k : values()) if (k.name().equals(name)) return k;
            return null;
        }
    }

    // Button keys. TV-style remotes share the TV Remote pages' buttons.
    static final String POWER = "power", INPUT = "input", VOL_UP = "vol_up", VOL_DOWN = "vol_down", MUTE = "mute",
            CH_UP = "ch_up", CH_DOWN = "ch_down", DASH = "dash", UP = "up", DOWN = "down", LEFT = "left",
            RIGHT = "right", OK = "ok", BACK = "back", HOME = "home", MENU = "menu", PLAY = "play_pause",
            STOP = "stop", REWIND = "rewind", FORWARD = "forward", PREVIOUS = "previous", NEXT = "next";
    static String digit(int d) { return "digit" + d; }
    // Light and fan.
    static final String BRIGHTER = "brighter", DIMMER = "dimmer", MODE = "mode", SPEED_UP = "speed_up",
            SPEED_DOWN = "speed_down", OSCILLATE = "oscillate", TIMER = "timer";
    // A ceiling fan's own buttons.
    static final String LOW = "low", MED = "med", HIGH = "high", LIGHT = "light", LIGHT_DIM = "light_dim";
    static final String[] FAN_SPEEDS = {LOW, MED, HIGH}, FAN_SPEED_NAMES = {"Low", "Med", "High"};
    static final String[] FAN_TIMERS = {"timer_1h", "timer_2h", "timer_4h", "timer_8h"},
            FAN_TIMER_NAMES = {"1h", "2h", "4h", "8h"};
    // A color light: separate On and Off, its colors in the order the common color remotes have them, effects, the
    // effect speed and pause, and My colors (each color channel up or down, and saved DIY colors).
    static final String ON = "on", OFF = "off", PAUSE = "pause", MODE_DOWN = "mode_down";
    static final int COLOR_COUNT = 20;
    /** The colors' keys. The first five keep the keys older builds used (Red, Green, Blue, White, Warm). */
    static final String[] LIGHT_COLORS = new String[COLOR_COUNT];
    static {
        String[] first = {"c_red", "c_green", "c_blue", "c_white", "c_warm"};
        for (int i = 0; i < COLOR_COUNT; i++) LIGHT_COLORS[i] = i < first.length ? first[i] : "c_" + (i + 1);
    }
    /** How each color looks on the Pod, as the common 44-key remote lays them out (R, G, B, W, then four columns). */
    static final int[] COLOR_SWATCHES = {0xffff3b30, 0xff22c55e, 0xff2f6bff, 0xfff4f6f8, 0xffff7a1a, 0xff4cd964,
            0xff1e9bff, 0xffffb3cf, 0xffff8f1f, 0xff2ee6e6, 0xff3a3fc4, 0xffffc0cb, 0xffffa51f, 0xff17a2a2, 0xff7a1f55,
            0xff9fdcf5, 0xffffd60a, 0xff0e7c8c, 0xffc2378a, 0xffa7e6f7};
    static final String[] EFFECTS = {"e_flash", "e_strobe", "e_fade", "e_smooth", "e_auto", "e_jump3", "e_jump7",
            "e_fade3", "e_fade7"};
    static final String[] EFFECT_NAMES = {"Flash", "Strobe", "Fade", "Smooth", "Auto", "Jump 3", "Jump 7", "Fade 3",
            "Fade 7"};
    static final String[] MY_COLORS = {"red_up", "red_down", "green_up", "green_down", "blue_up", "blue_down"};
    static final String[] MY_COLOR_NAMES = {"Red up", "Red down", "Green up", "Green down", "Blue up", "Blue down"};
    static final int DIY_COUNT = 6, SCENE_COUNT = 8;
    static String diy(int i) { return "diy" + (i + 1); }
    static String scene(int i) { return "scene" + (i + 1); }

    // ----- Which buttons a fan or light has (its Buttons list) -----

    /** Fan buttons: Power (Off on a ceiling fan), Low/Med/High, Slower and Faster, Light, Light dimmer, Timer chips, ... */
    static final int F_POWER = 1, F_SPEEDS = 2, F_STEPS = 4, F_LIGHT = 8, F_DIM = 16, F_TIMERS = 32, F_OSCILLATE = 64,
            F_MODE = 128, F_TIMER = 256, FAN_ALL = 511;
    static final int FAN_CEILING = F_POWER | F_SPEEDS | F_LIGHT | F_TIMERS,
            FAN_TOWER = F_POWER | F_STEPS | F_OSCILLATE | F_MODE | F_TIMER;
    /** Light buttons: Brighter and Dimmer, Effects, Speed and Pause, My colors, Mode and Speed (its own layout), Scenes, On and Off. */
    static final int L_DIM = 1, L_EFFECTS = 2, L_SPEED = 4, L_MINE = 8, L_WHEEL = 16, L_SCENES = 32, L_ON_OFF = 64,
            LIGHT_ALL = 127;
    static final int LIGHT_COLOR = L_DIM | L_EFFECTS | L_SPEED | L_MINE, LIGHT_WHEEL = L_DIM | L_WHEEL | L_SCENES;
    /** The color counts the Buttons list offers (the common remotes have 20, 16 or 4; 0 for none). */
    static final int[] COLOR_CHOICES = {20, 16, 12, 4, 0};
    static final int CUSTOM_BUTTONS = 12;
    static String custom(int i) { return "b" + (i + 1); }
    // AC: a setting's learned code, "ac.cool.24" (fan Auto) or "ac.cool.24.low" (another fan speed).
    static final String[] AC_MODES = {"cool", "heat", "dry", "fan", "auto"};
    static final String[] AC_MODE_NAMES = {"Cool", "Heat", "Dry", "Fan", "Auto"};
    static String ac(String mode, int temp) { return "ac." + mode + "." + temp; }
    static String ac(String mode, int temp, String fan) {
        return AcCodes.AUTO.equals(fan) || fan == null ? ac(mode, temp) : ac(mode, temp) + "." + fan;
    }
    /** An AC's other buttons, in the order they fill the page: the first three on the main page, the rest under More. */
    static final String[] AC_EXTRAS = {AcCodes.SWING, AcCodes.SLEEP, AcCodes.TURBO, AcCodes.DIRECT, AcCodes.LED,
            AcCodes.CLEAN, "timer_on", "timer_off", "shortcut"};
    static final String[] AC_EXTRA_NAMES = {"Swing", "Sleep", "Turbo", "Direct", "LED display", "Clean", "Timer on",
            "Timer off", "Shortcut"};
    static final int AC_MAIN_EXTRAS = 3, AC_ALL_MODES = (1 << 5) - 1;

    /** The buttons a template has, in learning order. */
    static List<String> buttons(Kind kind) {
        List<String> b = new ArrayList<>();
        switch (kind) {
            case TV, SET_TOP -> {
                Collections.addAll(b, POWER, INPUT, VOL_UP, VOL_DOWN, MUTE, CH_UP, CH_DOWN, UP, DOWN, LEFT, RIGHT, OK,
                        BACK, HOME, MENU, PLAY, STOP, REWIND, FORWARD, PREVIOUS, NEXT);
                for (int d = 1; d <= 9; d++) b.add(digit(d));
                b.add(digit(0));
                b.add(DASH);
            }
            case PROJECTOR -> Collections.addAll(b, POWER, INPUT, VOL_UP, VOL_DOWN, MUTE, UP, DOWN, LEFT, RIGHT, OK,
                    BACK, HOME, MENU, PLAY, STOP, REWIND, FORWARD, PREVIOUS, NEXT);
            case SOUNDBAR -> Collections.addAll(b, POWER, INPUT, VOL_UP, VOL_DOWN, MUTE, PLAY, STOP, REWIND, FORWARD,
                    PREVIOUS, NEXT);
            case AC -> {
                b.add(POWER);
                Collections.addAll(b, AC_EXTRAS);
            }
            case LIGHT -> {
                Collections.addAll(b, POWER, ON, OFF, BRIGHTER, DIMMER);
                Collections.addAll(b, LIGHT_COLORS);
                Collections.addAll(b, EFFECTS);
                Collections.addAll(b, SPEED_DOWN, PAUSE, SPEED_UP);
                Collections.addAll(b, MY_COLORS);
                for (int i = 0; i < DIY_COUNT; i++) b.add(diy(i));
                Collections.addAll(b, MODE_DOWN, MODE);
                for (int i = 0; i < SCENE_COUNT; i++) b.add(scene(i));
            }
            case FAN -> {
                Collections.addAll(b, POWER, LOW, MED, HIGH, SPEED_DOWN, SPEED_UP, LIGHT, LIGHT_DIM);
                Collections.addAll(b, FAN_TIMERS);
                Collections.addAll(b, OSCILLATE, MODE, TIMER);
            }
            case CUSTOM -> { for (int i = 0; i < CUSTOM_BUTTONS; i++) b.add(custom(i)); }
        }
        return b;
    }

    /** Buttons whose hold sends a second learned code instead of repeating (Power: On and Off; Play: Play and Pause). */
    static boolean twoCode(Kind kind, String key) {
        return POWER.equals(key) || PLAY.equals(key);
    }

    /**
     * Whether learning this button also asks for its hold code (Power: On then Off). Not a ceiling fan's Off, nor a light
     * whose On and Off are buttons of their own.
     */
    static boolean asksHold(Remote r, String key) {
        if (r == null || !twoCode(r.kind, key)) return false;
        if (r.kind == Kind.FAN && (r.fanMask() & F_SPEEDS) != 0) return false;
        return r.kind != Kind.LIGHT || (r.lightMask() & L_ON_OFF) == 0;
    }

    /** Buttons that repeat while held (when they have no hold code of their own). */
    static boolean repeats(String key) {
        return switch (key) {
            case VOL_UP, VOL_DOWN, CH_UP, CH_DOWN, UP, DOWN, LEFT, RIGHT, BRIGHTER, DIMMER, SPEED_UP, SPEED_DOWN,
                    REWIND, FORWARD, LIGHT_DIM, "red_up", "red_down", "green_up", "green_down", "blue_up", "blue_down" -> true;
            default -> false;
        };
    }

    /** The name shown and spoken for a button. */
    static String label(Remote r, String key) {
        if (key == null) return "";
        if (key.equals(PLAY + HOLD)) return "Pause (hold)";
        if (key.endsWith(HOLD)) return label(r, key.substring(0, key.length() - HOLD.length())) + " (hold)";
        if (key.startsWith("ac.")) {
            String[] p = key.split("\\.");
            if (p.length == 3 || p.length == 4) {
                for (int i = 0; i < AC_MODES.length; i++)
                    if (AC_MODES[i].equals(p[1]))
                        return AC_MODE_NAMES[i] + " " + p[2] + "°" + (p.length == 4 ? " fan " + AcCodes.fanName(p[3]) : "");
            }
            return key;
        }
        for (int i = 0; i < AC_EXTRAS.length; i++) if (AC_EXTRAS[i].equals(key)) return AC_EXTRA_NAMES[i];
        if (key.startsWith("digit")) return key.substring(5);
        for (int i = 0; i < LIGHT_COLORS.length; i++) if (LIGHT_COLORS[i].equals(key)) return colorName(i);
        for (int i = 0; i < EFFECTS.length; i++) if (EFFECTS[i].equals(key)) return EFFECT_NAMES[i];
        for (int i = 0; i < MY_COLORS.length; i++) if (MY_COLORS[i].equals(key)) return MY_COLOR_NAMES[i];
        for (int i = 0; i < FAN_SPEEDS.length; i++) if (FAN_SPEEDS[i].equals(key)) return FAN_SPEED_NAMES[i];
        for (int i = 0; i < FAN_TIMERS.length; i++) if (FAN_TIMERS[i].equals(key)) return "Timer " + FAN_TIMER_NAMES[i];
        if (key.matches("diy[1-6]")) return "DIY " + key.substring(3);
        if (key.matches("scene[1-8]")) return "Scene " + key.substring(5);
        // A ceiling fan's Power button is its Off.
        if (POWER.equals(key) && r != null && r.kind == Kind.FAN && (r.fanMask() & F_SPEEDS) != 0) return "Off";
        if (r != null && r.kind == Kind.CUSTOM && key.startsWith("b")) {
            String n = r.names.get(key);
            return n == null || n.isEmpty() ? "Button " + key.substring(1) : n;
        }
        return switch (key) {
            case POWER -> "Power";
            case INPUT -> "Source";
            case VOL_UP -> "Volume up";
            case VOL_DOWN -> "Volume down";
            case MUTE -> "Mute";
            case CH_UP -> "Channel up";
            case CH_DOWN -> "Channel down";
            case DASH -> "Dash";
            case UP -> "Up";
            case DOWN -> "Down";
            case LEFT -> "Left";
            case RIGHT -> "Right";
            case OK -> "OK";
            case BACK -> "Back";
            case HOME -> "Home";
            case MENU -> "Menu";
            case PLAY -> "Play";
            case STOP -> "Stop";
            case REWIND -> "Rewind";
            case FORWARD -> "Fast forward";
            case PREVIOUS -> "Previous";
            case NEXT -> "Next";
            case BRIGHTER -> "Brighter";
            case DIMMER -> "Dimmer";
            case MODE -> r != null && r.kind == Kind.LIGHT && (r.lightMask() & L_WHEEL) != 0 ? "Mode up" : "Mode";
            case SPEED_UP -> r != null && r.kind == Kind.LIGHT && (r.lightMask() & L_WHEEL) != 0 ? "Speed up" : "Faster";
            case SPEED_DOWN -> r != null && r.kind == Kind.LIGHT && (r.lightMask() & L_WHEEL) != 0 ? "Speed down" : "Slower";
            case MODE_DOWN -> "Mode down";
            case OSCILLATE -> "Oscillate";
            case TIMER -> "Timer";
            case ON -> "On";
            case OFF -> "Off";
            case PAUSE -> "Pause";
            case LIGHT -> "Light";
            case LIGHT_DIM -> "Light dimmer";
            default -> key;
        };
    }

    static final class Remote {
        final String id;
        String name;
        final Kind kind;
        /** Flip the Pod's remote page for a USB IR blaster at the Pod's bottom: FLIP_AUTO (by tilt), FLIP_ALWAYS, FLIP_NEVER. */
        int flip = FLIP_AUTO;
        /** Send through: IrBlaster.VIA_AUTO (the USB IR blaster when it's plugged in, else the hub), VIA_USB or VIA_HUB. */
        int via = IrBlaster.VIA_AUTO;
        /** AC: Fahrenheit when the remote shows it. */
        boolean fahrenheit;
        /** AC: the modes the AC has, one bit per AcCodes.MODES entry. */
        int acModes = AC_ALL_MODES;
        /** AC: the buttons the AC has, one bit per AC_EXTRAS entry; -1 until the owner chooses (see acExtras()). */
        int acExtras = -1;
        /** Fan: its buttons (F_ bits); -1 until chosen (see fanMask()). */
        int fanButtons = -1;
        /** Light: its buttons (L_ bits) and how many colors it has; -1 until chosen. */
        int lightButtons = -1, lightColors = -1;
        final Map<String, String> codes = new LinkedHashMap<>();
        // Keyed like codes (including .hold). Missing means no carrier was measured.
        final Map<String, Integer> carriers = new LinkedHashMap<>();
        IrCapture signal(String key) {
            int[] d = code(key);
            return d == null ? null : new IrCapture(d, carriers.getOrDefault(key, 0));
        }
        // Provenance is separate from the timings so earlier builds can still read saved buttons.
        final java.util.Set<String> matched = new java.util.LinkedHashSet<>();
        boolean hasRecording() { return codes.keySet().stream().anyMatch(k -> !matched.contains(k)); }
        Map<String, IrTvMatches.Signal> signals() {
            Map<String, IrTvMatches.Signal> result = new LinkedHashMap<>();
            for (String key : codes.keySet()) if (!matched.contains(key)) {
                int[] times = code(key);
                IrTvMatches.Signal signal = times == null ? null : IrTvMatches.Signal.from(times);
                if (signal != null) result.put(key, signal);
            }
            return result;
        }
        Map<String, String> missing(IrTvMatches.Profile profile) {
            Map<String, String> out = new LinkedHashMap<>();
            if (kind == Kind.CUSTOM || kind == Kind.AC) return out;
            var allowed = buttons(kind);
            for (var item : profile.buttons().entrySet()) {
                String key = item.getKey();
                String base = key.endsWith(HOLD) ? key.substring(0, key.length()-HOLD.length()) : key;
                // A new hold would change the timing of an existing tap. Protect the pair together.
                if (!allowed.contains(base) || !base.equals(key) && !twoCode(kind, base)
                        || has(base) || has(base + HOLD) || !profile.buttons().containsKey(base)) continue;
                if (IrDpad.conflict(this, base, profile.buttons().get(base), profile.buttons()) != null) continue;
                out.put(key, IrCodec.store(item.getValue().pulses()));
            }
            return out;
        }
        final Map<String, String> names = new LinkedHashMap<>();

        Remote(String id, String name, Kind kind) {
            this.id = id;
            this.name = name;
            this.kind = kind;
        }

        int[] code(String key) { return IrCodec.load(codes.get(key)); }
        boolean has(String key) { return codes.containsKey(key); }

        /** Learnable buttons with a code. */
        int learned() {
            int n = 0;
            for (String k : codes.keySet()) if (!k.endsWith(HOLD)) n++;
            return n;
        }

        /** AC: the temperatures learned for a mode, low to high. */
        List<Integer> temps(String mode) {
            List<Integer> t = new ArrayList<>();
            String prefix = "ac." + mode + ".";
            for (String k : codes.keySet()) {
                if (!k.startsWith(prefix)) continue;
                try {
                    t.add(Integer.parseInt(k.substring(prefix.length())));
                } catch (NumberFormatException ignored) { }
            }
            Collections.sort(t);
            return t;
        }

        int minTemp() { return AcCodes.minTemp(fahrenheit); }
        int maxTemp() { return AcCodes.maxTemp(fahrenheit); }


        /** The modes Mode steps through, in the remote's order (at least one). */
        List<String> acModeList() {
            List<String> out = new ArrayList<>();
            for (int i = 0; i < AcCodes.MODES.length; i++) if ((acModes & 1 << i) != 0) out.add(AcCodes.MODES[i]);
            if (out.isEmpty()) out.add(AcCodes.COOL);
            return out;
        }

        /** Until the owner chooses a layout, show the buttons learned so far. */
        List<String> acExtras() {
            List<String> out = new ArrayList<>();
            for (int i = 0; i < AC_EXTRAS.length; i++) {
                boolean on = acExtras >= 0 ? (acExtras & 1 << i) != 0 : has(AC_EXTRAS[i]);
                if (on) out.add(AC_EXTRAS[i]);
            }
            return out;
        }

        /** The mask the Buttons list starts from. */
        int acExtrasMask() {
            int m = 0;
            List<String> on = acExtras();
            for (int i = 0; i < AC_EXTRAS.length; i++) if (on.contains(AC_EXTRAS[i])) m |= 1 << i;
            return m;
        }


        /**
         * The fan's buttons. Until the owner chooses: a ceiling fan's when one of its own buttons is learned, else the
         * tower fan's (what this page had before ceiling fans).
         */
        int fanMask() {
            if (fanButtons >= 0) return fanButtons & FAN_ALL;
            for (String k : codes.keySet())
                if (k.equals(LOW) || k.equals(MED) || k.equals(HIGH) || k.equals(LIGHT) || k.startsWith("timer_"))
                    return FAN_CEILING;
            return FAN_TOWER;
        }

        int lightMask() { return lightButtons >= 0 ? lightButtons & LIGHT_ALL : LIGHT_COLOR; }

        /** How many colors the light has (none on a Mode and Speed light unless chosen). */
        int colorCount() {
            if (lightColors >= 0) return lightColors;
            return (lightMask() & L_WHEEL) != 0 ? 0 : COLOR_COUNT;
        }
    }

    static String colorName(int i) {
        return switch (i) {
            case 0 -> "Red";
            case 1 -> "Green";
            case 2 -> "Blue";
            case 3 -> "White";
            default -> "Color " + (i + 1);
        };
    }

    // ----- Storage -----

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(STORE, Context.MODE_PRIVATE);
    }

    static synchronized List<Remote> all(Context c) {
        return parse(prefs(c).getString(KEY, ""));
    }

    static synchronized Remote find(Context c, String id) {
        if (id == null) return null;
        for (Remote r : all(c)) if (r.id.equals(id)) return r;
        return null;
    }

    static synchronized boolean any(Context c) { return !all(c).isEmpty(); }

    /** Adds a remote with a unique ID; null when the limit is reached. */
    static synchronized Remote add(Context c, String name, Kind kind) {
        List<Remote> list = all(c);
        if (list.size() >= MAX_REMOTES || kind == null) return null;
        int n = 1;
        for (Remote r : list) {
            try {
                n = Math.max(n, Integer.parseInt(r.id.substring(3)) + 1);
            } catch (RuntimeException ignored) { }
        }
        Remote r = new Remote(PREFIX + n, cleanName(name, kind.label), kind);
        r.fahrenheit = kind == Kind.AC && fahrenheitDefault();
        list.add(r);
        save(c, list);
        // An ID can come back after a delete or reset: start without that remote's last AC setting or group.
        c.getApplicationContext().getSharedPreferences(AC_STORE, Context.MODE_PRIVATE).edit().remove(r.id).apply();
        c.getApplicationContext().getSharedPreferences(LAST_STORE, Context.MODE_PRIVATE).edit().remove(r.id).apply();
        DeviceGroups.forget(c, r.id);
        return r;
    }

    static boolean fahrenheitDefault() {
        String country = Locale.getDefault().getCountry();
        return "US".equals(country) || "LR".equals(country) || "MM".equals(country) || "BS".equals(country)
                || "KY".equals(country) || "PW".equals(country) || "BZ".equals(country);
    }

    static String cleanName(String name, String fallback) {
        String n = name == null ? "" : name.replaceAll("[\\p{Cntrl}]", " ").trim().replaceAll("\\s+", " ");
        if (n.length() > MAX_NAME) n = n.substring(0, MAX_NAME).trim();
        return n.isEmpty() ? fallback : n;
    }

    /** Applies a change to one remote and saves; false when it's gone. */
    static synchronized boolean update(Context c, String id, java.util.function.Consumer<Remote> change) {
        List<Remote> list = all(c);
        for (Remote r : list) {
            if (!r.id.equals(id)) continue;
            change.accept(r);
            save(c, list);
            return true;
        }
        return false;
    }

    static boolean rename(Context c, String id, String name) {
        return update(c, id, r -> r.name = cleanName(name, r.name));
    }

    static synchronized boolean setCode(Context c, String id, String key, int[] code) {
        return saveCapture(c, find(c, id), key, new IrCapture(code, 0));
    }

    static boolean sameRecording(Remote expected, Remote current) {
        return expected != null && current != null && current.kind == expected.kind && current.id.equals(expected.id)
                && current.name.equals(expected.name) && current.via == expected.via
                && current.codes.equals(expected.codes) && current.carriers.equals(expected.carriers)
                && current.matched.equals(expected.matched) && current.names.equals(expected.names)
                && current.fahrenheit == expected.fahrenheit && current.acModes == expected.acModes
                && current.acExtras == expected.acExtras && current.fanButtons == expected.fanButtons
                && current.lightButtons == expected.lightButtons && current.lightColors == expected.lightColors;
    }

    static boolean saveCapture(Context c, Remote expected, String key, IrCapture capture) {
        return saveCapture(c, expected, key, capture, false);
    }

    static boolean onlineKey(Remote r, String key) {
        String base = key.endsWith(HOLD) ? key.substring(0, key.length()-HOLD.length()) : key;
        return buttons(r.kind).contains(base) && (base.equals(key) || twoCode(r.kind, base));
    }

    /** Only the reviewed, tested key. Never replace a tap and its hold in one operation. */
    static boolean saveOnlineButton(Context c, Remote r, String key, IrTvMatches.Signal signal, boolean replace) {
        if (r == null || signal == null || key == null || r.has(key) != replace || !onlineKey(r, key))
            return false;
        if (key.endsWith(HOLD) && !r.has(key.substring(0, key.length() - HOLD.length()))) return false;
        return saveCapture(c, r, key, IrCapture.recorded(signal.pulses(), 0), true);
    }

    private static synchronized boolean saveCapture(Context c, Remote expected, String key, IrCapture capture, boolean online) {
        if (expected == null || key == null || capture == null || capture.pulses() == null
                || capture.pulses().length < 2 || capture.pulses().length > IrCodec.MAX_DURATIONS) return false;
        String value = IrCodec.store(capture.pulses());
        if (IrCodec.load(value) == null) return false;
        String before = prefs(c).getString(KEY, "");
        List<Remote> list = parse(before);
        for (Remote r : list) if (sameRecording(expected, r)) {
            if (r.codes.size() >= MAX_CODES && !r.codes.containsKey(key)) return false;
            r.codes.put(key, value);
            if (IrCapture.measured(capture.carrierHz())) r.carriers.put(key, capture.carrierHz());
            else r.carriers.remove(key);
            if (online) r.matched.add(key);
            else r.matched.remove(key);
            String json = toJson(list).toString();
            if (json.length() > MAX_STORED) return false;
            // A malformed key must not produce a successful save that disappears at the next load.
            boolean readable = false;
            for (Remote restored : parse(json)) if (sameRecording(r, restored)) { readable = true; break; }
            if (!readable) return false;
            if (prefs(c).edit().putString(KEY, json).commit()) return true;
            prefs(c).edit().putString(KEY, before).apply();
            return false;
        }
        return false;
    }

    /** All IR remotes' stored text, at most (about 1 MB; a backup holds up to 2 MB). */
    static final int MAX_STORED = 1_000_000;

    /** Backed-up IR remotes: a list where every entry is a valid remote. */
    static boolean validEncoded(String text) {
        if (text == null) return false;
        if (text.isEmpty()) return true;
        if (text.length() > MAX_STORED) return false;
        try {
            JSONArray a = new JSONArray(text);
            return a.length() <= MAX_REMOTES && parse(text).size() == a.length();
        } catch (JSONException invalid) {
            return false;
        }
    }

    static boolean clearCode(Context c, String id, String key) {
        return update(c, id, r -> { r.codes.remove(key); r.codes.remove(key + HOLD); r.carriers.remove(key); r.carriers.remove(key + HOLD); r.matched.remove(key); r.matched.remove(key + HOLD); });
    }

    /** An explicit import or removal applies to the exact remote reviewed. Re-read it under the write lock. */
    static synchronized boolean editMatched(Context c, Remote expected, IrTvMatches.Profile add) {
        String before = prefs(c).getString(KEY, "");
        List<Remote> list = all(c);
        for (Remote r : list) if (sameRecording(expected, r)) {
            if (add == null) {
                r.codes.keySet().removeAll(r.matched);
                r.carriers.keySet().removeAll(r.matched);
                r.matched.clear();
            } else {
                Map<String, String> missing = r.missing(add);
                if (missing.isEmpty() || missing.size() + r.codes.size() > MAX_CODES) return false;
                r.codes.putAll(missing);
                r.matched.addAll(missing.keySet());
            }
            String value = toJson(list).toString();
            if (value.length() > MAX_STORED || !validEncoded(value)) return false;
            if (prefs(c).edit().putString(KEY, value).commit()) return true;
            prefs(c).edit().putString(KEY, before).apply();
            return false;
        }
        return false;
    }

    static synchronized boolean delete(Context c, String id) {
        List<Remote> list = all(c);
        boolean removed = list.removeIf(r -> r.id.equals(id));
        if (removed) {
            save(c, list);
            c.getApplicationContext().getSharedPreferences(AC_STORE, Context.MODE_PRIVATE).edit().remove(id).apply();
            c.getApplicationContext().getSharedPreferences(LAST_STORE, Context.MODE_PRIVATE).edit().remove(id).apply();
            if (id.equals(prefs(c).getString(LAST, ""))) prefs(c).edit().remove(LAST).apply();
        }
        return removed;
    }

    // ----- A fan's last speed and a light's last color (what Toolkit last sent; device-only, not backed up) -----

    static final String LAST_STORE = "toolkit_ir_last";

    /** The fan speed or light color Toolkit sent last, shown selected on the page; "" when none. */
    static String lastSent(Context c, String id) {
        return id == null ? "" : c.getApplicationContext().getSharedPreferences(LAST_STORE, Context.MODE_PRIVATE)
                .getString(id, "");
    }

    /** Notes a sent button: a fan speed or a light color is remembered; a ceiling fan's Off clears its speed. */
    static void noteSent(Context c, Remote r, String key) {
        if (r == null || key == null) return;
        String value = null;
        if (r.kind == Kind.FAN) {
            for (String s : FAN_SPEEDS) if (s.equals(key)) value = key;
            if (POWER.equals(key) && (r.fanMask() & F_SPEEDS) != 0) value = "";
        } else if (r.kind == Kind.LIGHT) {
            for (String s : LIGHT_COLORS) if (s.equals(key)) value = key;
        }
        if (value == null) return;
        SharedPreferences p = c.getApplicationContext().getSharedPreferences(LAST_STORE, Context.MODE_PRIVATE);
        if (value.isEmpty()) p.edit().remove(r.id).apply();
        else p.edit().putString(r.id, value).apply();
    }

    // ----- An AC's last setting (what Toolkit last sent; device-only, not backed up) -----

    static final String AC_STORE = "toolkit_ir_ac";

    static AcCodes.State loadAc(Context c, String id) {
        String v = c.getApplicationContext().getSharedPreferences(AC_STORE, Context.MODE_PRIVATE).getString(id, "");
        String[] p = v.split("\\|");
        if (p.length != 6 || AcCodes.modeIndex(p[1]) < 0 || AcCodes.fanIndex(p[3]) < 0) return null;
        try {
            boolean f = "1".equals(p[5]);
            return new AcCodes.State("1".equals(p[0]), p[1], AcCodes.clampTemp(Integer.parseInt(p[2]), f), p[3],
                    "1".equals(p[4]), f);
        } catch (NumberFormatException bad) {
            return null;
        }
    }

    static void saveAc(Context c, String id, AcCodes.State s) {
        if (id == null || s == null) return;
        c.getApplicationContext().getSharedPreferences(AC_STORE, Context.MODE_PRIVATE).edit()
                .putString(id, (s.on() ? "1" : "0") + "|" + s.mode() + "|" + s.temp() + "|" + s.fan() + "|"
                        + (s.sleep() ? "1" : "0") + "|" + (s.fahrenheit() ? "1" : "0")).apply();
    }

    /** Shortcuts and voice use the same stored button codes as the Pod page. */
    static int[] sendable(Context c, Remote r, String key) {
        if (r == null || key == null) return null;
        int[] code = r.code(key);
        if (code != null) noteSent(c, r, key);
        return code;
    }

    /** The IR remote opened last, for voice commands; "" when none. */
    static String lastUsed(Context c) { return prefs(c).getString(LAST, ""); }
    static void setLastUsed(Context c, String id) { prefs(c).edit().putString(LAST, id == null ? "" : id).apply(); }

    /** Written before returning, so a backup or the Pod page right after sees the learned code. */
    @android.annotation.SuppressLint("ApplySharedPref")
    private static void save(Context c, List<Remote> list) {
        prefs(c).edit().putString(KEY, toJson(list).toString()).commit();
    }

    // ----- JSON (storage and backups) -----

    static JSONArray toJson(List<Remote> list) {
        JSONArray a = new JSONArray();
        try {
            for (Remote r : list) {
                JSONObject o = new JSONObject();
                o.put("id", r.id);
                o.put("name", r.name);
                o.put("kind", r.kind.name());
                o.put("flip", r.flip != FLIP_NEVER);  // Older builds read this one
                o.put("flipMode", r.flip);
                if (r.via != IrBlaster.VIA_AUTO) o.put("via", r.via);
                if (r.kind == Kind.AC) {
                    o.put("f", r.fahrenheit);
                    if (r.acModes != AC_ALL_MODES) o.put("acModes", r.acModes);
                    if (r.acExtras >= 0) o.put("acExtras", r.acExtras);
                }
                if (r.kind == Kind.FAN && r.fanButtons >= 0) o.put("fanButtons", r.fanButtons);
                if (r.kind == Kind.LIGHT && r.lightButtons >= 0) o.put("lightButtons", r.lightButtons);
                if (r.kind == Kind.LIGHT && r.lightColors >= 0) o.put("lightColors", r.lightColors);
                JSONObject codes = new JSONObject();
                for (Map.Entry<String, String> e : r.codes.entrySet()) codes.put(e.getKey(), e.getValue());
                o.put("codes", codes);
                if (!r.carriers.isEmpty()) o.put("carrierHz", new JSONObject(r.carriers));
                if (!r.matched.isEmpty()) o.put("matched", new JSONArray(r.matched));
                if (!r.names.isEmpty()) {
                    JSONObject names = new JSONObject();
                    for (Map.Entry<String, String> e : r.names.entrySet()) names.put(e.getKey(), e.getValue());
                    o.put("names", names);
                }
                a.put(o);
            }
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        return a;
    }

    /** Remotes from stored or backed-up text; anything malformed is skipped, so a bad entry can't hide the rest. */
    static List<Remote> parse(String text) {
        List<Remote> list = new ArrayList<>();
        if (text == null || text.isEmpty()) return list;
        try {
            JSONArray a = new JSONArray(text);
            for (int i = 0; i < a.length() && list.size() < MAX_REMOTES; i++) {
                Remote r = remote(a.optJSONObject(i));
                if (r != null && list.stream().noneMatch(x -> x.id.equals(r.id))) list.add(r);
            }
        } catch (JSONException ignored) { }
        return list;
    }

    private static Remote remote(JSONObject o) {
        if (o == null) return null;
        String id = o.optString("id", "");
        Kind kind = Kind.of(o.optString("kind", ""));
        if (!id.matches("ir:[0-9]{1,6}") || kind == null) return null;
        Remote r = new Remote(id, cleanName(o.optString("name", ""), kind.label), kind);
        int mode = o.optInt("flipMode", o.optBoolean("flip", true) ? FLIP_AUTO : FLIP_NEVER);
        r.flip = mode >= FLIP_AUTO && mode <= FLIP_NEVER ? mode : FLIP_AUTO;
        int via = o.optInt("via", IrBlaster.VIA_AUTO);
        r.via = via >= IrBlaster.VIA_AUTO && via <= IrBlaster.VIA_HUB ? via : IrBlaster.VIA_AUTO;
        r.fahrenheit = kind == Kind.AC && o.optBoolean("f", false);
        if (kind == Kind.AC) {
            // Ignore legacy "family" metadata. Keep the chosen layout, units and actual recordings.
            int modes = o.optInt("acModes", AC_ALL_MODES) & AC_ALL_MODES;
            r.acModes = modes == 0 ? AC_ALL_MODES : modes;
            int extras = o.optInt("acExtras", -1);
            r.acExtras = extras < 0 ? -1 : extras & (1 << AC_EXTRAS.length) - 1;
        }
        if (kind == Kind.FAN) {
            int fan = o.optInt("fanButtons", -1);
            r.fanButtons = fan < 0 || (fan & FAN_ALL) == 0 ? -1 : fan & FAN_ALL;
        }
        if (kind == Kind.LIGHT) {
            int light = o.optInt("lightButtons", -1);
            r.lightButtons = light < 0 ? -1 : light & LIGHT_ALL;
            int colors = o.optInt("lightColors", -1);
            r.lightColors = colors >= 0 && colors <= COLOR_COUNT ? colors : -1;
        }
        List<String> allowed = buttons(kind);
        JSONObject codes = o.optJSONObject("codes");
        if (codes != null) {
            for (java.util.Iterator<String> it = codes.keys(); it.hasNext() && r.codes.size() < MAX_CODES; ) {
                String key = it.next();
                String base = key.endsWith(HOLD) ? key.substring(0, key.length() - HOLD.length()) : key;
                boolean known = allowed.contains(base) || kind == Kind.AC && acKey(r, base);
                if (!known || key.endsWith(HOLD) && !twoCode(kind, base)) continue;
                String value = codes.optString(key, "");
                if (IrCodec.load(value) != null) r.codes.put(key, value);
            }
        }
        JSONObject carriers = o.optJSONObject("carrierHz");
        if (carriers != null) for (String key : r.codes.keySet()) {
            Object hz = carriers.opt(key);
            if (hz instanceof Integer n && IrCapture.measured(n)) r.carriers.put(key, n);
        }
        JSONArray matched = o.optJSONArray("matched");
        if (matched != null) {
            for (int i = 0; i < Math.min(matched.length(), MAX_CODES); i++) {
                String key = matched.optString(i);
                if (r.has(key)) r.matched.add(key);
            }
        }
        JSONObject names = o.optJSONObject("names");
        if (names != null && kind == Kind.CUSTOM) {
            for (int i = 0; i < CUSTOM_BUTTONS; i++) {
                String n = cleanName(names.optString(custom(i), ""), "");
                if (!n.isEmpty()) r.names.put(custom(i), n);
            }
        }
        return r;
    }

    private static boolean acKey(Remote r, String key) {
        String[] p = key.split("\\.");
        if (p.length != 3 && p.length != 4 || !"ac".equals(p[0])) return false;
        if (p.length == 4 && !AcCodes.LOW.equals(p[3]) && !AcCodes.MED.equals(p[3]) && !AcCodes.HIGH.equals(p[3])) return false;
        boolean mode = false;
        for (String m : AC_MODES) mode |= m.equals(p[1]);
        if (!mode || !p[2].matches("[0-9]{2}")) return false;
        int t = Integer.parseInt(p[2]);
        return t >= 16 && t <= 86;
    }
}
