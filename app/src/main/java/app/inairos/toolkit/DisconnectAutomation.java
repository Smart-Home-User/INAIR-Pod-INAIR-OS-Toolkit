package app.inairos.toolkit;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.List;

/**
 * "When the external display disconnects", the External display automation's Disconnects tab. Only actions Toolkit
 * does itself: show a Pod widget page right away (Widget Deck's preferred one unless another is chosen, or none), and,
 * after a wait, close the app windows that were on the glasses (window close, not force-stop; Toolkit, Shizuku, the
 * keyboard and INAIR's own apps stay). The closing stops if the display comes back first. Gesture modes need the
 * glasses, so Toolkit switches back to Native Air Mouse by itself. Portable settings in the Automations store.
 */
final class DisconnectAutomation {
    /** Its results (Recent runs and the editor's result lines); 931-936's Pause media used the same key. */
    static final String RESULT_KEY = ConnectAutomation.DISCONNECT_RESULT_KEY;
    /** The result slot of "Close apps on the external display" (value: windows closed). */
    static final int RESULT_CLOSE = AutomationResults.CLOSE_COMPANIONS;
    static final String K_ON = "disconnect_on", K_CLOSE = "disconnect_close_apps", K_WAIT = "disconnect_wait_s",
            K_SHOW = "disconnect_show";
    /** Show on the Pod: Widget Deck's preferred widget (as before), nothing, or a widget page's id. */
    static final int SHOW_PREFERRED = -1, SHOW_NOTHING = -2;
    /** The shortest wait before closing: INAIR's resolution switch takes the display away for about 2 s. */
    static final int SETTLE_SECONDS = 5;
    static final String CLOSE_LABEL = "Close apps on the external display";
    static final String CLOSE_NOTE = "Toolkit, Shizuku, the keyboard and INAIR's own apps stay. Windows close; "
            + "apps aren't force-stopped.";
    static final String SHOW_LABEL = "Show on the Pod";
    static final String GESTURE_NOTE = "Gesture modes need an external display, so Toolkit switches back to Native Air Mouse "
            + "by itself.";

    /** {@code delay}: seconds before closing (AutomationWait; NONE for the built-in shortest). */
    record Rule(boolean on, boolean closeApps, int delay, int show) {
        boolean configured() { return closeApps || show != SHOW_PREFERRED; }
        /** A wait counts only with the apps to close. */
        int effectiveWait() { return closeApps ? delay : AutomationWait.NONE; }
        Rule withOn(boolean value) { return new Rule(value, closeApps, delay, show); }
        Rule withCloseApps(boolean value) { return new Rule(on, value, delay, show); }
        Rule withWait(int value) { return new Rule(on, closeApps, value, show); }
        Rule withShow(int value) { return new Rule(on, closeApps, delay, value); }
        Rule withoutUnusedWaits() { return withWait(effectiveWait()); }
        /** The actions that count while it's on (turned off, Widget Deck's own behavior is left). */
        int effectiveShow() { return on ? show : SHOW_PREFERRED; }
        boolean effectiveClose() { return on && closeApps; }
    }

    static final Rule DEFAULT = new Rule(true, false, AutomationWait.NONE, SHOW_PREFERRED);

    static boolean validShow(int value) {
        return value == SHOW_PREFERRED || value == SHOW_NOTHING
                || AppPreferences.WidgetPage.fromId(value) != null && WidgetPages.isDeckPage(value);
    }

    static boolean valid(Rule rule) {
        return rule != null && validShow(rule.show()) && AutomationWait.valid(rule.delay());
    }

    static Rule load(Context context) {
        try {
            SharedPreferences p = preferences(context);
            int wait = p.getInt(K_WAIT, AutomationWait.NONE), show = p.getInt(K_SHOW, SHOW_PREFERRED);
            return new Rule(p.getBoolean(K_ON, true), p.getBoolean(K_CLOSE, false),
                    AutomationWait.valid(wait) ? wait : AutomationWait.NONE, validShow(show) ? show : SHOW_PREFERRED);
        } catch (RuntimeException damaged) {
            return DEFAULT;
        }
    }

