package app.inairos.toolkit;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The voice commands: what each one is called, the ways to say it, where it works, and matching what was heard to
 * the closest one. Names (apps, automations, gesture modes, widget pages) are passed in fresh for every match, and
 * the user's own phrases point at a command plus the thing's ID, never its name. Pure and English only.
 */
final class VoiceCommands {
    private VoiceCommands() {}

    /** Where a command works. */
    enum Where { ANYWHERE, DISPLAY, MULTI, NO_DISPLAY }

    /** What a command needs filled in from what was said. */
    enum Slot { NONE, APP, AUTOMATION, MODE, PAGE, PERCENT, DURATION, TARGET, CHANNEL, WINDOW_VALUE }

    static final String APPS = "Apps & automations", ASSISTANTS = "AI assistants", WINDOWS = "Windows",
            GESTURES = "Gestures", MEDIA = "Media & volume", TV = "TV", POD = "Pod controls",
            WIDGETS = "Widgets & timers", HELP = "Help";
    static final List<String> GROUPS = List.of(APPS, ASSISTANTS, WINDOWS, GESTURES, MEDIA, TV, POD, WIDGETS, HELP);

    /** Exact AI 3D on and off for a spoken command: the helper's voice-only action codes (no button has them). */
    static final int AI3D_ON_ACTION = 1001, AI3D_OFF_ACTION = 1002;

    /**
     * The app each assistant command opens (AssistantChoices; checked installed when it's said). Gemini and Grok Live
     * start the same way as the AI & Voice Assistant button choice.
     */
    static final Map<String, String> ASSISTANT_APPS = Map.of(
            "gemini_live", "com.google.android.apps.bard", "gemini_camera", "com.google.android.apps.bard",
            "gemini_screen", "com.google.android.apps.bard", "grok_live", "ai.x.grok", "grok_camera", "ai.x.grok",
            "grok_screen", "ai.x.grok", "chatgpt_voice", "com.openai.chatgpt",
            "google_assistant", "com.google.android.googlequicksearchbox");
    /** The apps' names for "isn't installed". */
    private static final Map<String, String> ASSISTANT_NAMES = Map.of("com.google.android.apps.bard", "Gemini",
            "ai.x.grok", "Grok", "com.openai.chatgpt", "ChatGPT", "com.google.android.googlequicksearchbox", "Google");

    /** Words that can go around any command without changing it ("switch to", "turn the ... to 40 percent"). */
    static final Set<String> GLUE = Set.of("to", "at", "into", "in", "set", "make", "change", "turn", "switch", "put",
            "go", "percent", "use", "with");

    /** The gesture modes voice can choose, as Toolkit names them, and what to say. */
    static final Map<String, String> MODE_NAMES = new LinkedHashMap<>();
    static {
        MODE_NAMES.put("TRACKPAD", "Trackpad");
        MODE_NAMES.put("SCROLL", "Scroll");
        MODE_NAMES.put("SWIPE", "Swipe");
        MODE_NAMES.put("DPAD", "D-pad");
        MODE_NAMES.put("MEDIA", "Media");
        MODE_NAMES.put("VOLUME", "Volume");
        MODE_NAMES.put("READER", "Reader");
        MODE_NAMES.put("DRAW", "Draw");
    }
    /** Modes whose names are also other commands' words: they need "mode" or "gestures" said with them. */
    private static final Set<String> MODE_NEEDS_KEYWORD = Set.of("MEDIA", "VOLUME");

    record Command(String id, String group, String title, String[] examples, Where where, Slot slot, boolean asks,
            Set<String> glue, String[][][] ways) {
        /** On the page's Pod screen tab (works without an external display) rather than External display. */
        boolean podScreen() { return where == Where.ANYWHERE || where == Where.NO_DISPLAY; }
    }

    /**
     * What the Pod can do right now. {@code single}: the external display is known to be in single-window mode.
     * {@code installed}: which assistant apps are installed (null: not checked). {@code tv}: the last-used TV's name
     * ("" none yet, null not checked).
     */
    record State(boolean display, boolean single, boolean widgets, boolean fan, Set<String> installed, String tv) {
        State(boolean display, boolean single, boolean widgets, boolean fan) {
            this(display, single, widgets, fan, null, null);
        }
    }

    /** One of the user's own phrases: say {@code phrase} to run {@code command} on {@code target} (an ID). */
    record Own(String phrase, String command, String target) {}

    /** A match: the command, what it's for (an ID or a number) and its name, and how close it was. */
    record Match(Command command, String target, String targetName, double score, boolean exact, boolean own) {
        String title() { return VoiceCommands.title(command, targetName); }
    }

    /** The names a slot can be filled with: name shown to the user -> ID. Fresh for every match. */
    record Names(Map<String, String> apps, Map<String, String> automations, Map<String, String> modes,
            Map<String, String> pages, Map<String, String> targets) {
        /** {@code targets}: the user's chosen shortcuts and activities, stored value -> current name (never matched by name). */
        Names(Map<String, String> apps, Map<String, String> automations, Map<String, String> modes,
                Map<String, String> pages) {
            this(apps, automations, modes, pages, Map.of());
        }
        static Names none() { return new Names(Map.of(), Map.of(), Map.of(), Map.of(), Map.of()); }
        Map<String, String> of(Slot slot) {
            return switch (slot) {
                case APP -> apps;
                case AUTOMATION -> automations;
                case MODE -> modes;
                case PAGE -> pages;
                default -> Map.of();
            };
        }
    }

    static final List<Command> ALL = new ArrayList<>();
    private static final Map<String, Command> BY_ID = new LinkedHashMap<>();

