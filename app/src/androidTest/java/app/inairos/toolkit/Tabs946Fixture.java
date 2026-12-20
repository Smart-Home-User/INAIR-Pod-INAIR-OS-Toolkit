package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A window-mode tab with no automations keeps the list's tabs (945 showed the first-use screen and hid
 * them); 945's "• Now" on the tabs read like "the tab you're on", so the editor says which mode INAIR is in instead,
 * on the other mode's tab; the disconnect card has the other cards' ⋮; card menu rows are never cut off.
 */
final class Tabs946Fixture {
    private static final char NBSP = (char) 0xa0;
    private static final String MULTI_APP = "com.android.chrome";
    private final Instrumentation inst;
    private final Context context;
    private int checks;

    private Tabs946Fixture(Instrumentation inst) {
        this.inst = inst;
        this.context = inst.getTargetContext();
    }

    static int run(Instrumentation inst) throws Exception {
        Tabs946Fixture fixture = new Tabs946Fixture(inst);
        fixture.noteText();
        Context context = fixture.context;
        Map<String, PerAppAutomationSettings.Rule> before = PerAppAutomationSettings.load(context);
        SharedPreferences store = context.getSharedPreferences(PerAppAutomationSettings.STORE, Context.MODE_PRIVATE);
        Map<String, Set<String>> kept = new HashMap<>();
        for (String key : List.of(PerAppAutomationSettings.TURNED_OFF, PerAppAutomationSettings.LAST_TRIGGERED,
                AutomationNames.APP_NAMES)) kept.put(key, store.getStringSet(key, null));
        try {
            // Only a Multi-window automation, so the Single-window tab is empty.
            before.forEach((pkg, rule) -> fixture.check(PerAppAutomationSettings.save(context, pkg, rule,
                    PerAppAutomationSettings.DEFAULT), "Set aside " + pkg));
            fixture.check(PerAppAutomationSettings.save(context, MULTI_APP, PerAppAutomationSettings.DEFAULT,
                    PerAppAutomationSettings.DEFAULT.withPosition(WindowPositionRules.CENTER)),
                    "Seed one Multi-window automation");
            fixture.emptyTab();
            fixture.editorNote();
            fixture.disconnectMenu();
            fixture.menuRows();
        } finally {
            Map<String, PerAppAutomationSettings.Rule> now = PerAppAutomationSettings.load(context);
            java.util.Set<String> packages = new java.util.HashSet<>(now.keySet());
            packages.addAll(before.keySet());
            for (String pkg : packages)
                PerAppAutomationSettings.save(context, pkg, now.getOrDefault(pkg, PerAppAutomationSettings.DEFAULT),
                        before.getOrDefault(pkg, PerAppAutomationSettings.DEFAULT));
            SharedPreferences.Editor edit = store.edit();
            kept.forEach(edit::putStringSet);  // a null set removes the key
            edit.commit();
        }
        return fixture.checks;
    }

