package app.inairos.toolkit;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Saved drawn gestures (store toolkit_draw). Each gesture keeps its name, finger count, up to three normalized samples
 * (DrawGestureMatcher.POINTS points) and, 831, an action and optional launch target for each external window mode
 * (index ExternalShortcutPolicy.MULTI / SINGLE), like Button Remapping. Portable user data: included in settings
 * backups (validated again on restore). Everything read is validated; anything invalid is dropped. 830 entries (one
 * action, Draw-only codes 101..107) are read as the same action in both modes with the shared codes.
 * Each gesture also says when it runs (on release, or only after holding still at the end); a Voice Assistant
 * action keeps its assistant choice in the target (blank = Android's default assistant). 831 entries run on release.
 */
final class DrawGestureStore {
    static final String STORE = "toolkit_draw";
    static final String KEY_GESTURES = "gestures";
    static final String KEY_STRICTNESS = "strictness";
    /** 30; the glasses sheet flips pages of 8 (DrawSheetPaging). */
    static final int MAX_GESTURES = 30;
    static final int SAMPLES = 3;
    static final int MAX_NAME = 40;
    /** Encoded gestures stay well under this (each sample is 192 characters); larger input is rejected.
     *  Raised with the limit (48,000 for 20 -> 72,000 for 30). Finger paths add up to 1,152 characters a
     *  gesture (3 drawings x 3 fingers): 96,000. */
    static final int MAX_ENCODED = 96_000;
    /** Samples are stored compactly: each coordinate in [-2, 2] as 12 bits, two URL-safe base64 characters. */
    private static final String DIGITS = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_";
    static final int SAMPLE_CHARS = DrawGestureMatcher.POINTS * 2 * 2;
    /** Normal unless chosen otherwise. */
    static final int DEFAULT_STRICTNESS = DrawGestureMatcher.NORMAL;

    static final int RUN_RELEASE = 0, RUN_HOLD = 1;

    /** {@code actions} and {@code targets} contain Multi / Single actions followed by optional 3D overrides.
     *  {@code run}: RUN_RELEASE or RUN_HOLD (hold still at the end, then lift). */
    record Gesture(long id, String name, boolean enabled, int fingers, int[] actions, String[] targets, float[][] samples,
                   int run, float[][][] fingerSamples) {
        /** Before 849 (and one-finger gestures): no finger paths. */
        Gesture(long id, String name, boolean enabled, int fingers, int[] actions, String[] targets, float[][] samples, int run) {
            this(id, name, enabled, fingers, actions, targets, samples, run, null);
        }
        DrawGestureMatcher.Template template() { return new DrawGestureMatcher.Template(id, fingers, samples, fingerSamples); }
        boolean inherits(int slot) {
            return slot>=2 && slot<4 && (actions.length==2 || actions[slot]==ShortcutSlots.INHERIT)
                    && ShortcutSlots.shareable(actions[slot & 1]);
        }
        int action(int slot) {
            if (!ShortcutSlots.valid(slot)) slot=0;
            int code = slot<actions.length && actions[slot]!=ShortcutSlots.INHERIT
                    ? actions[slot] : actions[slot & 1];
            if (code == DrawActions.TOGGLE_GESTURES) code = DrawActions.NATIVE_AIR_MOUSE;
            return ShortcutSlots.allowed(slot,code) ? code : DrawActions.NOTHING;
        }
        String target(int slot) {
            if (!ShortcutSlots.valid(slot)) slot=0;
            return targets[slot<targets.length && actions[slot]!=ShortcutSlots.INHERIT ? slot : slot&1];
        }
        boolean sameInBothModes() {
            for(int i=1;i<4;i++) if(action(i)!=action(0) || !target(i).equals(target(0))) return false;
            return true;
        }
        boolean any() {
            for(int i:ShortcutSlots.ALL) if(action(i)!=DrawActions.NOTHING) return true;
            return false;
        }
    }

    private DrawGestureStore() { }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(STORE, Context.MODE_PRIVATE);
    }

    static List<Gesture> all(Context context) {
        return decode(prefs(context).getString(KEY_GESTURES, ""));
    }

    static List<DrawGestureMatcher.Template> templates(Context context) {
        List<DrawGestureMatcher.Template> templates = new ArrayList<>();
        for (Gesture gesture : all(context)) if (gesture.enabled()) templates.add(gesture.template());
        return templates;
    }

    /** Every gesture, turned on or off (recording refuses look-alikes of either). */
    static List<DrawGestureMatcher.Template> allTemplates(Context context) {
        List<DrawGestureMatcher.Template> templates = new ArrayList<>();
        for (Gesture gesture : all(context)) templates.add(gesture.template());
        return templates;
    }

    /** The turned-on gesture (other than {@code id}) that {@code gesture} is too close to, or null. */
    static Gesture clashOf(List<Gesture> gestures, Gesture gesture) {
        if (gesture == null) return null;
        List<DrawGestureMatcher.Template> others = new ArrayList<>();
        for (Gesture other : gestures) if (other.enabled() && other.id() != gesture.id()) others.add(other.template());
        DrawGestureMatcher.Result closest = DrawGestureMatcher.closest(gesture.samples(), gesture.fingerSamples(),
                gesture.fingers(), others, gesture.id());
        if (!DrawGestureMatcher.tooSimilar(closest)) return null;
        for (Gesture other : gestures) if (other.id() == closest.id()) return other;
        return null;
    }

    static Gesture find(Context context, long id) {
        for (Gesture gesture : all(context)) if (gesture.id() == id) return gesture;
        return null;
    }

    static int strictness(Context context) {
        int value = prefs(context).getInt(KEY_STRICTNESS, DEFAULT_STRICTNESS);
        // Saved levels are 0..3 (Very strict is 3).
        return value < DrawGestureMatcher.STRICT || value > DrawGestureMatcher.VERY_STRICT ? DEFAULT_STRICTNESS : value;
    }

    /** Restore display and matching defaults while keeping the recorded gestures. */
    static void resetSettings(Context context) {
        prefs(context).edit().remove(KEY_STRICTNESS).remove(KEY_RESULT_CARD)
                .putBoolean(KEY_LIVE_PREVIEW, true).remove(KEY_LIVE_HINT).apply();
    }

    /** Whether Draw settings differ from their defaults (the Reset button's state). */
    static boolean settingsChanged(Context context) {
        return strictness(context) != DEFAULT_STRICTNESS || resultCard(context) != RESULT_ALWAYS
                || !livePreview(context) || liveHint(context);
    }

    static void setStrictness(Context context, int value) {
        if (value < DrawGestureMatcher.STRICT || value > DrawGestureMatcher.VERY_STRICT) return;  // not a level
        prefs(context).edit().putInt(KEY_STRICTNESS, value).apply();
    }

    // ---- Draw settings: when the glasses show the card after a drawing --------------------------------
    static final String KEY_RESULT_CARD = "result_card";
    static final String KEY_LIVE_PREVIEW = "live_preview";
    static final String KEY_LIVE_HINT = "live_hint";

    /** Pin the starting choice once. 871 treated an absent preference as off. */
    static void initializeLivePreview(Context context) {
        SharedPreferences preferences = prefs(context);
        if (preferences.contains(KEY_LIVE_PREVIEW)) return;
        long first = 0, updated = 0;
        try {
            android.content.pm.PackageInfo info = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
            first = info.firstInstallTime;
            updated = info.lastUpdateTime;
        } catch (android.content.pm.PackageManager.NameNotFoundException | RuntimeException unavailable) {
            // Existing choices remain off if installation provenance is unavailable.
        }
        initializeLivePreview(preferences, first, updated);
    }

    static void initializeLivePreview(SharedPreferences preferences, long firstInstall, long updated) {
        if (!preferences.contains(KEY_LIVE_PREVIEW)) {
            preferences.edit().putBoolean(KEY_LIVE_PREVIEW, firstInstall > 0 && firstInstall == updated).apply();
        }
    }

    static boolean livePreview(Context context) {
        return prefs(context).getBoolean(KEY_LIVE_PREVIEW, true);
    }

    static void setLivePreview(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(KEY_LIVE_PREVIEW, enabled).apply();
    }

    static boolean liveHint(Context context) {
        return prefs(context).getBoolean(KEY_LIVE_HINT, false);
    }

    static void setLiveHint(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(KEY_LIVE_HINT, enabled).apply();
    }
    /** The card after every drawing (as before 865), only after a gesture ran, or never (actions still run). */
    static final int RESULT_ALWAYS = 0, RESULT_RUNS = 1, RESULT_OFF = 2;

    static int resultCard(Context context) {
        int value = prefs(context).getInt(KEY_RESULT_CARD, RESULT_ALWAYS);
        return value < RESULT_ALWAYS || value > RESULT_OFF ? RESULT_ALWAYS : value;
    }

    static void setResultCard(Context context, int value) {
        prefs(context).edit().putInt(KEY_RESULT_CARD, Math.max(RESULT_ALWAYS, Math.min(RESULT_OFF, value))).apply();
    }

    /** Whether the result card shows for a drawing that {@code ran} (an action) or didn't. */
    static boolean showsResult(int setting, boolean ran) {
        return setting == RESULT_ALWAYS || (setting == RESULT_RUNS && ran);
    }

    /** Adds or replaces (same id). False when full or invalid. */
    static boolean save(Context context, Gesture gesture) {
        Gesture valid = validate(gesture);
        if (valid == null) return false;
        List<Gesture> gestures = new ArrayList<>(all(context));
        boolean replaced = false;
        for (int i = 0; i < gestures.size(); i++) {
            if (gestures.get(i).id() == valid.id()) { gestures.set(i, valid); replaced = true; break; }
        }
        if (!replaced) {
            if (gestures.size() >= MAX_GESTURES) return false;
            gestures.add(valid);
        }
        return write(context, gestures);
    }

    static boolean delete(Context context, long id) {
        List<Gesture> gestures = new ArrayList<>(all(context));
        boolean removed = gestures.removeIf(gesture -> gesture.id() == id);
        return removed && write(context, gestures);
    }

    static boolean full(Context context) { return all(context).size() >= MAX_GESTURES; }

    /** Moves a gesture one place earlier (-1) or later (+1); false at either end. */
    static boolean move(Context context, long id, int direction) {
        List<Gesture> gestures = new ArrayList<>(all(context));
        List<Gesture> moved = moved(gestures, id, direction);
        return moved != null && write(context, moved);
    }

    /** Pure: the list with that gesture moved one place, or null when it cannot move. */
    static List<Gesture> moved(List<Gesture> gestures, long id, int direction) {
        for (int i = 0; i < gestures.size(); i++) {
            if (gestures.get(i).id() != id) continue;
            int to = i + (direction < 0 ? -1 : 1);
            if (to < 0 || to >= gestures.size()) return null;
            List<Gesture> copy = new ArrayList<>(gestures);
            Collections.swap(copy, i, to);
            return copy;
        }
        return null;
    }

    static long newId(Context context) {
        long id = System.currentTimeMillis();
        for (Gesture gesture : all(context)) if (gesture.id() >= id) id = gesture.id() + 1;
        return id;
    }

    private static boolean write(Context context, List<Gesture> gestures) {
        String encoded = encode(gestures);
        if (encoded == null || encoded.length() > MAX_ENCODED) return false;
        prefs(context).edit().putString(KEY_GESTURES, encoded).apply();
        return true;
    }

    /** Valid copy, or null. Each mode's action must be offered for that mode; a launch needs a valid target. */
    static Gesture validate(Gesture gesture) {
        if (gesture == null || gesture.id() <= 0) return null;
        String name = gesture.name() == null ? "" : gesture.name().trim();
        if (name.isEmpty() || name.length() > MAX_NAME) return null;
        if (gesture.fingers() < 1 || gesture.fingers() > 5) return null;
        if (gesture.actions()==null || gesture.targets()==null || (gesture.actions().length!=2 && gesture.actions().length!=4)
                || gesture.targets().length!=gesture.actions().length) return null;
        int[] actions = new int[4];
        String[] targets = new String[4];
        for (int mode : ShortcutSlots.ALL) {
            if (mode>=2 && gesture.inherits(mode)) {
                actions[mode]=ShortcutSlots.INHERIT;
                targets[mode]="";
                continue;
            }
            int raw=mode<gesture.actions().length?gesture.actions()[mode]:ShortcutSlots.INHERIT;
            if(raw==ShortcutSlots.INHERIT && mode<2 || raw!=ShortcutSlots.INHERIT
                    && !ShortcutSlots.allowed(mode,raw) && !(mode<2 && raw==DrawActions.TOGGLE_AI3D)) return null;
            int action = gesture.action(mode);
            if (!DrawActions.kept(mode, action)) return null; // Retired media actions stay
            String target = gesture.target(mode) == null ? "" : gesture.target(mode);
            if (action == DrawActions.LAUNCH_APP) {
                if (LaunchTarget.parse(target) == null) return null;
            } else if (action == DrawActions.RUN_AUTOMATION) {
                if (!DrawActions.validAutomationKey(target)) return null;  // Needs its automation
            } else if (action == DrawActions.SEND_IR) {
                if (!RemoteShortcut.valid(target)) return null;  // Needs a saved command
            } else if (action == DrawActions.VOICE_ASSISTANT) {
                if (!target.isEmpty() && !LaunchTarget.validPackage(target)) return null;
            } else target = "";
            actions[mode] = action;
            targets[mode] = target;
        }
        // A gesture doing nothing in both modes is kept only turned off (a retired slide action waiting for a new one).
        if (!gesture.any() && gesture.enabled()) return null;
        float[][] samples = gesture.samples();
        if (samples == null || samples.length < 1 || samples.length > SAMPLES) return null;
        for (float[] sample : samples) {
            if (sample == null || sample.length != DrawGestureMatcher.POINTS * 2) return null;
            for (float value : sample) if (!Float.isFinite(value) || Math.abs(value) > 2f) return null;
        }
        if (gesture.run() != RUN_RELEASE && gesture.run() != RUN_HOLD) return null;
        // Finger paths: one set per sample, one path per finger, FINGER_POINTS points each (only for 2+ fingers).
        float[][][] fingerSamples = gesture.fingerSamples();
        if (fingerSamples != null) {
            if (gesture.fingers() < 2 || gesture.fingers() > DrawStrokeCapture.MAX_FINGERS
                    || fingerSamples.length != samples.length) return null;
            for (float[][] set : fingerSamples) {
                if (set == null || set.length != gesture.fingers()) return null;
                for (float[] finger : set) {
                    if (finger == null || finger.length != DrawGestureMatcher.FINGER_POINTS * 2) return null;
                    for (float value : finger) if (!Float.isFinite(value) || Math.abs(value) > 2f) return null;
                }
            }
        }
        return new Gesture(gesture.id(), name, gesture.enabled(), gesture.fingers(), actions, targets, samples, gesture.run(),
                fingerSamples);
    }

    /** The characters of one sample's finger set (fingers x FINGER_POINTS points, two characters a coordinate). */
    static int fingerSetChars(int fingers) { return fingers * DrawGestureMatcher.FINGER_POINTS * 2 * 2; }

    /** One packed string per sample (its fingers' paths, one after another). */
    static JSONArray packFingers(float[][][] fingerSamples) {
        JSONArray array = new JSONArray();
        for (float[][] set : fingerSamples) array.put(packSamples(set));
        return array;
    }

    /** Null unless every entry holds exactly {@code fingers} finger paths of valid digits. */
    static float[][][] unpackFingers(JSONArray array, int fingers) {
        if (array == null || array.length() < 1 || array.length() > SAMPLES || fingers < 2
                || fingers > DrawStrokeCapture.MAX_FINGERS) return null;
        int per = DrawGestureMatcher.FINGER_POINTS * 2;
        float[][][] out = new float[array.length()][fingers][per];
        for (int s = 0; s < array.length(); s++) {
            Object entry = array.opt(s);
            if (!(entry instanceof String text) || text.length() != fingerSetChars(fingers)) return null;
            for (int f = 0; f < fingers; f++)
                for (int p = 0; p < per; p++) {
                    int at = (f * per + p) * 2;
                    int high = DIGITS.indexOf(text.charAt(at)), low = DIGITS.indexOf(text.charAt(at + 1));
                    if (high < 0 || low < 0) return null;
                    out[s][f][p] = ((high << 6) | low) * 4f / 4095f - 2f;
                }
        }
        return out;
    }

    static String encode(List<Gesture> gestures) {
        try {
            JSONArray array = new JSONArray();
            for (Gesture gesture : gestures) {
                JSONObject object = new JSONObject();
                object.put("id", gesture.id());
                object.put("name", gesture.name());
                object.put("enabled", gesture.enabled());
                object.put("fingers", gesture.fingers());
                object.put("actions", new JSONArray(gesture.actions()));
                object.put("targets", new JSONArray(gesture.targets()));
                object.put("samples", packSamples(gesture.samples()));
                if (gesture.fingerSamples() != null) object.put("finger_samples", packFingers(gesture.fingerSamples()));
                object.put("run", gesture.run());
                array.put(object);
            }
            return array.toString();
        } catch (JSONException invalid) {
            return null;
        }
    }

    /** Valid gestures only, at most MAX_GESTURES, unique ids. */
    static List<Gesture> decode(String encoded) {
        if (encoded == null || encoded.isEmpty() || encoded.length() > MAX_ENCODED) return Collections.emptyList();
        List<Gesture> gestures = new ArrayList<>();
        try {
            JSONArray array = new JSONArray(encoded);
            for (int i = 0; i < array.length() && gestures.size() < MAX_GESTURES; i++) {
                JSONObject object = array.optJSONObject(i);
                if (object == null) continue;
                Object packed = object.opt("samples");
                float[][] samples = packed instanceof String text ? unpackSamples(text) : null;
                if (samples == null) continue;
                int[] actions = new int[]{0,0,ShortcutSlots.INHERIT,ShortcutSlots.INHERIT};
                String[] targets = new String[]{"","","",""};
                if (!readActions(object, actions, targets)) continue;
                // Nothing left to run (a retired slide action): keep the shape, turned off.
                boolean enabled = object.optBoolean("enabled", true)
                        && !(actions[0] == DrawActions.NOTHING && actions[1] == DrawActions.NOTHING
                        && (actions[2]==DrawActions.NOTHING || actions[2]==ShortcutSlots.INHERIT) && (actions[3]==DrawActions.NOTHING || actions[3]==ShortcutSlots.INHERIT));
                // Finger paths when saved; a malformed set is dropped (the gesture keeps its midpoint path).
                int fingers = object.optInt("fingers", 0);
                float[][][] fingerSamples = unpackFingers(object.optJSONArray("finger_samples"), fingers);
                if (fingerSamples != null && fingerSamples.length != samples.length) fingerSamples = null;
                Gesture gesture = validate(new Gesture(object.optLong("id", 0L), object.optString("name", ""),
                        enabled, fingers, actions, targets, samples, object.optInt("run", RUN_RELEASE), fingerSamples));
                if (gesture == null) continue;
                boolean duplicate = false;
                for (Gesture existing : gestures) if (existing.id() == gesture.id()) duplicate = true;
                if (!duplicate) gestures.add(gesture);
            }
        } catch (JSONException invalid) {
            return Collections.emptyList();
        }
        return gestures;
    }

    /** 831 "actions"/"targets" pairs, or the 830 single "action"/"target" for both modes (migrated codes). */
    private static boolean readActions(JSONObject object, int[] actions, String[] targets) {
        JSONArray actionArray = object.optJSONArray("actions");
        JSONArray targetArray = object.optJSONArray("targets");
        if (actionArray != null || targetArray != null) {
            if (actionArray == null || targetArray == null || (actionArray.length() != 2 && actionArray.length()!=4) || targetArray.length() != actionArray.length())
                return false;
            for (int mode = 0; mode < actionArray.length(); mode++) {
                Object action = actionArray.opt(mode), target = targetArray.opt(mode);
                if (!(action instanceof Integer code) || !(target instanceof String text)) return false;
                actions[mode] = DrawActions.retiredSlide(code) ? DrawActions.NOTHING : code;
                targets[mode] = text;
            }
            return true;
        }
        if (!object.has("action")) return false;
        int legacy = DrawActions.migrate(object.optInt("action", -1));
        String target = object.optString("target", "");
        for (int mode = 0; mode < 2; mode++) {
            actions[mode] = (legacy==DrawActions.TOGGLE_AI3D || DrawActions.kept(mode, legacy)) ? legacy : DrawActions.NOTHING;
            targets[mode] = target;
        }
        return true;
    }

    static String packSamples(float[][] samples) {
        StringBuilder out = new StringBuilder(samples.length * SAMPLE_CHARS);
        for (float[] sample : samples) {
            for (float value : sample) {
                float clamped = Math.max(-2f, Math.min(2f, value));
                int q = Math.round((clamped + 2f) / 4f * 4095f);
                out.append(DIGITS.charAt(q >> 6)).append(DIGITS.charAt(q & 63));
            }
        }
        return out.toString();
    }

    /** Null unless the text holds 1 to SAMPLES whole samples of valid digits. */
    static float[][] unpackSamples(String text) {
        if (text == null || text.isEmpty() || text.length() % SAMPLE_CHARS != 0) return null;
        int count = text.length() / SAMPLE_CHARS;
        if (count > SAMPLES) return null;
        float[][] samples = new float[count][DrawGestureMatcher.POINTS * 2];
        for (int s = 0; s < count; s++) {
            for (int p = 0; p < DrawGestureMatcher.POINTS * 2; p++) {
                int at = s * SAMPLE_CHARS + p * 2;
                int high = DIGITS.indexOf(text.charAt(at)), low = DIGITS.indexOf(text.charAt(at + 1));
                if (high < 0 || low < 0) return null;
                samples[s][p] = ((high << 6) | low) * 4f / 4095f - 2f;
            }
        }
        return samples;
    }

    /** Backup check: the encoded value decodes to as many gestures as were encoded (nothing silently lost). */
    static boolean validEncoded(String encoded) {
        if (encoded == null) return false;
        if (encoded.isEmpty()) return true;
        if (encoded.length() > MAX_ENCODED) return false;
        try {
            return new JSONArray(encoded).length() == decode(encoded).size();
        } catch (JSONException invalid) {
            return false;
        }
    }
}
