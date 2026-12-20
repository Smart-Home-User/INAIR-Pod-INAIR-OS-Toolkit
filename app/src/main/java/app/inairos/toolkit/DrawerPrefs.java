package app.inairos.toolkit;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * App drawer choices beside {@link DrawerFolders}, in the same store: favorites (in the order
 * they were added), hidden apps, drawer-only app names, how the grid looks (sort, icon size,
 * names, grid or list), smart folders ({@link DrawerSmartFolders}: on or off, which ones are
 * hidden, apps placed by hand) and the apps recently opened from the drawer. Everything but
 * the recent list is included in settings backup; the recent list is usage history and stays
 * on this Pod.
 */
final class DrawerPrefs {
    static final String STORE = DrawerFolders.STORE;
    static final String FAVORITES = "favorites", HIDDEN = "hidden_apps", NAMES = "app_names",
            SORT = "sort", ICON_SIZE = "icon_size", LABELS = "labels",
            SHOW_RECENT = "show_recent", RECENT = "recent", SEARCH_KEYBOARD = "search_keyboard",
            LAYOUT = "layout", SMART_ON = "smart_folders", SMART_HIDDEN = "smart_hidden",
            SMART_OVERRIDES = "smart_overrides", CONTENT = "content", SHOW_SIZE = "show_size",
            WINDOW = "window", CLOSE_AFTER_OPEN = "close_after_open";
    static final int CLOSE_BOTH = 0, CLOSE_SINGLE = 1, CLOSE_MULTI = 2, CLOSE_NEVER = 3;
    static final String[] CLOSE_LABELS = {"Both modes", "Single-window only", "Multi-window only", "Never"};
    /** What the drawer lists: everything (sections, folders, then apps), apps only (every app,
     *  folder apps included) or folders only. */
    static final int CONTENT_ALL = 0, CONTENT_APPS = 1, CONTENT_FOLDERS = 2;
    /** The Favorites tab: shown while there are favorites; saved like All / Apps / Folders. */
    static final int CONTENT_FAVORITES = 3;
    /** The Hidden tab: shown only while apps are hidden, and never saved as the tab the
     *  drawer opens on (outside the saved and backed-up 0..3 range). */
    static final int CONTENT_HIDDEN = 4;
    static final String[] CONTENT_LABELS = {"All", "Apps", "Folders"};
    /** Apps as a grid of icons with names under them, or as a list of rows. */
    static final int LAYOUT_GRID = 0, LAYOUT_LIST = 1;
    static final String[] LAYOUT_LABELS = {"Grid", "List"};
    /** List icon size for each icon size choice, and the narrowest list column (260 gives
     *  four columns in widescreen, three in landscape, one in portrait, and keeps the
     *  options button near the app). */
    static final int[] LIST_ICON_DP = {32, 40, 48};
    static final int LIST_COLUMN_MIN_DP = 260;

    /** Space above and below the icon inside a list row's tile, so the icon never touches
     *  the tile's edges (the owner found 4 too tight). */
    static final int LIST_ROW_PAD_DP = 8;

    /** A list row's minimum height: the icon plus its space above and below, never below a
     *  48-unit tap target. */
    static int listRowMinDp(int iconDp) {
        return Math.max(48, iconDp + 2 * LIST_ROW_PAD_DP);
    }
    static final int SORT_NAME = 0, SORT_RECENT = 1, SORT_INSTALLED = 2;
    static final int ICON_SMALL = 0, ICON_MEDIUM = 1, ICON_LARGE = 2;
    static final int LABELS_TWO = 0, LABELS_ONE = 1, LABELS_NONE = 2;
    /** Search uses the system (INAIR) keyboard, or the drawer's own keypad. */
    /** Search keyboard: the system keyboard with the side keys (A-Z column, the default), the
     *  built-in keypad, or the system keyboard alone. */
    static final int KEYBOARD_SYSTEM = 0, KEYBOARD_KEYPAD = 1, KEYBOARD_SYSTEM_ONLY = 2;
    /** The compact built-in keypad (three letter rows; KEYBOARD_KEYPAD is the full one). */
    static final int KEYBOARD_COMPACT = 3;
    static final String HIDE_KEYBOARD_OUTSIDE = "hide_keyboard_outside";

    static boolean hideKeyboardOutside(Context context) {
        return prefs(context).getBoolean(HIDE_KEYBOARD_OUTSIDE, true);
    }

    static void setHideKeyboardOutside(Context context, boolean hide) {
        prefs(context).edit().putBoolean(HIDE_KEYBOARD_OUTSIDE, hide).apply();
    }

    /** Either built-in keypad (full or compact): the search never asks for the system keyboard. */
    static boolean isKeypad(int keyboard) { return keyboard == KEYBOARD_KEYPAD || keyboard == KEYBOARD_COMPACT; }

