package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.os.SystemClock;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;

/**
 * The display and 3D display mode automations name themselves in the gesture
 * popup too, the cards follow a rename, and the helper shows a card once, right after the switch it belongs to.
 */
final class Cards950Fixture {
    private static final String APP = "com.android.chrome";
    private final Context context;
    private int checks;

    private Cards950Fixture(Instrumentation inst) {
        this.context = inst.getTargetContext();
    }

    static int run(Instrumentation inst) throws Exception {
        Cards950Fixture fixture = new Cards950Fixture(inst);
        fixture.words();
        Context context = fixture.context;
        ConnectAutomation.Modes connect = ConnectAutomation.modes(context, ConnectAutomation.Trigger.CONNECT);
        ConnectAutomation.Modes start = ConnectAutomation.modes(context, ConnectAutomation.Trigger.MODE3D_START);
        Map<String, PerAppAutomationSettings.Rule> before = PerAppAutomationSettings.load(context);
        String connectName = AutomationNames.get(context, ConnectAutomation.RESULT_KEY);
        String appName = AutomationNames.get(context, APP);
        try {
            fixture.list();
        } finally {
            ConnectAutomation.save(context, ConnectAutomation.Trigger.CONNECT, connect);
            ConnectAutomation.save(context, ConnectAutomation.Trigger.MODE3D_START, start);
            PerAppAutomationSettings.save(context, APP,
                    PerAppAutomationSettings.load(context).getOrDefault(APP, PerAppAutomationSettings.DEFAULT),
                    before.getOrDefault(APP, PerAppAutomationSettings.DEFAULT));
            AutomationNames.set(context, ConnectAutomation.RESULT_KEY, connectName);
            AutomationNames.set(context, APP, appName);
        }
        PrivilegedUserService helper = new PrivilegedUserService(null);
        inst.waitForIdleSync();
        fixture.helper(helper);
        return fixture.checks;
    }

