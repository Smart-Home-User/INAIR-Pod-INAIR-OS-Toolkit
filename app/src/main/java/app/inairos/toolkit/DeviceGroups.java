package app.inairos.toolkit;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Named groups of devices, like Living Room or Phones, shared by Remotes (TVs, streaming devices, IR remotes) and
 * Bluetooth Input. A device is in one group or none. Groups and members are portable (backed up); which group each page
 * shows is device-only.
 */
final class DeviceGroups {
    static final String STORE = "toolkit_device_groups", GROUPS = "groups", MEMBERS = "members";
    static final String VIEW_STORE = "toolkit_device_group_view";
    static final int MAX_GROUPS = 20, MAX_NAME = 32, MAX_MEMBERS = 500;
    /** What a page shows: every group (sorted under group headings), or the devices in no group. */
    static final String ALL = "", NONE = "-";
    static final String REMOTES = "remotes", BLUETOOTH = "bluetooth";
    static final String ALL_NAME = "All groups", NONE_NAME = "No group";

    record Group(String id, String name) {}

    private DeviceGroups() {}

    /** A Bluetooth Input device's ID here. */
    static String bt(String address) { return "bt:" + address; }

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(STORE, Context.MODE_PRIVATE);
    }

    static synchronized List<Group> all(Context c) {
        return parseGroups(prefs(c).getString(GROUPS, "[]"));
    }

    static Group find(Context c, String id) {
        for (Group g : all(c)) if (g.id.equals(id)) return g;
        return null;
    }

    static String name(Context c, String id) {
        if (ALL.equals(id)) return ALL_NAME;
        if (NONE.equals(id)) return NONE_NAME;
        Group g = find(c, id);
        return g == null ? ALL_NAME : g.name;
    }

    /** A cleaned name: trimmed, single spaces, at most MAX_NAME characters; "" when blank. */
    static String clean(String name) {
        if (name == null) return "";
        String s = name.replaceAll("[\\p{Cntrl}]", " ").trim().replaceAll("\\s+", " ");
        return s.length() > MAX_NAME ? s.substring(0, MAX_NAME).trim() : s;
    }

    /** Why a name can't be used ("" when it can). */
    static String problem(Context c, String name, String exceptId) {
        String s = clean(name);
        if (s.isEmpty()) return "Type a name";
        if (s.equalsIgnoreCase(ALL_NAME) || s.equalsIgnoreCase(NONE_NAME)) return "That name is taken";
        for (Group g : all(c)) if (!g.id.equals(exceptId) && g.name.equalsIgnoreCase(s)) return "There's a group with that name";
        return "";
    }

    /** A new group, or null when the name can't be used or there are MAX_GROUPS already. */
    static synchronized Group add(Context c, String name) {
        List<Group> list = all(c);
        if (list.size() >= MAX_GROUPS || !problem(c, name, "").isEmpty()) return null;
        int n = 1;
        for (Group g : list) {
            try { n = Math.max(n, Integer.parseInt(g.id.substring(1)) + 1); } catch (RuntimeException ignored) {}
        }
        Group g = new Group("g" + n, clean(name));
        list.add(g);
        prefs(c).edit().putString(GROUPS, groupsJson(list)).apply();
        return g;
    }

    static synchronized boolean rename(Context c, String id, String name) {
        if (!problem(c, name, id).isEmpty()) return false;
        List<Group> list = all(c);
        for (int i = 0; i < list.size(); i++) {
            if (!list.get(i).id.equals(id)) continue;
            list.set(i, new Group(id, clean(name)));
            prefs(c).edit().putString(GROUPS, groupsJson(list)).apply();
            return true;
        }
        return false;
    }

    /** Deletes a group; its devices stay, in no group. */
    static synchronized void delete(Context c, String id) {
        List<Group> list = all(c);
        if (!list.removeIf(g -> g.id.equals(id))) return;
        Map<String, String> members = members(c);
        members.values().removeIf(id::equals);
        prefs(c).edit().putString(GROUPS, groupsJson(list)).putString(MEMBERS, membersJson(members)).apply();
        SharedPreferences view = c.getApplicationContext().getSharedPreferences(VIEW_STORE, Context.MODE_PRIVATE);
        SharedPreferences.Editor e = view.edit();
        for (Map.Entry<String, ?> v : view.getAll().entrySet()) if (id.equals(v.getValue())) e.remove(v.getKey());
        e.apply();
    }

    static synchronized Map<String, String> members(Context c) {
        return parseMembers(prefs(c).getString(MEMBERS, "{}"));
    }

    /** The group a device is in, or "" for none (also when its group was deleted). */
    static String groupOf(Context c, String deviceId) {
        String g = members(c).get(deviceId);
        return g == null || find(c, g) == null ? "" : g;
    }

    /** Puts a device in a group ("" for none). */
    static synchronized void setGroup(Context c, String deviceId, String groupId) {
        if (deviceId == null || deviceId.isEmpty()) return;
        Map<String, String> members = members(c);
        if (groupId == null || groupId.isEmpty() || find(c, groupId) == null) members.remove(deviceId);
        else if (members.size() < MAX_MEMBERS || members.containsKey(deviceId)) members.put(deviceId, groupId);
        prefs(c).edit().putString(MEMBERS, membersJson(members)).apply();
    }

    /** A forgotten device leaves its group. */
    static void forget(Context c, String deviceId) { setGroup(c, deviceId, ""); }

    /** Which group a page shows: ALL, NONE or a group's ID (ALL when that group is gone). */
    static String view(Context c, String page) {
        String v = c.getApplicationContext().getSharedPreferences(VIEW_STORE, Context.MODE_PRIVATE).getString(page, ALL);
        if (ALL.equals(v) || NONE.equals(v)) return v;
        return find(c, v) == null ? ALL : v;
    }

    static void setView(Context c, String page, String value) {
        c.getApplicationContext().getSharedPreferences(VIEW_STORE, Context.MODE_PRIVATE).edit()
                .putString(page, value == null ? ALL : value).apply();
    }

    /** Whether a device shows under a view. */
    static boolean shows(Context c, String view, String deviceId) {
        if (ALL.equals(view)) return true;
        String g = groupOf(c, deviceId);
        return NONE.equals(view) ? g.isEmpty() : view.equals(g);
    }

    /** How many of {@code ids} a view shows. */
    static int count(Context c, String view, Collection<String> ids) {
        int n = 0;
        for (String id : ids) if (shows(c, view, id)) n++;
        return n;
    }

    // ----- Storage and backup -----

    static List<Group> parseGroups(String json) {
        List<Group> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(json);
            for (int i = 0; i < a.length() && out.size() < MAX_GROUPS; i++) {
                JSONObject o = a.optJSONObject(i);
                if (o == null) continue;
                String id = o.optString("id", ""), name = clean(o.optString("name", ""));
                if (!id.matches("g[0-9]{1,6}") || name.isEmpty()) continue;
                boolean dup = false;
                for (Group g : out) dup |= g.id.equals(id) || g.name.equalsIgnoreCase(name);
                if (!dup) out.add(new Group(id, name));
            }
        } catch (JSONException ignored) {
        }
        return out;
    }

    static Map<String, String> parseMembers(String json) {
        Map<String, String> out = new LinkedHashMap<>();
        try {
            JSONObject o = new JSONObject(json);
            JSONArray names = o.names();
            for (int i = 0; names != null && i < names.length() && out.size() < MAX_MEMBERS; i++) {
                String k = names.getString(i), v = o.optString(k, "");
                if (!k.isEmpty() && k.length() <= 200 && v.matches("g[0-9]{1,6}")) out.put(k, v);
            }
        } catch (JSONException ignored) {
        }
        return out;
    }

    static String groupsJson(List<Group> list) {
        JSONArray a = new JSONArray();
        for (Group g : list) {
            try { a.put(new JSONObject().put("id", g.id).put("name", g.name)); } catch (JSONException ignored) {}
        }
        return a.toString();
    }

    static String membersJson(Map<String, String> members) {
        JSONObject o = new JSONObject();
        for (Map.Entry<String, String> e : members.entrySet()) {
            try { o.put(e.getKey(), e.getValue()); } catch (JSONException ignored) {}
        }
        return o.toString();
    }

    /** A backed-up group list: JSON as written here, no more than MAX_GROUPS, every entry usable. */
    static boolean validGroups(String json) {
        if (json == null || json.length() > 8_000) return false;
        try {
            return new JSONArray(json).length() == parseGroups(json).size();
        } catch (JSONException invalid) {
            return false;
        }
    }

    /** Backed-up members: a JSON object of device ID → group ID, no more than MAX_MEMBERS. */
    static boolean validMembers(String json) {
        if (json == null || json.length() > 120_000) return false;
        try {
            return new JSONObject(json).length() == parseMembers(json).size();
        } catch (JSONException invalid) {
            return false;
        }
    }

    /** Sorts names for display: case-insensitive. */
    static String sortKey(String s) { return s == null ? "" : s.toLowerCase(Locale.ROOT); }
}