    /** Whether the side keys (the A-Z column) come with this choice. */
    static boolean sideKeys(int keyboard) { return keyboard == KEYBOARD_SYSTEM; }
    static final int MAX_FAVORITES = 48, MAX_HIDDEN = 512, MAX_NAMES = 512, MAX_RECENT = 100;
    private static final String FIELD = "\u001f";

    static final String[] SORT_LABELS = {"Name (A–Z)", "Recently used", "Recently installed"};
    /** The Sort button's short name for each order ("Sort by: A-Z"). */
    static final String[] SORT_SHORT = {"A–Z", "Last used", "Newest"};
    static final String[] ICON_LABELS = {"Small", "Medium", "Large"};
    static final String[] LABEL_LABELS = {"Two lines", "One line", "Hidden"};
    /** Icon size and the narrowest cell for each icon size choice. */
    static final int[] ICON_DP = {44, 56, 72}, CELL_MIN_DP = {88, 104, 124};

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(STORE, Context.MODE_PRIVATE);
    }

    // ---- View choices -------------------------------------------------------------------

    static int sort(Context context) { return choice(context, SORT, SORT_NAME); }
    static int iconSize(Context context) { return choice(context, ICON_SIZE, ICON_MEDIUM); }
    static int labels(Context context) { return choice(context, LABELS, LABELS_TWO); }

    private static int choice(Context context, String key, int fallback) {
        int value = prefs(context).getInt(key, fallback);
        return value >= 0 && value <= 2 ? value : fallback;
    }

    /** The drawer's own window shape: -1 INAIR default (the default), else
     *  DisplayModePanel.LAYOUT_PORTRAIT / LANDSCAPE / WIDE. */
    static final String[] WINDOW_LABELS = {"INAIR default", "Portrait", "Landscape", "Widescreen"};

    static int windowLayout(Context context) {
        int value = prefs(context).getInt(WINDOW, -1);
        return value >= -1 && value <= 2 ? value : -1;
    }

    static boolean setWindowLayout(Context context, int value) {
        if (value < -1 || value > 2) return false;
        return prefs(context).edit().putInt(WINDOW, value).commit();
    }

    static int closeAfterOpen(Context context) {
        int value = prefs(context).getInt(CLOSE_AFTER_OPEN, CLOSE_BOTH);
        return value >= CLOSE_BOTH && value <= CLOSE_NEVER ? value : CLOSE_BOTH;
    }

    static boolean setCloseAfterOpen(Context context, int value) {
        if (value < CLOSE_BOTH || value > CLOSE_NEVER) return false;
        return prefs(context).edit().putInt(CLOSE_AFTER_OPEN, value).commit();
    }

    static boolean shouldCloseAfterOpen(int choice, int mode) {
        return choice == CLOSE_BOTH
                || (choice == CLOSE_SINGLE && mode == ExternalShortcutPolicy.SINGLE)
                || (choice == CLOSE_MULTI && mode == ExternalShortcutPolicy.MULTI);
    }

    static boolean setChoice(Context context, String key, int value) {
        if (value < 0 || value > 2) return false;
        return prefs(context).edit().putInt(key, value).commit();
    }

    static int searchKeyboard(Context context) {
        int value = prefs(context).getInt(SEARCH_KEYBOARD, KEYBOARD_COMPACT);
        return value >= KEYBOARD_SYSTEM && value <= KEYBOARD_COMPACT ? value : KEYBOARD_COMPACT;
    }

    static boolean setSearchKeyboard(Context context, int value) {
        if (value != KEYBOARD_SYSTEM && value != KEYBOARD_KEYPAD && value != KEYBOARD_SYSTEM_ONLY
                && value != KEYBOARD_COMPACT) return false;  // + compact
        return prefs(context).edit().putInt(SEARCH_KEYBOARD, value).commit();
    }

    static int content(Context context) {
        int value = prefs(context).getInt(CONTENT, CONTENT_ALL);
        return value >= CONTENT_ALL && value <= CONTENT_FAVORITES ? value : CONTENT_ALL;
    }

    static boolean setContent(Context context, int value) {
        if (value < CONTENT_ALL || value > CONTENT_FAVORITES) return false;
        return prefs(context).edit().putInt(CONTENT, value).commit();
    }

    static int layout(Context context) {
        return prefs(context).getInt(LAYOUT, LAYOUT_GRID) == LAYOUT_LIST ? LAYOUT_LIST : LAYOUT_GRID;
    }

    static boolean setLayout(Context context, int value) {
        if (value != LAYOUT_GRID && value != LAYOUT_LIST) return false;
        return prefs(context).edit().putInt(LAYOUT, value).commit();
    }

    // ---- Smart folders ------------------------------------------------------------------

    static boolean smartFolders(Context context) { return prefs(context).getBoolean(SMART_ON, true); }

    static final String SMART_DESCRIPTIONS = "smart_descriptions";

    static boolean smartDescriptions(Context context) { return prefs(context).getBoolean(SMART_DESCRIPTIONS, true); }

    static boolean setSmartDescriptions(Context context, boolean show) {
        return prefs(context).edit().putBoolean(SMART_DESCRIPTIONS, show).commit();
    }

    static boolean setSmartFolders(Context context, boolean on) {
        return prefs(context).edit().putBoolean(SMART_ON, on).commit();
    }

    /** Ids of the smart folders the user turned off. */
    static Set<String> smartHidden(Context context) {
        Set<String> stored = prefs(context).getStringSet(SMART_HIDDEN, Collections.emptySet());
        return DrawerSmartFolders.validHidden(stored) ? new LinkedHashSet<>(stored) : new LinkedHashSet<>();
    }

    static boolean saveSmartHidden(Context context, Set<String> hidden) {
        return prefs(context).edit().putStringSet(SMART_HIDDEN, new LinkedHashSet<>(hidden)).commit();
    }

    /** Apps the user placed in (or kept out of) a smart folder by hand. */
    static Map<String, String> smartOverrides(Context context) {
        try { return DrawerSmartFolders.decodeOverrides(prefs(context).getStringSet(SMART_OVERRIDES, Collections.emptySet())); }
        catch (RuntimeException invalid) { return new HashMap<>(); }
    }

    static boolean saveSmartOverrides(Context context, Map<String, String> overrides) {
        return prefs(context).edit()
                .putStringSet(SMART_OVERRIDES, DrawerSmartFolders.encodeOverrides(overrides)).commit();
    }

    static boolean showRecent(Context context) { return prefs(context).getBoolean(SHOW_RECENT, true); }

    /** Whether list rows show each app's size. */
    static boolean showSize(Context context) { return prefs(context).getBoolean(SHOW_SIZE, true); }

    static boolean setShowSize(Context context, boolean on) {
        return prefs(context).edit().putBoolean(SHOW_SIZE, on).commit();
    }

    static boolean setShowRecent(Context context, boolean on) {
        return prefs(context).edit().putBoolean(SHOW_RECENT, on).commit();
    }

    // ---- Favorites ----------------------------------------------------------------------

    static List<String> favorites(Context context) {
        try { return decodeList(prefs(context).getString(FAVORITES, "")); }
        catch (RuntimeException invalid) { return new ArrayList<>(); }
    }

    static boolean saveFavorites(Context context, List<String> favorites) {
        return prefs(context).edit().putString(FAVORITES, String.join(",", favorites)).commit();
    }

    /** Adds at the end; an existing favorite or a full list leaves the list unchanged. */
    static List<String> addFavorite(List<String> favorites, String pkg) {
        if (favorites.contains(pkg) || favorites.size() >= MAX_FAVORITES) return favorites;
        List<String> out = new ArrayList<>(favorites);
        out.add(pkg);
        return out;
    }

    static List<String> removeFavorite(List<String> favorites, String pkg) {
        if (!favorites.contains(pkg)) return favorites;
        List<String> out = new ArrayList<>(favorites);
        out.remove(pkg);
        return out;
    }

    /** Moves a favorite one place left (-1) or right (+1); at either end nothing changes. */
    static List<String> moveFavorite(List<String> favorites, String pkg, int step) {
        int from = favorites.indexOf(pkg), to = from + step;
        if (from < 0 || to < 0 || to >= favorites.size()) return favorites;
        List<String> out = new ArrayList<>(favorites);
        Collections.swap(out, from, to);
        return out;
    }

    /** A favorite: an app's package name, one of your folders' ids or a smart folder's id. */
    static boolean validFavorite(String entry) {
        return DrawerFolders.validPackage(entry) || DrawerFolders.validId(entry)
                || (entry != null && DrawerSmartFolders.Kind.byFolderId(entry) != null);
    }

    /** Comma-separated favorites (apps, folders, smart folders), in order, each once. Throws
     *  when invalid. */
    static List<String> decodeList(String encoded) {
        if (encoded == null) throw new IllegalArgumentException();
        List<String> out = new ArrayList<>();
        if (encoded.isEmpty()) return out;
        Set<String> seen = new HashSet<>();
        for (String pkg : encoded.split(",", -1)) {
            if (!validFavorite(pkg) || !seen.add(pkg)) throw new IllegalArgumentException();
            out.add(pkg);
        }
        if (out.size() > MAX_FAVORITES) throw new IllegalArgumentException();
        return out;
    }

    static boolean validList(String encoded) {
        try { decodeList(encoded); return true; } catch (RuntimeException invalid) { return false; }
    }

    // ---- Hidden apps --------------------------------------------------------------------

    static Set<String> hidden(Context context) {
        Set<String> stored = prefs(context).getStringSet(HIDDEN, Collections.emptySet());
        return validSet(stored) ? new LinkedHashSet<>(stored) : new LinkedHashSet<>();
    }

    static boolean saveHidden(Context context, Set<String> hidden) {
        return prefs(context).edit().putStringSet(HIDDEN, new LinkedHashSet<>(hidden)).commit();
    }

    static boolean validSet(Set<?> set) {
        if (set == null || set.size() > MAX_HIDDEN) return false;
        for (Object value : set)
            if (!(value instanceof String pkg) || !DrawerFolders.validPackage(pkg)) return false;
        return true;
    }

    // ---- Drawer-only names --------------------------------------------------------------

    static Map<String, String> names(Context context) {
        try { return decodeNames(prefs(context).getStringSet(NAMES, Collections.emptySet())); }
        catch (RuntimeException invalid) { return new HashMap<>(); }
    }

    static boolean saveNames(Context context, Map<String, String> names) {
        Set<String> encoded = new LinkedHashSet<>();
        for (Map.Entry<String, String> entry : names.entrySet())
            encoded.add(entry.getKey() + FIELD + entry.getValue());
        return prefs(context).edit().putStringSet(NAMES, encoded).commit();
    }

    /** "package\u001fname" per app; names follow the folder-name rules. Throws when invalid. */
    static Map<String, String> decodeNames(Set<?> encoded) {
        if (encoded == null || encoded.size() > MAX_NAMES) throw new IllegalArgumentException();
        Map<String, String> out = new LinkedHashMap<>();
        for (Object item : encoded) {
            if (!(item instanceof String value)) throw new IllegalArgumentException();
            String[] parts = value.split(FIELD, -1);
            if (parts.length != 2 || !DrawerFolders.validPackage(parts[0]) || out.containsKey(parts[0]))
                throw new IllegalArgumentException();
            String name = DrawerFolders.cleanName(parts[1]);
            if (name == null || !name.equals(parts[1])) throw new IllegalArgumentException();
            out.put(parts[0], name);
        }
        return out;
    }

    static boolean validNames(Set<?> encoded) {
        try { decodeNames(encoded); return true; } catch (RuntimeException invalid) { return false; }
    }

    // ---- Recently opened ----------------------------------------------------------------

    /** Package to the time it was last opened from the drawer, most recent first. */
    static LinkedHashMap<String, Long> recent(Context context) {
        return decodeRecent(prefs(context).getString(RECENT, ""));
    }

    static LinkedHashMap<String, Long> decodeRecent(String encoded) {
        LinkedHashMap<String, Long> out = new LinkedHashMap<>();
        if (encoded == null || encoded.isEmpty()) return out;
        for (String item : encoded.split(",")) {
            int split = item.indexOf('=');
            if (split <= 0) continue;
            String pkg = item.substring(0, split);
            try {
                long time = Long.parseLong(item.substring(split + 1));
                if (DrawerFolders.validPackage(pkg) && time > 0 && !out.containsKey(pkg)) out.put(pkg, time);
            } catch (NumberFormatException skipped) { /* a damaged entry is dropped */ }
            if (out.size() >= MAX_RECENT) break;
        }
        return out;
    }

    static String encodeRecent(Map<String, Long> recent) {
        StringBuilder out = new StringBuilder();
        for (Map.Entry<String, Long> entry : recent.entrySet()) {
            if (out.length() > 0) out.append(',');
            out.append(entry.getKey()).append('=').append(entry.getValue());
        }
        return out.toString();
    }

    /** Moves {@code pkg} to the front with {@code time}, keeping at most {@link #MAX_RECENT}. */
    static LinkedHashMap<String, Long> opened(Map<String, Long> recent, String pkg, long time) {
        LinkedHashMap<String, Long> out = new LinkedHashMap<>();
        out.put(pkg, time);
        for (Map.Entry<String, Long> entry : recent.entrySet()) {
            if (out.size() >= MAX_RECENT) break;
            if (!entry.getKey().equals(pkg)) out.put(entry.getKey(), entry.getValue());
        }
        return out;
    }

    static void recordOpened(Context context, String pkg, long time) {
        if (!DrawerFolders.validPackage(pkg)) return;
        prefs(context).edit().putString(RECENT, encodeRecent(opened(recent(context), pkg, time))).apply();
    }

    static boolean clearRecent(Context context) { return prefs(context).edit().remove(RECENT).commit(); }

    private DrawerPrefs() {}
}