    private static void add(String id, String group, String title, String examples, Where where, Slot slot,
            boolean asks, String glue, String... ways) {
        String[][][] parsed = new String[ways.length][][];
        for (int w = 0; w < ways.length; w++) {
            if (ways[w].isEmpty()) { parsed[w] = new String[0][]; continue; }
            String[] groups = ways[w].split(" ");
            parsed[w] = new String[groups.length][];
            for (int g = 0; g < groups.length; g++) parsed[w][g] = groups[g].split("\\|");
        }
        Set<String> extra = glue.isEmpty() ? Set.of() : Set.of(glue.split(" "));
        Command command = new Command(id, group, title, examples.split(" / "), where, slot, asks, extra, parsed);
        ALL.add(command);
        BY_ID.put(id, command);
    }

    static {
        // Apps & automations
        add("open_app", APPS, "Open an app", "Open Settings / Launch Gallery / Start Files", Where.DISPLAY, Slot.APP,
                false, "app application", "open|launch|start|show|run");
        add("close_app", APPS, "Close an app", "Close Settings / Quit Gallery", Where.DISPLAY, Slot.APP, true,
                "app application window", "close|quit|exit|kill");
        add("app_drawer", APPS, "App drawer", "Open the app drawer / Show all apps", Where.DISPLAY, Slot.NONE, false,
                "open show app apps", "drawer", "all apps");
        add("run_automation", APPS, "Run an automation", "Run Movie night / Start automation Reading", Where.DISPLAY,
                Slot.AUTOMATION, false, "automation", "run|start|do");
        // Windows
        add("window_controls", WINDOWS, "Window controls", "Window controls / Open display controls",
                Where.DISPLAY, Slot.NONE, false, "open show mode display",
                "window|windows|display controls|settings|menu|panel", "2d|3d|resolution", "single|multi window|windows",
                "multiwindow");
        for(VoiceWindow op:VoiceWindow.values())
            add(op.id(),WINDOWS,op.title,op.examples,op.distance()?Where.MULTI:Where.DISPLAY,
                    op.named()?Slot.APP:op.number()?Slot.WINDOW_VALUE:Slot.NONE,op.asks(),"");
        add("recenter_view", WINDOWS, "Recenter view", "Recenter view / Recenter", Where.MULTI, Slot.NONE, false,
                "view screen scene all everything windows", "recenter", "reset view");
        add("recenter_cursor", WINDOWS, "Recenter cursor", "Recenter cursor / Find the pointer", Where.DISPLAY,
                Slot.NONE, false, "", "recenter|center|reset|find cursor|pointer|mouse");
        add("fullscreen", WINDOWS, "Toggle app fullscreen", "Fullscreen / Toggle fullscreen", Where.MULTI, Slot.NONE,
                false, "toggle app", "fullscreen");
        add("make_fullscreen", WINDOWS, "Make app fullscreen", "Enter fullscreen / Maximize", Where.MULTI, Slot.NONE,
                false, "app window", "enter|make fullscreen", "maximize|maximise");
        add("desktop", WINDOWS, "Go to desktop", "Go to desktop / Exit fullscreen", Where.MULTI, Slot.NONE, false,
                "app window", "desktop", "exit|leave|close fullscreen", "minimize|minimise");
        add("window_top", WINDOWS, "Move window to the top", "Window to the top / Pin the window", Where.MULTI,
                Slot.NONE, false, "move app center", "window|app top|up", "pin window|app");
        add("window_bottom", WINDOWS, "Move window to the bottom", "Window to the bottom", Where.MULTI, Slot.NONE,
                false, "move app center", "window|app bottom|down");
        add("window_center", WINDOWS, "Center window", "Center the window / Window to the middle", Where.MULTI,
                Slot.NONE, false, "move app", "center|middle window|app");
        add("back", WINDOWS, "Go back", "Go back / Back", Where.DISPLAY, Slot.NONE, false, "", "back");
        // Gestures
        add("gesture_mode", GESTURES, "Choose a gesture mode", "Trackpad mode / Switch to scroll / D-pad gestures",
                Where.DISPLAY, Slot.MODE, false, "", "mode|gestures|gesture", "");
        add("air_mouse", GESTURES, "Native Air Mouse", "Air mouse / Native mode", Where.DISPLAY, Slot.NONE, false,
                "native mode", "airmouse", "native");
        add("custom_on", GESTURES, "Turn on custom gestures", "Turn on gestures / Custom gestures on",
                Where.DISPLAY, Slot.NONE, false, "custom gestures gesture", "gestures|custom on|enable|start|activate");
        add("custom_off", GESTURES, "Turn off custom gestures", "Turn off gestures / Custom gestures off",
                Where.DISPLAY, Slot.NONE, false, "custom gestures gesture", "gestures|custom off|disable|stop|deactivate");
        add("ai3d", GESTURES, "Switch AI 3D", "AI 3D / Toggle AI 3D", Where.DISPLAY, Slot.NONE, false,
                "toggle mode", "ai 3d");
        // Media & volume (the Pod's own)
        add("play_pause", MEDIA, "Play or pause", "Play / Pause / Resume music", Where.ANYWHERE, Slot.NONE, false,
                "music media video song track", "play|pause|resume|unpause");
        add("stop_media", MEDIA, "Stop playback", "Stop the music / Stop playback", Where.ANYWHERE, Slot.NONE, false,
                "", "stop music|media|video|playback|song");
        add("next_track", MEDIA, "Next track", "Next track / Skip", Where.ANYWHERE, Slot.NONE, false,
                "track song video episode music", "next|skip");
        add("previous_track", MEDIA, "Previous track", "Previous track / Last song", Where.ANYWHERE, Slot.NONE,
                false, "track song video episode music", "previous", "last|back track|song|video|episode");
        add("volume_up", MEDIA, "Volume up", "Volume up / Louder", Where.ANYWHERE, Slot.NONE, false, "it",
                "volume|sound up|louder|raise|increase|higher", "louder");
        add("volume_down", MEDIA, "Volume down", "Volume down / Quieter", Where.ANYWHERE, Slot.NONE, false, "it",
                "volume|sound down|lower|quieter|decrease|reduce|softer", "quieter|softer");
        add("volume_set", MEDIA, "Set the volume", "Volume 40 / Set volume to 70 percent", Where.ANYWHERE,
                Slot.PERCENT, false, "level", "volume|sound");
        add("mute", MEDIA, "Mute", "Mute / Sound off", Where.ANYWHERE, Slot.NONE, false, "it", "mute|silence",
                "volume|sound off");
        add("unmute", MEDIA, "Unmute", "Unmute / Sound on", Where.ANYWHERE, Slot.NONE, false, "it", "unmute",
                "volume|sound on");
        // Pod controls
        add("brightness_set", POD, "Set the brightness", "Brightness 60 / Set brightness to 30 percent",
                Where.ANYWHERE, Slot.PERCENT, false, "screen pod level", "brightness|bright");
        add("brighter", POD, "Brighter", "Brighter / Brightness up", Where.ANYWHERE, Slot.NONE, false,
                "screen pod more", "brighter|brighten", "brightness up|increase|raise|higher|more");
        add("dimmer", POD, "Dimmer", "Dimmer / Brightness down", Where.ANYWHERE, Slot.NONE, false, "screen pod less",
                "dimmer|dim|darker|darken", "brightness down|lower|decrease|less");
        add("fan_default", POD, "Fan: auto", "Fan auto / Fan default", Where.ANYWHERE, Slot.NONE, false,
                "mode speed", "fan default|normal|auto|automatic|on|standard");
        add("fan_silent", POD, "Fan: silent", "Fan silent / Quiet fan", Where.ANYWHERE, Slot.NONE, true,
                "mode speed", "fan silent|quiet|low");
        add("fan_off", POD, "Fan: off", "Fan off / Turn off the fan", Where.ANYWHERE, Slot.NONE, true, "mode speed",
                "fan off|disable|stop");
        add("bluetooth_on", POD, "Turn on Bluetooth", "Turn on Bluetooth / Bluetooth on", Where.ANYWHERE, Slot.NONE,
                false, "", "bluetooth on|enable|start|activate");
        add("bluetooth_off", POD, "Turn off Bluetooth", "Turn off Bluetooth / Bluetooth off", Where.ANYWHERE,
                Slot.NONE, true, "", "bluetooth off|disable|stop|deactivate");
        add("wifi_on", POD, "Turn on Wi-Fi", "Turn on Wi-Fi / Wi-Fi on", Where.ANYWHERE, Slot.NONE, false, "",
                "wifi on|enable|start|activate");
        // Asks only while a network is connected (as the Pod page's switch does): see VoiceCommandSession.
        add("wifi_off", POD, "Turn off Wi-Fi", "Turn off Wi-Fi / Wi-Fi off", Where.ANYWHERE, Slot.NONE, true, "",
                "wifi off|disable|stop|deactivate");
        add("battery", POD, "Battery level", "Battery / How much battery is left", Where.ANYWHERE, Slot.NONE, false,
                "what whats how much left level percent charge", "battery");
        add("time", POD, "What time is it", "What time is it / Time", Where.ANYWHERE, Slot.NONE, false,
                "what whats current", "time");
        // Widgets & timers (on the Pod screen, without an external display)
        add("widgets", WIDGETS, "Show widgets", "Show widgets / Widget deck", Where.NO_DISPLAY, Slot.NONE, false,
                "show open deck", "widgets|widget");
        add("widget_page", WIDGETS, "Open a widget", "Open Clock / Show the Utilities widget", Where.NO_DISPLAY,
                Slot.PAGE, false, "widget page", "open|show|go");
        add("widget_next", WIDGETS, "Next widget", "Next widget / Next page", Where.NO_DISPLAY, Slot.NONE, false, "",
                "next widget|page");
        add("widget_previous", WIDGETS, "Previous widget", "Previous widget / Last page", Where.NO_DISPLAY,
                Slot.NONE, false, "", "previous|last|back widget|page");
        add("widgets_close", WIDGETS, "Close widgets", "Close widgets / Hide widgets", Where.NO_DISPLAY, Slot.NONE,
                false, "deck", "close|hide|exit widgets|widget");
        add("timer", WIDGETS, "Start a timer", "Set a timer for 5 minutes / 90 second timer", Where.NO_DISPLAY,
                Slot.DURATION, false, "start new for", "timer|countdown");
        add("timer_pause", WIDGETS, "Pause the timer", "Pause the timer", Where.NO_DISPLAY, Slot.NONE, false, "",
                "pause|stop|hold timer|countdown");
        add("timer_resume", WIDGETS, "Resume the timer", "Resume the timer", Where.NO_DISPLAY, Slot.NONE, false, "",
                "resume|continue|restart|unpause timer|countdown");
        add("timer_cancel", WIDGETS, "Cancel the timer", "Cancel the timer / Clear the timer", Where.NO_DISPLAY,
                Slot.NONE, false, "", "cancel|clear|reset|delete|remove timer|countdown");
        add("stopwatch_start", WIDGETS, "Start the stopwatch", "Start the stopwatch / Stopwatch", Where.NO_DISPLAY,
                Slot.NONE, false, "", "start|begin|resume|continue stopwatch", "stopwatch");
        add("stopwatch_stop", WIDGETS, "Stop the stopwatch", "Stop the stopwatch", Where.NO_DISPLAY, Slot.NONE, false,
                "", "stop|pause|hold stopwatch");
        add("stopwatch_reset", WIDGETS, "Reset the stopwatch", "Reset the stopwatch", Where.NO_DISPLAY, Slot.NONE,
                false, "", "reset|clear|restart stopwatch");
        // The Utilities widget's tools, opened straight on the Pod screen.
        add("tool_level", WIDGETS, "Open the bubble level", "Open the bubble level / Show the level", Where.NO_DISPLAY,
                Slot.NONE, false, "open show start the utilities tool", "bubble|spirit level", "level");
        add("tool_compass", WIDGETS, "Open the compass", "Open the compass / Compass", Where.NO_DISPLAY, Slot.NONE,
                false, "open show start the utilities tool", "compass");
        add("tool_sound", WIDGETS, "Open the Sound Meter", "Open the sound meter / How loud is it", Where.NO_DISPLAY,
                Slot.NONE, false, "open show start the utilities tool how is it", "sound|noise|decibel meter",
                "loud|loudness|decibels");
        add("tool_magnet", WIDGETS, "Open the magnetometer", "Open the magnetometer / Magnetic field",
                Where.NO_DISPLAY, Slot.NONE, false, "open show start the utilities tool", "magnetometer",
                "magnetic|magnet field|meter");
        // The widgets' screenshot, the same as holding both volume buttons (the Screenshots setting applies).
        add("screenshot", WIDGETS, "Take a screenshot", "Take a screenshot / Screenshot", Where.NO_DISPLAY, Slot.NONE,
                false, "take grab snap save widget widgets pod", "screenshot|screengrab|screencap", "screen shot|grab|capture",
                "capture screen");
        // Help
        add("help", HELP, "What can I say", "What can I say / Help", Where.ANYWHERE, Slot.NONE, false,
                "what list show all", "say", "help", "commands");
        add("cancel", HELP, "Cancel", "Cancel / Never mind", Where.ANYWHERE, Slot.NONE, false, "", "cancel",
                "nevermind", "nothing", "stop");
        // Added later, so earlier commands keep winning ties (ALL's order). AI assistants: only installed ones run.
        add("gemini_live", ASSISTANTS, "Gemini Live", "Gemini Live / Talk to Gemini", Where.DISPLAY, Slot.NONE, false,
                "open start voice with to mode", "gemini live|voice", "talk|chat|speak gemini");
        add("gemini_camera", ASSISTANTS, "Gemini Live with the camera", "Gemini Live with the camera / Gemini video",
                Where.DISPLAY, Slot.NONE, false, "open start live with mode", "gemini camera|video");
        add("gemini_screen", ASSISTANTS, "Gemini Live with screen share", "Gemini Live share screen / Gemini screen share",
                Where.DISPLAY, Slot.NONE, false, "open start live with mode share sharing screen", "gemini screen|share|sharing");
        add("grok_live", ASSISTANTS, "Grok Live", "Grok Live / Talk to Grok", Where.DISPLAY, Slot.NONE, false,
                "open start voice with to mode", "grok live|voice", "talk|chat|speak grok");
        add("grok_camera", ASSISTANTS, "Grok Live with the camera", "Grok Live with the camera / Grok video",
                Where.DISPLAY, Slot.NONE, false, "open start live with mode", "grok camera|video");
        add("grok_screen", ASSISTANTS, "Grok Live with screen share", "Grok Live share screen / Grok screen share",
                Where.DISPLAY, Slot.NONE, false, "open start live with mode share sharing screen", "grok screen|share|sharing");
        add("chatgpt_voice", ASSISTANTS, "ChatGPT Voice", "ChatGPT Voice / Talk to ChatGPT", Where.DISPLAY, Slot.NONE,
                false, "open start with to mode", "chatgpt voice|live", "talk|chat|speak chatgpt");
        // "Open Google" stays the app ("open" isn't this command's word); "Hey Google" is just "Google" once heard.
        add("google_assistant", ASSISTANTS, "Google's assistant", "Hey Google / Google Assistant", Where.DISPLAY,
                Slot.NONE, false, "talk to", "google assistant", "google", "open|start google assistant");
        // Gestures
        add("gesture_list", GESTURES, "Show the gesture modes", "Gesture list / Show the gesture modes", Where.DISPLAY,
                Slot.NONE, false, "open show all what mode", "gesture|gestures list|modes");
        add("gesture_next", GESTURES, "Next gesture mode", "Next gesture mode / Next mode", Where.DISPLAY, Slot.NONE,
                false, "mode gesture gestures", "next gesture|gestures|mode");
        add("gesture_previous", GESTURES, "Previous gesture mode", "Previous gesture mode / Last mode", Where.DISPLAY,
                Slot.NONE, false, "mode gesture gestures", "previous|last gesture|gestures|mode");
        add("ai3d_on", GESTURES, "Turn on AI 3D", "Turn on AI 3D / AI 3D on", Where.DISPLAY, Slot.NONE, false, "mode",
                "ai 3d on|enable|start|activate");
        add("ai3d_off", GESTURES, "Turn off AI 3D", "Turn off AI 3D / AI 3D off", Where.DISPLAY, Slot.NONE, false, "mode",
                "ai 3d off|disable|stop|deactivate");
        // Your own phrase for an app shortcut or activity (chosen on the Voice commands page; no built-in words).
        add("open_target", APPS, "Open a shortcut or activity", "", Where.DISPLAY, Slot.TARGET, false, "");
        // TV: the TV or streaming device whose remote was opened last in Remotes.
        add("tv_volume_up", TV, "TV volume up", "TV volume up / Turn up the TV", Where.ANYWHERE, Slot.NONE, false,
                "", "tv|television volume|sound up|louder|raise|increase|higher", "tv|television up|louder");
        add("tv_volume_down", TV, "TV volume down", "TV volume down / Turn down the TV", Where.ANYWHERE, Slot.NONE,
                false, "", "tv|television volume|sound down|lower|quieter|decrease|reduce|softer",
                "tv|television down|quieter|softer");
        add("tv_mute", TV, "Mute the TV", "Mute the TV / TV sound off", Where.ANYWHERE, Slot.NONE, false, "",
                "mute|silence tv|television", "tv|television sound|volume off");
        add("tv_unmute", TV, "Unmute the TV", "Unmute the TV / TV sound on", Where.ANYWHERE, Slot.NONE, false, "",
                "unmute tv|television", "tv|television sound|volume on");
        add("tv_off", TV, "Turn off the TV", "Turn off the TV / TV off", Where.ANYWHERE, Slot.NONE, false, "power",
                "tv|television off");
        add("tv_on", TV, "Turn on the TV", "Turn on the TV / TV on", Where.ANYWHERE, Slot.NONE, false, "power",
                "tv|television on");
        add("tv_play", TV, "Play on the TV", "Play on the TV / Resume the TV", Where.ANYWHERE, Slot.NONE, false, "on",
                "play|resume|unpause tv|television");
        add("tv_pause", TV, "Pause the TV", "Pause the TV", Where.ANYWHERE, Slot.NONE, false, "", "pause tv|television");
        add("tv_channel", TV, "TV channel", "Channel 7 / Channel 11-1 / Channel eleven point one", Where.ANYWHERE,
                Slot.CHANNEL, false, "tv television watch number station on", "channel");
        add("tv_channel_up", TV, "TV channel up", "Channel up / Next channel", Where.ANYWHERE, Slot.NONE, false,
                "tv television", "channel up|next|higher");
        add("tv_channel_down", TV, "TV channel down", "Channel down / Previous channel", Where.ANYWHERE, Slot.NONE,
                false, "tv television", "channel down|previous|lower");
        add("tv_input", TV, "Change the TV input", "Change the TV input / Next input / TV source", Where.ANYWHERE,
                Slot.NONE, false, "tv television next another other", "input|inputs|source|sources");
    }