    /** Saves it and tells the helper; false (nothing changed) for an invalid rule or a failed write. */
    static boolean save(Context context, Rule rule) {
        SharedPreferences.Editor edit = preferences(context).edit();
        if (!put(edit, rule)) return false;
        boolean ok = edit.commit();
        if (ok) ControlOverlayService.pushWindowLayoutPolicy(context);
        return ok;
    }

    /** The rule into {@code edit} (for a write with the rest of its card); false (nothing put) when invalid. */
    static boolean put(SharedPreferences.Editor edit, Rule rule) {
        if (!valid(rule)) return false;
        Rule kept = rule.withoutUnusedWaits();
        edit.putBoolean(K_ON, kept.on()).putBoolean(K_CLOSE, kept.closeApps()).putInt(K_WAIT, kept.delay())
                .putInt(K_SHOW, kept.show());
        return true;
    }

    /** Remove all and reset: back to Widget Deck's preferred widget and nothing closed. */
    static boolean clear(Context context) {
        boolean ok = preferences(context).edit().remove(K_ON).remove(K_CLOSE).remove(K_WAIT).remove(K_SHOW).commit();
        if (ok) ControlOverlayService.pushWindowLayoutPolicy(context);
        return ok;
    }

    /**
     * The helper's copy: on, close the apps, wait seconds as saved (the helper waits at least
     * {@link #SETTLE_SECONDS}), show. Sent as saved so any change to the wait reaches the helper as a change.
     */
    static int[] helperValues(Rule rule) {
        return new int[]{rule.on() ? 1 : 0, rule.closeApps() ? 1 : 0, Math.max(0, rule.effectiveWait()), rule.show()};
    }

    /** The helper's check of {@link #helperValues}: null when malformed. */
    static Rule fromHelperValues(int[] values) {
        if (values == null || values.length != 4 || values[0] < 0 || values[0] > 1 || values[1] < 0 || values[1] > 1
                || !AutomationWait.valid(values[2]) || !validShow(values[3]))
            return null;
        return new Rule(values[0] == 1, values[1] == 1, values[2], values[3]);
    }

    /** "Close apps on the external display · Show: Clock", or null when nothing is set. */
    static String summary(Rule rule) {
        List<String> parts = new ArrayList<>();
        if (rule.closeApps()) {
            if (rule.delay() != AutomationWait.NONE) parts.add("Wait: " + AutomationWait.shortLabel(rule.delay()));
            parts.add("Close display apps");
        }
        if (rule.show() == SHOW_NOTHING) parts.add("Show: Nothing");
        else if (rule.show() != SHOW_PREFERRED) parts.add("Show: " + showLabel(rule.show()));
        return parts.isEmpty() ? null : String.join(" · ", parts);
    }

    static String showLabel(int show) {
        if (show == SHOW_NOTHING) return "Nothing";
        AppPreferences.WidgetPage page = AppPreferences.WidgetPage.fromId(show);
        return page == null ? "Preferred widget" : page.label;
    }

    /**
     * Apps whose windows stay when the display disconnects: Toolkit, Shizuku (every build shares one package, and
     * Shizuku+), the keyboard, and INAIR's own apps and system UI. Pure.
     */
    static boolean keeps(String pkg, String toolkit, String keyboard) {
        return pkg == null || pkg.isEmpty() || pkg.equals(toolkit) || pkg.equals(keyboard)
                || pkg.equals("moe.shizuku.privileged.api") || pkg.equals("af.shizuku.plus.api")
                || pkg.startsWith("com.duoping.") || pkg.equals("com.android.inairlauncher3")
                || pkg.equals("com.android.dplauncher3") || pkg.equals("com.android.systemui");
    }

