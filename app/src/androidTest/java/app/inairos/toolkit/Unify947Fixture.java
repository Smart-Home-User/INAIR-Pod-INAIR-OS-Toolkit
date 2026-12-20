package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.text.Spanned;
import android.text.style.StyleSpan;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.LinearLayout;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * One layout for every automation page. The display automations run (and list) Go to desktop, the app,
 * Recenter view, Show, gesture mode and fan mode, with a "then wait" after each action that has one after it and
 * faint dividers between actions; "Leave unchanged" everywhere; grey notes; "Clear this tab". An app's "When it opens"
 * is one action ("Fullscreen and recenter" became fullscreen). Cards: light grey actions with bold labels; app
 * automations set only for the other window mode show dimmed on a mode tab.
 */
final class Unify947Fixture {
    private static final char NBSP = (char) 0xa0;
    private static final String APP = "com.android.chrome";
    private static final int S = PerAppAutomationSettings.SINGLE, M = PerAppAutomationSettings.MULTI;
    private final Instrumentation inst;
    private final Context context;
    private int checks;

    private Unify947Fixture(Instrumentation inst) {
        this.inst = inst;
        this.context = inst.getTargetContext();
    }

    static int run(Instrumentation inst) throws Exception {
        // These read the cards' full action text (Show action details on cards, off by default).
        PerAppAutomationSettings.setCardDetails(inst.getTargetContext(), true);
        Unify947Fixture fixture = new Unify947Fixture(inst);
        fixture.model();
        fixture.helperActions();
        fixture.backupAndSearch();
        Context context = fixture.context;
        SharedPreferences store = context.getSharedPreferences(PerAppAutomationSettings.STORE, Context.MODE_PRIVATE);
        Map<String, Object> kept = fixture.snapshot(store);
        Map<String, PerAppAutomationSettings.Rule> before = PerAppAutomationSettings.load(context);
        try {
            fixture.migration(store);
            fixture.connectEditor();
            fixture.cards();
            fixture.appEditor();
        } finally {
            Map<String, PerAppAutomationSettings.Rule> now = PerAppAutomationSettings.load(context);
            java.util.Set<String> packages = new java.util.HashSet<>(now.keySet());
            packages.addAll(before.keySet());
            for (String pkg : packages)
                PerAppAutomationSettings.save(context, pkg, now.getOrDefault(pkg, PerAppAutomationSettings.DEFAULT),
                        before.getOrDefault(pkg, PerAppAutomationSettings.DEFAULT));
            fixture.restore(store, kept);
        }
        return fixture.checks;
    }