    static Command byId(String id) { return id == null ? null : BY_ID.get(id); }

    /** Two words that were joined or split by the recognizer, and spellings, made the same. */
    static List<String> heard(String raw) {
        String text = " " + VoiceText.normalize(raw) + " ";
        text = text.replace(" blue tooth ", " bluetooth ").replace(" d pad ", " dpad ").replace(" dee pad ", " dpad ")
                .replace(" count down ", " countdown ").replace(" stop watch ", " stopwatch ")
                .replace(" full screen ", " fullscreen ").replace(" re center ", " recenter ")
                .replace(" recentre ", " recenter ").replace(" centre ", " center ")
                .replace(" air mouse ", " airmouse ").replace(" never mind ", " nevermind ")
                .replace(" multi window ", " multiwindow ").replace(" track pad ", " trackpad ")
                .replace(" a i 3d ", " ai 3d ").replace(" ai3d ", " ai 3d ").replace(" un mute ", " unmute ")
                .replace(" chat gpt ", " chatgpt ").replace(" chat g p t ", " chatgpt ").replace(" chatgbt ", " chatgpt ")
                .replace(" grock ", " grok ").replace(" groc ", " grok ").replace(" groq ", " grok ")
                .replace(" gemeni ", " gemini ").replace(" telly ", " tv ").replace(" t v ", " tv ");
        // The recognizer often drops drawer's ending ("app draw"); only after app/apps, so "Draw" mode stays itself.
        for (String heardAs : new String[] {" draw ", " draws ", " drawers ", " drawl ", " door "})
            text = text.replace(" app" + heardAs, " app drawer ").replace(" apps" + heardAs, " apps drawer ");
        List<String> out = new ArrayList<>();
        for (String w : text.trim().split(" ")) if (!w.isEmpty() && !VoiceText.FILLER.contains(w)) out.add(w);
        return out;
    }

