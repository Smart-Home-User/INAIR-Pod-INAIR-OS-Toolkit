package app.inairos.toolkit;

import android.content.Context;

import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The gesture popup says which automation switched the mode. One card per app gesture rule (each window
 * mode), rendered here off the main thread and sent to the helper, which shows it in place of the plain mode card
 * right after a rule switched the mode. The display and 3D display mode automations have cards too.
 */
final class AutomationGestureCards {
    /** More rules than this keep the plain mode card (a bound on the pictures the helper holds). */
    static final int MAX_CARDS = 48;
    private static final ExecutorService worker = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "AutomationGestureCards");
        thread.setDaemon(true);
        return thread;
    });

    private AutomationGestureCards() {}

    /** One card to draw: its key, the mode it switches to, its "Set by …" line and window mode. */
    record Card(String key, String action, String line, int mode) { }

    /** Renders the cards for the saved, turned-on automations and replaces the helper's set. Any thread. */
    static void push(Context renderContext, Context settings, PrivilegeBridge bridge) {
        if (renderContext == null || settings == null || bridge == null) return;
        Context app = settings.getApplicationContext();
        worker.execute(() -> {
            java.util.List<Card> cards;
            try {
                cards = list(app);
            } catch (RuntimeException unavailable) {
                return;
            }
            bridge.setControllerFeedbackAsset(GestureNoticePolicy.AUTOMATION_CLEAR, new byte[]{1});
            for (Card card : cards) {
                Map<String, byte[]> images = ControllerFeedbackAssets.automationCard(renderContext, card.key(),
                        card.action(), card.line(), shortcut(app, card.mode()));
                if (images == null) continue;
                for (Map.Entry<String, byte[]> image : images.entrySet())
                    bridge.setControllerFeedbackAsset(image.getKey(), image.getValue());
            }
        });
    }

    /**
     * The cards for the saved, turned-on automations that switch to a custom mode: the display and 3D display mode
     * automations first, keyed by their result key like an app's package, then the app rules; at most
     * {@link #MAX_CARDS}.
     */
    static java.util.List<Card> list(Context app) {
        java.util.List<Card> cards = new java.util.ArrayList<>();
        int[] modes = {PerAppAutomationSettings.SINGLE, PerAppAutomationSettings.MULTI};
        for (ConnectAutomation.Trigger trigger : ConnectAutomation.Trigger.values()) {
            ConnectAutomation.Modes rule = ConnectAutomation.modes(app, trigger);
            if (!rule.on()) continue;
            for (int mode : modes) {
                String action = cardAction(rule.in(mode).gesture());
                if (action == null || cards.size() >= MAX_CARDS) continue;
                cards.add(new Card(GestureNoticePolicy.automationKey(trigger.resultKey,
                        mode == PerAppAutomationSettings.MULTI, action), action,
                        GestureNoticePolicy.triggerLine(trigger.resultKey, AutomationNames.get(app, trigger.resultKey)),
                        mode));
            }
        }
        String own = app.getPackageName();
        // The merged rules; a gesture mode that comes from the app's group names the group.
        Map<String, PerAppAutomationSettings.Rule> ownRules =
                PerAppAutomationSettings.withoutTurnedOff(app, PerAppAutomationSettings.load(app));
        Map<String, PerAppAutomationSettings.Rule> rules = AutomationGroups.effective(app);
        java.util.List<AutomationGroups.Group> groups = AutomationGroups.load(app);
        Map<String, String> members = AutomationGroups.members(app, groups);
        for (Map.Entry<String, PerAppAutomationSettings.Rule> entry : rules.entrySet()) {
            String pkg = entry.getKey();
            if (pkg.equals(own)) continue;
            PerAppAutomationSettings.Rule mine = ownRules.getOrDefault(pkg, PerAppAutomationSettings.DEFAULT);
            AutomationGroups.Group group = AutomationGroups.find(groups, members.getOrDefault(pkg, ""));
            for (int mode : modes) {
                String action = cardAction(entry.getValue().gesture(mode));
                if (action == null || cards.size() >= MAX_CARDS) continue;
                boolean fromGroup = mine.gesture(mode) == PerAppAutomationSettings.UNCHANGED && group != null;
                cards.add(new Card(GestureNoticePolicy.automationKey(pkg, mode == PerAppAutomationSettings.MULTI, action),
                        action, fromGroup ? GestureNoticePolicy.groupLine(group.name())
                                : GestureNoticePolicy.automationLine(label(app, pkg), AutomationNames.get(app, pkg)), mode));
            }
        }
        return cards;
    }

    /**
     * The mode a stored gesture choice switches to (an enum name), or null for none. A switch to Native Air Mouse keeps
     * its own card ("Tap the Pod screen once"): INAIR needs that touch.
     */
    static String cardAction(int stored) {
        int index = PerAppAutomationSettings.gestureIndex(stored);
        if (stored == PerAppAutomationSettings.UNCHANGED || index == GestureModeOrder.NATIVE
                || !PerAppAutomationSettings.validGestureIndex(index)) return null;
        return GestureModeOrder.NAMES[index];
    }

    /** The first shortcut that switches modes in this window mode ("Center touch + Volume cycles modes"), or null. */
    static String shortcut(Context context, int automationMode) {
        int window = SwitchShortcuts.policyMode(automationMode);
        int[] common = SwitchShortcuts.codes(context, window);
        int[] stereo = SwitchShortcuts.codes(context, window + 2);
        // These rendered cards are reused across display changes, so show only a hint valid in either format.
        for (int i=0; i<common.length; i++) if (common[i]!=stereo[i]) common[i]=-1;
        String line = SwitchShortcuts.line(common, "");
        if (line.startsWith(SwitchShortcuts.NONE_PREFIX)) return null;
        String phrases = line.substring("To switch modes: ".length());
        int split = phrases.indexOf(" · ");
        return split < 0 ? phrases : phrases.substring(0, split);
    }

    private static String label(Context context, String pkg) {
        try {
            android.content.pm.PackageManager manager = context.getPackageManager();
            return manager.getApplicationLabel(manager.getApplicationInfo(pkg, 0)).toString();
        } catch (android.content.pm.PackageManager.NameNotFoundException | RuntimeException unknown) {
            return pkg;
        }
    }
}
