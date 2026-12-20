package app.inairos.toolkit;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * App groups. A group is a named set of apps (picked by hand, plus optionally a Smart folder's apps) with
 * one set of actions, the same ones an app rule has. Each app is in at most one group. For each action, the app's own
 * choice wins, then its group's (unless the app skips it), then Toolkit's defaults. Toolkit merges them before sending
 * the rules to the helper, so the helper sees one rule per app as before.
 */
final class AutomationGroups {
    static final String STORE = "toolkit_automation_groups";
    /** One entry per group: id, name, on, Smart folder kind id, apps, the rule's 13 values (unit-separated). Portable. */
    static final String GROUPS = "groups";
    /** "package, unit separator, field": the group's action that app doesn't use. Portable. */
    static final String SKIPS = "skips";
    static final int MAX_GROUPS = 20, MAX_APPS = 300;
    /** The actions a group can set, as the skip list names them. */
    static final String LAYOUT = "layout", LAYOUT_MULTI = "layout_multi", POSITION = "position", AI3D = "ai3d",
            AI3D_MULTI = "ai3d_multi", FAN = "fan", GESTURE = "gesture", GESTURE_MULTI = "gesture_multi", OPEN = "open";
    static final List<String> FIELDS = List.of(LAYOUT, LAYOUT_MULTI, POSITION, AI3D, AI3D_MULTI, FAN, GESTURE,
            GESTURE_MULTI, OPEN);
    /**
     * Each group's close actions ("When the group's last open app closes"): the helper's close rows
     * (AppCloseAutomations.helperRows) with {@link #closeKey} as the owner. Portable.
     */
    static final String CLOSES = "group_closes";
    /** A group's close actions' owner in rows and its results' key ("toolkit.group.g1": never an app's package). */
    static final String CLOSE_KEY_PREFIX = "toolkit.group.";
    private static final String F = "\u001f";
    /** 951's 13 values; 958 adds the window position and AI 3D waits (written only when one is set, so a group
     *  without them still reads in an older Toolkit). */
    private static final int RULE_VALUES = 13, RULE_VALUES_958 = 16;

    private AutomationGroups() {}

    /** A group. {@code smart}: a Smart folder kind id whose apps also belong ("" for none). */
    record Group(String id, String name, boolean on, String smart, List<String> apps,
                 PerAppAutomationSettings.Rule rule) {
        Group withName(String value) { return new Group(id, value, on, smart, apps, rule); }
        Group withOn(boolean value) { return new Group(id, name, value, smart, apps, rule); }
        Group withSmart(String value) { return new Group(id, name, on, value == null ? "" : value, apps, rule); }
        Group withApps(Collection<String> value) { return new Group(id, name, on, smart, List.copyOf(value), rule); }
        Group withRule(PerAppAutomationSettings.Rule value) { return new Group(id, name, on, smart, apps, value); }
        DrawerSmartFolders.Kind smartKind() { return smart.isEmpty() ? null : DrawerSmartFolders.Kind.byId(smart); }
    }

    // ---- Encoding ----

    static String encode(Group group) {
        PerAppAutomationSettings.Rule r = group.rule();
        boolean newWaits = r.waitPosition() != AutomationWait.NONE || r.waitAi3d() != AutomationWait.NONE
                || r.waitAi3dMulti() != AutomationWait.NONE;
        int[] values = newWaits
                ? new int[]{r.layout().ordinal(), r.layoutMulti().ordinal(), r.position(), r.ai3d(), r.ai3dMulti(),
                        r.fan(), r.gesture(), r.gestureMulti(), r.open(), r.waitGesture(), r.waitGestureMulti(),
                        r.waitOpen(), r.waitBetween(), r.waitPosition(), r.waitAi3d(), r.waitAi3dMulti()}
                : new int[]{r.layout().ordinal(), r.layoutMulti().ordinal(), r.position(), r.ai3d(), r.ai3dMulti(),
                        r.fan(), r.gesture(), r.gestureMulti(), r.open(), r.waitGesture(), r.waitGestureMulti(),
                        r.waitOpen(), r.waitBetween()};
        StringBuilder rule = new StringBuilder();
        for (int i = 0; i < values.length; i++) rule.append(i == 0 ? "" : ",").append(values[i]);
        return group.id() + F + group.name() + F + (group.on() ? "1" : "0") + F + group.smart() + F
                + String.join(",", group.apps()) + F + rule;
    }

    /** The group, or null when the entry is malformed or out of range. */
    static Group decode(String value) {
        if (value == null) return null;
        String[] parts = value.split(F, -1);
        if (parts.length != 6 || !validId(parts[0]) || !AutomationNames.valid(parts[1])
                || !("1".equals(parts[2]) || "0".equals(parts[2]))) return null;
        if (!parts[3].isEmpty() && (DrawerSmartFolders.Kind.byId(parts[3]) == null
                || DrawerSmartFolders.Kind.RECENT.id.equals(parts[3]))) return null;
        List<String> apps = new ArrayList<>();
        if (!parts[4].isEmpty()) for (String pkg : parts[4].split(",", -1)) {
            if (!Ai3dRules.packageName(pkg) || apps.contains(pkg)) return null;
            apps.add(pkg);
        }
        if (apps.size() > MAX_APPS) return null;
        String[] numbers = parts[5].split(",", -1);
        if (numbers.length != RULE_VALUES && numbers.length != RULE_VALUES_958) return null;
        int[] v = new int[RULE_VALUES_958];
        for (int i = RULE_VALUES; i < RULE_VALUES_958; i++) v[i] = AutomationWait.NONE;
        try {
            for (int i = 0; i < numbers.length; i++) v[i] = Integer.parseInt(numbers[i]);
        } catch (NumberFormatException invalid) {
            return null;
        }
        AppPreferences.WindowLayout[] layouts = AppPreferences.WindowLayout.values();
        if (v[0] < 0 || v[0] >= layouts.length || v[1] < 0 || v[1] >= layouts.length) return null;
        if (v[2] != WindowPositionRules.DEFAULT && !WindowPositionRules.validRule(v[2])) return null;
        for (int ai : new int[]{v[3], v[4]})
            if (ai != Ai3dRules.UNCHANGED && ai != Ai3dRules.DISABLE && ai != Ai3dRules.ENABLE) return null;
        if (v[5] < PerAppAutomationSettings.UNCHANGED || v[5] > 2) return null;
        for (int gesture : new int[]{v[6], v[7]})
            if (gesture != PerAppAutomationSettings.UNCHANGED
                    && !PerAppAutomationSettings.validGestureIndex(PerAppAutomationSettings.gestureIndex(gesture)))
                return null;
        if (!PerAppAutomationSettings.validOpen(v[8])) return null;
        for (int i = 9; i < RULE_VALUES_958; i++)
            if (v[i] != AutomationWait.NONE && !AutomationWait.valid(v[i])) return null;
        PerAppAutomationSettings.Rule rule = new PerAppAutomationSettings.Rule(layouts[v[0]], layouts[v[1]], v[2], v[3],
                v[4], v[5], v[6], v[7], PerAppAutomationSettings.openAction(v[8]), v[9], v[10], v[11], v[12],
                v[13], v[14], v[15]);
        return new Group(parts[0], parts[1], "1".equals(parts[2]), parts[3], List.copyOf(apps), rule.withoutUnusedWaits());
    }

    static boolean validId(String id) { return id != null && id.matches("g[1-9][0-9]{0,2}"); }

    /** A stored set of groups: each entry valid, ids unique, no app in two groups, at most MAX_GROUPS. */
    static boolean valid(Set<?> encoded) {
        if (encoded == null || encoded.size() > MAX_GROUPS) return false;
        Set<String> ids = new HashSet<>(), apps = new HashSet<>();
        for (Object item : encoded) {
            Group group = item instanceof String text ? decode(text) : null;
            if (group == null || !ids.add(group.id())) return false;
            for (String pkg : group.apps()) if (!apps.add(pkg)) return false;
        }
        return true;
    }

    static boolean validSkips(Set<?> encoded) {
        if (encoded == null || encoded.size() > MAX_GROUPS * MAX_APPS) return false;
        for (Object item : encoded) {
            if (!(item instanceof String text)) return false;
            String[] parts = text.split(F, -1);
            if (parts.length != 2 || !Ai3dRules.packageName(parts[0]) || !FIELDS.contains(parts[1])) return false;
        }
        return true;
    }

    // ---- Storage ----

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences(STORE, Context.MODE_PRIVATE);
    }

    /** The saved groups, in id order, each with its close actions (empty when the stored value is malformed). */
    static List<Group> load(Context context) {
        Set<String> stored;
        try {
            stored = preferences(context).getStringSet(GROUPS, Collections.emptySet());
        } catch (RuntimeException unavailable) {
            return new ArrayList<>();
        }
        if (!valid(stored)) return new ArrayList<>();
        Map<String, AppCloseAutomations.Closes> closes = closes(context);
        List<Group> groups = new ArrayList<>();
        for (String entry : stored) {
            Group group = decode(entry);
            AppCloseAutomations.Closes own = closes.get(group.id());
            groups.add(own == null ? group : group.withRule(group.rule().withCloses(own)));
        }
        groups.sort((a, b) -> Integer.compare(number(a.id()), number(b.id())));
        return groups;
    }

    // ---- Close actions ----

    static String closeKey(String id) { return CLOSE_KEY_PREFIX + id; }

    /** The group id of a close owner or results key, or null. */
    static String closeId(String key) {
        if (key == null || !key.startsWith(CLOSE_KEY_PREFIX)) return null;
        String id = key.substring(CLOSE_KEY_PREFIX.length());
        return validId(id) ? id : null;
    }

    /** Characters the saved close rows may take (the helper's own limit is larger). */
    static final int CLOSE_CHARS = 256_000;

    /** Stored close rows: the helper's format, every owner a group's {@link #closeKey}, within the limits. */
    static boolean validCloses(Set<?> rows) {
        try {
            if (rows == null || rows.size() > 2 * MAX_GROUPS) return false;
            List<String> list = new ArrayList<>();
            int chars = 0;
            for (Object row : rows) {
                if (!(row instanceof String text) || (chars += text.length()) > CLOSE_CHARS) return false;
                list.add(text);
            }
            // As the helper takes them: every owner a group's key, and no companion apps (groups open none).
            AppCloseAutomations.fromGroupRows(list.toArray(new String[0]));
            return true;
        } catch (IllegalArgumentException | ClassCastException invalid) {
            return false;
        }
    }

    /** Stored group close rows set a Silent or Off fan mode (false when malformed). */
    static boolean closesReduceFan(Set<?> rows) {
        if (!validCloses(rows)) return false;
        List<String> list = new ArrayList<>();
        for (Object row : rows) list.add((String) row);
        for (AppCloseAutomations.Closes closes : AppCloseAutomations.fromGroupRows(list.toArray(new String[0])).values())
            if (closes.rule(PerAppAutomationSettings.MULTI).fan() > 0) return true;
        return false;
    }

    /** Stored groups whose own actions (while their apps show) set a Silent or Off fan mode. */
    static boolean opensReduceFan(Set<?> rows) {
        for (Object row : rows) {
            try {
                Group group = row instanceof String value ? decode(value) : null;
                if (group != null && group.rule().fan() > 0) return true;
            } catch (RuntimeException malformed) {
                // A malformed row is refused by the restore's own checks
            }
        }
        return false;
    }

    /** Each group's saved close actions by group id; a malformed group's rows are left out (the others stay). */
    static Map<String, AppCloseAutomations.Closes> closes(Context context) {
        Set<String> stored;
        try {
            stored = preferences(context).getStringSet(CLOSES, Collections.emptySet());
        } catch (RuntimeException unavailable) {
            return new HashMap<>();
        }
        Map<String, List<String>> byOwner = new HashMap<>();
        if (stored == null || stored.size() > 2 * MAX_GROUPS) return new HashMap<>();
        for (String row : stored) {
            int end = row == null ? -1 : row.indexOf(F);
            if (end > 0) byOwner.computeIfAbsent(row.substring(0, end), key -> new ArrayList<>()).add(row);
        }
        Map<String, AppCloseAutomations.Closes> out = new HashMap<>();
        byOwner.forEach((owner, rows) -> {
            String id = closeId(owner);
            if (id == null) return;
            try {
                AppCloseAutomations.Closes closes = AppCloseAutomations.fromHelperRows(rows.toArray(new String[0])).get(owner);
                if (closes != null) out.put(id, closes);
            } catch (IllegalArgumentException malformed) {
                // Left out.
            }
        });
        return out;
    }

    /** {@code stored} with group {@code id}'s rows replaced by {@code closes}' (none when nothing is set). */
    private static Set<String> closeRows(Context context, String id, AppCloseAutomations.Closes closes) {
        Map<String, AppCloseAutomations.Closes> all = new HashMap<>();
        closes(context).forEach((other, value) -> all.put(closeKey(other), value));
        all.remove(closeKey(id));
        if (closes != null && closes.set()) all.put(closeKey(id), closes.withoutUnusedWaits());
        return new LinkedHashSet<>(java.util.Arrays.asList(AppCloseAutomations.helperRows(all)));
    }

    /** A group's close actions as saved: groups open no companion apps, so they have none to close. */
    static AppCloseAutomations.Closes cleanCloses(AppCloseAutomations.Closes closes) {
        return closes == null ? AppCloseAutomations.Closes.NONE : closes.withCompanions(false).withoutUnusedWaits();
    }

    private static int number(String id) { return Integer.parseInt(id.substring(1)); }

    static Group find(List<Group> groups, String id) {
        for (Group group : groups) if (group.id().equals(id)) return group;
        return null;
    }

    /** A new group's id: one more than the highest. */
    static String newId(List<Group> groups) {
        int highest = 0;
        for (Group group : groups) highest = Math.max(highest, number(group.id()));
        return "g" + (highest + 1);
    }

    /** "Group 1", "Group 2"... the first unused one. */
    static String nextName(List<Group> groups) {
        Set<String> used = new HashSet<>();
        for (Group group : groups) used.add(group.name());
        for (int i = 1; ; i++) if (!used.contains("Group " + i)) return "Group " + i;
    }

    /**
     * Saves an editor's {@code group} with its "If it starts again" and "When you leave the app" choices. Nothing is
     * written unless the group and those choices are as the editor found them ({@code original}; null for a new group,
     * whose id must still be free), apart from the group's on/off, which stays as it is now. A failed write puts the
     * choices back.
     */
    static synchronized boolean saveEdited(Context context, Group group, Group original, boolean letFinish,
            boolean letFinishBefore, int[] leave, int[] leaveBefore) {
        Group current = find(load(context), group.id());
        if (original == null ? current != null : current == null || !current.withOn(original.on()).equals(original))
            return false;
        boolean finishNow = letFinishGroups(context).contains(group.id());
        int[] leaveNow = GestureLeave.get(context, group.id());
        // A new group's id may still hold a removed group's choices (from a restore, say): they're replaced.
        if (original != null && (finishNow != letFinishBefore || leaveNow[0] != leaveBefore[0]
                || leaveNow[1] != leaveBefore[1])) return false;
        Set<String> groupsBefore, closesBefore, finishBefore;
        try {
            groupsBefore = copy(preferences(context).getStringSet(GROUPS, null));
            closesBefore = copy(preferences(context).getStringSet(CLOSES, null));
            finishBefore = copy(preferences(context).getStringSet(LET_FINISH, null));
        } catch (RuntimeException unavailable) {
            return false;
        }
        // "When you leave the app" is kept in the automations store, so it goes first; the group, its close actions and
        // its "If it starts again" choice then go in one write.
        boolean ok = GestureLeave.set(context, group.id(), leave[0], leave[1])
                && save(context, current == null ? group : group.withOn(current.on()), letFinish);
        if (!ok) {
            // A failed commit can leave the new values in memory: the group and its choices go back as they were.
            SharedPreferences.Editor undo = preferences(context).edit();
            if (groupsBefore == null) undo.remove(GROUPS); else undo.putStringSet(GROUPS, groupsBefore);
            if (closesBefore == null) undo.remove(CLOSES); else undo.putStringSet(CLOSES, closesBefore);
            if (finishBefore == null) undo.remove(LET_FINISH); else undo.putStringSet(LET_FINISH, finishBefore);
            boolean undone = undo.commit();
            undone &= GestureLeave.set(context, group.id(), leaveNow[0], leaveNow[1]);
            // The helper wasn't told of the failed save; after a failed undo it hears what is held now.
            if (!undone) ControlOverlayService.pushWindowLayoutPolicy(context);
        }
        return ok;
    }

    private static Set<String> copy(Set<String> values) {
        return values == null ? null : new HashSet<>(values);
    }

    /**
     * Saves {@code group} (adding or replacing it by id). Its apps leave any other group: an app is in one group.
     * Then the helper gets the merged rules.
     */
    static synchronized boolean save(Context context, Group group) {
        return save(context, group, null);
    }

    /** As above; with {@code letFinish}, the group's "If it starts again" choice goes in the same write. */
    private static synchronized boolean save(Context context, Group group, Boolean letFinish) {
        List<Group> groups = load(context);
        boolean replacing = find(groups, group.id()) != null;
        if (!replacing && groups.size() >= MAX_GROUPS) return false;
        List<Group> next = new ArrayList<>();
        Set<String> moved = new HashSet<>(group.apps());
        for (Group other : groups) {
            if (other.id().equals(group.id())) continue;
            List<String> kept = new ArrayList<>(other.apps());
            kept.removeAll(moved);
            next.add(kept.size() == other.apps().size() ? other : other.withApps(kept));
        }
        next.add(group);
        Set<String> closeRows;
        try {
            closeRows = closeRows(context, group.id(), cleanCloses(group.rule().closes()));
        } catch (IllegalArgumentException tooMuch) {
            return false;
        }
        Set<String> finishing = null;
        if (letFinish != null) {
            finishing = letFinishGroups(context);
            if (letFinish) finishing.add(group.id()); else finishing.remove(group.id());
        }
        if (!validCloses(closeRows) || !write(context, next, closeRows, finishing)) return false;
        // A gesture mode the group no longer sets leaves no "When you leave the app" choice behind.
        int[] leave = GestureLeave.get(context, group.id());
        int[] leaveKept = GestureLeave.effective(group.rule(), leave);
        if (leaveKept[0] != leave[0] || leaveKept[1] != leave[1])
            GestureLeave.set(context, group.id(), leaveKept[0], leaveKept[1]);
        ControlOverlayService.pushWindowLayoutPolicy(context);
        return true;
    }

    static synchronized boolean remove(Context context, String id) {
        List<Group> groups = load(context);
        Group gone = find(groups, id);
        if (gone == null) return true;
        groups.remove(gone);
        if (!write(context, groups, closeRows(context, id, null), null)) return false;  // Its close actions go with it
        setLetFinish(context, id, false);  // Its choice goes with it
        GestureLeave.remove(context, id);  // And its "When you leave the app" choice
        ControlOverlayService.pushWindowLayoutPolicy(context);
        return true;
    }

    static synchronized boolean setOn(Context context, String id, boolean on) {
        List<Group> groups = load(context);
        Group group = find(groups, id);
        if (group == null) return false;
        return save(context, group.withOn(on));
    }

    /** Reset: every group and skip goes. */
    static synchronized boolean removeAll(Context context) {
        boolean ok = preferences(context).edit().remove(GROUPS).remove(SKIPS).remove(LET_FINISH).remove(CLOSES).commit();
        ok &= GestureLeave.clearGroups(context);
        if (ok) ControlOverlayService.pushWindowLayoutPolicy(context);
        return ok;
    }

    // ---- "If it starts again before it's done" ----

    /** The groups set to Let it finish (the others start over, the default). */
    static final String LET_FINISH = "group_let_finish";

    static Set<String> letFinishGroups(Context context) {
        try {
            Set<String> stored = preferences(context).getStringSet(LET_FINISH, Collections.emptySet());
            return validLetFinish(stored) ? new HashSet<>(stored) : new HashSet<>();
        } catch (RuntimeException unavailable) {
            return new HashSet<>();
        }
    }

    static boolean validLetFinish(Set<?> values) {
        if (values == null || values.size() > MAX_GROUPS) return false;
        for (Object value : values) if (!(value instanceof String id) || !validId(id)) return false;
        return true;
    }

    /** Saved with the group's Save (which then tells the helper). */
    static synchronized boolean setLetFinish(Context context, String id, boolean letFinish) {
        if (!validId(id)) return false;
        Set<String> values = letFinishGroups(context);
        if (!(letFinish ? values.add(id) : values.remove(id))) return true;
        return preferences(context).edit().putStringSet(LET_FINISH, values).commit();
    }

    /** The group's choice for one app: Let it finish when its group is set so (false without a group). */
    static boolean groupLetFinish(Context context, String pkg) {
        Set<String> finishing = letFinishGroups(context);
        if (finishing.isEmpty()) return false;
        Group group = groupOf(context, pkg, load(context));
        return group != null && finishing.contains(group.id());
    }

    /** One app's choice: its own, else its group's, else Start over. */
    static boolean letFinish(Context context, String pkg) {
        Boolean own = PerAppAutomationSettings.runChoices(context).get(pkg);
        return own != null ? own : groupLetFinish(context, pkg);
    }

    /** The apps with automations whose runs let the earlier run finish, for the helper. */
    static Set<String> letFinishApps(Context context) {
        Map<String, Boolean> own = PerAppAutomationSettings.runChoices(context);
        Set<String> finishing = letFinishGroups(context);
        Set<String> out = new HashSet<>();
        Map<String, PerAppAutomationSettings.Rule> rules = effective(context);
        Map<String, String> members = finishing.isEmpty() ? Map.of() : members(context, load(context));
        for (String pkg : rules.keySet()) {
            Boolean choice = own.get(pkg);
            boolean finish = choice != null ? choice : finishing.contains(members.get(pkg));
            if (finish) out.add(pkg);
        }
        return out;
    }

    /** The groups, every group's close rows and (when given) the groups set to Let it finish, in one write. */
    private static boolean write(Context context, List<Group> groups, Set<String> closeRows, Set<String> finishing) {
        Set<String> encoded = new LinkedHashSet<>();
        for (Group group : groups) encoded.add(encode(group));
        if (!valid(encoded) || finishing != null && !validLetFinish(finishing)) return false;
        SharedPreferences.Editor edit = preferences(context).edit().putStringSet(GROUPS, encoded);
        if (closeRows.isEmpty()) edit.remove(CLOSES); else edit.putStringSet(CLOSES, closeRows);
        if (finishing != null) edit.putStringSet(LET_FINISH, finishing);
        return edit.commit();
    }

    // ---- Skips ----

    /** The group actions each app skips: package to fields. */
    static Map<String, Set<String>> skips(Context context) {
        Set<String> stored;
        try {
            stored = preferences(context).getStringSet(SKIPS, Collections.emptySet());
        } catch (RuntimeException unavailable) {
            return new HashMap<>();
        }
        Map<String, Set<String>> out = new HashMap<>();
        if (!validSkips(stored)) return out;
        for (String entry : stored) {
            String[] parts = entry.split(F, -1);
            out.computeIfAbsent(parts[0], key -> new HashSet<>()).add(parts[1]);
        }
        return out;
    }

    static Set<String> skips(Context context, String pkg) {
        return new HashSet<>(skips(context).getOrDefault(pkg, Collections.emptySet()));
    }

    /**
     * Applies only what an editor switched (from {@code before} to {@code after}) to what is stored now, in one locked
     * step, so a choice made elsewhere since the editor opened stays.
     */
    static synchronized boolean switchSkips(Context context, String pkg, Set<String> before, Set<String> after) {
        Set<String> merged = new HashSet<>(skips(context, pkg));
        for (String field : before) if (!after.contains(field)) merged.remove(field);
        for (String field : after) if (!before.contains(field)) merged.add(field);
        return saveSkips(context, pkg, merged);
    }

    /** Replaces {@code pkg}'s skips (an app's editor saves them with its rule). */
    static synchronized boolean saveSkips(Context context, String pkg, Set<String> fields) {
        Map<String, Set<String>> all = skips(context);
        if (fields.isEmpty()) all.remove(pkg); else all.put(pkg, new HashSet<>(fields));
        Set<String> encoded = new LinkedHashSet<>();
        for (Map.Entry<String, Set<String>> entry : all.entrySet())
            for (String field : entry.getValue()) encoded.add(entry.getKey() + F + field);
        if (!validSkips(encoded)) return false;
        return preferences(context).edit().putStringSet(SKIPS, encoded).commit();
    }

    // ---- Membership ----

    /** The app's group (hand-picked first, then the first group whose Smart folder holds it), or null. */
    static Group groupOf(Context context, String pkg, List<Group> groups) {
        for (Group group : groups) if (group.apps().contains(pkg)) return group;
        for (Group group : groups) {
            DrawerSmartFolders.Kind kind = group.smartKind();
            if (kind != null && kind == smartKind(context, pkg)) return group;
        }
        return null;
    }

    /** The Smart folder an installed app is in (the App Drawer's choice, with its overrides), or null. */
    static DrawerSmartFolders.Kind smartKind(Context context, String pkg) {
        try {
            ApplicationInfo info = context.getPackageManager().getApplicationInfo(pkg, 0);
            return DrawerSmartFolders.kindOf(pkg, info.category, (info.flags & ApplicationInfo.FLAG_IS_GAME) != 0,
                    DrawerPrefs.smartOverrides(context));
        } catch (PackageManager.NameNotFoundException | RuntimeException unknown) {
            return null;
        }
    }

    private static Map<String, String> cachedMembers;
    private static String cachedFor;
    private static long cachedAt;

    /** Every member app and its group id (Smart folder members from the launchable apps). Cached for 2 s. */
    static synchronized Map<String, String> members(Context context, List<Group> groups) {
        boolean smart = false;
        StringBuilder signature = new StringBuilder();
        for (Group group : groups) {
            smart |= group.smartKind() != null;
            signature.append(encode(group)).append('\n');
        }
        Map<String, String> out = new LinkedHashMap<>();
        for (Group group : groups) for (String pkg : group.apps()) out.putIfAbsent(pkg, group.id());
        if (!smart) return out;
        long now = android.os.SystemClock.uptimeMillis();
        String key = signature.toString();
        if (key.equals(cachedFor) && now - cachedAt < 2000L) return new LinkedHashMap<>(cachedMembers);
        Map<String, String> overrides = DrawerPrefs.smartOverrides(context);
        PackageManager manager = context.getPackageManager();
        Set<String> launchable = new LinkedHashSet<>();
        try {
            for (ResolveInfo info : manager.queryIntentActivities(
                    new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0))
                launchable.add(info.activityInfo.packageName);
        } catch (RuntimeException unavailable) {
            return out;
        }
        for (String pkg : launchable) {
            if (out.containsKey(pkg)) continue;
            DrawerSmartFolders.Kind kind;
            try {
                ApplicationInfo info = manager.getApplicationInfo(pkg, 0);
                kind = DrawerSmartFolders.kindOf(pkg, info.category,
                        (info.flags & ApplicationInfo.FLAG_IS_GAME) != 0, overrides);
            } catch (PackageManager.NameNotFoundException | RuntimeException unknown) {
                continue;
            }
            if (kind == null) continue;
            for (Group group : groups) if (group.smartKind() == kind) { out.put(pkg, group.id()); break; }
        }
        cachedFor = key;
        cachedAt = now;
        cachedMembers = new LinkedHashMap<>(out);
        return out;
    }

    // ---- Merging ----

    /** Where one action of an app's merged rule comes from. */
    enum Source { NONE, OWN, GROUP }

    /**
     * The app's rule with its group's: per action the app's own choice if set, else the group's unless skipped. Waits
     * follow their action. The group's rule is first fitted to the app (PerAppAutomationSettings.adaptForApp).
     */
    static PerAppAutomationSettings.Rule merge(PerAppAutomationSettings.Rule own, PerAppAutomationSettings.Rule group,
            Set<String> skip, String pkg, String toolkit) {
        PerAppAutomationSettings.Rule g = PerAppAutomationSettings.adaptForApp(group, pkg, toolkit);
        AppPreferences.WindowLayout none = AppPreferences.WindowLayout.DEFAULT;
        int unchanged = PerAppAutomationSettings.UNCHANGED;
        AppPreferences.WindowLayout layout = own.layout() != none || skip.contains(LAYOUT) ? own.layout() : g.layout();
        AppPreferences.WindowLayout layoutMulti = own.layoutMulti() != none || skip.contains(LAYOUT_MULTI)
                ? own.layoutMulti() : g.layoutMulti();
        int position = own.position() != WindowPositionRules.DEFAULT || skip.contains(POSITION)
                ? own.position() : g.position();
        int ai3d = own.ai3d() != Ai3dRules.UNCHANGED || skip.contains(AI3D) ? own.ai3d() : g.ai3d();
        int ai3dMulti = own.ai3dMulti() != Ai3dRules.UNCHANGED || skip.contains(AI3D_MULTI)
                ? own.ai3dMulti() : g.ai3dMulti();
        int fan = own.fan() != unchanged || skip.contains(FAN) ? own.fan() : g.fan();
        boolean ownGesture = own.gesture() != unchanged || skip.contains(GESTURE);
        boolean ownGestureMulti = own.gestureMulti() != unchanged || skip.contains(GESTURE_MULTI);
        boolean ownOpen = own.open() != 0 || skip.contains(OPEN);
        // The window position and AI 3D waits come from whoever sets that action.
        boolean ownPosition = own.position() != WindowPositionRules.DEFAULT || skip.contains(POSITION);
        boolean ownAi3d = own.ai3d() != Ai3dRules.UNCHANGED || skip.contains(AI3D);
        boolean ownAi3dMulti = own.ai3dMulti() != Ai3dRules.UNCHANGED || skip.contains(AI3D_MULTI);
        return new PerAppAutomationSettings.Rule(layout, layoutMulti, position, ai3d, ai3dMulti, fan,
                ownGesture ? own.gesture() : g.gesture(), ownGestureMulti ? own.gestureMulti() : g.gestureMulti(),
                ownOpen ? own.open() : g.open(),
                ownGesture ? own.waitGesture() : g.waitGesture(),
                ownGestureMulti ? own.waitGestureMulti() : g.waitGestureMulti(),
                ownOpen ? own.waitOpen() : g.waitOpen(), AutomationWait.NONE,
                ownPosition ? own.waitPosition() : g.waitPosition(),
                ownAi3d ? own.waitAi3d() : g.waitAi3d(),
                ownAi3dMulti ? own.waitAi3dMulti() : g.waitAi3dMulti(), own.companions(),
                own.closes()).withoutUnusedWaits();  // The app's own close actions (a group's run on its own)
    }

    /** Where {@code field} of the merged rule comes from. */
    static Source source(PerAppAutomationSettings.Rule own, PerAppAutomationSettings.Rule group, Set<String> skip,
            String field) {
        if (set(own, field)) return Source.OWN;
        if (group != null && !skip.contains(field) && set(group, field)) return Source.GROUP;
        return Source.NONE;
    }

    /** Whether {@code rule} sets {@code field}. */
    static boolean set(PerAppAutomationSettings.Rule rule, String field) {
        int unchanged = PerAppAutomationSettings.UNCHANGED;
        return switch (field) {
            case LAYOUT -> rule.layout() != AppPreferences.WindowLayout.DEFAULT;
            case LAYOUT_MULTI -> rule.layoutMulti() != AppPreferences.WindowLayout.DEFAULT;
            case POSITION -> rule.position() != WindowPositionRules.DEFAULT;
            case AI3D -> rule.ai3d() != Ai3dRules.UNCHANGED;
            case AI3D_MULTI -> rule.ai3dMulti() != Ai3dRules.UNCHANGED;
            case FAN -> rule.fan() != unchanged;
            case GESTURE -> rule.gesture() != unchanged;
            case GESTURE_MULTI -> rule.gestureMulti() != unchanged;
            case OPEN -> rule.open() != 0;
            default -> false;
        };
    }

    /**
     * The rules the helper gets: each app's own (turned-off ones left out) merged with its group's (turned-off groups
     * left out). An app whose own rule is turned off still follows its group.
     */
    static Map<String, PerAppAutomationSettings.Rule> effective(Context context) {
        Map<String, PerAppAutomationSettings.Rule> own =
                PerAppAutomationSettings.withoutTurnedOff(context, PerAppAutomationSettings.load(context));
        List<Group> groups = new ArrayList<>();
        for (Group group : load(context)) if (group.on() && group.rule().configured()) groups.add(group);
        if (groups.isEmpty()) return own;
        Map<String, String> members = members(context, groups);
        Map<String, Set<String>> skips = skips(context);
        Map<String, PerAppAutomationSettings.Rule> out = new LinkedHashMap<>(own);
        String toolkit = context.getPackageName();
        for (Map.Entry<String, String> member : members.entrySet()) {
            String pkg = member.getKey();
            Group group = find(groups, member.getValue());
            if (group == null) continue;
            PerAppAutomationSettings.Rule merged = merge(own.getOrDefault(pkg, PerAppAutomationSettings.DEFAULT),
                    group.rule(), skips.getOrDefault(pkg, Collections.emptySet()), pkg, toolkit);
            if (merged.configured()) out.put(pkg, merged); else out.remove(pkg);
        }
        return out;
    }

    /** One value per app from the merged rules (positions, "when it opens" actions, fan modes), unset ones left out. */
    static Map<String, Integer> effectiveValues(Map<String, PerAppAutomationSettings.Rule> rules, String field) {
        Map<String, Integer> out = new LinkedHashMap<>();
        for (Map.Entry<String, PerAppAutomationSettings.Rule> entry : rules.entrySet()) {
            PerAppAutomationSettings.Rule rule = entry.getValue();
            if (!set(rule, field)) continue;
            out.put(entry.getKey(), switch (field) {
                case POSITION -> rule.position();
                case OPEN -> rule.open();
                case FAN -> rule.fan();
                default -> throw new IllegalArgumentException(field);
            });
        }
        return out;
    }

    /** A group's actions in short ("Landscape, Media gestures"), for its card and its apps' cards. */
    static String shortActions(Group group) {
        PerAppAutomationSettings.Rule r = group.rule();
        List<String> parts = new ArrayList<>();
        AppPreferences.WindowLayout layout = r.layout() != AppPreferences.WindowLayout.DEFAULT ? r.layout() : r.layoutMulti();
        if (layout != AppPreferences.WindowLayout.DEFAULT) parts.add(layout.label);
        if (r.position() != WindowPositionRules.DEFAULT) parts.add(WindowPositionRules.label(r.position()));
        int ai = r.ai3d() != Ai3dRules.UNCHANGED ? r.ai3d() : r.ai3dMulti();
        if (ai != Ai3dRules.UNCHANGED) parts.add(ai == Ai3dRules.ENABLE ? "AI 3D on" : "AI 3D off");
        int gesture = r.gesture() != PerAppAutomationSettings.UNCHANGED ? r.gesture() : r.gestureMulti();
        if (gesture != PerAppAutomationSettings.UNCHANGED)
            parts.add(gesture == 0 ? "Native Air Mouse" : PerAppAutomationsActivity.gestureLabel(gesture) + " gestures");
        if ((r.open() & PerAppAutomationSettings.OPEN_FULLSCREEN) != 0) parts.add("fullscreen");
        else if ((r.open() & PerAppAutomationSettings.OPEN_RECENTER) != 0) parts.add("recenter");
        if (r.fan() != PerAppAutomationSettings.UNCHANGED) parts.add("fan " + InairSettings.FAN_LABELS.get(r.fan()));
        if (r.closes().set()) parts.add("actions when its last app closes");
        return String.join(", ", parts);
    }
}