    /**
     * Adds a name to a spoken-name map: names that sound the same ("Mail", "MAIL", "mail!") share one entry holding
     * every ID ("a|b"), so saying it never picks one silently.
     */
    static void addName(Map<String, String> names, Map<String, String> spokenIndex, String label, String id) {
        if (label == null || label.isBlank() || id == null || id.isEmpty()) return;
        String spoken = String.join(" ", heard(label));
        String key = spokenIndex.get(spoken);  // The label first added with this spoken form
        if (key == null) {
            spokenIndex.put(spoken, label);
            names.put(label, id);
            return;
        }
        String known = names.get(key);
        if (!List.of(known.split("\\|")).contains(id)) names.put(key, known + "|" + id);
    }

    /** The closest command to what was heard (any of the recognizer's guesses), or null for nothing close. */
    static Match match(List<String> alternatives, Names names, List<Own> own, State state) {
        Match best = null;
        boolean firstGuess=true;
        for (String raw : alternatives) {
            Match candidate = matchOne(raw, names, own, state);
            boolean primary=firstGuess;
            firstGuess=false;
            if (!primary && candidate!=null && VoiceWindow.from(candidate.command.id)!=null)continue;
            // "Cancel" in any guess wins: nothing an own phrase means outranks it.
            if (candidate != null && candidate.exact && candidate.command.id.equals("cancel")) return candidate;
            // A less likely guess replaces a likelier one only when it's clearly closer, never on a tie.
            if (candidate != null && (best == null || candidate.score > best.score + 0.001)) best = candidate;
        }
        return best;
    }

