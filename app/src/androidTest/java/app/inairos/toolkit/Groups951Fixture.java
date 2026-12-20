package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.view.View;
import android.widget.TextView;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * App groups. A group's actions apply to its apps; an app's own choice wins per action, an app can skip a
 * group action, the two combine, turned-off switches act on their own part, and an app is in one group.
 */
final class Groups951Fixture {
    private static final String CHROME = "com.android.chrome", SETTINGS = "com.android.settings";
    private static final int S = PerAppAutomationSettings.SINGLE, M = PerAppAutomationSettings.MULTI;
    private final Instrumentation inst;
    private final Context context;
    private int checks;

    private Groups951Fixture(Instrumentation inst) {
        this.inst = inst;
        this.context = inst.getTargetContext();
    }

    static int run(Instrumentation inst) throws Exception {
        Groups951Fixture fixture = new Groups951Fixture(inst);
        Context context = fixture.context;
        SharedPreferences store = context.getSharedPreferences(AutomationGroups.STORE, Context.MODE_PRIVATE);
        Set<String> groupsBefore = store.getStringSet(AutomationGroups.GROUPS, null);
        Set<String> skipsBefore = store.getStringSet(AutomationGroups.SKIPS, null);
        Map<String, PerAppAutomationSettings.Rule> rulesBefore = PerAppAutomationSettings.load(context);
        Set<String> offBefore = PerAppAutomationSettings.turnedOff(context);
        try {
            store.edit().remove(AutomationGroups.GROUPS).remove(AutomationGroups.SKIPS).commit();
            fixture.model();
            fixture.storage();
            fixture.screens();
        } finally {
            SharedPreferences.Editor edit = store.edit();
            if (groupsBefore == null) edit.remove(AutomationGroups.GROUPS); else edit.putStringSet(AutomationGroups.GROUPS, groupsBefore);
            if (skipsBefore == null) edit.remove(AutomationGroups.SKIPS); else edit.putStringSet(AutomationGroups.SKIPS, skipsBefore);
            edit.commit();
            for (String pkg : new String[]{CHROME, SETTINGS}) {
                PerAppAutomationSettings.save(context, pkg,
                        PerAppAutomationSettings.load(context).getOrDefault(pkg, PerAppAutomationSettings.DEFAULT),
                        rulesBefore.getOrDefault(pkg, PerAppAutomationSettings.DEFAULT));
                PerAppAutomationSettings.setTurnedOff(context, pkg, offBefore.contains(pkg));
            }
        }
        return fixture.checks;
    }

