package app.inairos.toolkit;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.util.ArrayList;
import java.util.List;

/**
 * Voice commands' choices: speech recognition Offline (the default) or Online, asking before closing an app, showing
 * what was heard, playing sounds, and the user's own phrases. All portable (backed up); nothing heard is ever stored.
 */
final class VoiceCommandSettings {
    static final String FILE = "inair_os_toolkit";
    static final String KEY_ONLINE = "voice_online", KEY_ASK_CLOSE = "voice_ask_close",
            KEY_SHOW_HEARD = "voice_show_heard", KEY_PHRASES = "voice_own_phrases", KEY_SOUNDS = "voice_sounds";
    /** English only: commands are matched against English words. */
    static final String LANGUAGE = "en-US";
    static final int MAX_PHRASES = 100, MAX_PHRASE_LENGTH = 60, MAX_TARGET_LENGTH = 200;
    /** A chosen app shortcut or activity (LaunchTarget's stored value) is longer than an app or automation ID. */
    static final int MAX_LAUNCH_TARGET_LENGTH = 600;

    private VoiceCommandSettings() {}

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    static boolean online(Context context) { return prefs(context).getBoolean(KEY_ONLINE, false); }
    static void setOnline(Context context, boolean online) { prefs(context).edit().putBoolean(KEY_ONLINE, online).apply(); }
    static boolean askBeforeClosing(Context context) { return prefs(context).getBoolean(KEY_ASK_CLOSE, true); }
    static void setAskBeforeClosing(Context context, boolean ask) {
        prefs(context).edit().putBoolean(KEY_ASK_CLOSE, ask).apply();
    }
    static boolean showHeard(Context context) { return prefs(context).getBoolean(KEY_SHOW_HEARD, true); }
    static void setShowHeard(Context context, boolean show) {
        prefs(context).edit().putBoolean(KEY_SHOW_HEARD, show).apply();
    }

    static boolean sounds(Context context) { return prefs(context).getBoolean(KEY_SOUNDS, true); }
    static void setSounds(Context context, boolean on) { prefs(context).edit().putBoolean(KEY_SOUNDS, on).apply(); }

    static List<VoiceCommands.Own> ownPhrases(Context context) {
        return parse(prefs(context).getString(KEY_PHRASES, ""));
    }

    static void setOwnPhrases(Context context, List<VoiceCommands.Own> phrases) {
        prefs(context).edit().putString(KEY_PHRASES, encode(phrases)).apply();
    }

    /** Stored phrases; anything malformed (or a command that no longer exists) is left out. */
    static List<VoiceCommands.Own> parse(String json) {
        List<VoiceCommands.Own> out = new ArrayList<>();
        if (json == null || json.isEmpty() || !shallow(json, 2)) return out;
        try {
            JSONArray array = new JSONArray(json);
            for (int i = 0; i < array.length() && out.size() < MAX_PHRASES; i++) {
                JSONObject item = array.optJSONObject(i);
                if (item == null) continue;
                VoiceCommands.Own own = new VoiceCommands.Own(item.optString("phrase", ""),
                        item.optString("command", ""), item.optString("target", ""));
                if (valid(own)) out.add(own);
            }
        } catch (JSONException malformed) {
            return new ArrayList<>();
        }
        return out;
    }

    /** For restoring a backup: empty, or a list in which every phrase is valid (nothing is silently dropped). */
    static boolean validEncoded(String json) {
        if (json == null) return false;
        if (json.isEmpty()) return true;
        if (json.length() > MAX_PHRASES * (MAX_PHRASE_LENGTH + MAX_LAUNCH_TARGET_LENGTH + 64) || !shallow(json, 2)) return false;
        try {
            JSONTokener tokener = new JSONTokener(json);
            if (!(tokener.nextValue() instanceof JSONArray array) || tokener.nextClean() != 0) return false;
            if (array.length() > MAX_PHRASES) return false;
            java.util.Set<String> seen = new java.util.HashSet<>();
            for (int i = 0; i < array.length(); i++) {
                JSONObject item = array.optJSONObject(i);
                if (item == null || item.length() != 3 || !(item.opt("phrase") instanceof String phrase)
                        || !(item.opt("command") instanceof String command)
                        || !(item.opt("target") instanceof String target)) return false;
                if (!valid(new VoiceCommands.Own(phrase, command, target))) return false;
                if (!seen.add(VoiceText.sorted(VoiceCommands.heard(phrase)))) return false;  // Same words, any order
            }
            return true;
        } catch (JSONException malformed) {
            return false;
        }
    }