    /**
     * The command for the joined guesses (a command said in parts); "cancel" heard on its own in a part ({@code others},
     * see HeardWords.others) wins over anything but an exact command of the joined words: "clear … the timer" whose
     * first part was also heard as "cancel" still clears the timer.
     */
    static Match match(List<String> alternatives, List<String> others, Names names, List<Own> own, State state) {
        Match joined = match(alternatives, names, own, state);
        if (joined != null && joined.exact) return joined;
        Match cancel = cancelIn(others, names, own, state);
        return cancel != null ? cancel : joined;
    }

    /** An exact "cancel" in any of these guesses (each checked on its own), or null. */
    static Match cancelIn(List<String> alternatives, Names names, List<Own> own, State state) {
        for (String raw : alternatives) {
            Match candidate = matchOne(raw, names, own, state);
            if (candidate != null && candidate.exact && candidate.command.id.equals("cancel")) return candidate;
        }
        return null;
    }

    static Match matchOne(String raw, Names names, List<Own> own, State state) {
        List<String> words = heard(raw);
        if (words.isEmpty()) return null;
        Match best = ownMatch(raw, words, own, names), cancel = null, builtIn = null;
        VoiceCommands.Match window = VoiceWindow.parse(raw,names);
        if(window!=null && (best==null || best.score<OWN_AS_SAVED))return window;
        for (Command command : ALL) {
            Match candidate = score(command, words, raw, names);
            if (candidate != null && candidate.exact && command.id.equals("cancel")) cancel = candidate;
            if (candidate != null && candidate.exact && (builtIn == null || better(candidate, builtIn, state)))
                builtIn = candidate;
            if (candidate != null && (best == null || better(candidate, best, state))) best = candidate;
        }
        if (cancel != null) return cancel;  // Your own phrases can't take "cancel" away
        // Own phrases ignore word order; what the words exactly say ("timer 3 hours 2 minutes") still wins.
        if (best != null && best.own && best.score < OWN_AS_SAVED && builtIn != null && !(builtIn.command == best.command
                && java.util.Objects.equals(builtIn.target, best.target))) return builtIn;
        return best != null && best.score >= 0.45 ? best : null;
    }

