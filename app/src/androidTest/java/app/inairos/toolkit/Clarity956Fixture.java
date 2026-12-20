package app.inairos.toolkit;

import android.app.Activity;
import android.app.Dialog;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Automations and app groups say what's going on. Choose apps marks apps that are in another group through
 * its Smart folder; the Smart folder menu greys out a folder another group uses ("Used by ..."); the app pickers mark
 * apps that already have an automation; a turned-off app card says its group still applies; the picker's check mark is
 * a real ✓ again.
 */
final class Clarity956Fixture {
    private static final String CHROME = "com.android.chrome";
    private final Instrumentation inst;
    private final Context context;
    private int checks;

    private Clarity956Fixture(Instrumentation inst) {
        this.inst = inst;
        this.context = inst.getTargetContext();
    }

    static int run(Instrumentation inst) throws Exception {
        Clarity956Fixture fixture = new Clarity956Fixture(inst);
        Context context = fixture.context;
        SharedPreferences store = context.getSharedPreferences(AutomationGroups.STORE, Context.MODE_PRIVATE);
        Set<String> groupsBefore = store.getStringSet(AutomationGroups.GROUPS, null);
        Set<String> skipsBefore = store.getStringSet(AutomationGroups.SKIPS, null);
        Map<String, PerAppAutomationSettings.Rule> rulesBefore = PerAppAutomationSettings.load(context);
        Set<String> offBefore = PerAppAutomationSettings.turnedOff(context);
        try {
            store.edit().remove(AutomationGroups.GROUPS).remove(AutomationGroups.SKIPS).commit();
            fixture.model();
            fixture.picker();
            fixture.screens();
        } finally {
            SharedPreferences.Editor edit = store.edit();
            if (groupsBefore == null) edit.remove(AutomationGroups.GROUPS); else edit.putStringSet(AutomationGroups.GROUPS, groupsBefore);
            if (skipsBefore == null) edit.remove(AutomationGroups.SKIPS); else edit.putStringSet(AutomationGroups.SKIPS, skipsBefore);
            edit.commit();
            PerAppAutomationSettings.save(context, CHROME,
                    PerAppAutomationSettings.load(context).getOrDefault(CHROME, PerAppAutomationSettings.DEFAULT),
                    rulesBefore.getOrDefault(CHROME, PerAppAutomationSettings.DEFAULT));
            PerAppAutomationSettings.setTurnedOff(context, CHROME, offBefore.contains(CHROME));
        }
        return fixture.checks;
    }

