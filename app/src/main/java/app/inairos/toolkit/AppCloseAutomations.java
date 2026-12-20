package app.inairos.toolkit;

import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * "When the app closes": once an app's last window has closed, a wait, then the same actions as the display
 * automations, in their order: Go to desktop, an app or shortcut (a list in Multi-window), Recenter view, Window
 * Controls or the App Drawer, gesture mode and fan mode, each with a "then wait" before the next. Multi-window can also
 * close the companion apps the app's open actions opened. Each window mode has its own actions; fan mode is the same in
 * both, as on the display automations. Portable (backed up). The same validation is used for saved data and for the
 * helper's IPC.
 */
final class AppCloseAutomations {
    /** Each app's apps and shortcuts per window mode: package, unit separator, then the entries in order. */
    static final String APPS = "close_apps", APPS_MULTI = "close_apps_multi";
    /** Its wait before running, in seconds, per window mode (PerAppAutomationSettings' wait format). */
    static final String WAIT = "wait_close", WAIT_MULTI = "wait_close_multi";
    /** Its other actions per window mode: package, mode, then {@link #STEP_FIELDS} fields ({@link #stepFields}). */
    static final String STEPS = "close_steps";
    static final int MAX = ConnectAutomation.MAX_APPS;
    /**
     * Show, gesture mode, skip the app when open, skip the App Drawer when open, when already open, Go to desktop,
     * Recenter view, fan mode, the waits after the app, Go to desktop, Recenter view and Show, then close companion apps.
     */
    static final int STEP_FIELDS = 13;
    /**
     * A close counts once the glasses' display has stayed attached this long: INAIR's resolution switch and an unplug
     * also take app windows away, and the display is gone within this time when that is the reason.
     */
    static final long SETTLE_MS = 3_000L;
    private static final String SEP = "\u001f";
    private static final int SINGLE = PerAppAutomationSettings.SINGLE, MULTI = PerAppAutomationSettings.MULTI;
    private static final int[] MODES = {SINGLE, MULTI};