    /** The score of an own phrase said exactly as it was saved. */
    private static final double OWN_AS_SAVED = 1.02;

    private static boolean better(Match a, Match b, State state) {
        if (Math.abs(a.score - b.score) > 0.001) return a.score > b.score;
        if (a.own != b.own) return a.own;
        boolean aOk = state == null || unavailable(a.command, state) == null;
        boolean bOk = state == null || unavailable(b.command, state) == null;
        if (aOk != bOk) return aOk;
        if ((a.command.slot == Slot.NONE) != (b.command.slot == Slot.NONE)) return a.command.slot == Slot.NONE;
        return ALL.indexOf(a.command) < ALL.indexOf(b.command);
    }

    private static Match ownMatch(String raw, List<String> words, List<Own> own, Names names) {
        if (own == null || own.isEmpty()) return null;
        String said = VoiceText.sorted(words);
        Match best = null;
        for (Own phrase : own) {
            Command command = byId(phrase.command);
            if (command == null) continue;
            List<String> ownWords = heard(phrase.phrase);
            if (ownWords.isEmpty()) continue;
            String name = targetName(command, phrase.target, names);
            if (name == null) continue;  // The app or automation it pointed at is gone
            double similarity = VoiceText.similarity(said, VoiceText.sorted(ownWords));
            boolean exact = similarity >= 0.999;
            // Said word for word as saved (every word, in order): it keeps its command even when a built-in uses the
            // same words.
            boolean asSaved = exact && VoiceText.normalize(phrase.phrase).equals(VoiceText.normalize(raw));
            if (VoiceWindow.from(command.id)!=null && !asSaved)continue;
            double score = asSaved ? OWN_AS_SAVED : exact ? 1.01 : similarity * 0.9;
            if (similarity < 0.82) continue;
            if (best == null || score > best.score) best = new Match(command, phrase.target, name, score, exact, true);
        }
        return best;
    }

    /** The current name of a target ID, null when it no longer exists (an uninstalled app, a removed automation). */
    static String targetName(Command command, String target, Names names) {
        switch (command.slot) {
            case NONE: return "";
            case WINDOW_VALUE: return VoiceWindow.from(command.id).parseAmount(target)>0?target:null;
            case PERCENT: return target != null && target.matches("\\d{1,3}") && Integer.parseInt(target) <= 100
                    ? target : null;
            case DURATION: return target != null && target.matches("\\d{1,5}") ? durationText(Integer.parseInt(target))
                    : null;
            case TARGET: return target == null || target.isEmpty() ? null : names.targets().get(target);
            case CHANNEL: return VoiceText.validChannel(target) ? target : null;
            default:
                if (target == null || target.isEmpty()) return null;
                for (Map.Entry<String, String> entry : names.of(command.slot).entrySet())
                    if (entry.getValue().equals(target) || List.of(entry.getValue().split("\\|")).contains(target))
                        return entry.getKey();
                return null;
        }
    }

    private static boolean same(String heardWord, String expected) {
        if (heardWord.equals(expected)) return true;
        if (heardWord.matches("\\d.*") || expected.matches("\\d.*")) return false;
        // The recognizer often drops a word's last letter or two ("draw" for drawer, "time" for timer). Only as a near
        // miss: an exact word for another command still wins.
        if (heardWord.length() >= 4 && expected.length() > heardWord.length()
                && expected.length() - heardWord.length() <= 2 && expected.startsWith(heardWord)) return true;
        return heardWord.length() >= 5 && expected.length() >= 5 && VoiceText.similarity(heardWord, expected) >= 0.8;
    }

    private static Match score(Command command, List<String> words, String raw, Names names) {
        Match best = null;
        for (String[][] way : command.ways) {
            Match candidate = scoreWay(command, way, words, raw, names);
            if (candidate != null && (best == null || candidate.score > best.score)) best = candidate;
        }
        return best;
    }