    private void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        checks++;
    }

    private void words() throws Exception {
        check("Set by the display connect automation".equals(GestureNoticePolicy.triggerLine(ConnectAutomation.RESULT_KEY, "")),
                "The display trigger's line names it");
        check("Set by the 3D start automation".equals(GestureNoticePolicy.triggerLine("toolkit.mode3d.start", null))
                        && "Set by the 3D end automation".equals(GestureNoticePolicy.triggerLine("toolkit.mode3d.end", "")),
                "The 3D display mode triggers' lines name them");
        check("Set by the Movie night automation".equals(
                        GestureNoticePolicy.triggerLine(ConnectAutomation.RESULT_KEY, "Movie night")),
                "A named trigger uses its name");
        check(AutomationGestureCards.cardAction(PerAppAutomationSettings.UNCHANGED) == null
                        && AutomationGestureCards.cardAction(0) == null
                        && "MEDIA".equals(AutomationGestureCards.cardAction(5)),
                "Cards for custom modes only (Native keeps its Tap the Pod screen card)");
        String key = GestureNoticePolicy.automationKey(ConnectAutomation.RESULT_KEY, true, "MEDIA");
        check(GestureNoticePolicy.content(key) != null, "A trigger's key counts as Media's notice: " + key);
        Map<String, byte[]> card = ControllerFeedbackAssets.automationCard(context, key, "MEDIA",
                GestureNoticePolicy.triggerLine(ConnectAutomation.RESULT_KEY, ""), "Center touch + Volume cycles modes");
        check(card != null && card.containsKey(key) && card.containsKey(key + "_notice"), "A trigger's card renders");
        int width = context.getResources().getDisplayMetrics().widthPixels;
        try (java.io.FileOutputStream out = new java.io.FileOutputStream(
                new java.io.File(context.getExternalFilesDir(null), "cards-950-trigger-" + width + ".png"))) {
            out.write(card.get(key));
        }
    }

    private void list() {
        int S = PerAppAutomationSettings.SINGLE, M = PerAppAutomationSettings.MULTI;
        ConnectAutomation.Modes connect = ConnectAutomation.modes(context, ConnectAutomation.Trigger.CONNECT);
        ConnectAutomation.Modes start = ConnectAutomation.modes(context, ConnectAutomation.Trigger.MODE3D_START);
        // The display trigger switches to Media in Multi-window; the 3D start trigger is set but turned off.
        check(ConnectAutomation.save(context, ConnectAutomation.Trigger.CONNECT, connect.with(M,
                connect.in(M).withGesture(5)).withOn(true)), "A display trigger with gesture mode");
        check(ConnectAutomation.save(context, ConnectAutomation.Trigger.MODE3D_START, start.with(S,
                start.in(S).withGesture(2)).withOn(false)), "A turned-off 3D start trigger with gesture mode");
        check(PerAppAutomationSettings.save(context, APP,
                PerAppAutomationSettings.load(context).getOrDefault(APP, PerAppAutomationSettings.DEFAULT),
                PerAppAutomationSettings.DEFAULT.withGesture(S, 3).withGesture(M, 0)), "A Chrome rule");
        AutomationNames.set(context, ConnectAutomation.RESULT_KEY, "Movie night");
        AutomationNames.set(context, APP, "");
        List<AutomationGestureCards.Card> cards = AutomationGestureCards.list(context);
        AutomationGestureCards.Card display = find(cards, GestureNoticePolicy.automationKey(ConnectAutomation.RESULT_KEY, true, "MEDIA"));
        check(display != null && display.line().equals("Set by the Movie night automation") && display.mode() == M,
                "The display trigger's Multi-window card, with its name");
        check(find(cards, GestureNoticePolicy.automationKey(ConnectAutomation.RESULT_KEY, false, "MEDIA")) == null,
                "No Single-window card where that tab has no gesture mode");
        boolean startCard = false;
        for (AutomationGestureCards.Card card : cards) startCard |= card.key().contains("~toolkit.mode3d.start~");
        check(!startCard, "A turned-off trigger has no card");
        AutomationGestureCards.Card chrome = find(cards, GestureNoticePolicy.automationKey(APP, false, "SWIPE"));
        check(chrome != null && chrome.line().startsWith("Set by ") && chrome.line().endsWith(" automation"),
                "The app rule's Single-window card: " + (chrome == null ? null : chrome.line()));
        boolean chromeNative = false;
        for (AutomationGestureCards.Card card : cards) chromeNative |= card.key().startsWith(
                GestureNoticePolicy.AUTOMATION_PREFIX + APP + "~M~");
        check(!chromeNative, "No card for the switch to Native Air Mouse");
        check(cards.size() <= AutomationGestureCards.MAX_CARDS, "At most " + AutomationGestureCards.MAX_CARDS + " cards");
        // A rename shows on the next list (the activity redraws the cards right after renaming).
        AutomationNames.set(context, ConnectAutomation.RESULT_KEY, "Trip");
        display = find(AutomationGestureCards.list(context),
                GestureNoticePolicy.automationKey(ConnectAutomation.RESULT_KEY, true, "MEDIA"));
        check(display != null && display.line().equals("Set by the Trip automation"), "A rename changes the card's line");
    }

    private void helper(PrivilegedUserService helper) throws Exception {
        @SuppressWarnings("unchecked") Map<String, byte[]> assets = (Map<String, byte[]>) read(helper, "feedbackAssets");
        String key = GestureNoticePolicy.automationKey(ConnectAutomation.RESULT_KEY, true, "MEDIA");
        assets.put(key, new byte[]{1});
        set(helper, "gestureRuleCard", key);
        set(helper, "gestureRuleSwitchedAt", SystemClock.uptimeMillis());
        check(key.equals(take(helper, "MEDIA")), "Right after the switch, the helper shows the automation's card");
        check(take(helper, "MEDIA") == null, "Only once");
        set(helper, "gestureRuleCard", key);
        set(helper, "gestureRuleSwitchedAt", SystemClock.uptimeMillis());
        check(take(helper, "SCROLL") == null, "Not for another mode");
        set(helper, "gestureRuleCard", key);
        set(helper, "gestureRuleSwitchedAt", SystemClock.uptimeMillis() - 3000L);
        check(take(helper, "MEDIA") == null, "Not after 2 s");
        assets.remove(key);
        set(helper, "gestureRuleCard", key);
        set(helper, "gestureRuleSwitchedAt", SystemClock.uptimeMillis());
        check(take(helper, "MEDIA") == null, "Not without the card (the plain mode card shows)");
    }

    private static AutomationGestureCards.Card find(List<AutomationGestureCards.Card> cards, String key) {
        for (AutomationGestureCards.Card card : cards) if (card.key().equals(key)) return card;
        return null;
    }

    private static String take(PrivilegedUserService helper, String action) throws Exception {
        Method method = PrivilegedUserService.class.getDeclaredMethod("takeAutomationCard", String.class);
        method.setAccessible(true);
        return (String) method.invoke(helper, action);
    }

    private static Object read(Object target, String name) throws Exception {
        Field field = PrivilegedUserService.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(target);
    }

    private static void set(Object target, String name, Object value) throws Exception {
        Field field = PrivilegedUserService.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }
}