    /**
     * One app's close actions in both window modes, as display automation rules (always on, no AI 3D). Single-window
     * opens at most one app or shortcut and has no Go to desktop or Recenter view; {@code companions} (close the
     * companion apps it opened) is Multi-window's.
     */
    record Closes(ConnectAutomation.Modes modes, boolean companions) {
        static final Closes NONE = new Closes(ConnectAutomation.DEFAULT_MODES, false);
        Closes {
            if (modes == null) modes = ConnectAutomation.DEFAULT_MODES;
            modes = new ConnectAutomation.Modes(clean(modes.single(), SINGLE), clean(modes.multi(), MULTI));
        }
        private static ConnectAutomation.Rule clean(ConnectAutomation.Rule rule, int mode) {
            return rule.forMode(mode).withOn(true).withAi3d(false);
        }
        ConnectAutomation.Rule rule(int mode) { return modes.in(mode); }
        List<String> apps(int mode) { return rule(mode).apps(); }
        /** The wait before running, in seconds. */
        int wait(int mode) { return rule(mode).waitBefore(); }
        boolean companions(int mode) { return mode == MULTI && companions; }
        boolean set(int mode) { return rule(mode).configured() || companions(mode); }
        boolean set() { return set(SINGLE) || set(MULTI); }
        /** This window mode's rule (fan mode goes to both, as on the display automations). */
        Closes with(int mode, ConnectAutomation.Rule rule) {
            return new Closes(modes.with(mode, rule.withOn(true)), companions);
        }
        /** This window mode's rule as it is (the other mode's fan mode stays: for reading saved data). */
        Closes put(int mode, ConnectAutomation.Rule rule) {
            return new Closes(mode == MULTI ? new ConnectAutomation.Modes(modes.single(), rule)
                    : new ConnectAutomation.Modes(rule, modes.multi()), companions);
        }
        Closes withApps(int mode, List<String> value) { return with(mode, rule(mode).withApps(value)); }
        Closes withWait(int mode, int seconds) { return with(mode, rule(mode).withWait(seconds)); }
        Closes withCompanions(boolean value) { return new Closes(modes, value); }
        /**
         * The other window mode's actions on {@code to}, as the display automations copy: Go to desktop and Recenter
         * view stay Multi-window's own, Single-window keeps the first app, and fan mode (shared) stays.
         */
        Closes copy(int from, int to) {
            ConnectAutomation.Rule shown = rule(to);
            ConnectAutomation.Rule copied = rule(from).withoutMultiOnly().withFan(shown.fan());
            if (to == MULTI) copied = copied.withDesktopFirst(shown.desktopFirst()).withRecenter(shown.recenter())
                    .withWaitAfterDesktop(shown.waitAfterDesktop()).withWaitAfterRecenter(shown.waitAfterRecenter());
            return with(to, copied);
        }
        /** Something to copy: the other mode has actions (without Multi-window's own) that differ from this one's. */
        boolean copyable(int to) {
            ConnectAutomation.Rule other = rule(to == MULTI ? SINGLE : MULTI).withoutMultiOnly();
            return other.configured() && !other.withFan(rule(to).fan()).equals(rule(to).withoutMultiOnly());
        }
        /** A wait counts only with something to do in that window mode. */
        int effectiveWait(int mode) { return set(mode) ? wait(mode) : AutomationWait.NONE; }
        Closes withoutUnusedWaits() {
            ConnectAutomation.Rule single = rule(SINGLE).withWait(effectiveWait(SINGLE));
            ConnectAutomation.Rule multi = rule(MULTI).withWait(effectiveWait(MULTI));
            if (!single.gapAfterApp()) single = single.withWaitAfterApp(AutomationWait.NONE);
            if (!single.gapAfterShow()) single = single.withWaitAfterShow(AutomationWait.NONE);
            if (!multi.gapAfterDesktop()) multi = multi.withWaitAfterDesktop(AutomationWait.NONE);
            if (!multi.gapAfterApp()) multi = multi.withWaitAfterApp(AutomationWait.NONE);
            if (!multi.gapAfterRecenter()) multi = multi.withWaitAfterRecenter(AutomationWait.NONE);
            if (!multi.gapAfterShow()) multi = multi.withWaitAfterShow(AutomationWait.NONE);
            return new Closes(new ConnectAutomation.Modes(single, multi), companions);
        }
    }

    /**
     * Apps with their own window, other than Toolkit and INAIR's own. A package named like a group's close key can't
     * have close actions of its own (they'd share the group's key).
     */
    static boolean subject(String pkg) {
        return CompanionApps.subject(pkg) && AutomationGroups.closeId(pkg) == null;
    }

    /** Who close actions can belong to: an app ({@link #subject}) or an app group's close key. */
    static boolean owner(String key) {
        return subject(key) || AutomationGroups.closeId(key) != null;
    }

    /** An app that can be a group's member for its close actions: a subject, or Toolkit itself (it can be open). */
    static boolean member(String pkg) {
        return subject(pkg) || BuildConfig.APPLICATION_ID.equals(pkg);
    }

    /** Package of an app or shortcut entry. */
    static String targetPackage(String value) {
        LaunchTarget target = LaunchTarget.parse(value);
        return target == null ? value : target.packageName;
    }

    /** Apps and shortcuts in order (no duplicates, at most MAX), never the app itself: it is the one that closed. */
    static boolean valid(String owner, List<String> apps) {
        return apps != null && apps.size() <= MAX && ConnectAutomation.validLaunchList(apps)
                && (apps.isEmpty() || owner(owner) && apps.stream().noneMatch(v -> owner.equals(targetPackage(v))));
    }

    /**
     * Every action valid (as the display automations check them), anything set only on an app with a window, and one
     * fan mode for both window modes (it is one setting).
     */
    static boolean valid(String owner, Closes closes) {
        return validActions(owner, closes) && closes.rule(SINGLE).fan() == closes.rule(MULTI).fan();
    }

