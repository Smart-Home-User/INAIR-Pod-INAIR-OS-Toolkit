package app.inairos.toolkit;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Automations' "Send an IR button" step: one learned IR button per automation tab, sent when that automation runs.
 * Kept apart from the rules (portable: in settings backups). Keys name the automation and its window mode:
 * a display or 3D automation's result key ("toolkit.glasses.connect|m"), the Disconnects tab
 * ("toolkit.glasses.disconnect"), and an app's opens and closes ("open:pkg|s", "close:pkg|m"). The helper learns only
 * which keys have a step; Toolkit sends the button itself when the helper says one ran.
 */
final class IrSteps {
    private IrSteps() {}

    static final String STORE = "toolkit_ir_steps", KEY = "steps";
    static final String OPEN = "open:", CLOSE = "close:", SINGLE = "|s", MULTI = "|m";
    static final int MAX = 400, MAX_KEY = 200;

    /** Close and disconnect waits, owned by the helper's main thread. A cancelled wait leaves no queued task. */
    static final class Pending {
        private final android.os.Handler main;
        private final Map<String, Runnable> tasks = new HashMap<>();

        Pending(android.os.Handler main) { this.main = main; }

        void schedule(String key, long wait, Runnable action) {
            cancel(key);
            Runnable task = new Runnable() {
                @Override public void run() {
                    if (tasks.remove(key, this)) action.run();
                }
            };
            tasks.put(key, task);
            if (!main.postDelayed(task, wait)) tasks.remove(key, task);
        }

        void cancel(String key) {
            Runnable task = tasks.remove(key);
            if (task != null) main.removeCallbacks(task);
        }

        void cancelApp(String pkg) {
            if (tasks.isEmpty()) return;
            cancel(close(pkg, PerAppAutomationSettings.SINGLE));
            cancel(close(pkg, PerAppAutomationSettings.MULTI));
        }

        void retain(java.util.Set<String> steps) {
            if (!tasks.isEmpty()) for (String key : java.util.List.copyOf(tasks.keySet())) {
                if (!steps.contains(key)) cancel(key);
            }
        }

        void cancelChanged(Map<String, AppCloseAutomations.Closes> before, Map<String, AppCloseAutomations.Closes> after) {
            if (!tasks.isEmpty()) for (String key : java.util.List.copyOf(tasks.keySet())) {
                if (!closeKey(key)) continue;
                String pkg = resultKey(key);
                if (!java.util.Objects.equals(before.get(pkg), after.get(pkg))) cancel(key);
            }
        }

        void cancelCloses() {
            if (!tasks.isEmpty()) for (String key : java.util.List.copyOf(tasks.keySet())) {
                if (closeKey(key)) cancel(key);
            }
        }
    }

    static String mode(int mode) { return mode == PerAppAutomationSettings.MULTI ? MULTI : SINGLE; }

    static String display(ConnectAutomation.Trigger trigger, int mode) { return trigger.resultKey + mode(mode); }

    static String disconnect() { return DisconnectAutomation.RESULT_KEY; }

    static String open(String pkg, int mode) { return OPEN + pkg + mode(mode); }

    static String close(String pkg, int mode) { return CLOSE + pkg + mode(mode); }

    /** A well-formed key: a display trigger's (with its mode), the Disconnects tab's, or an app's open or close. */
    /** The suffix correlates a result with this particular invocation. Older helpers send just the key. */
    static String requestKey(String ticket) {
        if (ticket == null || ticket.length() > MAX_KEY + 20) return null;
        int p = ticket.lastIndexOf('|');
        if (p < 0) return validKey(ticket) ? ticket : null;
        String key = ticket.substring(0, p);
        return validKey(key) && ticket.substring(p+1).matches("[1-9][0-9]{0,18}") ? key : null;
    }

    static boolean validKey(String key) {
        if (key == null || key.isEmpty() || key.length() > MAX_KEY) return false;
        if (key.equals(disconnect())) return true;
        if (!key.endsWith(SINGLE) && !key.endsWith(MULTI)) return false;
        String base = key.substring(0, key.length() - 2);
        if (ConnectAutomation.Trigger.forResultKey(base) != null) return true;
        String pkg = base.startsWith(OPEN) ? base.substring(OPEN.length())
                : base.startsWith(CLOSE) ? base.substring(CLOSE.length()) : null;
        return pkg != null && Ai3dRules.packageName(pkg);
    }

    /** The automation a key's result is recorded under: the trigger's result key, the app's package. */
    static String resultKey(String key) {
        if (!validKey(key)) return "";
        if (key.equals(disconnect())) return key;
        String base = key.substring(0, key.length() - 2);
        if (base.startsWith(OPEN)) return base.substring(OPEN.length());
        if (base.startsWith(CLOSE)) return base.substring(CLOSE.length());
        return base;
    }

