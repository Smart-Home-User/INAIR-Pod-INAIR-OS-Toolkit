package app.inairos.toolkit;

import android.app.Activity;
import android.content.Context;
import android.content.pm.PackageManager;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * "Run automation", an action for buttons, touch edge zones and drawn gestures. The target is a saved
 * automation: an app's rule (its package) or a display trigger (its result key). An app rule opens the app when it
 * isn't open; when it is, the app comes to the front and its rule runs again. A trigger runs its actions. An
 * automation that is off, empty or removed shows a popup instead.
 */
final class AutomationRunner {
    enum Status { READY, NOT_SET, REMOVED, OFF, NO_ACTIONS }

    /** One saved automation for the picker. */
    record Choice(String key, String label, boolean off) {}

    static Status status(Context context, String key) {
        if (key == null || key.isEmpty()) return Status.NOT_SET;
        ConnectAutomation.Trigger trigger = ConnectAutomation.Trigger.forResultKey(key);
        if (trigger != null) {
            ConnectAutomation.Modes rule = ConnectAutomation.modes(context, trigger);  // Either window mode
            return !rule.configured() ? Status.NO_ACTIONS : !rule.on() ? Status.OFF : Status.READY;
        }
        if (!Ai3dRules.packageName(key)) return Status.NOT_SET;
        PerAppAutomationSettings.Rule rule = PerAppAutomationSettings.load(context).get(key);
        if (rule == null || !rule.configured()) return Status.REMOVED;
        return PerAppAutomationSettings.turnedOff(context).contains(key) ? Status.OFF : Status.READY;
    }

    /**
     * The automation's own name when it has one, else a trigger's title ("When 3D display mode starts") or the
     * app's name (its package when unknown).
     */
    static String name(Context context, String key) {
        if (key == null || key.isEmpty()) return "";
        String custom = AutomationNames.get(context, key);
        if (!custom.isEmpty()) return custom;
        if (ConnectAutomation.DISCONNECT_RESULT_KEY.equals(key)) return "When an external display disconnects";
        ConnectAutomation.Trigger trigger = ConnectAutomation.Trigger.forResultKey(key);
        if (trigger != null) return trigger.title;
        // An app group's close actions: the group's name.
        String group = AutomationGroups.closeId(key);
        if (group != null) {
            AutomationGroups.Group found = AutomationGroups.find(AutomationGroups.load(context), group);
            return found != null ? found.name() : "App group";
        }
        try {
            PackageManager manager = context.getPackageManager();
            return manager.getApplicationLabel(manager.getApplicationInfo(key, 0)).toString();
        } catch (PackageManager.NameNotFoundException | RuntimeException unknown) {
            return key;
        }
    }

    /** The automation's own name; for an unnamed app rule, "When Notes opens"; a trigger's own title otherwise. */
    static String title(Context context, String key) {
        String custom = AutomationNames.get(context, key);
        if (!custom.isEmpty()) return custom;
        return ConnectAutomation.Trigger.forResultKey(key) != null ? name(context, key)
                : "When " + name(context, key) + " opens";
    }

    /** The saved automations: display triggers with actions first, then apps with a rule, by name. */
    static List<Choice> choices(Context context) {
        List<Choice> choices = new ArrayList<>();
        for (ConnectAutomation.Trigger trigger : ConnectAutomation.Trigger.values()) {
            ConnectAutomation.Modes rule = ConnectAutomation.modes(context, trigger);  // Either window mode
            if (rule.configured()) choices.add(new Choice(trigger.resultKey, title(context, trigger.resultKey), !rule.on()));
        }
        List<Choice> apps = new ArrayList<>();
        java.util.Set<String> off = PerAppAutomationSettings.turnedOff(context);
        for (Map.Entry<String, PerAppAutomationSettings.Rule> entry : PerAppAutomationSettings.load(context).entrySet()) {
            if (!entry.getValue().configured() || entry.getKey().equals(context.getPackageName())) continue;
            apps.add(new Choice(entry.getKey(), title(context, entry.getKey()), off.contains(entry.getKey())));
        }
        apps.sort((a, b) -> a.label().compareToIgnoreCase(b.label()));
        choices.addAll(apps);
        return choices;
    }

    /**
     * The picker: one saved automation (switched-off ones are marked). The Launch app picker's card in
     * 1, 2 or 3 columns with search; with nothing saved it says so and offers the Automations page.
     * {@code policyMode}: the shortcut's window mode (ExternalShortcutPolicy.SINGLE/MULTI), whose empty automations
     * are dimmed.
     */
    static void pick(Activity activity, String title, String selected, int policyMode, Consumer<String> chosen) {
        AutomationPicker.show(activity, title, selected, policyMode, chosen);
    }

    static void pick(Activity activity, String title, String selected, Consumer<String> chosen) {
        pick(activity, title, selected, ExternalShortcutPolicy.UNKNOWN, chosen);
    }

    private AutomationRunner() {}
}