    /** {@link #valid} without the shared fan mode (while a rule is put together one window mode at a time). */
    private static boolean validActions(String owner, Closes closes) {
        if (closes == null || owner == null) return false;
        for (int mode : MODES) {
            ConnectAutomation.Rule rule = closes.rule(mode);
            if (!valid(owner, rule.apps()) || mode == SINGLE && rule.apps().size() > 1
                    || !ConnectAutomation.validOpen(rule.open()) || !ConnectAutomation.validGesture(rule.gesture())
                    || !ConnectAutomation.validWaits(rule) || !ConnectAutomation.validFan(rule.fan())
                    || rule.enableAi3d()) return false;
        }
        return !closes.set() || owner(owner);
    }

    /** One window mode's saved app lists; throws on anything malformed. */
    static Map<String, List<String>> decode(Collection<?> rows) {
        if (rows == null || rows.size() > WindowPositionRules.MAX_RULES) throw new IllegalArgumentException();
        int chars = 0;
        Map<String, List<String>> rules = new HashMap<>();
        for (Object row : rows) {
            if (!(row instanceof String text) || text.length() > (MAX + 1) * (LaunchTarget.MAX_ENCODED + 1)
                    || (chars += text.length()) > 256_000) throw new IllegalArgumentException();
            String[] parts = text.split(SEP, -1);
            if (parts.length < 2 || parts.length > MAX + 1) throw new IllegalArgumentException();
            List<String> apps = List.copyOf(Arrays.asList(parts).subList(1, parts.length));
            if (!valid(parts[0], apps) || rules.put(parts[0], apps) != null) throw new IllegalArgumentException();
        }
        return Map.copyOf(rules);
    }

    static Set<String> encode(Map<String, List<String>> rules) {
        Set<String> rows = new HashSet<>();
        rules.forEach((owner, apps) -> { if (!apps.isEmpty()) rows.add(owner + SEP + String.join(SEP, apps)); });
        decode(rows);
        return rows;
    }

    static boolean validRows(Set<?> rows) {
        try { decode(rows); return true; }
        catch (IllegalArgumentException | ClassCastException invalid) { return false; }
    }

    // ---- The other actions: one row per app and window mode with something set ----

    private static String bit(boolean value) { return value ? "1" : "0"; }

    /** {@link #STEP_FIELDS} fields: see {@link #STEP_FIELDS}. */
    static List<String> stepFields(Closes closes, int mode) {
        ConnectAutomation.Rule r = closes.rule(mode);
        return List.of(String.valueOf(r.open()), String.valueOf(r.gesture()), bit(r.skipAppWhenOpen()),
                bit(r.skipDrawerWhenOpen()), String.valueOf(r.existingApp().ordinal()), bit(r.desktopFirst()),
                bit(r.recenter()), String.valueOf(r.fan()), String.valueOf(r.waitAfterApp()),
                String.valueOf(r.waitAfterDesktop()), String.valueOf(r.waitAfterRecenter()),
                String.valueOf(r.waitAfterShow()), bit(closes.companions(mode)));
    }

    private static int number(String text, int min, int max) {
        if (text == null || !text.matches("-?(0|[1-9][0-9]{0,3})")) throw new IllegalArgumentException();
        int value = Integer.parseInt(text);
        if (value < min || value > max) throw new IllegalArgumentException();
        return value;
    }

    private static boolean flag(String text) { return number(text, 0, 1) == 1; }

    private static int waitField(String text) { return number(text, 0, AutomationWait.MAX_SECONDS); }

