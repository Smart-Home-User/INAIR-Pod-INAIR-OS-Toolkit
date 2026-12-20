package app.inairos.toolkit;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * Saved order and visibility of the custom gesture modes (Gesture modes page). Native Air Mouse
 * is not stored here: it is always first and always available. Portable; included in backups.
 */
final class GestureModeSettings {
    static final String STORE = "inair_os_toolkit";
    static final String KEY_ORDER = "gesture_mode_order";
    static final String KEY_HIDDEN = "hidden_gesture_modes";
    /** Records Draw opt-in and whether Window distance visibility was explicitly changed. */
    static final String KEY_OPTED_IN = "gesture_modes_opted_in";
    static final java.util.Set<String> OPT_IN = GestureModeOrder.OPT_IN;
    private static final String WINDOW_DISTANCE = "WINDOW_DISTANCE";
    static final Set<String> VISIBILITY_MARKERS = Set.of("DRAW", WINDOW_DISTANCE);

    private GestureModeSettings() {}

    private static Set<String> optedIn(Context context) {
        return new HashSet<>(prefs(context).getStringSet(KEY_OPTED_IN, Collections.emptySet()));
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(STORE, Context.MODE_PRIVATE);
    }

    /** Every custom mode, shown or hidden, in saved order. */
    static int[] fullOrder(Context context) {
        return GestureModeOrder.parseOrder(prefs(context).getString(KEY_ORDER, ""));
    }

    static Set<String> hidden(Context context) {
        return effectiveHidden(prefs(context).getStringSet(KEY_HIDDEN, Collections.emptySet()), optedIn(context));
    }

    /** Distinguish old implicit Window distance hides from a saved choice to hide it. */
    static Set<String> effectiveHidden(Set<?> saved, Set<?> opted) {
        Set<String> hidden = new HashSet<>();
        for (String name : GestureModeOrder.NAMES) {
            boolean marked = opted != null && opted.contains(name);
            boolean savedHide = saved != null && saved.contains(name) && (!WINDOW_DISTANCE.equals(name) || marked);
            if (savedHide || (OPT_IN.contains(name) && !marked))
                hidden.add(name);
        }
        return hidden;
    }

    static GestureModeOrder cycle(Context context) {
        return GestureModeOrder.fromSaved(fullOrder(context), hidden(context));
    }

    static boolean isShown(Context context, int mode) {
        return !hidden(context).contains(GestureModeOrder.NAMES[mode]);
    }

    static synchronized GesturePickerVisibility pickerVisibility(Context context) {
        return GesturePickerVisibility.of(fullOrder(context), hidden(context));
    }

    static synchronized GesturePickerVisibility setShownFromPicker(Context context, int[] expected,
            int mode, boolean shown, boolean distanceAvailable) {
        if (!GesturePickerVisibility.available(mode, distanceAvailable)) return null;
        GesturePickerVisibility before = pickerVisibility(context);
        if (!before.matches(expected) || before.shown(mode) == shown || !setShown(context, mode, shown))
            return null;
        return pickerVisibility(context);
    }

    static synchronized GesturePickerVisibility showAllFromPicker(Context context, int[] expected,
            boolean distanceAvailable) {
        GesturePickerVisibility before = pickerVisibility(context);
        if (!before.matches(expected) || before.hiddenCount(distanceAvailable) == 0) return null;
        showAll(context);
        return pickerVisibility(context);
    }

    /** False when it would hide the last shown mode. */
    static synchronized boolean setShown(Context context, int mode, boolean shown) {
        Set<String> hidden = hidden(context);
        String name = GestureModeOrder.NAMES[mode];
        if (!shown && !hidden.contains(name) && hidden.size() + 1 >= GestureModeOrder.COUNT) return false;
        if (shown) hidden.remove(name); else hidden.add(name);
        SharedPreferences.Editor edit = prefs(context).edit().putStringSet(KEY_HIDDEN, hidden);
        if (VISIBILITY_MARKERS.contains(name)) {
            Set<String> opted = optedIn(context);
            if (opted.add(name)) edit.putStringSet(KEY_OPTED_IN, opted);
        }
        edit.apply();
        return true;
    }

    static synchronized boolean move(Context context, int mode, int direction) {
        return swap(context, fullOrder(context), mode, Integer.signum(direction));
    }

    /** Swap two entries only if the displayed order is still current. Native is outside this array. */
    static synchronized boolean swap(Context context, int[] expected, int mode, int offset) {
        int[] order = fullOrder(context);
        if (!java.util.Arrays.equals(order, expected)) return false;
        int from = -1;
        for (int i = 0; i < order.length; i++) if (order[i] == mode) from = i;
        if (from < 0 || offset == 0 || offset < -from || offset >= order.length - from) return false;
        int to = from + offset;
        order[from] = order[to];
        order[to] = mode;
        prefs(context).edit().putString(KEY_ORDER, GestureModeOrder.encodeOrder(order)).apply();
        return true;
    }

    static boolean orderIsDefault(Context context) {
        return java.util.Arrays.equals(fullOrder(context), GestureModeOrder.defaultOrder());
    }

    static boolean allShown(Context context) { return hidden(context).isEmpty(); }

    static synchronized boolean resetOrder(Context context) {
        prefs(context).edit().remove(KEY_ORDER).apply();
        return true;
    }

    static synchronized boolean showAll(Context context) {
        prefs(context).edit().remove(KEY_HIDDEN).putStringSet(KEY_OPTED_IN, new HashSet<>(OPT_IN)).apply();
        return true;
    }

    /** Saved gesture mode name, or the first shown mode when the saved one is hidden. */
    static String startingMode(Context context) {
        int saved = GestureModeOrder.ordinalOf(AppPreferences.getGestureMode(context));
        int mode = cycle(context).fallback(saved == GestureModeOrder.NATIVE ? 0 : saved);
        return GestureModeOrder.NAMES[mode];
    }

    static void push(Context context, PrivilegeBridge bridge) {
        if (bridge != null) bridge.configureGestureModes(cycle(context).shown());
    }

    /** Sends the current order to a connected helper; safe to call from any settings page. */
    static void refresh(Context context) {
        PrivilegeBridge bridge = PrivilegeBridge.get(context);
        if (bridge.isConnected()) push(context, bridge);
    }
}