    private void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        checks++;
    }

    private static PerAppAutomationSettings.Rule rule() { return PerAppAutomationSettings.DEFAULT; }

    // ---- Pure parts ----

    private void model() throws Exception {
        PerAppAutomationSettings.Rule groupRule = rule().withLayout(S, AppPreferences.WindowLayout.LANDSCAPE)
                .withGesture(S, 5).withAi3d(M, Ai3dRules.ENABLE).withOpen(PerAppAutomationSettings.OPEN_FULLSCREEN)
                .withWaitGesture(S, 3);
        AutomationGroups.Group group = new AutomationGroups.Group("g1", "Video apps", true, "", List.of(CHROME, SETTINGS),
                groupRule);
        String encoded = AutomationGroups.encode(group);
        check(group.equals(AutomationGroups.decode(encoded)), "A group survives encoding: " + encoded);
        check(AutomationGroups.decode(encoded.replace("Video apps", "")) == null, "A group needs a name");
        check(AutomationGroups.decode(encoded.replace("g1", "x1")) == null, "Only g-numbers are group ids");
        check(AutomationGroups.decode(encoded.replace(CHROME, "not a package")) == null, "Only package names are apps");
        AutomationGroups.Group smart = group.withSmart("video");
        check(AutomationGroups.decode(AutomationGroups.encode(smart)).smartKind() == DrawerSmartFolders.Kind.VIDEO,
                "A group can follow a Smart folder");
        check(AutomationGroups.decode(AutomationGroups.encode(group.withSmart("recent"))) == null,
                "Not Recently installed (it isn't a category)");
        AutomationGroups.Group other = new AutomationGroups.Group("g2", "Readers", true, "", List.of(CHROME), rule());
        check(!AutomationGroups.valid(Set.of(encoded, AutomationGroups.encode(other))), "An app is in one group");
        check(AutomationGroups.validSkips(Set.of(CHROME + "\u001f" + AutomationGroups.LAYOUT))
                        && !AutomationGroups.validSkips(Set.of(CHROME + "\u001fnope")), "Skips name a known action");
        // Precedence: the app's own choice wins per action, the rest comes from the group.
        PerAppAutomationSettings.Rule own = rule().withLayout(S, AppPreferences.WindowLayout.PORTRAIT)
                .withAi3d(S, Ai3dRules.DISABLE);
        PerAppAutomationSettings.Rule merged = AutomationGroups.merge(own, groupRule, Set.of(), CHROME, context.getPackageName());
        check(merged.layout(S) == AppPreferences.WindowLayout.PORTRAIT, "The app's own layout wins");
        check(merged.gesture(S) == 5 && merged.waitGesture(S) == 3, "The group's gesture mode (and its wait) fills in");
        check(merged.ai3d(S) == Ai3dRules.DISABLE && merged.ai3d(M) == Ai3dRules.ENABLE,
                "Different actions combine (own Single-window AI 3D, the group's Multi-window one)");
        check(merged.open() == PerAppAutomationSettings.OPEN_FULLSCREEN, "The group's when-it-opens action applies");
        PerAppAutomationSettings.Rule skipped = AutomationGroups.merge(rule(), groupRule,
                Set.of(AutomationGroups.GESTURE), CHROME, context.getPackageName());
        check(skipped.gesture(S) == PerAppAutomationSettings.UNCHANGED && skipped.waitGesture(S) == AutomationWait.NONE
                        && skipped.layout(S) == AppPreferences.WindowLayout.LANDSCAPE,
                "A skipped group action (and its wait) is left out; the others stay");
        check(AutomationGroups.source(own, groupRule, Set.of(), AutomationGroups.LAYOUT) == AutomationGroups.Source.OWN
                        && AutomationGroups.source(own, groupRule, Set.of(), AutomationGroups.GESTURE)
                        == AutomationGroups.Source.GROUP
                        && AutomationGroups.source(rule(), groupRule, Set.of(AutomationGroups.GESTURE),
                        AutomationGroups.GESTURE) == AutomationGroups.Source.NONE, "Each action says where it comes from");
        PerAppAutomationSettings.Rule toolkit = AutomationGroups.merge(rule(), groupRule, Set.of(),
                context.getPackageName(), context.getPackageName());
        check(toolkit.gesture(S) == PerAppAutomationSettings.UNCHANGED, "Toolkit itself takes no gesture mode from a group");
        check("Set by the Video apps group".equals(GestureNoticePolicy.groupLine("Video apps")),
                "The popup names the group");
        check("Landscape, AI 3D on, Media gestures, fullscreen".equals(AutomationGroups.shortActions(group)),
                "The group card lists its actions: " + AutomationGroups.shortActions(group));
        java.lang.reflect.Field specs = SettingsBackup.class.getDeclaredField("SPECS");
        specs.setAccessible(true);
        Map<?, ?> map = (Map<?, ?>) specs.get(null);
        check(map.containsKey(AutomationGroups.STORE + "/" + AutomationGroups.GROUPS)
                        && map.containsKey(AutomationGroups.STORE + "/" + AutomationGroups.SKIPS),
                "Backups include the groups and the skipped actions");
        boolean search = false;
        for (SettingsSearch.Entry entry : SettingsSearch.ENTRIES) search |= "App groups".equals(entry.title());
        check(search && !AllSettingsCatalog.DESCRIPTIONS.getOrDefault("App groups", "").isEmpty(), "Search finds App groups");
    }

    // ---- Saved groups, the rules the helper gets, the popup cards ----

    private void storage() {
        PerAppAutomationSettings.Rule groupRule = rule().withLayout(S, AppPreferences.WindowLayout.LANDSCAPE)
                .withGesture(S, 5);
        check(AutomationGroups.save(context, new AutomationGroups.Group("g1", "Video apps", true, "",
                List.of(CHROME, SETTINGS), groupRule)), "Save a group");
        check(AutomationGroups.save(context, new AutomationGroups.Group("g2", "Readers", true, "",
                List.of(SETTINGS), rule().withGesture(S, 8))), "Save a second group with one of the first's apps");
        List<AutomationGroups.Group> groups = AutomationGroups.load(context);
        check(groups.size() == 2 && groups.get(0).apps().equals(List.of(CHROME))
                        && groups.get(1).apps().equals(List.of(SETTINGS)),
                "An app moves to the group it was last added to");
        // An app without its own rule inherits the group rule.
        PerAppAutomationSettings.save(context, CHROME, PerAppAutomationSettings.load(context)
                .getOrDefault(CHROME, rule()), rule());
        Map<String, PerAppAutomationSettings.Rule> effective = AutomationGroups.effective(context);
        check(effective.get(CHROME) != null && effective.get(CHROME).layout(S) == AppPreferences.WindowLayout.LANDSCAPE,
                "The helper gets Chrome's group layout");
        // An own rule that is turned off: the group still applies.
        PerAppAutomationSettings.save(context, CHROME, rule(), rule().withAi3d(S, Ai3dRules.ENABLE));
        PerAppAutomationSettings.setTurnedOff(context, CHROME, true);
        effective = AutomationGroups.effective(context);
        check(effective.get(CHROME) != null && effective.get(CHROME).ai3d(S) == Ai3dRules.UNCHANGED
                        && effective.get(CHROME).gesture(S) == 5,
                "Chrome's switch turns off only its own actions; its group's still apply");
        PerAppAutomationSettings.setTurnedOff(context, CHROME, false);
        effective = AutomationGroups.effective(context);
        check(effective.get(CHROME).ai3d(S) == Ai3dRules.ENABLE && effective.get(CHROME).gesture(S) == 5,
                "Switched back on, its own and its group's actions combine");
        check(AutomationGroups.setOn(context, "g1", false)
                        && AutomationGroups.effective(context).get(CHROME).gesture(S) == PerAppAutomationSettings.UNCHANGED,
                "A turned-off group applies to none of its apps (Chrome keeps only its own AI 3D)");
        AutomationGroups.setOn(context, "g1", true);
        check(AutomationGroups.saveSkips(context, CHROME, Set.of(AutomationGroups.GESTURE))
                        && AutomationGroups.effective(context).get(CHROME).gesture(S) == PerAppAutomationSettings.UNCHANGED,
                "A skipped group action isn't sent");
        AutomationGroups.saveSkips(context, CHROME, Set.of());
        // The popup card for a group's gesture mode names the group.
        AutomationGestureCards.Card card = null;
        for (AutomationGestureCards.Card each : AutomationGestureCards.list(context))
            if (each.key().equals(GestureNoticePolicy.automationKey(CHROME, false, "MEDIA"))) card = each;
        check(card != null && card.line().equals("Set by the Video apps group"),
                "Chrome's gesture popup says the group set it: " + (card == null ? null : card.line()));
        check(AutomationGroups.remove(context, "g2") && AutomationGroups.load(context).size() == 1, "Remove a group");
        PerAppAutomationSettings.save(context, CHROME, PerAppAutomationSettings.load(context).getOrDefault(CHROME, rule()),
                rule());
        AutomationGroups.removeAll(context);
        check(AutomationGroups.load(context).isEmpty(), "Remove all groups");
    }

    // ---- The Automations page ----

    private void screens() throws Exception {
        // The groups have their own page, opened from "App groups ›" on the Automations page.
        Activity page = inst.startActivitySync(new Intent(context, PerAppAutomationsActivity.class)
                .putExtra(PerAppAutomationsActivity.EXTRA_GROUPS, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        inst.waitForIdleSync();
        View decor = page.getWindow().getDecorView();
        try {
            check(text(decor, "automation-groups-empty-title").equals(PerAppAutomationsActivity.GROUPS_EMPTY_TITLE),
                    "The App groups page says there are none yet");
            check(find(decor, "automation-groups-empty-new") != null && find(decor, "automation-groups-empty-new").isShown(),
                    "It offers New group");
            capture("groups-951-empty");
            click(decor, "automation-groups-empty-new");
            check(text(decor, "automation-group-title").equals("Group 1"), "A new group starts as Group 1");
            check(text(decor, "automation-group-apps").startsWith(PerAppAutomationsActivity.GROUP_APPS_NONE),
                    "It asks for its apps");
            check(find(decor, "automation-header-save").isShown(), "A new group can be saved");
            // Choose two apps in the picker.
            click(decor, "automation-group-apps");
            View picker = waitGlobal("group-app-picker");
            check(picker != null, "Choose apps opens the app list");
            clickGlobal("group-app-" + CHROME);
            clickGlobal("group-app-" + SETTINGS);
            capture("groups-951-picker");
            clickGlobal("group-app-done");
            inst.waitForIdleSync();
            check(text(decor, "automation-group-apps").contains("Chrome") && text(decor, "automation-group-apps")
                    .contains("Settings"), "The group lists its apps: " + text(decor, "automation-group-apps"));
            // Landscape for the group.
            inst.runOnMainSync(() -> {
                PodUi.Selector layout = decor.findViewWithTag("automation-layout-value");
                choose(layout, "Landscape");
            });
            inst.waitForIdleSync();
            capture("groups-951-editor");
            click(decor, "automation-header-save");
            long until = android.os.SystemClock.uptimeMillis() + 5000;
            while (AutomationGroups.load(context).isEmpty() && android.os.SystemClock.uptimeMillis() < until)
                android.os.SystemClock.sleep(100);
            inst.waitForIdleSync();
            List<AutomationGroups.Group> groups = AutomationGroups.load(context);
            check(groups.size() == 1 && groups.get(0).apps().containsAll(List.of(CHROME, SETTINGS))
                            && groups.get(0).rule().layout(S) == AppPreferences.WindowLayout.LANDSCAPE,
                    "Save keeps the group, its apps and its layout");
            // The list updates once the save's background work is done.
            until = android.os.SystemClock.uptimeMillis() + 5000;
            while (text(decor, "automation-group-summary").isEmpty() && android.os.SystemClock.uptimeMillis() < until)
                android.os.SystemClock.sleep(100);
            View groupCard = find(decor, "automation-group-card-g1");
            check(groupCard != null && text(decor, "automation-group-summary").startsWith("2 apps · Landscape"),
                    "Its card shows its apps and actions: " + text(decor, "automation-group-summary"));
            capture("groups-951-list");
        } finally {
            inst.runOnMainSync(page::finish);
            inst.waitForIdleSync();
        }
        // The app editor shows the inherited rule and the option to skip it here.
        Activity app = inst.startActivitySync(new Intent(context, PerAppAutomationsActivity.class)
                .putExtra(PerAppAutomationsActivity.EXTRA_PACKAGE, CHROME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        inst.waitForIdleSync();
        View appDecor = app.getWindow().getDecorView();
        try {
            click(appDecor, "automation-edit-single");
            check(text(appDecor, "automation-member-group").startsWith("In the Group 1 group"),
                    "Chrome's editor says it's in the group: " + text(appDecor, "automation-member-group"));
            String note = text(appDecor, "automation-group-note-" + AutomationGroups.LAYOUT);
            check(note.startsWith("Group 1 sets Landscape") && note.endsWith("Skip here"),
                    "The layout row says the group sets it: " + note);
            capture("groups-951-member");
            click(appDecor, "automation-group-note-" + AutomationGroups.LAYOUT);
            note = text(appDecor, "automation-group-note-" + AutomationGroups.LAYOUT);
            check(note.contains("is skipped here") && note.endsWith("Use here"), "Skip here: " + note);
            check(find(appDecor, "automation-header-save").isShown(), "Skipping is a change to save");
            click(appDecor, "automation-header-save");
            long until = android.os.SystemClock.uptimeMillis() + 5000;
            while (!AutomationGroups.skips(context, CHROME).contains(AutomationGroups.LAYOUT)
                    && android.os.SystemClock.uptimeMillis() < until) android.os.SystemClock.sleep(100);
            check(AutomationGroups.skips(context, CHROME).contains(AutomationGroups.LAYOUT), "Save keeps the skip");
            check(AutomationGroups.effective(context).get(SETTINGS) != null
                            && AutomationGroups.effective(context).get(SETTINGS).layout(S) == AppPreferences.WindowLayout.LANDSCAPE
                            && !AutomationGroups.effective(context).containsKey(CHROME),
                    "Settings gets the group's Landscape; Chrome, skipping it, gets nothing");
        } finally {
            inst.runOnMainSync(app::finish);
            inst.waitForIdleSync();
        }
    }

    // ---- Helpers ----

    private static View find(View decor, String tag) {
        View[] found = new View[1];
        found[0] = decor.findViewWithTag(tag);
        return found[0];
    }

    private String text(View decor, String tag) {
        String[] out = new String[1];
        inst.runOnMainSync(() -> {
            View view = decor.findViewWithTag(tag);
            out[0] = view instanceof TextView text && view.isShown() ? text.getText().toString().replace(' ', ' ') : "";
        });
        return out[0];
    }

    private void click(View decor, String tag) {
        inst.runOnMainSync(() -> {
            View view = decor.findViewWithTag(tag);
            if (view == null) throw new AssertionError("Missing " + tag);
            view.performClick();
        });
        inst.waitForIdleSync();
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
        inst.runOnMainSync(() -> {
            View view = global(tag);
            if (view == null) throw new AssertionError("Missing " + tag);
            view.performClick();
        });
        inst.waitForIdleSync();
    }

    private static View global(String tag) {
        for (View window : android.view.inspector.WindowInspector.getGlobalWindowViews()) {
            if (!window.isShown()) continue;
            View found = window.findViewWithTag(tag);
            if (found != null) return found;
        }
        return null;
    }

    /** Picks the dropdown choice whose text starts with {@code label}, the way a tap on it does. */
    private static void choose(PodUi.Selector selector, String label) {
        try {
            java.lang.reflect.Field field = PodUi.Selector.class.getDeclaredField("options");
            field.setAccessible(true);
            for (Object option : (List<?>) field.get(selector))
                if (((TextView) option).getText().toString().startsWith(label)) { ((View) option).performClick(); return; }
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError(failure);
        }
        throw new AssertionError("No choice " + label);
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