    /** {@code closes} with this window mode's other actions from {@code fields}; throws on anything malformed. */
    static Closes withStepFields(Closes closes, int mode, List<String> fields) {
        if (fields == null || fields.size() != STEP_FIELDS) throw new IllegalArgumentException();
        int open = number(fields.get(0), ConnectAutomation.NOTHING, ConnectAutomation.APP_DRAWER);
        int gesture = number(fields.get(1), -9999, 9999);
        if (!ConnectAutomation.validGesture(gesture)) throw new IllegalArgumentException();
        ConnectAutomation.ExistingApp existing = ConnectAutomation.ExistingApp.values()[number(fields.get(4), 0,
                ConnectAutomation.ExistingApp.values().length - 1)];
        int fan = number(fields.get(7), -9999, 9999);
        if (!ConnectAutomation.validFan(fan)) throw new IllegalArgumentException();
        boolean companions = flag(fields.get(12));
        if (companions && mode != MULTI) throw new IllegalArgumentException();
        ConnectAutomation.Rule base = closes.rule(mode);
        ConnectAutomation.Rule rule = new ConnectAutomation.Rule(open, gesture, base.app(), true, flag(fields.get(2)),
                flag(fields.get(3)), base.waitBefore(), waitField(fields.get(8)), flag(fields.get(5)),
                flag(fields.get(6)), fan, waitField(fields.get(9)), waitField(fields.get(10)),
                waitField(fields.get(11)), base.extraApps(), false, ConnectAutomation.ExistingApp.LEAVE)
                .withExistingApp(existing);
        return closes.put(mode, rule).withCompanions(mode == MULTI ? companions : closes.companions());
    }

    private static int mode(String text) {
        return "1".equals(text) ? SINGLE : "2".equals(text) ? MULTI : -1;
    }

    private static String modeId(int mode) { return mode == MULTI ? "2" : "1"; }

    /** The saved other actions by "package, unit separator, mode"; throws on anything malformed. */
    static Map<String, List<String>> decodeSteps(Collection<?> rows) {
        if (rows == null || rows.size() > 2 * WindowPositionRules.MAX_RULES) throw new IllegalArgumentException();
        Map<String, List<String>> steps = new HashMap<>();
        int chars = 0;
        for (Object row : rows) {
            if (!(row instanceof String text) || text.length() > 512 || (chars += text.length()) > 256_000)
                throw new IllegalArgumentException();
            String[] parts = text.split(SEP, -1);
            int mode = parts.length == STEP_FIELDS + 2 ? mode(parts[1]) : -1;
            if (mode < 0 || !Ai3dRules.packageName(parts[0])) throw new IllegalArgumentException();
            List<String> fields = List.copyOf(Arrays.asList(parts).subList(2, parts.length));
            withStepFields(Closes.NONE, mode, fields);
            if (steps.put(parts[0] + SEP + modeId(mode), fields) != null) throw new IllegalArgumentException();
        }
        return Map.copyOf(steps);
    }

    /** Valid rows, with one fan mode per app (a row with a fan mode set has the other window mode's row too). */
    static boolean validStepRows(Set<?> rows) {
        try {
            Map<String, List<String>> steps = decodeSteps(rows);
            for (Map.Entry<String, List<String>> entry : steps.entrySet()) {
                String key = entry.getKey();
                String other = key.substring(0, key.indexOf(SEP) + 1) + (key.endsWith(SEP + "2") ? "1" : "2");
                List<String> pair = steps.get(other);
                String fan = entry.getValue().get(7), otherFan = pair == null ? "-1" : pair.get(7);
                if (!fan.equals(otherFan)) return false;
            }
            return true;
        }
        catch (IllegalArgumentException | ClassCastException invalid) { return false; }
    }

    /**
     * The saved other actions with any malformed row left out (one bad row doesn't take every app's actions with it);
     * the same limits as {@link #decodeSteps}.
     */
    static Map<String, List<String>> decodeStepsLeniently(Collection<?> rows) {
        Map<String, List<String>> steps = new HashMap<>();
        if (rows == null) return Map.of();
        int chars = 0;
        for (Object row : rows) {
            if (steps.size() >= 2 * WindowPositionRules.MAX_RULES) break;
            if (!(row instanceof String text) || chars + text.length() > 256_000) continue;
            try {
                Map<String, List<String>> one = decodeSteps(Set.of(text));
                if (one.keySet().stream().noneMatch(steps::containsKey)) {
                    steps.putAll(one);
                    chars += text.length();  // Only rows kept count against the limit
                }
            } catch (IllegalArgumentException invalid) {
                // Left out.
            }
        }
        return Map.copyOf(steps);
    }