    private void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        checks++;
    }

    // ---- The model ----

    private void model() {
        check("Leave unchanged".equals(ConnectAutomation.OPEN_LABELS[0])
                && java.util.Arrays.equals(PerAppAutomationsActivity.OPEN_LABELS,
                        new String[]{"Leave unchanged", "Recenter view", "Make it fullscreen"}),
                "Leave unchanged is the do-nothing word; When it opens has one action each");
        ConnectAutomation.Rule all = ConnectAutomation.DEFAULT.withDesktopFirst(true).withWaitAfterDesktop(2)
                .withApp(APP).withWaitAfterApp(3).withRecenter(true).withWaitAfterRecenter(4)
                .withOpen(ConnectAutomation.WINDOW_CONTROLS).withWaitAfterShow(5).withGesture(4).withFan(1);
        String summary = ConnectAutomation.summary(all, pkg -> "Chrome");
        check(("Switch to multi-window layout · Wait: 2 s · App: Chrome · Wait: 3 s · Recenter view · Wait: 4 s · Show: Window Controls"
                + " · Wait: 5 s · Gesture: " + PerAppAutomationsActivity.gestureLabel(4) + " · Fan: Silent").equals(summary),
                "Summaries follow the run order: " + summary);
        ConnectAutomation.Rule single = all.forMode(S);
        check(!single.desktopFirst() && !single.recenter() && single.waitAfterDesktop() == 0
                        && single.waitAfterRecenter() == 0 && single.fan() == 1 && single.waitAfterShow() == 5,
                "Single-window has no Go to desktop or Recenter view (nor their waits); fan mode stays");
        check(all.gapAfterDesktop() && all.gapAfterApp() && all.gapAfterRecenter() && all.gapAfterShow(),
                "Each action with another after it can wait");
        ConnectAutomation.Rule last = ConnectAutomation.DEFAULT.withApp(APP).withOpen(ConnectAutomation.APP_DRAWER);
        check(last.gapAfterApp() && !last.gapAfterShow(), "The last action has no wait after it");
        check(ConnectAutomation.DEFAULT.withOpen(ConnectAutomation.WINDOW_CONTROLS).withFan(0).gapAfterShow(),
                "Fan mode after Show gives Show a wait");
        ConnectAutomation.Modes modes = ConnectAutomation.DEFAULT_MODES.with(S, ConnectAutomation.DEFAULT.withFan(2));
        check(modes.multi().fan() == 2 && modes.single().fan() == 2, "Fan mode is the same in both window modes");
        check(ConnectAutomation.DEFAULT.withRecenter(true).configured()
                        && ConnectAutomation.DEFAULT.withFan(0).configured(),
                "Recenter view or a fan mode alone is an automation");
        check(PerAppAutomationSettings.openAction(PerAppAutomationSettings.OPEN_RECENTER
                        | PerAppAutomationSettings.OPEN_FULLSCREEN) == PerAppAutomationSettings.OPEN_FULLSCREEN
                        && PerAppAutomationSettings.openAction(PerAppAutomationSettings.OPEN_RECENTER)
                        == PerAppAutomationSettings.OPEN_RECENTER,
                "A saved \"Fullscreen and recenter\" is fullscreen");
        check(PerAppAutomationSettings.DEFAULT.withOpen(PerAppAutomationSettings.OPEN_FULLSCREEN).withWaitBetween(9)
                .effectiveWaitBetween() == 0, "No wait between fullscreen and recenter any more");
        check("this Pod has no fan".equals(AutomationResults.reason(AutomationResults.NO_FAN))
                && AutomationResults.REASONS > AutomationResults.NO_FAN, "A trigger's fan on a fanless Pod says so");
        check("Set for Multi-window only".equals(PerAppAutomationsActivity.otherModeOnly(PerAppAutomationsActivity.TAB_SINGLE))
                && "Set for Single-window only".equals(PerAppAutomationsActivity.otherModeOnly(PerAppAutomationsActivity.TAB_MULTI)),
                "Other-mode cards say which mode they're set for");

    }

    /** The helper's actions: what counts as set, the first action in run order, and an older Toolkit's waits. */
    private void helperActions() {
        PrivilegedUserService.TriggerActions none = PrivilegedUserService.TriggerActions.NONE;
        check(!none.configured() && none.fan() == PerAppAutomationSettings.UNCHANGED, "No actions by default");
        PrivilegedUserService.TriggerActions recenter = new PrivilegedUserService.TriggerActions(ConnectAutomation.NOTHING,
                -2, "", true, 0L, 0L, false, true, PerAppAutomationSettings.UNCHANGED, 0L, 0L, 0L);
        PrivilegedUserService.TriggerActions fan = new PrivilegedUserService.TriggerActions(ConnectAutomation.NOTHING,
                -2, "", true, 0L, 0L, false, false, 1, 0L, 0L, 0L);
        check(recenter.configured() && recenter.firstSlot() == ConnectAutomation.RESULT_RECENTER
                && fan.configured() && fan.firstSlot() == ConnectAutomation.RESULT_FAN,
                "Recenter view and fan mode count as actions");
        PrivilegedUserService.TriggerActions mixed = none.withActions(ConnectAutomation.WINDOW_CONTROLS, 3, APP, true);
        check(mixed.firstSlot() == ConnectAutomation.RESULT_APP && mixed.withDesktopFirst(true).firstSlot()
                        == ConnectAutomation.RESULT_DESKTOP, "The first action follows the run order");
        PrivilegedUserService.TriggerActions older = none.withWaits(2_000L, 3_000L, 4_000L);
        check(older.beforeMs() == 5_000L && older.afterAppMs() == 4_000L,
                "An older Toolkit's wait after gesture mode counts before running");
        check(none.withWaits(599_000L, 9_000L, 0L).beforeMs() == AutomationWait.MAX_SECONDS * 1000L,
                "Up to 10 minutes");
        check(PrivilegedUserService.TRIGGER_MODE_STRIDE == 7 && PrivilegedUserService.TRIGGER_MODE_STRIDE_947 == 11,
                "Toolkit sends 11 values per trigger and mode; an older 7 are still read");
    }

    private void backupAndSearch() throws Exception {
        java.lang.reflect.Field specs = SettingsBackup.class.getDeclaredField("SPECS");
        specs.setAccessible(true);
        Map<?, ?> map = (Map<?, ?>) specs.get(null);
        String store = PerAppAutomationSettings.STORE + "/";
        for (ConnectAutomation.Trigger trigger : ConnectAutomation.Trigger.values()) {
            for (String key : List.of(trigger.key(ConnectAutomation.K_WAIT_SHOW),
                    trigger.key(ConnectAutomation.K_WAIT_SHOW, M), trigger.key(ConnectAutomation.K_RECENTER),
                    trigger.key(ConnectAutomation.K_WAIT_DESKTOP), trigger.key(ConnectAutomation.K_WAIT_RECENTER),
                    trigger.key(ConnectAutomation.K_FAN), trigger.key(ConnectAutomation.K_WAIT_GESTURE)))
                check(map.containsKey(store + key), "Backups include " + key);
        }
        boolean recenter = false, between = false;
        for (SettingsSearch.Entry entry : SettingsSearch.ENTRIES) {
            recenter |= "Recenter view in a display automation".equals(entry.title());
            between |= "Wait between fullscreen and recenter".equals(entry.title());
        }
        check(recenter && !AllSettingsCatalog.DESCRIPTIONS.getOrDefault("Recenter view in a display automation", "").isEmpty(),
                "Search and All settings list Recenter view in a display automation");
        check(!between && !AllSettingsCatalog.DESCRIPTIONS.containsKey("Wait between fullscreen and recenter"),
                "The wait between fullscreen and recenter is gone from search");
    }

    // ---- Saved automations from before 947 ----

    private void migration(SharedPreferences store) {
        ConnectAutomation.Trigger connect = ConnectAutomation.Trigger.CONNECT;
        String bar = "\u001f";
        check(store.edit()
                .putInt(connect.key(ConnectAutomation.K_WAIT), 3).putInt(connect.key(ConnectAutomation.K_WAIT_GESTURE), 5)
                .putInt(connect.key(ConnectAutomation.K_WAIT, M), 598)
                .putInt(connect.key(ConnectAutomation.K_WAIT_GESTURE, M), 9)
                .putStringSet(PerAppAutomationSettings.OPEN_ACTIONS, Set.of(APP + bar + 3))
                .putStringSet(PerAppAutomationSettings.WAIT_BETWEEN, Set.of(APP + bar + 4))
                .putBoolean(PerAppAutomationSettings.ORDER_MIGRATED, false).commit(), "Seed a 946 automation");
        PerAppAutomationSettings.migrateWindowModes(context);
        check(store.getInt(connect.key(ConnectAutomation.K_WAIT), 0) == 8
                        && !store.contains(connect.key(ConnectAutomation.K_WAIT_GESTURE)),
                "The wait after gesture mode moves to the wait before running (3 + 5 s)");
        check(store.getInt(connect.key(ConnectAutomation.K_WAIT, M), 0) == AutomationWait.MAX_SECONDS
                        && !store.contains(connect.key(ConnectAutomation.K_WAIT_GESTURE, M)),
                "Up to 10 minutes in all");
        check(Set.of(APP + bar + PerAppAutomationSettings.OPEN_FULLSCREEN).equals(
                        store.getStringSet(PerAppAutomationSettings.OPEN_ACTIONS, null))
                        && !store.contains(PerAppAutomationSettings.WAIT_BETWEEN)
                        && store.getBoolean(PerAppAutomationSettings.ORDER_MIGRATED, false),
                "Fullscreen and recenter becomes fullscreen, its wait between goes, once");
        PerAppAutomationSettings.Rule loaded = PerAppAutomationSettings.load(context).get(APP);
        check(loaded != null && loaded.open() == PerAppAutomationSettings.OPEN_FULLSCREEN, "It loads as fullscreen");
        check(store.edit().putInt(connect.key(ConnectAutomation.K_WAIT_GESTURE), 7).commit(), "A key from later");
        PerAppAutomationSettings.migrateWindowModes(context);
        check(store.getInt(connect.key(ConnectAutomation.K_WAIT), 0) == 8,
                "It converts once (a restore resets the flag)");
        ConnectAutomation.save(context, connect, ConnectAutomation.DEFAULT_MODES);
        PerAppAutomationSettings.save(context, APP, PerAppAutomationSettings.load(context)
                .getOrDefault(APP, PerAppAutomationSettings.DEFAULT), PerAppAutomationSettings.DEFAULT);
    }

    // ---- The display editor ----

    private void connectEditor() throws Exception {
        ConnectAutomation.Trigger connect = ConnectAutomation.Trigger.CONNECT;
        ConnectAutomation.Rule rule = ConnectAutomation.DEFAULT.withDesktopFirst(true).withApp(APP).withRecenter(true)
                .withOpen(ConnectAutomation.WINDOW_CONTROLS).withGesture(4);
        check(ConnectAutomation.save(context, connect, ConnectAutomation.DEFAULT_MODES.with(M, rule)
                .with(S, rule.forMode(S))), "Save a display automation with every action");
        Activity page = open(new Intent(context, PerAppAutomationsActivity.class));
        try {
            View decor = page.getWindow().getDecorView();
            tap(decor, "automation-connect-card");
            tap(decor, "automation-edit-multi");
            String[] tags = {"automation-connect-desktop", "automation-connect-app", "automation-connect-skip-app", "automation-connect-recenter",
                    "automation-connect-open", "automation-connect-gesture"};
            int[] y = new int[tags.length];
            String[] state = new String[10];
            inst.runOnMainSync(() -> {
                for (int i = 0; i < tags.length; i++) {
                    View view = decor.findViewWithTag(tags[i]);
                    y[i] = view != null && view.isShown() ? centerY(view) : -1;
                }
                android.widget.CheckBox desktop = decor.findViewWithTag("automation-connect-desktop");
                View waitChip = decor.findViewWithTag("automation-connect-wait-desktop");
                LinearLayout desktopRow = (LinearLayout)desktop.getParent();
                if (desktopRow.getOrientation()==LinearLayout.VERTICAL) {
                    View waitText = ((LinearLayout)desktopRow.getChildAt(1)).getChildAt(0);
                    boolean below = centerY(waitChip) > centerY(desktop) + desktop.getHeight()/2;
                    boolean aligned = Math.abs(screenX(waitText)-screenX(desktop)-desktop.getCompoundPaddingStart())<=1;
                    state[0] = below && aligned ? "yes" : "wrapped wait x="+screenX(waitText)
                            +" wanted="+(screenX(desktop)+desktop.getCompoundPaddingStart())+" chipY="+centerY(waitChip)
                            +" checkboxBottom="+(centerY(desktop)+desktop.getHeight()/2);
                } else {
                    state[0] = desktop.getLineCount()==1
                            ? sameLine(decor,"automation-connect-desktop","automation-connect-wait-desktop")
                            : "wait beside wrapped text";
                }
                if (decor.getWidth() >= PodUi.dp(context, 900)
                        && decor.getResources().getConfiguration().fontScale <= 1.0f
                        && desktopRow.getOrientation() != LinearLayout.HORIZONTAL)
                    state[0] = "Wide editor must fit the fullscreen condition and its wait on one line";
                View singleTab = decor.findViewWithTag("automation-edit-single");
                View multiTab = decor.findViewWithTag("automation-edit-multi");
                View strip = decor.findViewWithTag("automation-editor-tabs");
                if (Math.abs(singleTab.getWidth() - multiTab.getWidth()) > 1
                        || singleTab.getWidth() + multiTab.getWidth() < strip.getWidth() - PodUi.dp(context, 24))
                    state[0] = "Both tabs must share the full editor strip equally";
                state[1] = sameLine(decor, "automation-connect-app", "automation-connect-wait-app");
                state[2] = sameLine(decor, "automation-connect-recenter", "automation-connect-wait-recenter");
                state[3] = sameLine(decor, "automation-connect-open", "automation-connect-wait-show");
                View actions = decor.findViewWithTag("automation-connect-actions");
                state[4] = String.valueOf(countTagged(actions, "automation-block-divider"));
                TextView note = decor.findViewWithTag("automation-connect-gesture-note");
                state[5] = note != null && note.isShown() ? text(note) : "";
                TextView clear = decor.findViewWithTag("automation-connect-clear");
                state[6] = text(clear);
                View triggerNote = decor.findViewWithTag("automation-connect-note");
                state[7] = triggerNote != null && triggerNote.isShown() && triggerNote.getBackground() == null
                        ? "plain" : "boxed";
                state[8] = decor.findViewWithTag("automation-connect-fan") == null ? "no fan" : "fan";
                TextView skip = decor.findViewWithTag("automation-connect-skip-app");
                state[9] = text(skip);
            });
            capture("unify-947-connect-multi");
            TextView footer = decor.findViewWithTag("automation-connect-note");
            inst.runOnMainSync(() -> {
                check(text(footer).contains("Toolkit skips this run."), "Explain what the connection skips");
                footer.requestRectangleOnScreen(new android.graphics.Rect(0, 0, footer.getWidth(), footer.getHeight()), true);
            });
            inst.waitForIdleSync();
            inst.runOnMainSync(() -> {
                android.graphics.Rect visible = new android.graphics.Rect();
                check(footer.getLocalVisibleRect(visible) && visible.width() == footer.getWidth()
                        && visible.height() == footer.getHeight(), "The whole connection note is readable");
            });
            capture("connect-wait-note");
            inst.runOnMainSync(() -> {
                View top = decor.findViewWithTag("automation-connect-desktop");
                top.requestRectangleOnScreen(new android.graphics.Rect(0, 0, top.getWidth(), top.getHeight()), true);
            });
            for (int i = 0; i < tags.length; i++) check(y[i] > 0, tags[i] + " shows on the Multi-window tab");
            for (int i = 1; i < tags.length; i++)
                check(y[i] > y[i - 1], "Rows in run order: " + tags[i - 1] + " before " + tags[i]);
            check("yes".equals(state[0]) && "yes".equals(state[1]) && "yes".equals(state[2]) && "yes".equals(state[3]),
                    "Each action with another after it has its then wait on its own line: "
                            + state[0] + state[1] + state[2] + state[3]);
            check(Integer.parseInt(state[4]) >= 4, "Faint dividers between the actions: " + state[4]);
            check(PerAppAutomationsActivity.GESTURE_AFTER_CONTROLS.equals(state[5]),
                    "After Window Controls, a grey line says gesture mode waits for it to close: " + state[5]);
            check(PerAppAutomationsActivity.CLEAR_TAB.equals(state[6]), "The red button is Clear this tab: " + state[6]);
            check("plain".equals(state[7]), "The trigger note is a grey line (no tinted box)");
            check("no fan".equals(state[8]), "No fan row on a Pod without a fan");
            check("Skip the app when it is already open".equals(state[9]), "Skip names the app: " + state[9]);
            verifyAppIcon(decor, true);
            verifyInlineChevron(page);
            checkOrderedPicker(page, decor);
            // A Pod with a fan: fan mode last, the same in both modes.
            inst.runOnMainSync(() -> {
                setField(page, "hasFan", true);
                invoke(page, "renderEditor", String.class, null);
            });
            inst.waitForIdleSync();
            int[] fanAt = new int[2];
            String[] fanText = new String[2];
            inst.runOnMainSync(() -> {
                View fan = decor.findViewWithTag("automation-connect-fan");
                View gesture = decor.findViewWithTag("automation-connect-gesture");
                fanAt[0] = fan != null && fan.isShown() ? centerY(fan) : -1;
                fanAt[1] = gesture == null ? -1 : centerY(gesture);
                View block = decor.findViewWithTag("automation-rule-connect-fan");
                fanText[0] = block == null ? "" : allText(block);
                fanText[1] = fan instanceof ViewGroup group && group.getChildCount() > 0 ? allText(fan) : "";
            });
            check(fanAt[0] > fanAt[1] && fanAt[1] > 0, "Fan mode is the last row");
            check(fanText[0].contains(PerAppAutomationsActivity.FAN_SHARED), "It says Same in both modes: " + fanText[0]);
            check(fanText[1].contains("Leave unchanged"), "Unset, it reads Leave unchanged: " + fanText[1]);
            capture("unify-947-connect-fan");
            // App Drawer: an ordinary window, so gesture mode doesn't wait for it (no line).
            inst.runOnMainSync(() -> {
                setField(page, "hasFan", false);
                ConnectAutomation.Modes draft = (ConnectAutomation.Modes) getField(page, "connectDraft");
                setField(page, "connectDraft", draft.with(M, draft.in(M).withOpen(ConnectAutomation.APP_DRAWER)));
                invoke(page, "renderEditor", String.class, null);
            });
            inst.waitForIdleSync();
            String[] drawer = new String[2];
            inst.runOnMainSync(() -> {
                View note = decor.findViewWithTag("automation-connect-gesture-note");
                drawer[0] = note != null && note.isShown() ? "note" : "none";
                drawer[1] = text(decor.findViewWithTag("automation-connect-skip"));
            });
            check("none".equals(drawer[0]), "No hold after the App Drawer");
            check("Skip the App Drawer when an app is already open".equals(drawer[1]),
                     "Skip names the drawer: " + drawer[1]);
            // Single-window: no Go to desktop or Recenter view.
            tap(decor, "automation-edit-single");
            String[] single = new String[3];
            inst.runOnMainSync(() -> {
                single[0] = decor.findViewWithTag("automation-connect-desktop") == null ? "none" : "desktop";
                single[1] = decor.findViewWithTag("automation-connect-recenter") == null ? "none" : "recenter";
                View app = decor.findViewWithTag("automation-connect-app");
                single[2] = app != null && app.isShown() ? "app" : "none";
            });
            check("none".equals(single[0]) && "none".equals(single[1]) && "app".equals(single[2]),
                    "Single-window has no Go to desktop or Recenter view rows");
            capture("unify-947-connect-single");
            inst.runOnMainSync(() -> {
                ConnectAutomation.Modes draft = (ConnectAutomation.Modes) getField(page, "connectDraft");
                setField(page, "connectDraft", draft.with(S, draft.in(S).withApp("")));
                invoke(page, "renderEditor", String.class, null);
            });
            inst.waitForIdleSync();
            verifyAppIcon(decor, false);
            tap(decor, "automation-header-discard");
        } finally {
            inst.runOnMainSync(page::finish);
            inst.waitForIdleSync();
            ConnectAutomation.save(context, connect, ConnectAutomation.DEFAULT_MODES);
        }
    }

    // ---- Cards ----

    private void cards() throws Exception {
        ConnectAutomation.Trigger connect = ConnectAutomation.Trigger.CONNECT;
        check(ConnectAutomation.save(context, connect, ConnectAutomation.DEFAULT_MODES
                .with(M, ConnectAutomation.DEFAULT.withRecenter(true).withOpen(ConnectAutomation.WINDOW_CONTROLS))),
                "A Multi-window display automation");
        check(PerAppAutomationSettings.save(context, APP, PerAppAutomationSettings.load(context)
                        .getOrDefault(APP, PerAppAutomationSettings.DEFAULT),
                PerAppAutomationSettings.DEFAULT.withPosition(WindowPositionRules.CENTER)), "A Multi-window app automation");
        Activity page = open(new Intent(context, PerAppAutomationsActivity.class));
        try {
            View decor = page.getWindow().getDecorView();
            tap(decor, "automation-tab-all");
            Object[] state = new Object[6];
            inst.runOnMainSync(() -> {
                View card = decor.findViewWithTag("automation-connect-card");
                TextView summary = card.findViewWithTag("automation-display-summary");
                TextView status = card.findViewWithTag("automation-display-status");
                state[0] = summary.getCurrentTextColor();
                state[1] = hasBold(summary.getText());
                state[2] = text(summary);
                state[3] = status.getCurrentTextColor();
                TextView disconnect = decor.findViewWithTag("automation-disconnect-card")
                        .findViewWithTag("automation-display-summary");
                state[4] = text(disconnect);
            });
            check((int) state[0] == PerAppAutomationsView.ACTIONS_TEXT && (int) state[3] == PodUi.SECONDARY,
                    "Display card actions are light grey, the status line dimmer");
            check((boolean) state[1], "Labels are bold: " + state[2]);
            check(((String) state[2]).contains("Multi-window: Recenter view"), "Recenter view shows on the card: " + state[2]);
            check(((String) state[4]).startsWith("Show: Preferred widget") || ((String) state[4]).startsWith("Nothing"),
                    "The disconnect card says Show: " + state[4]);
            scrollTo(decor, APP);
            inst.runOnMainSync(() -> {
                View row = savedRow(decor, APP);
                state[0] = row == null ? null : row;
            });
            check(state[0] != null, "The app card shows on All");
            capture("unify-947-cards-all");
            tap(decor, "automation-tab-single");
            scrollTo(decor, APP);
            inst.runOnMainSync(() -> {
                View row = savedRow(decor, APP);
                state[0] = row == null ? -1f : row.getAlpha();
                state[1] = row == null ? "" : allText(row);
                View trigger = decor.findViewWithTag("automation-connect-card");
                state[2] = trigger.getAlpha();
            });
            check((float) state[0] > 0f && (float) state[0] < 0.9f
                            && ((String) state[1]).contains("Set for Multi-window only"),
                    "On the Single-window tab the Multi-window app automation shows dimmed and says so: " + state[1]);
            check((float) state[2] < 0.9f, "As does the display automation");
            capture("unify-947-cards-single");
            inst.runOnMainSync(() -> {
                EditTextHolder.set(decor, "ch");
            });
            inst.waitForIdleSync();
            inst.runOnMainSync(() -> state[3] = savedRow(decor, APP) == null ? "hidden" : "shown");
            check("hidden".equals(state[3]), "Searching leaves the dimmed cards out");
        } finally {
            inst.runOnMainSync(page::finish);
            inst.waitForIdleSync();
            ConnectAutomation.save(context, connect, ConnectAutomation.DEFAULT_MODES);
        }
    }

    // ---- The app editor ----

    private void appEditor() throws Exception {
        check(PerAppAutomationSettings.save(context, APP, PerAppAutomationSettings.load(context)
                        .getOrDefault(APP, PerAppAutomationSettings.DEFAULT),
                PerAppAutomationSettings.DEFAULT.withOpen(PerAppAutomationSettings.OPEN_FULLSCREEN).withWaitOpen(4)),
                "An app automation that goes fullscreen when it opens");
        Activity page = open(new Intent(context, PerAppAutomationsActivity.class)
                .putExtra(PerAppAutomationsActivity.EXTRA_PACKAGE, APP));
        try {
            View decor = page.getWindow().getDecorView();
            tap(decor, "automation-edit-multi");
            String[] state = new String[3];
            inst.runOnMainSync(() -> {
                View value = decor.findViewWithTag("automation-open-value");
                state[0] = value == null ? "" : allText(value);
                state[1] = decor.findViewWithTag("automation-wait-between") == null ? "none" : "between";
                View wait = decor.findViewWithTag("automation-wait-open");
                state[2] = wait != null && wait.isShown() ? "wait" : "none";
            });
            check(state[0].contains("Make it fullscreen"), "When it opens shows Make it fullscreen: " + state[0]);
            check("none".equals(state[1]), "No wait between fullscreen and recenter");
            check("wait".equals(state[2]), "When it opens keeps its own wait");
            capture("unify-947-app-multi");
            checkCompanionPicker(page, decor);
        } finally {
            inst.runOnMainSync(page::finish);
            inst.waitForIdleSync();
        }
    }

    private View orderedPicker() {
        for (View root : android.view.inspector.WindowInspector.getGlobalWindowViews()) {
            View found = root.findViewWithTag("ordered-app-picker");
            if (found != null && found.isShown()) return found;
        }
        return null;
    }

    private void checkCompanionPicker(Activity page, View decor) throws Exception {
        List<String> eligible = new ArrayList<>();
        for (LauncherAppPicker.App app : LauncherAppPicker.installedLaunchers(context.getPackageManager(), 0))
            if (!APP.equals(app.packageName()) && CompanionApps.subject(app.packageName())) eligible.add(app.packageName());
        check(eligible.size() >= 5, "Five launchable companions on the named AVD");
        String a = eligible.get(0), b = eligible.get(1);
        // Omit the earlier fullscreen action in this draft; the original saved rule is restored by the fixture.
        inst.runOnMainSync(() -> {
            setField(page,"draft",PerAppAutomationSettings.DEFAULT);
            invoke(page,"renderEditor",String.class,null);
        });
        inst.waitForIdleSync();
        inst.runOnMainSync(() -> {
            ViewGroup summary = decor.findViewWithTag("automation-companion-apps");
            summary.getChildAt(0).performClick();
        });
        inst.waitForIdleSync();
        inst.runOnMainSync(() -> {
            var parent = (android.app.AlertDialog)getField(page, "connectAppsDialog");
            parent.getWindow().getDecorView().findViewWithTag("automation-connect-app-add").performClick();
        });
        inst.waitForIdleSync();
        inst.runOnMainSync(() -> {
            View picker = orderedPicker();
            check(picker != null && picker.findViewWithTag("group-app-" + APP) == null,
                    "Add apps excludes the trigger itself");
            View first = picker.findViewWithTag("group-app-" + a), second = picker.findViewWithTag("group-app-" + b);
            first.performClick(); second.performClick();
            check(first.isSelected() && second.isSelected() && picker.isShown(), "Two choices in one picker visit");
            first.performClick();
            check(!first.isSelected() && text(picker.findViewWithTag("ordered-app-count")).contains("1 of 5"),
                    "Tapping a checked app removes it and frees a slot");
            first.performClick();
            for (int i = 2; i < 5; i++) picker.findViewWithTag("group-app-" + eligible.get(i)).performClick();
            check(text(picker.findViewWithTag("ordered-app-count")).contains("5 of 5"), "Count visible at the cap");
            if (eligible.size() > 5) check(!picker.findViewWithTag("group-app-" + eligible.get(5)).isEnabled(),
                    "Unchecked apps disabled at the limit");
        });
        capture("companion-add-1011");
        inst.runOnMainSync(() -> orderedPicker().findViewWithTag("group-app-done").performClick());
        inst.waitForIdleSync();
        inst.runOnMainSync(() -> {
            var draft = (PerAppAutomationSettings.Rule)getField(page,"draft");
            check(draft.companions().size() == 5 && draft.companions().subList(0,2).equals(List.of(b,a)),
                    "Done preserves tap order, and a reselected app moves to the end");
            var dialog = (android.app.AlertDialog)getField(page,"connectAppsDialog");
            check(dialog.isShowing(), "Return to the ordered companion list on Done");
        });
        capture("companion-list-1011");
        inst.runOnMainSync(() -> {
            var dialog = (android.app.AlertDialog)getField(page,"connectAppsDialog");
            dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick();
        });
        inst.waitForIdleSync();
        inst.runOnMainSync(() -> {
            View summary = decor.findViewWithTag("automation-companion-apps");
            summary.requestRectangleOnScreen(new android.graphics.Rect(0,0,summary.getWidth(),summary.getHeight()),true);
        });
        capture("companion-editor-1011");
        tap(decor,"automation-edit-single");
        check(decor.findViewWithTag("automation-companion-apps")==null,"Companions only appear on Multi-window");
    }

    // ---- Helpers ----

    /** Types into the list's search field. */
    private static final class EditTextHolder {
        static void set(View decor, String text) {
            View search = findSearch(decor);
            if (!(search instanceof android.widget.EditText field)) throw new AssertionError("No search field");
            field.setText(text);
        }

        private static View findSearch(View node) {
            if (node instanceof android.widget.EditText field && field.isShown()) return field;
            if (node instanceof ViewGroup group) {
                for (int i = 0; i < group.getChildCount(); i++) {
                    View found = findSearch(group.getChildAt(i));
                    if (found != null) return found;
                }
            }
            return null;
        }
    }

    private Map<String, Object> snapshot(SharedPreferences store) {
        Map<String, Object> kept = new HashMap<>();
        List<String> keys = new ArrayList<>(List.of(PerAppAutomationSettings.OPEN_ACTIONS,
                PerAppAutomationSettings.WAIT_BETWEEN, PerAppAutomationSettings.WAIT_OPEN,
                PerAppAutomationSettings.ORDER_MIGRATED, PerAppAutomationSettings.TURNED_OFF,
                PerAppAutomationSettings.LAST_TRIGGERED, AutomationNames.APP_NAMES));
        for (ConnectAutomation.Trigger trigger : ConnectAutomation.Trigger.values()) {
            for (String suffix : List.of(ConnectAutomation.K_OPEN, ConnectAutomation.K_GESTURE, ConnectAutomation.K_APP,
                    ConnectAutomation.K_SKIP, ConnectAutomation.K_WAIT, ConnectAutomation.K_WAIT_GESTURE,
                    ConnectAutomation.K_WAIT_APP, ConnectAutomation.K_WAIT_SHOW)) {
                keys.add(trigger.key(suffix));
                keys.add(trigger.key(suffix, M));
            }
            for (String suffix : List.of(ConnectAutomation.K_ON, ConnectAutomation.K_DESKTOP, ConnectAutomation.K_RECENTER,
                    ConnectAutomation.K_WAIT_DESKTOP, ConnectAutomation.K_WAIT_RECENTER, ConnectAutomation.K_FAN,
                    AutomationNames.K_NAME))
                keys.add(trigger.key(suffix));
        }
        for (String key : keys) {
            // Typed reads only (no whole-store read): settings code's rule.
            Object value = null;
            if (!store.contains(key)) value = null;
            else {
                try { value = store.getInt(key, 0); } catch (ClassCastException notInt) {
                    try { value = store.getBoolean(key, false); } catch (ClassCastException notBoolean) {
                        try { value = store.getString(key, null); } catch (ClassCastException notString) {
                            try { value = store.getStringSet(key, null); } catch (ClassCastException notSet) {
                                value = store.getLong(key, 0L);
                            }
                        }
                    }
                }
            }
            kept.put(key, value);
        }
        return kept;
    }

    @SuppressWarnings("unchecked")
    private void restore(SharedPreferences store, Map<String, Object> kept) {
        SharedPreferences.Editor edit = store.edit();
        kept.forEach((key, value) -> {
            if (value == null) edit.remove(key);
            else if (value instanceof Integer number) edit.putInt(key, number);
            else if (value instanceof Boolean flag) edit.putBoolean(key, flag);
            else if (value instanceof String string) edit.putString(key, string);
            else if (value instanceof Set<?> set) edit.putStringSet(key, (Set<String>) set);
            else if (value instanceof Long number) edit.putLong(key, number);
        });
        edit.commit();
    }

    private Activity open(Intent intent) {
        Activity page = inst.startActivitySync(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        inst.waitForIdleSync();
        return page;
    }

    private void tap(View decor, String tag) {
        inst.runOnMainSync(() -> {
            View view = decor.findViewWithTag(tag);
            if (view == null) throw new AssertionError("Missing " + tag);
            view.performClick();
        });
        inst.waitForIdleSync();
    }

    /** Scrolls the rule list to {@code pkg}'s card (portrait puts the display cards above it). */
    private void scrollTo(View decor, String pkg) {
        inst.runOnMainSync(() -> {
            AutomationRuleList list = decor.findViewWithTag("automation-rule-list");
            if (list == null) return;
            try {
                java.lang.reflect.Field items = AutomationRuleList.class.getDeclaredField("items");
                items.setAccessible(true);
                List<?> all = (List<?>) items.get(list);
                for (int i = 0; i < all.size(); i++)
                    if (((AutomationRuleList.Item) all.get(i)).pkg().equals(pkg))
                        list.setSelection(i + list.getNumColumns());
            } catch (ReflectiveOperationException failure) {
                throw new AssertionError(failure);
            }
        });
        inst.waitForIdleSync();
    }

    private static View savedRow(View node, String pkg) {
        if (node instanceof PerAppAutomationsView.SavedRuleRow row && pkg.equals(row.boundPackage) && row.isShown())
            return row;
        if (node instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = savedRow(group.getChildAt(i), pkg);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static int countTagged(View node, String tag) {
        if (node == null) return 0;
        int count = tag.equals(node.getTag()) && node.getVisibility() == View.VISIBLE ? 1 : 0;
        if (node instanceof ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++) count += countTagged(group.getChildAt(i), tag);
        return count;
    }

    private void verifyInlineChevron(Activity page) {
        boolean[] aligned = {false};
        inst.runOnMainSync(() -> {
            PodUi.Selector selector = new PodUi.Selector(page,"App to open",null);
            selector.useInlineValue(0);
            TextView value = (TextView)selector.getChildAt(0);
            value.setText("");
            int width = PodUi.dp(page,120), height = PodUi.dp(page,48);
            int[] sides = {0,0};
            for (int i = 0; i < 2; i++) {
                int direction = i == 0 ? View.LAYOUT_DIRECTION_LTR : View.LAYOUT_DIRECTION_RTL;
                selector.setLayoutDirection(direction);
                value.setLayoutDirection(direction);
                selector.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY));
                selector.layout(0,0,width,height);
                value.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY));
                value.layout(0,0,width,height);
                android.graphics.Bitmap image=android.graphics.Bitmap.createBitmap(width,height,android.graphics.Bitmap.Config.ARGB_8888);
                value.draw(new android.graphics.Canvas(image));
                try {
                    for(int y=0;y<height;y++) for(int x=0;x<width;x++) {
                        int pixel=image.getPixel(x,y);
                        if(android.graphics.Color.alpha(pixel)>32 && android.graphics.Color.green(pixel)>170
                                && android.graphics.Color.red(pixel)<150) sides[i] += x>width/2 ? 1 : -1;
                    }
                } finally { image.recycle(); }
            }
            aligned[0]=sides[0]>0 && sides[1]<0;
        });
        check(aligned[0],"Inline chevron stays opposite the leading app icon in both layout directions");
    }

    private void verifyAppIcon(View decor, boolean selected) {
        boolean[] valid = {false};
        inst.runOnMainSync(() -> {
            android.view.ViewGroup selector = decor.findViewWithTag("automation-connect-app");
            TextView value = (TextView)selector.getChildAt(0);
            android.graphics.drawable.Drawable icon = value.getCompoundDrawablesRelative()[0];
            int size = PodUi.dp(context,20);
            valid[0] = selected ? icon != null && icon.getBounds().width()==size && icon.getBounds().height()==size
                    && value.getCompoundDrawablePadding()==PodUi.dp(context,6) && value.isFocusable()
                    && value.isClickable() && value.getHeight()>=PodUi.dp(context,48)
                    : icon==null && "Leave unchanged".contentEquals(value.getText());
        });
        check(valid[0],selected ? "Selected app icon precedes its name in one 48 dp target" : "Leave unchanged is text-only");
    }

    private static String sameLine(View decor, String rowTag, String chipTag) {
        View row = decor.findViewWithTag(rowTag), chip = decor.findViewWithTag(chipTag);
        if (row == null || chip == null || !row.isShown() || !chip.isShown()) return "missing " + chipTag;
        return Math.abs(centerY(row) - centerY(chip)) <= Math.max(row.getHeight(), chip.getHeight()) / 2
                && screenX(chip) > screenX(row) ? "yes" : "off-line " + chipTag;
    }

    private static boolean hasBold(CharSequence text) {
        if (!(text instanceof Spanned spanned)) return false;
        for (StyleSpan span : spanned.getSpans(0, spanned.length(), StyleSpan.class))
            if (span.getStyle() == android.graphics.Typeface.BOLD) return true;
        return false;
    }

    private static String allText(View node) {
        StringBuilder out = new StringBuilder();
        collect(node, out);
        return out.toString().replace(NBSP, ' ');
    }

    private static void collect(View node, StringBuilder out) {
        if (node instanceof TextView text && text.isShown()) out.append(text.getText()).append(' ');
        if (node instanceof ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++) collect(group.getChildAt(i), out);
    }

    private static String text(View view) {
        return view instanceof TextView label ? label.getText().toString().replace(NBSP, ' ') : null;
    }

    private static int centerY(View view) {
        int[] at = new int[2];
        view.getLocationOnScreen(at);
        return at[1] + view.getHeight() / 2;
    }

    private static int screenX(View view) {
        int[] at = new int[2];
        view.getLocationOnScreen(at);
        return at[0];
    }

    private static Object getField(Object owner, String name) {
        try {
            java.lang.reflect.Field field = owner.getClass().getDeclaredField(name);
            field.setAccessible(true);
            return field.get(owner);
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError(failure);
        }
    }

    private static void setField(Object owner, String name, Object value) {
        try {
            java.lang.reflect.Field field = owner.getClass().getDeclaredField(name);
            field.setAccessible(true);
            field.set(owner, value);
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError(failure);
        }
    }

    private static void invoke(Object owner, String name, Class<?> type, Object argument) {
        try {
            java.lang.reflect.Method method = owner.getClass().getDeclaredMethod(name, type);
            method.setAccessible(true);
            method.invoke(owner, argument);
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError(failure);
        }
    }

    private static void selectAppAction(Activity page, int rowIndex, String action) {
        var dialog = (android.app.AlertDialog) getField(page, "connectAppsDialog");
        View decor = dialog.getWindow().getDecorView();
        ViewGroup row = decor.findViewWithTag(rowIndex == 0 ? PerAppAutomationsActivity.CONNECT_POPUP_FIRST
                : PerAppAutomationsActivity.connectAppTag(rowIndex));
        if (!row.isFocusable() || row.getHeight() < PodUi.dp(page,48) || !row.performClick())
            throw new AssertionError("The full app row must open its actions");
        var menu = (android.widget.PopupWindow) getField(page, "cardMenu");
        if (menu == null || !menu.isShowing()) throw new AssertionError("The app actions must be visible");
        ArrayList<View> matches = new ArrayList<>();
        menu.getContentView().findViewsWithText(matches, action, View.FIND_VIEWS_WITH_TEXT);
        for (View match : matches) {
            if (match instanceof TextView item && action.contentEquals(item.getText())
                    && item.isEnabled() && item.isShown() && item.performClick()) return;
        }
        throw new AssertionError("Missing picker action " + action + " for row " + rowIndex);
    }

    private void checkOrderedPicker(Activity page, View decor) throws Exception {
        var original = (ConnectAutomation.Modes) getField(page, "connectDraft");
        java.util.LinkedHashSet<String> packages = new java.util.LinkedHashSet<>();
        packages.add(APP);
        Intent launcher = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        for (android.content.pm.ResolveInfo info : context.getPackageManager().queryIntentActivities(launcher, 0)) {
            if (!context.getPackageName().equals(info.activityInfo.packageName)) packages.add(info.activityInfo.packageName);
            if (packages.size() == ConnectAutomation.MAX_APPS) break;
        }
        check(packages.size() == ConnectAutomation.MAX_APPS, "Six launcher apps for the ordered picker");
        List<String> chosen = List.copyOf(packages);
        try {
            inst.runOnMainSync(() -> {
                setField(page, "connectDraft", original.with(M, original.in(M).withApps(chosen)));
                invoke(page, "renderEditor", String.class, null);
            });
            inst.waitForIdleSync();
            inst.runOnMainSync(() -> {
                ViewGroup summary = decor.findViewWithTag("automation-connect-app");
                TextView value = (TextView) summary.getChildAt(0);
                String display = text(value);
                check(display.endsWith("+4 more") || display.endsWith("+5 more"),
                        "Six apps show one or two names and their omitted count: " + display);
                check(value.getLineCount() <= 2 && value.isClickable() && value.isFocusable()
                        && value.getHeight() >= PodUi.dp(context, 48), "Compact focusable Open apps summary");
                var spans = value.getText() instanceof android.text.Spanned rich
                        ? rich.getSpans(0, rich.length(), android.text.style.ImageSpan.class)
                        : new android.text.style.ImageSpan[0];
                check(spans.length == (display.endsWith("+4 more") ? 1 : 0),
                        "Each visible name has its own icon and the count has none");
                if (spans.length == 1) {
                    android.text.Spanned rich = (android.text.Spanned) value.getText();
                    int second = display.indexOf(", ") + 2;
                    check(rich.getSpanStart(spans[0]) == second && spans[0].getDrawable().getBounds().height()
                            == PodUi.dp(context,20), "The second 20 dp icon precedes the second app name");
                    var baseMetrics = value.getPaint().getFontMetricsInt();
                    var spanMetrics = new android.graphics.Paint.FontMetricsInt();
                    spans[0].getSize(value.getPaint(), rich, rich.getSpanStart(spans[0]),
                            rich.getSpanEnd(spans[0]), spanMetrics);
                    check(Math.abs((spanMetrics.ascent + spanMetrics.descent)
                            - (baseMetrics.ascent + baseMetrics.descent)) <= 1,
                            "The inline icon preserves the app names' baseline");
                }
                check(decor.findViewWithTag("automation-connect-app-6") == null
                        && decor.findViewWithTag("automation-connect-app-add") == null,
                        "The main editor contains only one app selector");
                var paint = value.getPaint();
                List<String> names = List.of("One", "Two", "Three", "Four", "Five");
                check("One, Two +3 more".equals(PerAppAutomationsActivity.appsSummary(names, 10000f, paint, PodUi.dp(context,26)).text())
                        && "One".equals(PerAppAutomationsActivity.appsSummary(names.subList(0, 1), 10000f, paint, PodUi.dp(context,26)).text())
                        && "One, Two".equals(PerAppAutomationsActivity.appsSummary(names.subList(0, 2), 10000f, paint, PodUi.dp(context,26)).text()),
                        "The suffix counts only the hidden app names");
                check(PerAppAutomationsActivity.appsSummary(List.of("Very long first app label", "Two", "Three"),
                        paint.measureText("Very… +2 more"), paint, PodUi.dp(context,26)).text().endsWith("… +2 more"), "Long names keep the suffix");
                value.requestRectangleOnScreen(new android.graphics.Rect(0, 0, value.getWidth(), value.getHeight()), true);
            });
            capture("ordered-apps-1010");
            inst.runOnMainSync(() -> ((ViewGroup) decor.findViewWithTag("automation-connect-app")).getChildAt(0).performClick());
            inst.waitForIdleSync();
            inst.runOnMainSync(() -> {
                var dialog = (android.app.AlertDialog) getField(page, "connectAppsDialog");
                check(dialog != null && dialog.isShowing(), "One tap opens the ordered picker");
                View body = dialog.getWindow().getDecorView();
                TextView count = body.findViewWithTag("automation-connect-app-count");
                View add = body.findViewWithTag("automation-connect-app-add");
                check(text(count).equals("6 of 6 apps") && !add.isEnabled(), "The seventh choice is disabled at six");
                check(body.findViewWithTag("automation-connect-app-6") != null, "Picker lists all six selected apps");
                check(dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).isShown(), "Done stays accessible");
            });
            capture("ordered-picker-1010");
            var choose = page.getClass().getDeclaredMethod("chooseConnectApp", int.class, String.class);
            choose.setAccessible(true);
            inst.runOnMainSync(() -> {
                try {
                    selectAppAction(page, 5, "Move up");
                    choose.invoke(page, 1, chosen.get(0));
                    var draft = (ConnectAutomation.Modes) getField(page, "connectDraft");
                    check(draft.in(M).apps().size() == 6 && draft.in(M).apps().get(4).equals(chosen.get(5)),
                            "Reorder persists in draft; duplicate selection leaves it unchanged");
                } catch (ReflectiveOperationException error) { throw new AssertionError(error); }
            });
            inst.waitForIdleSync();
            inst.runOnMainSync(() -> {
                    selectAppAction(page, 4, "Remove");
                    var dialog = (android.app.AlertDialog) getField(page, "connectAppsDialog");
                    check(dialog.isShowing() && dialog.getWindow().getDecorView()
                            .findViewWithTag("automation-connect-app-add").isEnabled(), "Removing one enables Add in the picker");
                    dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick();
            });
            inst.waitForIdleSync();
            inst.runOnMainSync(() -> {
                ViewGroup summary = decor.findViewWithTag("automation-connect-app");
                String display = text((TextView) summary.getChildAt(0));
                check(getField(page, "connectAppsDialog") == null
                        && (display.endsWith("+3 more") || display.endsWith("+4 more")),
                        "Done returns to the updated five-app editor");
            });
        } finally {
            inst.runOnMainSync(() -> {
                var dialog = (android.app.AlertDialog) getField(page, "connectAppsDialog");
                if (dialog != null) dialog.dismiss();
                setField(page, "connectDraft", original);
                invoke(page, "renderEditor", String.class, null);
            });
        }
    }

    private void capture(String name) throws java.io.IOException {
        inst.waitForIdleSync();
        android.os.SystemClock.sleep(360L);
        Bitmap image = inst.getUiAutomation().takeScreenshot();
        if (image == null) return;
        int width = context.getResources().getDisplayMetrics().widthPixels;
        try (java.io.FileOutputStream out = new java.io.FileOutputStream(
                new java.io.File(context.getExternalFilesDir(null), name + "-" + width + ".png"))) {
            image.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
    }
}