    private void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        checks++;
    }

    private void noteText() {
        check("INAIR is in Single-window now. These actions run in Multi-window.".equals(
                        PerAppAutomationsActivity.modeNote(PerAppAutomationSettings.SINGLE))
                        && "INAIR is in Multi-window now. These actions run in Single-window.".equals(
                        PerAppAutomationsActivity.modeNote(PerAppAutomationSettings.MULTI)),
                "The note names INAIR's mode and the tab's");
    }

    // ---- An empty tab keeps the list, its tabs and the display cards ----

    private void emptyTab() throws Exception {
        Activity page = open(new Intent(context, PerAppAutomationsActivity.class));
        try {
            View decor = page.getWindow().getDecorView();
            tap(decor, "automation-tab-single");
            // The App groups section makes the header taller; in portrait the card is just below the first
            // screen, so check the heading first and then scroll the card into view.
            boolean[] headingFirst = new boolean[1];
            inst.runOnMainSync(() -> {
                View heading = decor.findViewWithTag("automation-apps-heading");
                headingFirst[0] = heading != null && heading.isShown();
            });
            scrollToApp(decor);
            String[] state = new String[6];
            inst.runOnMainSync(() -> {
                View tabs = decor.findViewWithTag("automation-list-tabs");
                state[0] = tabs != null && tabs.isShown() ? "tabs" : "none";
                View empty = decor.findViewWithTag("automation-empty-state");
                state[1] = empty != null && empty.isShown() ? "first-use" : "list";
                // The Multi-window rule shows dimmed ("Set for Multi-window only") instead of the
                // "No Single-window app automations." message.
                View card = dimCard(decor);
                state[2] = dimCards(decor).contains(MULTI_APP) && card != null && card.isShown() && card.getAlpha() < 0.9f
                        && findText(card, "Set for Multi-window only") != null ? "dimmed" : "none";
                View display = decor.findViewWithTag("automation-display-section");
                state[3] = card != null && display != null
                        && screenY(card) >= screenY(display) + display.getHeight() - PodUi.dp(context, 2)
                        ? "below" : "covered";
                state[4] = headingFirst[0] ? "heading" : "none";
                View add = decor.findViewWithTag("automation-list-actions");
                state[5] = add != null && add.isShown() ? "add" : "none";
            });
            check("tabs".equals(state[0]), "An empty Single-window tab keeps the list's tabs");
            check("list".equals(state[1]), "It isn't the first-use screen");
            check("dimmed".equals(state[2]), "947: the other mode's automation shows dimmed and says so");
            check("below".equals(state[3]), "It sits below the display cards");
            check("heading".equals(state[4]), "The When an app opens heading stays");
            check("add".equals(state[5]), "Add automation and Manage defaults stay");
            capture("tabs-946-empty-single");
            tap(decor, "automation-tab-multi");
            inst.runOnMainSync(() -> {
                state[0] = visibleCards(decor);
                state[1] = text(decor.findViewWithTag("automation-tab-single"));
                state[2] = text(decor.findViewWithTag("automation-tab-multi"));
            });
            check(state[0].contains(MULTI_APP), "The Multi-window tab lists the automation");
            check("Single-window".equals(state[1]) && "Multi-window".equals(state[2]),
                    "The list tabs are just the mode names: " + state[1] + " / " + state[2]);
        } finally {
            inst.runOnMainSync(page::finish);
            inst.waitForIdleSync();
        }
    }

    // ---- The editor says which mode INAIR is in, on the other mode's tab ----

    private void editorNote() throws Exception {
        Activity page = open(new Intent(context, PerAppAutomationsActivity.class));
        try {
            View decor = page.getWindow().getDecorView();
            android.os.SystemClock.sleep(500);  // the page's own window-mode read has finished
            inst.runOnMainSync(() -> invokeSwitch(page, MULTI_APP));
            inst.waitForIdleSync();
            String[] state = new String[6];
            inst.runOnMainSync(() -> {
                View multi = decor.findViewWithTag("automation-edit-multi");
                state[0] = multi != null && multi.isSelected() ? "multi" : "other";
                setWindowMode(page, ExternalShortcutPolicy.SINGLE);
            });
            inst.waitForIdleSync();  // the note is laid out before it is measured
            inst.runOnMainSync(() -> {
                TextView note = decor.findViewWithTag("automation-mode-note");
                state[1] = note != null && note.isShown() ? text(note) : "hidden";
                View tabs = decor.findViewWithTag("automation-editor-tabs");
                state[2] = note != null && tabs != null && screenY(note) >= screenY(tabs) + tabs.getHeight()
                        && Math.abs(screenX(note) - screenX(tabs)) <= PodUi.dp(context, 2) ? "under" : "elsewhere";
                state[3] = text(decor.findViewWithTag("automation-edit-single"));
                state[4] = text(decor.findViewWithTag("automation-edit-multi"));
            });
            check("multi".equals(state[0]), "A Multi-window-only automation opens on its tab from All");
            check(PerAppAutomationsActivity.modeNote(PerAppAutomationSettings.SINGLE).equals(state[1]),
                    "On the other mode's tab the note says which mode INAIR is in: " + state[1]);
            check("under".equals(state[2]), "The note sits under the tabs, lined up with them");
            check("Single-window".equals(state[3]) && "Multi-window".equals(state[4]),
                    "The editor tabs are just the mode names: " + state[3] + " / " + state[4]);
            capture("tabs-946-note");
            tap(decor, "automation-edit-single");
            inst.runOnMainSync(() -> {
                TextView note = decor.findViewWithTag("automation-mode-note");
                state[0] = note != null && note.isShown() ? "shown" : "hidden";
                setWindowMode(page, -1);
                TextView unknown = decor.findViewWithTag("automation-mode-note");
                state[1] = unknown != null && unknown.isShown() ? "shown" : "hidden";
            });
            check("hidden".equals(state[0]), "No note on the tab of the mode INAIR is in");
            tap(decor, "automation-edit-multi");
            inst.runOnMainSync(() -> {
                TextView note = decor.findViewWithTag("automation-mode-note");
                state[0] = note != null && note.isShown() ? "shown" : "hidden";
            });
            check("hidden".equals(state[0]), "No note while INAIR's mode isn't known");
        } finally {
            inst.runOnMainSync(page::finish);
            inst.waitForIdleSync();
        }
    }

    // ---- The disconnect card's ⋮ ----

    private void disconnectMenu() throws Exception {
        Activity page = open(new Intent(context, PerAppAutomationsActivity.class));
        Instrumentation.ActivityMonitor monitor = inst.addMonitor(WidgetDeckSettingsActivity.class.getName(), null, true);
        try {
            View decor = page.getWindow().getDecorView();
            int[] state = new int[4];
            inst.runOnMainSync(() -> {
                View card = decor.findViewWithTag("automation-disconnect-card");
                View more = card.findViewWithTag("automation-disconnect-more");
                View connect = decor.findViewWithTag("automation-connect-card");
                View connectMore = connect.findViewWithTag("automation-connect-more");
                state[0] = more != null && more.isShown() ? 1 : 0;
                state[1] = more == null ? 0 : more.getHeight() >= PodUi.dp(context, 48) ? 1 : 0;
                // Its ⋮ sits where the other cards' ⋮ does.
                state[2] = more == null ? 0 : Math.abs((screenX(card) + card.getWidth() - screenX(more) - more.getWidth())
                        - (screenX(connect) + connect.getWidth() - screenX(connectMore) - connectMore.getWidth()))
                        <= PodUi.dp(context, 1) ? 1 : 0;
                state[3] = more != null && more.performClick() ? 1 : 0;
            });
            inst.waitForIdleSync();
            check(state[0] == 1 && state[1] == 1, "The disconnect card has a ⋮ with a 48 dp target");
            check(state[2] == 1, "Its ⋮ lines up with the other cards'");
            check(state[3] == 1, "Tap the ⋮");
            View menu = menu();
            String[] text = new String[2];
            inst.runOnMainSync(() -> {
                text[0] = text(menu.findViewWithTag("automation-menu-title"));
                View row = menu.findViewWithTag("automation-menu-widget-deck");
                text[1] = text(row);
            });
            check("When an external display disconnects".equals(text[0]), "The menu names the automation: " + text[0]);
            check("Change in Widget Deck".equals(text[1]), "It offers Change in Widget Deck: " + text[1]);
            capture("tabs-946-disconnect-menu");
            inst.runOnMainSync(() -> menu.findViewWithTag("automation-menu-widget-deck").performClick());
            inst.waitForIdleSync();
            check(inst.checkMonitorHit(monitor, 1), "It opens Widget Deck settings");
            boolean[] targets = new boolean[2];
            inst.runOnMainSync(() -> {
                View card = decor.findViewWithTag("automation-disconnect-card");
                View change = card.findViewWithTag("automation-disconnect-change");
                View more = card.findViewWithTag("automation-disconnect-more");
                targets[0] = !card.isClickable() && !card.isLongClickable() && !card.isFocusable()
                        && !card.getBackground().isStateful();
                targets[1] = change != null && change.isClickable() && change.isFocusable()
                        && change.getBackground().isStateful() && more.isClickable() && more.isFocusable();
            });
            check(targets[0], "The disconnect card body has no hover, click or focus action");
            check(targets[1], "Change and More have independent action targets");
            inst.runOnMainSync(() -> decor.findViewWithTag("automation-disconnect-more").performLongClick());
            inst.waitForIdleSync();
            check(menu() != null, "A long press on More opens the menu too");
            dismissMenu(page);
            Instrumentation.ActivityMonitor changeMonitor = inst.addMonitor(WidgetDeckSettingsActivity.class.getName(), null, true);
            try {
                tap(decor, "automation-disconnect-change");
                check(inst.checkMonitorHit(changeMonitor, 1), "Change opens Widget Deck settings");
            } finally {
                inst.removeMonitor(changeMonitor);
            }
        } finally {
            inst.removeMonitor(monitor);
            inst.runOnMainSync(page::finish);
            inst.waitForIdleSync();
        }
    }

    // ---- Card menu rows are never cut off ----

    private void menuRows() throws Exception {
        Activity page = open(new Intent(context, PerAppAutomationsActivity.class));
        try {
            View decor = page.getWindow().getDecorView();
            scrollToApp(decor);
            boolean[] opened = new boolean[1];
            inst.runOnMainSync(() -> {
                View row = savedRow(decor, MULTI_APP);
                View more = row == null ? null : row.findViewWithTag("automation-rule-more");
                opened[0] = more != null && more.performClick();
            });
            inst.waitForIdleSync();
            check(opened[0], "Open the app card's ⋮");
            View menu = menu();
            String[] cut = new String[1];
            int[] rows = new int[1];
            inst.runOnMainSync(() -> {
                ViewGroup list = (ViewGroup) menu;
                for (int i = 0; i < list.getChildCount(); i++) {
                    if (!(list.getChildAt(i) instanceof TextView row) || "automation-menu-title".equals(row.getTag())) continue;
                    rows[0]++;
                    String label = row.getText().toString();
                    float need = row.getPaint().measureText(label);
                    int room = row.getWidth() - row.getTotalPaddingStart() - row.getTotalPaddingEnd();
                    android.text.Layout layout = row.getLayout();
                    if (need > room || layout == null || layout.getEllipsisCount(0) > 0)
                        cut[0] = label + " (needs " + Math.round(need) + " px, has " + room + ")";
                }
            });
            check(rows[0] >= 4, "The app card menu has its rows");
            check(cut[0] == null, "No menu row is cut off: " + cut[0]);
            capture("tabs-946-card-menu");
            dismissMenu(page);
        } finally {
            inst.runOnMainSync(page::finish);
            inst.waitForIdleSync();
        }
    }

    // ---- Helpers ----

    private View menu() {
        View[] found = new View[1];
        long end = android.os.SystemClock.uptimeMillis() + 3000;
        while (found[0] == null && android.os.SystemClock.uptimeMillis() < end) {
            inst.runOnMainSync(() -> {
                for (View window : android.view.inspector.WindowInspector.getGlobalWindowViews()) {
                    View menu = window.findViewWithTag("automation-card-menu");
                    if (menu != null && menu.isShown()) found[0] = menu;
                }
            });
            if (found[0] == null) android.os.SystemClock.sleep(100);
        }
        if (found[0] == null) throw new AssertionError("The card menu didn't open");
        return found[0];
    }

    private void dismissMenu(Activity page) {
        inst.runOnMainSync(() -> {
            try {
                java.lang.reflect.Field field = PerAppAutomationsActivity.class.getDeclaredField("cardMenu");
                field.setAccessible(true);
                android.widget.PopupWindow popup = (android.widget.PopupWindow) field.get(page);
                if (popup != null) popup.dismiss();
            } catch (ReflectiveOperationException failure) {
                throw new AssertionError(failure);
            }
        });
        inst.waitForIdleSync();
    }

    private static void setWindowMode(Activity page, int mode) {
        try {
            java.lang.reflect.Field field = PerAppAutomationsActivity.class.getDeclaredField("windowMode");
            field.setAccessible(true);
            field.setInt(page, mode);
            java.lang.reflect.Method update = PerAppAutomationsActivity.class.getDeclaredMethod("updateModeNote");
            update.setAccessible(true);
            update.invoke(page);
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError(failure);
        }
    }

    private void scrollToApp(View decor) {
        inst.runOnMainSync(() -> {
            AutomationRuleList list = decor.findViewWithTag("automation-rule-list");
            try {
                java.lang.reflect.Field field = AutomationRuleList.class.getDeclaredField("items");
                field.setAccessible(true);
                List<?> items = (List<?>) field.get(list);
                for (int i = 0; i < items.size(); i++)
                    if (MULTI_APP.equals(((AutomationRuleList.Item) items.get(i)).pkg())) list.scrollToRule(i, 0);
            } catch (ReflectiveOperationException missing) {
                throw new AssertionError(missing);
            }
        });
        inst.waitForIdleSync();
    }

    private static View savedRow(View node, String pkg) {
        if (node instanceof PerAppAutomationsView.SavedRuleRow row && pkg.equals(row.boundPackage)) return row;
        if (node instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = savedRow(group.getChildAt(i), pkg);
                if (found != null) return found;
            }
        }
        return null;
    }

    /** The cards listed dimmed (set only for the other window mode). */
    private static String dimCards(View decor) {
        AutomationRuleList list = decor.findViewWithTag("automation-rule-list");
        StringBuilder out = new StringBuilder();
        if (list == null || !list.isShown()) return "";
        try {
            java.lang.reflect.Field items = AutomationRuleList.class.getDeclaredField("items");
            items.setAccessible(true);
            for (Object item : (List<?>) items.get(list))
                if (((AutomationRuleList.Item) item).dim()) out.append(((AutomationRuleList.Item) item).pkg()).append(' ');
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError(failure);
        }
        return out.toString();
    }

    private static String visibleCards(View decor) {
        AutomationRuleList list = decor.findViewWithTag("automation-rule-list");
        StringBuilder out = new StringBuilder();
        if (list == null || !list.isShown()) return "";
        try {
            java.lang.reflect.Field items = AutomationRuleList.class.getDeclaredField("items");
            items.setAccessible(true);
            // The tab's own rules (a rule set only for the other mode is listed dimmed; see dimCards).
            for (Object item : (List<?>) items.get(list))
                if (!((AutomationRuleList.Item) item).dim()) out.append(((AutomationRuleList.Item) item).pkg()).append(' ');
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError(failure);
        }
        return out.toString();
    }

    private Activity open(Intent intent) {
        Activity page = inst.startActivitySync(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        inst.waitForIdleSync();
        return page;
    }

    private static void invokeSwitch(Activity page, String pkg) {
        try {
            java.lang.reflect.Method method = PerAppAutomationsActivity.class.getDeclaredMethod("switchApp", String.class);
            method.setAccessible(true);
            method.invoke(page, pkg);
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError(failure);
        }
    }

    private void tap(View decor, String tag) {
        inst.runOnMainSync(() -> {
            View view = decor.findViewWithTag(tag);
            if (view == null) throw new AssertionError("Missing " + tag);
            view.performClick();
        });
        inst.waitForIdleSync();
    }

    private static String text(View view) {
        return view instanceof TextView label ? label.getText().toString().replace(NBSP, ' ') : null;
    }

    /** The first dimmed rule card on screen. */
    private static View dimCard(View node) {
        if (node instanceof PerAppAutomationsView.SavedRuleRow row && row.isShown() && row.getAlpha() < 0.9f) return row;
        if (node instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = dimCard(group.getChildAt(i));
                if (found != null) return found;
            }
        }
        return null;
    }

    private static TextView findText(View node, String text) {
        if (node instanceof TextView view && view.getText().toString().replace(NBSP, ' ').equals(text)) return view;
        if (node instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                TextView found = findText(group.getChildAt(i), text);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static int screenX(View view) {
        int[] at = new int[2];
        view.getLocationOnScreen(at);
        return at[0];
    }

    private static int screenY(View view) {
        int[] at = new int[2];
        view.getLocationOnScreen(at);
        return at[1];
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
        } finally {
            image.recycle();
        }
    }
}