    /** A saved Silent or Off fan mode in any app's close actions (cooling is reduced after it closes). */
    static boolean reducesFan(Collection<?> rows) {
        for (List<String> fields : decodeStepsLeniently(rows).values())
            if (number(fields.get(7), -9999, 9999) > 0) return true;
        return false;
    }

    /** Characters the helper takes for all close actions at once (more and it refuses them all). */
    static final int HELPER_CHARS = 512_000;

    /** All apps' close actions as the helper would get them fit what it takes (rows and characters). */
    static boolean fitsHelper(Map<String, Closes> rules) {
        String[] rows = helperRows(rules);
        if (rows.length > 2 * WindowPositionRules.MAX_RULES) return false;
        long chars = 0;
        for (String row : rows) chars += row.length();
        return chars <= HELPER_CHARS;
    }

    /**
     * {@code stored} with what changed from {@code from} to {@code to} (an editor's draft against what it opened
     * with): each window mode's actions, closing companions and fan mode separately, so an edit saved elsewhere in
     * the meantime to something this one didn't change stays.
     */
    static Closes merge(Closes stored, Closes from, Closes to) {
        Closes merged = stored;
        for (int mode : MODES) {
            ConnectAutomation.Rule was = from.rule(mode), now = to.rule(mode);
            if (!was.withFan(now.fan()).equals(now)) merged = merged.put(mode, now.withFan(merged.rule(mode).fan()));
        }
        if (from.companions() != to.companions()) merged = merged.withCompanions(to.companions());
        int fan = to.rule(MULTI).fan();
        if (from.rule(MULTI).fan() != fan) merged = merged.with(MULTI, merged.rule(MULTI).withFan(fan));
        return merged;
    }

    /** The packages with saved other actions. */
    static Set<String> stepPackages(Map<String, List<String>> steps) {
        Set<String> packages = new HashSet<>();
        for (String key : steps.keySet()) packages.add(key.substring(0, key.indexOf(SEP)));
        return packages;
    }

    /** One app's close actions from its saved lists, waits and other actions (an older rule has none of the last). */
    static Closes load(String pkg, List<String> apps, List<String> appsMulti, int wait, int waitMulti,
            Map<String, List<String>> steps) {
        Closes closes = Closes.NONE;
        for (int mode : MODES) {
            List<String> list = mode == MULTI ? appsMulti : apps;
            closes = closes.put(mode, closes.rule(mode).withApps(list == null ? List.of() : list)
                    .withWait(mode == MULTI ? waitMulti : wait));
            List<String> fields = steps.get(pkg + SEP + modeId(mode));
            if (fields != null) closes = withStepFields(closes, mode, fields);
        }
        return closes;
    }

    /** {@code steps} with {@code pkg}'s rows replaced by {@code closes}' (a mode with nothing set has none). */
    static Set<String> encodeSteps(Map<String, List<String>> steps, String pkg, Closes closes) {
        Set<String> rows = new HashSet<>();
        steps.forEach((key, fields) -> {
            if (!key.substring(0, key.indexOf(SEP)).equals(pkg)) rows.add(key + SEP + String.join(SEP, fields));
        });
        for (int mode : MODES) {
            if (closes.set(mode)) rows.add(pkg + SEP + modeId(mode) + SEP + String.join(SEP, stepFields(closes, mode)));
        }
        decodeSteps(rows);
        return rows;
    }

    /** The rule as another app takes it: its own entries left out (an app can't open itself when it closes). */
    static Closes adapt(Closes closes, String target) {
        if (!subject(target)) return Closes.NONE;
        Closes adapted = closes;
        for (int mode : MODES) {
            List<String> kept = closes.apps(mode).stream().filter(v -> !target.equals(targetPackage(v)))
                    .collect(java.util.stream.Collectors.toList());
            adapted = adapted.with(mode, adapted.rule(mode).withApps(kept));
        }
        return adapted.withoutUnusedWaits();
    }

    // ---- The helper's copy: one row per app and window mode that has something set ----