    private static Match scoreWay(Command command, String[][] way, List<String> words, String raw, Names names) {
        boolean[] used = new boolean[words.size()];
        int hits = 0, fuzzy = 0;
        for (String[] group : way) {
            // A word said exactly first, then a close one (which counts a little less).
            int at = -1;
            for (int i = 0; i < words.size() && at < 0; i++)
                if (!used[i]) for (String alternative : group) if (words.get(i).equals(alternative)) { at = i; break; }
            if (at < 0) {
                for (int i = 0; i < words.size() && at < 0; i++)
                    if (!used[i]) for (String alternative : group) if (same(words.get(i), alternative)) { at = i; break; }
                if (at >= 0) fuzzy++;
            }
            if (at >= 0) { used[at] = true; hits++; }
        }
        if (way.length > 0 && hits == 0) return null;
        // The rest: glue words count for nothing, the slot takes what it needs.
        List<Integer> rest = new ArrayList<>();
        for (int i = 0; i < words.size(); i++)
            if (!used[i] && !GLUE.contains(words.get(i)) && !command.glue.contains(words.get(i))) rest.add(i);
        String target = "", name = "";
        double slotScore = 1;
        boolean slotOk = true, ambiguous = false;
        int slotWords = 0;
        switch (command.slot) {
            case NONE -> { }
            case PERCENT -> {
                slotOk = false;
                for (int index : new ArrayList<>(rest)) {
                    String w = words.get(index);
                    if (w.matches("\\d{1,3}") && Integer.parseInt(w) <= 100) {
                        target = w; name = w; slotOk = true; slotWords = 1; rest.remove(Integer.valueOf(index));
                        break;
                    }
                }
            }
            case CHANNEL -> {
                String channel = VoiceText.channel(raw);
                slotOk = channel != null;
                if (slotOk) {
                    target = channel;
                    name = channel;
                    List<Integer> keep = new ArrayList<>();
                    for (int index : rest) {
                        String w = words.get(index);
                        if (w.matches("\\d+(\\.\\d+)?") || VoiceText.CHANNEL_SEPARATORS.contains(w)) slotWords++;
                        else keep.add(index);
                    }
                    rest = keep;
                }
            }
            case DURATION -> {
                int seconds = VoiceText.durationSeconds(raw);
                slotOk = seconds > 0;
                if (slotOk) {
                    target = Integer.toString(seconds);
                    name = durationText(seconds);
                    List<Integer> keep = new ArrayList<>();
                    for (int index : rest) if (!durationWord(words.get(index))) keep.add(index); else slotWords++;
                    rest = keep;
                }
            }
            default -> {
                StringBuilder said = new StringBuilder();
                for (int index : rest) said.append(said.length() == 0 ? "" : " ").append(words.get(index));
                slotOk = false;
                if (said.length() > 0) {
                    double top = 0, second = 0;
                    String topId = null, topName = null, secondId = null;
                    for (Map.Entry<String, String> entry : names.of(command.slot).entrySet()) {
                        double similarity = nameSimilarity(said.toString(), entry.getKey());
                        if (similarity > top) {
                            if (topId != null && !topId.equals(entry.getValue())) { second = top; secondId = topId; }
                            top = similarity; topId = entry.getValue(); topName = entry.getKey();
                        } else if (similarity > second && !entry.getValue().equals(topId)) {
                            second = similarity; secondId = entry.getValue();
                        }
                    }
                    if (topId != null && top >= 0.6) {
                        if (way.length == 0 && (top < 0.9 || MODE_NEEDS_KEYWORD.contains(topId))) return null;
                        slotOk = true;
                        slotScore = top;
                        ambiguous = second > 0 && top - second < 0.04;
                        target = topId;
                        // Equally good names ("Note Pad", "Notepad"): both IDs, which ambiguous() refuses.
                        if (secondId != null && top - second < 0.001) target = topId + "|" + secondId;
                        name = topName;
                        slotWords = rest.size();
                        rest = List.of();
                    }
                }
            }
        }
        if (way.length == 0 && !slotOk) return null;
        int total = way.length + (command.slot == Slot.NONE ? 0 : 1);
        double base = (hits + (command.slot != Slot.NONE && slotOk ? 1 : 0)) / (double) total;
        int consumed = hits + slotWords;
        double coverage = consumed == 0 ? 0 : consumed / (double) (consumed + rest.size());
        double score = base * coverage * slotScore * Math.pow(0.95, fuzzy);
        // A close word ("loader" for "louder") is never exact: the command asks first.
        boolean exact = hits == way.length && fuzzy == 0 && slotOk && rest.isEmpty() && slotScore >= 0.999 && !ambiguous;
        if (!exact) score = Math.min(score, 0.99);
        return new Match(command, target, name, score, exact, false);
    }

    private static boolean durationWord(String w) {
        return w.matches("\\d+(\\.\\d+)?") || w.matches("(hours?|hrs?|minutes?|mins?|seconds?|secs?|half|quarter|and)");
    }

    /** How alike a spoken name and a real one are: spaces and word order don't matter, a start of the name counts. */
    static double nameSimilarity(String said, String name) {
        List<String> nameWords = heard(name);
        if (nameWords.isEmpty()) return 0;
        String a = said.trim(), b = String.join(" ", nameWords);
        double best = Math.max(VoiceText.similarity(a, b),
                VoiceText.similarity(a.replace(" ", ""), b.replace(" ", "")));
        best = Math.max(best, VoiceText.similarity(VoiceText.sorted(List.of(a.split(" "))), VoiceText.sorted(nameWords)));
        // A name's first words ("Photo" for "Photo Editor") are close but not exact; an exact name always wins.
        if (b.startsWith(a + " ") && a.length() >= 3) best = Math.max(best, 0.85);
        return best;
    }

    /** Why a command can't run right now, or null when it can. */
    static String unavailable(Command command, State state) {
        if (state == null) return null;
        switch (command.where) {
            case DISPLAY:
                if (!state.display) return "Needs an external display";
                break;
            case MULTI:
                if (!state.display) return "Needs an external display";
                if (state.single)
                    return "Needs multi-window · Say “window controls” to change it";
                break;
            case NO_DISPLAY:
                if (state.display) return "Widgets show on the Pod screen when no external display is connected";
                if (!state.widgets) return "Widget Deck is off · Turn it on in Toolkit's Settings";
                break;
            default:
                break;
        }
        if (command.id.startsWith("fan_") && !state.fan) return "This Pod has no fan";
        String app = ASSISTANT_APPS.get(command.id);
        if (app != null && state.installed != null && !state.installed.contains(app))
            return ASSISTANT_NAMES.get(app) + " isn't installed · Add it from the Play Store";
        if (command.group.equals(TV) && state.tv != null && state.tv.isEmpty())
            return "No TV yet · Open a TV's remote in Remotes once";
        return null;
    }