    /**
     * At most {@code max} levels of brackets, so a stored list can't nest deeply. Outside double-quoted strings only
     * brackets, commas, colons and spaces are allowed (every value is a string): comments, single quotes and bare
     * words, which Android's parser would also take, can't hide brackets from this count.
     */
    private static boolean shallow(String json, int max) {
        int depth = 0;
        boolean string = false, escaped = false;
        for (int i = 0; i < json.length(); i++) {
            char c = json.charAt(i);
            if (string) {
                if (escaped) escaped = false;
                else if (c == '\\') escaped = true;
                else if (c == '"') string = false;
            } else if (c == '"') string = true;
            else if (c == '[' || c == '{') { if (++depth > max) return false; }
            else if (c == ']' || c == '}') { if (--depth < 0) return false; }
            else if (c != ',' && c != ':' && c != ' ' && c != '\t' && c != '\n' && c != '\r') return false;
        }
        return !string;
    }

    static String encode(List<VoiceCommands.Own> phrases) {
        JSONArray array = new JSONArray();
        for (VoiceCommands.Own own : phrases) {
            if (!valid(own) || array.length() >= MAX_PHRASES) continue;
            try {
                array.put(new JSONObject().put("phrase", own.phrase()).put("command", own.command())
                        .put("target", own.target()));
            } catch (JSONException ignored) { }
        }
        return array.toString();
    }

    /** A phrase that can be said (some words), for a command that exists, with a target of the right kind. */
    static boolean valid(VoiceCommands.Own own) {
        if (own == null || own.phrase() == null || own.command() == null || own.target() == null) return false;
        String phrase = own.phrase().trim();
        if (phrase.isEmpty() || phrase.length() > MAX_PHRASE_LENGTH || own.target().length() > MAX_LAUNCH_TARGET_LENGTH)
            return false;
        if (VoiceCommands.heard(phrase).isEmpty()) return false;
        VoiceCommands.Command command = VoiceCommands.byId(own.command());
        if (command == null || command.id().equals("cancel")) return false;
        if (command.slot() != VoiceCommands.Slot.TARGET && own.target().length() > MAX_TARGET_LENGTH) return false;
        // "Cancel" and "what can I say" stay what they are.
        VoiceCommands.Match reserved = VoiceCommands.matchOne(phrase, VoiceCommands.Names.none(), List.of(), null);
        if (reserved != null && reserved.exact()
                && (reserved.command().id().equals("cancel") || reserved.command().id().equals("help"))) return false;
        return switch (command.slot()) {
            case NONE -> own.target().isEmpty();
            case WINDOW_VALUE -> VoiceWindow.from(command.id()).parseAmount(own.target())>0;
            case PERCENT -> own.target().matches("\\d{1,3}") && Integer.parseInt(own.target()) <= 100;
            case DURATION -> own.target().matches("\\d{1,5}") && Integer.parseInt(own.target()) > 0
                    && Integer.parseInt(own.target()) <= 24 * 3600;
            case PAGE -> own.target().matches("\\d{1,3}");
            case CHANNEL -> VoiceText.validChannel(own.target());
            case MODE -> VoiceCommands.MODE_NAMES.containsKey(own.target());
            // An app, one of its activities or one of its launcher shortcuts, validated as the button choices are.
            case TARGET -> !own.target().isEmpty() && LaunchTarget.validStored(own.target());
            default -> !own.target().isEmpty() && own.target().matches("[A-Za-z0-9_.]+");
        };
    }
}