    /** "package, mode (1 Single-window, 2 Multi-window), wait seconds, {@link #STEP_FIELDS} fields, apps…". */
    static String[] helperRows(Map<String, Closes> rules) {
        List<String> rows = new java.util.ArrayList<>();
        rules.forEach((pkg, closes) -> {
            for (int mode : MODES) if (closes.set(mode)) rows.add(row(pkg, closes, mode, closes.effectiveWait(mode)));
        });
        return rows.toArray(new String[0]);
    }

    private static String row(String pkg, Closes closes, int mode, int wait) {
        List<String> parts = new java.util.ArrayList<>();
        parts.add(pkg);
        parts.add(modeId(mode));
        parts.add(String.valueOf(Math.max(0, wait)));
        parts.addAll(stepFields(closes, mode));
        parts.addAll(closes.apps(mode));
        return String.join(SEP, parts);
    }

    /** An editor's draft for its saved state: both window modes, also a mode with nothing set yet. */
    static java.util.ArrayList<String> draftRows(String pkg, Closes closes) {
        java.util.ArrayList<String> rows = new java.util.ArrayList<>();
        for (int mode : MODES) rows.add(row(pkg, closes, mode, closes.wait(mode)));
        return rows;
    }

    /** {@link #draftRows} back, or null when they aren't a valid draft for {@code pkg}. */
    static Closes fromDraftRows(String pkg, List<String> rows) {
        try {
            if (rows == null || rows.size() != 2) return null;
            Closes closes = Closes.NONE;
            for (int i = 0; i < 2; i++) {
                if (rows.get(i) == null) return null;
                String[] parts = rows.get(i).split(SEP, -1);
                if (parts.length < 3 + STEP_FIELDS || parts.length > 3 + STEP_FIELDS + MAX || !pkg.equals(parts[0])
                        || mode(parts[1]) != MODES[i]) return null;
                List<String> apps = List.copyOf(Arrays.asList(parts).subList(3 + STEP_FIELDS, parts.length));
                closes = closes.put(MODES[i], closes.rule(MODES[i]).withApps(apps).withWait(waitField(parts[2])));
                closes = withStepFields(closes, MODES[i], Arrays.asList(parts).subList(3, 3 + STEP_FIELDS));
                if (!closes.apps(MODES[i]).equals(apps)) return null;
            }
            return valid(pkg, closes) ? closes : null;
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    /** Throws on anything malformed (the helper takes nothing it can't check). */
    static Map<String, Closes> fromHelperRows(String[] rows) {
        if (rows == null || rows.length > 2 * WindowPositionRules.MAX_RULES) throw new IllegalArgumentException();
        Map<String, Closes> rules = new HashMap<>();
        Set<String> seen = new HashSet<>();
        int chars = 0;
        for (String row : rows) {
            if (row == null || (chars += row.length()) > HELPER_CHARS) throw new IllegalArgumentException();
            String[] parts = row.split(SEP, -1);
            if (parts.length < 3 + STEP_FIELDS || parts.length > 3 + STEP_FIELDS + MAX) throw new IllegalArgumentException();
            int mode = mode(parts[1]);
            if (mode < 0 || !seen.add(parts[0] + SEP + parts[1])) throw new IllegalArgumentException();
            int wait = waitField(parts[2]);
            List<String> apps = List.copyOf(Arrays.asList(parts).subList(3 + STEP_FIELDS, parts.length));
            if (!valid(parts[0], apps) || mode == SINGLE && apps.size() > 1) throw new IllegalArgumentException();
            Closes before = rules.getOrDefault(parts[0], Closes.NONE);
            Closes next = before.put(mode, before.rule(mode).withApps(apps).withWait(wait));
            next = withStepFields(next, mode, Arrays.asList(parts).subList(3, 3 + STEP_FIELDS));
            if (!next.set(mode) || !next.apps(mode).equals(apps) || !validActions(parts[0], next))
                throw new IllegalArgumentException();
            rules.put(parts[0], next);
        }
        // Fan mode is one setting: both window modes' rows carry the same.
        rules.forEach((pkg, closes) -> { if (!valid(pkg, closes)) throw new IllegalArgumentException(); });
        return Map.copyOf(rules);
    }

    /**
     * App groups' close rows: configureCloseAutomations' rows, every owner a group's "toolkit.group.id" key, and no
     * companion apps (groups open none). Throws on anything malformed.
     */
    static Map<String, Closes> fromGroupRows(String[] rows) {
        if (rows == null || rows.length > 2 * AutomationGroups.MAX_GROUPS) throw new IllegalArgumentException();
        Map<String, Closes> rules = fromHelperRows(rows);
        for (Map.Entry<String, Closes> entry : rules.entrySet())
            if (AutomationGroups.closeId(entry.getKey()) == null || entry.getValue().companions())
                throw new IllegalArgumentException();
        return rules;
    }

    /**
     * Each group's member apps ("owner, unit separator, packages"): one row per group in {@code owners}, valid
     * packages, at most AutomationGroups.MAX_APPS each. Throws on anything malformed.
     */
    static Map<String, Set<String>> groupMembers(String[] rows, Set<String> owners) {
        if (rows == null || rows.length > AutomationGroups.MAX_GROUPS) throw new IllegalArgumentException();
        Map<String, Set<String>> members = new HashMap<>();
        Set<String> assigned = new HashSet<>();  // An app is in one group
        int chars = 0;
        for (String row : rows) {
            if (row == null || (chars += row.length()) > HELPER_CHARS) throw new IllegalArgumentException();
            String[] parts = row.split(SEP, -1);
            if (parts.length < 2 || parts.length > AutomationGroups.MAX_APPS + 1 || !owners.contains(parts[0]))
                throw new IllegalArgumentException();
            Set<String> apps = new HashSet<>();
            for (int i = 1; i < parts.length; i++)
                if (!member(parts[i]) || AutomationGroups.closeId(parts[i]) != null || !apps.add(parts[i])
                        || !assigned.add(parts[i]))
                    throw new IllegalArgumentException();
            if (members.put(parts[0], Set.copyOf(apps)) != null) throw new IllegalArgumentException();
        }
        if (!members.keySet().equals(owners)) throw new IllegalArgumentException();
        return Map.copyOf(members);
    }

    /**
     * Which apps have a window, which just lost their last one while the glasses stayed attached, and which just
     * opened one. Not thread-safe (the helper's main thread).
     */
    static final class Watch {
        /**
         * What changed since the last look: the apps that closed (with the window mode they were open in), the apps
         * that opened, and whether the window mode switched (which rearranges the windows).
         */
        record Change(Map<String, Integer> closed, Set<String> opened, boolean switched) {
            static final Change NONE = new Change(Map.of(), Set.of(), false);
        }

        private Set<String> open;
        private int mode;

        /**
         * {@code now} null (unreadable) or {@code attached} false forgets what was open, so nothing counts as closed.
         * {@code windowMode} SINGLE or MULTI when known (kept from earlier when not). Switching between them rearranges
         * the windows, so nothing counts as closed at that look.
         */
        Change observe(Set<String> now, boolean attached, int windowMode) {
            if (now == null || !attached) { open = null; return Change.NONE; }
            boolean known = windowMode == SINGLE || windowMode == MULTI;
            boolean switched = known && mode != 0 && windowMode != mode;
            Map<String, Integer> closed = new HashMap<>();
            Set<String> opened = new HashSet<>();
            if (open != null) {
                if (mode != 0 && !switched) for (String pkg : open) if (!now.contains(pkg)) closed.put(pkg, mode);
                for (String pkg : now) if (!open.contains(pkg)) opened.add(pkg);
            }
            open = Set.copyOf(now);
            if (known) mode = windowMode;
            return new Change(Map.copyOf(closed), Set.copyOf(opened), switched);
        }
        void reset() { open = null; mode = 0; }
        boolean isOpen(String pkg) { return open != null && open.contains(pkg); }
    }

    private AppCloseAutomations() {}
}