    /** What the card says a match will do: "Open Settings", "Volume 40%", "Timer 5 min". */
    static String title(Command command, String name) {
        if (name == null || name.isEmpty()) return command.title;
        VoiceWindow window=VoiceWindow.from(command.id);
        if(window!=null)return window.label(name);
        return switch (command.id) {
            case "open_app" -> "Open " + name;
            case "close_app" -> "Close " + name;
            case "run_automation" -> "Run " + name;
            case "gesture_mode" -> name + " gestures";
            case "widget_page" -> "Open " + name;
            case "volume_set" -> "Volume " + name + "%";
            case "brightness_set" -> "Brightness " + name + "%";
            case "timer" -> "Timer " + name;
            case "open_target" -> "Open " + name;
            case "tv_channel" -> "TV channel " + name;
            default -> command.title;
        };
    }

    /** "5 min", "1 h 30 min", "1 min 30 s", "45 s". */
    static String durationText(int seconds) {
        int h = seconds / 3600, m = seconds % 3600 / 60, s = seconds % 60;
        List<String> parts = new ArrayList<>();
        if (h > 0) parts.add(h + " h");
        if (m > 0) parts.add(m + " min");
        if (s > 0) parts.add(s + " s");
        return parts.isEmpty() ? "0 s" : String.join(" ", parts);
    }

    private static final Set<String> NO_WORDS = Set.of("no", "nope", "nah", "not", "cancel", "stop", "dont", "never",
            "nevermind", "wrong", "negative", "wait", "isnt");
    private static final Set<String> STRONG_YES = Set.of("yes", "yeah", "yep", "yup", "sure", "ok", "okay", "confirm",
            "confirmed", "correct", "right", "affirmative", "ya");
    private static final Set<String> YES_ALSO = Set.of("do", "it", "go", "ahead", "please", "thats", "that", "um", "uh",
            "oh", "well");

    /** 1 for yes (the whole answer is a yes), 0 for no (any no word: "do not confirm", "I'm not sure"), -1 neither. */
    static int answer(String raw) {
        String normalized = VoiceText.normalize(raw).trim();
        if (normalized.isEmpty()) return -1;
        String[] words = normalized.split(" ");
        for (String w : words) if (NO_WORDS.contains(w)) return 0;
        boolean strong = false;
        for (String w : words) {
            if (w.isEmpty()) continue;
            if (!STRONG_YES.contains(w) && !YES_ALSO.contains(w)) return -1;
            strong |= STRONG_YES.contains(w);
        }
        String joined = " " + normalized + " ";
        return strong || joined.contains(" do it ") || joined.contains(" go ahead ") ? 1 : -1;
    }

    /** Several apps or automations share the name that was said: why it can't run, or null. */
    static String ambiguous(Match match) {
        if (match == null || match.own || match.target == null || !match.target.contains("|")) return null;
        return match.command.slot == Slot.AUTOMATION ? "More than one automation has this name · Rename one"
                : "More than one app has this name · Add your own phrase for the one you mean";
    }

    /** Words to tell the recognizer to expect: the commands' own words and the current names. */
    static List<String> biasing(Names names) {
        Set<String> out = new java.util.LinkedHashSet<>();
        for (Command command : ALL) for (String example : command.examples) if (!example.isEmpty()) out.add(example);
        for (Slot slot : new Slot[]{Slot.APP, Slot.AUTOMATION, Slot.MODE, Slot.PAGE})
            out.addAll(names.of(slot).keySet());
        List<String> list = new ArrayList<>(out);
        return list.size() > 400 ? list.subList(0, 400) : list;
    }

    /** A few things to try right now, for "what can I say". */
    static List<String> suggestions(State state, int max) {
        // One command from each group first, then other commands; one example per command.
        List<String> out = new ArrayList<>();
        Set<String> groups = new HashSet<>(), used = new HashSet<>();
        for (Command command : ALL) {
            if (command.group.equals(HELP) || command.slot == Slot.TARGET || unavailable(command, state) != null
                    || groups.contains(command.group)) continue;
            groups.add(command.group);
            used.add(command.id);
            out.add("“" + command.examples[0] + "”");
        }
        for (Command command : ALL) {
            if (out.size() >= max) break;
            if (command.group.equals(HELP) || command.slot == Slot.TARGET || used.contains(command.id)
                    || unavailable(command, state) != null) continue;
            used.add(command.id);
            out.add("“" + command.examples[0] + "”");
        }
        return out.size() > max ? out.subList(0, max) : Collections.unmodifiableList(out);
    }

    /** Each command's title and examples as separate words, made the first time the settings search needs them. */
    private static final class Phrases {
        static final List<List<String>> ALL_WORDS = new ArrayList<>();
        static {
            for (Command command : ALL) {
                ALL_WORDS.add(SettingsSearch.words(command.title));
                for (String example : command.examples) ALL_WORDS.add(SettingsSearch.words(example));
            }
        }
    }

    /** True when every word typed in a settings search starts a word of one command's title or example. */
    static boolean says(List<String> query) {
        if (String.join("", query).length() < 2) return false;
        for (List<String> phrase : Phrases.ALL_WORDS) if (SettingsSearch.wordStarts(phrase, query)) return true;
        return false;
    }

    /** Commands for the page: one tab's (null for all) whose title or examples contain {@code query}. */
    static List<Command> listed(Boolean podScreen, String query) {
        return listed(podScreen, query, null);
    }

    /** Only the built-in titles, groups and examples are stable for the life of the page. */
    static List<Command> listed(Boolean podScreen, String query, Map<String, String> searchText) {
        String q = query == null ? "" : VoiceText.normalize(query);
        List<Command> out = new ArrayList<>();
        for (Command command : ALL) {
            if (podScreen != null && command.podScreen() != podScreen) continue;
            if (!q.isEmpty()) {
                String text = searchText == null ? null : searchText.get(command.id);
                if (text == null) {
                    StringBuilder words = new StringBuilder(command.title).append(' ').append(command.group);
                    for (String example : command.examples) words.append(' ').append(example);
                    text = VoiceText.normalize(words.toString());
                    if (searchText != null) searchText.put(command.id, text);
                }
                if (!text.contains(q)) continue;
            }
            out.add(command);
        }
        return out;
    }
}