    static boolean closeKey(String key) { return key != null && key.startsWith(CLOSE); }

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(STORE, Context.MODE_PRIVATE);
    }

    /** Every step: key to IR target ("ir:3|power"). Anything malformed is left out. */
    static synchronized Map<String, String> all(Context c) { return parse(prefs(c).getString(KEY, "")); }

    static String get(Context c, String key) {
        String target = all(c).get(key);
        return target == null ? "" : target;
    }

    static Map<String, String> parse(String text) {
        Map<String, String> out = new LinkedHashMap<>();
        if (text == null || text.isEmpty()) return out;
        try {
            JSONObject o = new JSONObject(text);
            for (java.util.Iterator<String> it = o.keys(); it.hasNext() && out.size() < MAX; ) {
                String key = it.next();
                String target = o.optString(key, "");
                if (validKey(key) && IrSend.valid(target)) out.put(key, target);
            }
        } catch (JSONException ignored) { }
        return out;
    }

    static String encode(Map<String, String> steps) {
        JSONObject o = new JSONObject();
        try {
            for (Map.Entry<String, String> e : steps.entrySet())
                if (validKey(e.getKey()) && IrSend.valid(e.getValue())) o.put(e.getKey(), e.getValue());
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        return o.toString();
    }

    /** Backed-up steps: an object whose every entry is valid. */
    static boolean validEncoded(String text) {
        if (text == null) return false;
        if (text.isEmpty()) return true;
        if (text.length() > MAX * (MAX_KEY + 80)) return false;
        try {
            JSONObject o = new JSONObject(text);
            return o.length() <= MAX && parse(text).size() == o.length();
        } catch (JSONException invalid) {
            return false;
        }
    }

    /**
     * Applies an editor's changes (key to target, "" to remove) over what is stored now, in one write, so a step saved
     * elsewhere for another key stays. False when the write failed.
     */
    @android.annotation.SuppressLint("ApplySharedPref")
    static synchronized boolean apply(Context c, Map<String, String> changes) {
        if (changes.isEmpty()) return true;
        Map<String, String> now = all(c);
        for (Map.Entry<String, String> e : changes.entrySet()) {
            if (!validKey(e.getKey())) continue;
            if (e.getValue() == null || e.getValue().isEmpty()) now.remove(e.getKey());
            else if (IrSend.valid(e.getValue()) && (now.containsKey(e.getKey()) || now.size() < MAX))
                now.put(e.getKey(), e.getValue());
        }
        return prefs(c).edit().putString(KEY, encode(now)).commit();
    }

    /** The changes from {@code saved} to {@code draft} (keys in either), for {@link #apply}. */
    static Map<String, String> changes(Map<String, String> saved, Map<String, String> draft) {
        Map<String, String> out = new HashMap<>();
        for (String key : draft.keySet())
            if (!draft.get(key).equals(saved.getOrDefault(key, ""))) out.put(key, draft.get(key));
        for (String key : saved.keySet()) if (!draft.containsKey(key) && !saved.get(key).isEmpty()) out.put(key, "");
        return out;
    }

    /** An app with a step (when it opens or closes, either window mode). */
    static boolean app(Map<String, String> steps, String pkg) {
        for (int mode : new int[]{PerAppAutomationSettings.SINGLE, PerAppAutomationSettings.MULTI})
            if (steps.containsKey(open(pkg, mode)) || steps.containsKey(close(pkg, mode))) return true;
        return false;
    }

    /** The apps with a step. */
    static java.util.Set<String> apps(Map<String, String> steps) {
        java.util.Set<String> out = new java.util.TreeSet<>();
        for (String key : steps.keySet()) {
            if (!key.startsWith(OPEN) && !key.startsWith(CLOSE)) continue;
            String pkg = resultKey(key);
            if (!pkg.isEmpty()) out.add(pkg);
        }
        return out;
    }

    /** Removes an app's steps (Remove automation). */
    static boolean removeApp(Context c, String pkg) {
        Map<String, String> changes = new HashMap<>();
        for (int mode : new int[]{PerAppAutomationSettings.SINGLE, PerAppAutomationSettings.MULTI}) {
            changes.put(open(pkg, mode), "");
            changes.put(close(pkg, mode), "");
        }
        return apply(c, changes);
    }

    /** What the step sends, in words: "Living room TV · Power", or "" for none. */
    static String title(Context c, String target) {
        return target == null || target.isEmpty() ? "" : IrSend.title(c, target);
    }
}