    private void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        checks++;
    }

    private static PerAppAutomationSettings.Rule landscape() {
        return PerAppAutomationSettings.DEFAULT.withLayout(PerAppAutomationSettings.SINGLE, AppPreferences.WindowLayout.LANDSCAPE);
    }

    /** Finds a second launchable app and its category Smart folder. */
    private Object[] smartMember() {
        PackageManager manager = context.getPackageManager();
        for (ResolveInfo info : manager.queryIntentActivities(
                new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)) {
            String pkg = info.activityInfo.packageName;
            if (pkg.equals(CHROME) || pkg.equals(context.getPackageName())) continue;
            DrawerSmartFolders.Kind kind = AutomationGroups.smartKind(context, pkg);
            if (kind != null && DrawerSmartFolders.categories().contains(kind)) return new Object[]{pkg, kind};
        }
        throw new AssertionError("No launchable app in a category Smart folder on this emulator");
    }

    // ---- Pure parts ----

    private void model() {
        check("Turned off · Video apps group still applies".equals(PerAppAutomationsActivity.groupStillApplies("Video apps")),
                "A turned-off app in a group says the group still applies");
        check(PerAppAutomationsActivity.TURNED_OFF.equals(PerAppAutomationsActivity.status(false, null, 0L)),
                "Without a group it still says Turned off");
        Map<String, PerAppAutomationSettings.Rule> rules = Map.of(
                CHROME, PerAppAutomationSettings.DEFAULT.withPosition(WindowPositionRules.CENTER),
                "qa.empty.rule", PerAppAutomationSettings.DEFAULT);
        Map<String, String> notes = PerAppAutomationsActivity.automationNotes(rules);
        check(PerAppAutomationsActivity.HAS_AUTOMATION.equals(notes.get(CHROME)) && !notes.containsKey("qa.empty.rule"),
                "Only apps with actions say Has an automation: " + notes);
        Object[] member = smartMember();
        DrawerSmartFolders.Kind kind = (DrawerSmartFolders.Kind) member[1];
        List<AutomationGroups.Group> groups = List.of(
                new AutomationGroups.Group("g1", "Video apps", true, kind.id, List.of(), landscape()),
                new AutomationGroups.Group("g2", "Readers", true, "", List.of(CHROME), landscape()),
                new AutomationGroups.Group("g3", "Games", true, kind.id, List.of(), landscape()));
        Map<String, String> owners = PerAppAutomationsActivity.smartFolderOwners(groups, "g3");
        check("Video apps".equals(owners.get(kind.id)) && owners.size() == 1,
                "Group 3's menu sees Video apps using the folder: " + owners);
        check(PerAppAutomationsActivity.smartFolderOwners(groups, "g1").get(kind.id).equals("Games"),
                "Video apps' own menu sees Games using it too");
        Map<String, String> chooser = PerAppAutomationsActivity.groupAppNotes(context, groups, "g2");
        check(("In Video apps through its Smart folder (moves here)").equals(chooser.get((String) member[0])),
                "Choose apps marks a Smart folder member of another group: " + chooser.get((String) member[0]));
        check(!chooser.containsKey(CHROME), "Not this group's own apps");
        Map<String, String> fromVideo = PerAppAutomationsActivity.groupAppNotes(context, groups, "g1");
        check("In Readers (moves here)".equals(fromVideo.get(CHROME)) && !fromVideo.containsKey((String) member[0]),
                "Hand-picked apps in another group keep their note; this group's Smart folder apps get none");
    }

    // ---- The app picker ----

    private void picker() throws Exception {
        Activity page = inst.startActivitySync(new Intent(context, PerAppAutomationsActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        inst.waitForIdleSync();
        Dialog[] dialog = new Dialog[1];
        try {
            inst.runOnMainSync(() -> dialog[0] = LauncherAppPicker.show(page, "Choose app", CHROME,
                    PackageManager.MATCH_ALL, List.of(), Map.of(CHROME, PerAppAutomationsActivity.HAS_AUTOMATION), pkg -> { }));
            inst.waitForIdleSync();
            String[] seen = new String[2];
            boolean[] check = new boolean[1];
            inst.runOnMainSync(() -> {
                View root = dialog[0].getWindow().getDecorView();
                View row = root.findViewWithTag("launcher-app-note-" + CHROME);
                seen[0] = row == null ? null : String.valueOf(row.getContentDescription());
                seen[1] = row == null ? null : texts(row);
                check[0] = row != null && hasText(row, "✓");
            });
            check(seen[0] != null && seen[0].contains(PerAppAutomationsActivity.HAS_AUTOMATION),
                    "Chrome's row says Has an automation: " + seen[0]);
            check(seen[1] != null && seen[1].contains(PerAppAutomationsActivity.HAS_AUTOMATION), "It's shown under the name");
            check(check[0], "The selected app shows a real check mark");
            capture("clarity-956-picker");
        } finally {
            inst.runOnMainSync(() -> {
                if (dialog[0] != null) dialog[0].dismiss();
                page.finish();
            });
            inst.waitForIdleSync();
        }
    }

    // ---- The App groups page and the list ----

    private void screens() throws Exception {
        Object[] member = smartMember();
        DrawerSmartFolders.Kind kind = (DrawerSmartFolders.Kind) member[1];
        check(AutomationGroups.save(context, new AutomationGroups.Group("g1", "Video apps", true, kind.id, List.of(), landscape())),
                "Save Video apps (with a Smart folder)");
        check(AutomationGroups.save(context, new AutomationGroups.Group("g2", "Readers", true, "", List.of(CHROME), landscape())),
                "Save Readers (with Chrome)");
        check(PerAppAutomationSettings.save(context, CHROME,
                PerAppAutomationSettings.load(context).getOrDefault(CHROME, PerAppAutomationSettings.DEFAULT),
                PerAppAutomationSettings.DEFAULT.withPosition(WindowPositionRules.CENTER)), "Chrome has its own automation");
        PerAppAutomationSettings.setTurnedOff(context, CHROME, true);
        Activity groupsPage = inst.startActivitySync(new Intent(context, PerAppAutomationsActivity.class)
                .putExtra(PerAppAutomationsActivity.EXTRA_GROUPS, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        inst.waitForIdleSync();
        View decor = groupsPage.getWindow().getDecorView();
        try {
            waitFor(decor, "automation-group-card-g2");
            click(decor, "automation-group-card-g2");
            // The Smart folder menu: Video apps' folder is greyed out with its name.
            click(decor, "automation-group-smart", 0);
            int index = DrawerSmartFolders.categories().indexOf(kind) + 1;
            String[] option = new String[1];
            boolean[] enabled = new boolean[1];
            String[] wrapped = new String[1];
            inst.runOnMainSync(() -> {
                List<TextView> options = options(decor.findViewWithTag("automation-group-smart"));
                option[0] = options.get(index).getText().toString();
                enabled[0] = options.get(index).isEnabled();
                for (TextView choice : options) {
                    android.text.Layout layout = choice.getLayout();
                    if (layout != null && !choice.getText().toString().contains("\n") && layout.getLineCount() > 1)
                        wrapped[0] = choice.getText().toString();
                }
            });
            check(wrapped[0] == null, "Each Smart folder name fits on one line (the menu makes room for its scroll bar): "
                    + wrapped[0]);
            check(option[0].equals(kind.title + "\n" + PerAppAutomationsActivity.SMART_USED_BY + "Video apps"),
                    "The folder Video apps uses says so: " + option[0]);
            check(!enabled[0], "and can't be picked");
            capture("clarity-956-smart-menu");
            inst.runOnMainSync(() -> ((PodUi.Selector) decor.findViewWithTag("automation-group-smart")).close());
            inst.waitForIdleSync();
            // Choose apps: the Smart folder member of Video apps says so.
            click(decor, "automation-group-apps");
            View row = waitGlobal("group-app-" + member[0]);
            String[] description = new String[1];
            inst.runOnMainSync(() -> description[0] = row == null ? null : String.valueOf(row.getContentDescription()));
            check(description[0] != null && description[0].contains("In Video apps through its Smart folder (moves here)"),
                    "Choose apps marks it: " + description[0]);
            capture("clarity-956-choose-apps");
            clickGlobal("group-app-done");
            inst.runOnMainSync(() -> {
                View discard = decor.findViewWithTag("automation-header-discard");
                if (discard != null) discard.performClick();
            });
            inst.waitForIdleSync();
        } finally {
            inst.runOnMainSync(groupsPage::finish);
            inst.waitForIdleSync();
        }
        // The list still shows the matching group when the individual app rule is off.
        Activity list = inst.startActivitySync(new Intent(context, PerAppAutomationsActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        inst.waitForIdleSync();
        try {
            View root = list.getWindow().getDecorView();
            String expected = PerAppAutomationsActivity.groupStillApplies("Readers");
            long until = android.os.SystemClock.uptimeMillis() + 4000;
            boolean[] found = new boolean[1];
            while (!found[0] && android.os.SystemClock.uptimeMillis() < until) {
                scrollToChrome(root);  // in portrait the display cards fill the first screen
                inst.runOnMainSync(() -> found[0] = hasText(root, expected));
                if (!found[0]) android.os.SystemClock.sleep(150);
            }
            check(found[0], "Chrome's card: " + expected);
            capture("clarity-956-card");
        } finally {
            inst.runOnMainSync(list::finish);
            inst.waitForIdleSync();
        }
    }

    // ---- Helpers ----

    /** Scrolls the fixture app's automation card into view. */
    private void scrollToChrome(View decor) {
        inst.runOnMainSync(() -> {
            AutomationRuleList list = decor.findViewWithTag("automation-rule-list");
            if (list == null) return;
            try {
                Field field = AutomationRuleList.class.getDeclaredField("items");
                field.setAccessible(true);
                List<?> items = (List<?>) field.get(list);
                for (int i = 0; i < items.size(); i++)
                    if (CHROME.equals(((AutomationRuleList.Item) items.get(i)).pkg())) list.scrollToRule(i, 0);
            } catch (ReflectiveOperationException failure) {
                throw new AssertionError(failure);
            }
        });
        inst.waitForIdleSync();
    }

    private static boolean hasText(View node, String text) {
        if (node instanceof TextView view && node.isShown() && view.getText().toString().replace(' ', ' ').contains(text))
            return true;
        if (node instanceof ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++) if (hasText(group.getChildAt(i), text)) return true;
        return false;
    }

    private static String texts(View node) {
        StringBuilder out = new StringBuilder();
        if (node instanceof TextView view) out.append(view.getText()).append(' ');
        if (node instanceof ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++) out.append(texts(group.getChildAt(i)));
        return out.toString().replace(' ', ' ');
    }

    @SuppressWarnings("unchecked")
    private static List<TextView> options(PodUi.Selector selector) {
        try {
            Field field = PodUi.Selector.class.getDeclaredField("options");
            field.setAccessible(true);
            return (List<TextView>) field.get(selector);
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError(failure);
        }
    }

    private void waitFor(View decor, String tag) {
        long until = android.os.SystemClock.uptimeMillis() + 5000;
        boolean[] found = new boolean[1];
        while (!found[0] && android.os.SystemClock.uptimeMillis() < until) {
            inst.runOnMainSync(() -> found[0] = decor.findViewWithTag(tag) != null);
            if (!found[0]) android.os.SystemClock.sleep(150);
        }
        check(found[0], "Shows " + tag);
    }

    private void click(View decor, String tag) {
        boolean[] ok = new boolean[1];
        inst.runOnMainSync(() -> {
            View view = decor.findViewWithTag(tag);
            ok[0] = view != null && view.performClick();
        });
        inst.waitForIdleSync();
        check(ok[0], "Tap " + tag);
    }

    /** Taps a child of {@code tag} (a dropdown's value). */
    private void click(View decor, String tag, int child) {
        boolean[] ok = new boolean[1];
        inst.runOnMainSync(() -> {
            View view = decor.findViewWithTag(tag);
            ok[0] = view instanceof ViewGroup group && group.getChildAt(child).performClick();
        });
        inst.waitForIdleSync();
        check(ok[0], "Open " + tag);
    }

    private View waitGlobal(String tag) {
        long until = android.os.SystemClock.uptimeMillis() + 4000;
        while (android.os.SystemClock.uptimeMillis() < until) {
            View[] found = new View[1];
            inst.runOnMainSync(() -> found[0] = global(tag));
            if (found[0] != null) return found[0];
            android.os.SystemClock.sleep(100);
        }
        return null;
    }

    private void clickGlobal(String tag) {
        boolean[] ok = new boolean[1];
        inst.runOnMainSync(() -> {
            View view = global(tag);
            ok[0] = view != null && view.performClick();
        });
        inst.waitForIdleSync();
        check(ok[0], "Tap " + tag);
    }

    private static View global(String tag) {
        for (View window : android.view.inspector.WindowInspector.getGlobalWindowViews()) {
            if (!window.isShown()) continue;
            View found = window.findViewWithTag(tag);
            if (found != null) return found;
        }
        return null;
    }

    private void capture(String name) throws java.io.IOException {
        inst.waitForIdleSync();
        android.os.SystemClock.sleep(360L);
        android.graphics.Bitmap image = inst.getUiAutomation().takeScreenshot();
        if (image == null) return;
        int width = context.getResources().getDisplayMetrics().widthPixels;
        try (java.io.FileOutputStream out = new java.io.FileOutputStream(
                new java.io.File(context.getExternalFilesDir(null), name + "-" + width + ".png"))) {
            image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out);
        } finally {
            image.recycle();
        }
    }
}