    /**
     * The keyboard's package from Settings.Secure.DEFAULT_INPUT_METHOD ("package/class"), or "" when that isn't a
     * well-formed package and class.
     */
    static String keyboardPackage(String component) {
        if (component == null) return "";
        int slash = component.indexOf('/');
        if (slash <= 0 || slash == component.length() - 1 || component.indexOf('/', slash + 1) >= 0) return "";
        String pkg = component.substring(0, slash), cls = component.substring(slash + 1);
        if (!Ai3dRules.packageName(pkg)) return "";
        String[] names = (cls.startsWith(".") ? cls.substring(1) : cls).split("\\.", -1);
        for (String name : names) {
            if (name.isEmpty() || !Character.isJavaIdentifierStart(name.codePointAt(0))) return "";
            for (int i = 0; i < name.length(); i += Character.charCount(name.codePointAt(i)))
                if (!Character.isJavaIdentifierPart(name.codePointAt(i))) return "";
        }
        return pkg;
    }

    /**
     * The glasses' app windows over the last few seconds (task id to its first activity's package). An unplug and
     * INAIR's resolution switch take windows away around the time the display goes, so the windows that were on the
     * glasses are every window seen shortly before, plus the ones seen just before that. A window that left the glasses
     * for another display while they stayed connected (moved by the user or an app, at least {@link #MOVED_MS} before
     * the display went) doesn't count. Not thread-safe.
     */
    static final class TaskHistory {
        static final long LOOKBACK_MS = 4_000L, MOVED_MS = 1_000L;
        private record Look(long at, java.util.Map<Integer, String> tasks) {}
        private final java.util.ArrayList<Look> looks = new java.util.ArrayList<>();
        /** Windows that left the glasses while still open elsewhere: task id to when. */
        private final java.util.HashMap<Integer, Long> moved = new java.util.HashMap<>();

        /**
         * A settled look while attached: its windows ({@code now}: elapsed millis) and every open task's id
         * ({@code alive}, null when unread).
         */
        void observe(long now, java.util.Map<Integer, String> tasks, java.util.Set<Integer> alive) {
            if (tasks == null) return;
            Look last = looks.isEmpty() ? null : looks.get(looks.size() - 1);
            if (last != null && alive != null)
                for (Integer id : last.tasks().keySet())
                    if (!tasks.containsKey(id) && alive.contains(id)) moved.putIfAbsent(id, now);
            moved.keySet().removeAll(tasks.keySet());  // Back on the glasses
            moved.values().removeIf(at -> now - at > 10 * LOOKBACK_MS);
            if (last != null && last.tasks().equals(tasks)) return;
            looks.add(new Look(now, java.util.Map.copyOf(tasks)));
            // Keep the looks within the lookback and the newest one before it (at most 32).
            while (looks.size() > 1 && now - looks.get(1).at() > LOOKBACK_MS) looks.remove(0);
            while (looks.size() > 32) looks.remove(0);
        }

        /** The windows on the glasses when they went at {@code lostAt}. */
        java.util.Map<Integer, String> before(long lostAt) {
            java.util.Map<Integer, String> union = new java.util.HashMap<>();
            Look earlier = null;
            for (Look look : looks) {
                if (look.at() > lostAt) continue;
                if (lostAt - look.at() <= LOOKBACK_MS) union.putAll(look.tasks());
                else earlier = look;
            }
            if (earlier != null) earlier.tasks().forEach(union::putIfAbsent);
            union.keySet().removeIf(id -> {
                Long at = moved.get(id);
                return at != null && lostAt - at >= MOVED_MS;
            });
            return union;
        }

        boolean empty() { return looks.isEmpty(); }
        void reset() { looks.clear(); moved.clear(); }
    }

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences(PerAppAutomationSettings.STORE, Context.MODE_PRIVATE);
    }

    private DisconnectAutomation() {}
}
