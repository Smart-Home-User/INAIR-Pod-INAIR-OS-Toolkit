package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.view.View;
import android.widget.TextView;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * App groups have their own page. The Automations page links to it ("App groups (1) ›" before Recent
 * runs, or on a line of its own when the row is full; beside Manage defaults on the first-use page), and the search
 * result opens it.
 */
final class Groups953Fixture {
    private static final String SETTINGS = "com.android.settings", CHROME = "com.android.chrome";
    private static final int S = PerAppAutomationSettings.SINGLE;
    private final Instrumentation inst;
    private final Context context;
    private int checks;

    private Groups953Fixture(Instrumentation inst) {
        this.inst = inst;
        this.context = inst.getTargetContext();
    }

    static int run(Instrumentation inst) throws Exception {
        Groups953Fixture fixture = new Groups953Fixture(inst);
        Context context = fixture.context;
        SharedPreferences store = context.getSharedPreferences(AutomationGroups.STORE, Context.MODE_PRIVATE);
        Set<String> groupsBefore = store.getStringSet(AutomationGroups.GROUPS, null);
        Set<String> skipsBefore = store.getStringSet(AutomationGroups.SKIPS, null);
        Map<String, PerAppAutomationSettings.Rule> rulesBefore = PerAppAutomationSettings.load(context);
        Set<String> offBefore = PerAppAutomationSettings.turnedOff(context);
        try {
            store.edit().remove(AutomationGroups.GROUPS).remove(AutomationGroups.SKIPS).commit();
            for (String pkg : rulesBefore.keySet()) fixture.save(pkg, PerAppAutomationSettings.DEFAULT);
            fixture.model();
            fixture.firstUse();
            fixture.withRules();
            fixture.groupsPage();
            fixture.search();
        } finally {
            SharedPreferences.Editor edit = store.edit();
            if (groupsBefore == null) edit.remove(AutomationGroups.GROUPS); else edit.putStringSet(AutomationGroups.GROUPS, groupsBefore);
            if (skipsBefore == null) edit.remove(AutomationGroups.SKIPS); else edit.putStringSet(AutomationGroups.SKIPS, skipsBefore);
            edit.commit();
            Set<String> pkgs = new java.util.HashSet<>(rulesBefore.keySet());
            pkgs.add(SETTINGS);
            for (String pkg : pkgs) {
                fixture.save(pkg, rulesBefore.getOrDefault(pkg, PerAppAutomationSettings.DEFAULT));
                PerAppAutomationSettings.setTurnedOff(context, pkg, offBefore.contains(pkg));
            }
        }
        return fixture.checks;
    }

    private void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        checks++;
    }

    private void save(String pkg, PerAppAutomationSettings.Rule next) {
        PerAppAutomationSettings.save(context, pkg,
                PerAppAutomationSettings.load(context).getOrDefault(pkg, PerAppAutomationSettings.DEFAULT), next);
    }

    private void saveGroup() {
        check(AutomationGroups.save(context, new AutomationGroups.Group("g1", "Video apps", true, "", List.of(CHROME),
                PerAppAutomationSettings.DEFAULT.withGesture(S, 5))), "Save a group");
    }

    // ---- Pure parts ----

    private void model() {
        SettingsSearch.Entry entry = null;
        for (SettingsSearch.Entry each : SettingsSearch.ENTRIES) if ("App groups".equals(each.title())) entry = each;
        check(entry != null && "App groups".equals(entry.find()), "The App groups search result names its page");
    }

    // ---- No app automations yet: the first-use page links to App groups beside Manage defaults ----

    private void firstUse() throws Exception {
        Activity page = open(new Intent(context, PerAppAutomationsActivity.class));
        View decor = page.getWindow().getDecorView();
        try {
            check(text(decor, "automation-empty-groups").equals("App groups ›"),
                    "With no app automations and no groups, the first-use page offers App groups: "
                            + text(decor, "automation-empty-groups"));
            check(find(decor, "automation-groups-heading") == null && find(decor, "automation-groups") == null,
                    "The Automations page no longer lists the groups");
            capture("groups-953-first-use");
        } finally {
            close(page);
        }
        saveGroup();
        page = open(new Intent(context, PerAppAutomationsActivity.class));
        decor = page.getWindow().getDecorView();
        try {
            check(text(decor, "automation-empty-groups").equals("App groups (1) ›"), "It says how many groups there are");
            Instrumentation.ActivityMonitor monitor = inst.addMonitor(PerAppAutomationsActivity.class.getName(), null, false);
            try {
                click(decor, "automation-empty-groups");
                Activity groups = inst.waitForMonitorWithTimeout(monitor, 5000);
                check(groups != null && groups.getIntent().getBooleanExtra(PerAppAutomationsActivity.EXTRA_GROUPS, false),
                        "App groups opens the App groups page");
                if (groups != null) close(groups);
            } finally {
                inst.removeMonitor(monitor);
            }
        } finally {
            close(page);
        }
    }

    // ---- With app automations: the link in the top row ----

    private void withRules() throws Exception {
        save(SETTINGS, PerAppAutomationSettings.DEFAULT.withLayout(S, AppPreferences.WindowLayout.LANDSCAPE));
        Activity page = open(new Intent(context, PerAppAutomationsActivity.class));
        View decor = page.getWindow().getDecorView();
        try {
            long until = android.os.SystemClock.uptimeMillis() + 3000;
            while (text(decor, "automation-groups-link").isEmpty() && android.os.SystemClock.uptimeMillis() < until)
                android.os.SystemClock.sleep(100);
            inst.waitForIdleSync();
            check(text(decor, "automation-groups-link").equals("App groups (1) ›"),
                    "The top row links to App groups with the count: " + text(decor, "automation-groups-link"));
            int width = context.getResources().getDisplayMetrics().widthPixels;
            boolean[] inline = new boolean[1];
            int[] color = new int[1];
            Rect link = new Rect(), add = new Rect(), manage = new Rect(), list = new Rect(), count = new Rect();
            inst.runOnMainSync(() -> {
                View groupsLink = decor.findViewWithTag("automation-groups-link");
                inline[0] = !"automation-groups-line".equals(((View) groupsLink.getParent()).getTag());
                groupsLink.getGlobalVisibleRect(link);
                color[0] = ((android.widget.TextView) groupsLink).getCurrentTextColor();
                decor.findViewWithTag("automation-manage-defaults").getGlobalVisibleRect(manage);
                decor.findViewWithTag("automation-list-actions").getGlobalVisibleRect(list);
                View row = decor.findViewWithTag("automation-count-row");
                if (row instanceof android.view.ViewGroup group) group.getChildAt(0).getGlobalVisibleRect(count);
                View addButton = findText(decor, PerAppAutomationsView.ADD_LABEL);
                if (addButton != null) addButton.getGlobalVisibleRect(add);
            });
            // Right after the count on the left, in cyan like the app's other "›" links.
            check(color[0] == PodUi.CYAN, "App groups is cyan");
            if (width >= 1440) {
                check(inline[0], "In landscape and widescreen it sits in the top row");
                check(link.left >= count.right - 2 && link.right < add.left
                                && Math.abs(link.centerY() - count.centerY()) <= 4,
                        "Right after the count, before Add automation: " + link + " " + count + " " + add);
            } else {
                check(!inline[0], "In portrait it gets a line of its own");
                check(link.top >= manage.bottom - 2 && link.left <= list.left + PodUi.dp(context, 10),
                        "Under the row, at its left: " + link + " " + manage + " " + list);
            }
            check(link.height() >= PodUi.dp(context, 32) && link.width() > 0, "A comfortable target");
            capture("groups-953-main");
            Instrumentation.ActivityMonitor monitor = inst.addMonitor(PerAppAutomationsActivity.class.getName(), null, false);
            try {
                click(decor, "automation-groups-link");
                Activity groups = inst.waitForMonitorWithTimeout(monitor, 5000);
                check(groups != null && groups.getIntent().getBooleanExtra(PerAppAutomationsActivity.EXTRA_GROUPS, false),
                        "The link opens the App groups page");
                if (groups != null) close(groups);
            } finally {
                inst.removeMonitor(monitor);
            }
        } finally {
            close(page);
        }
    }

    // ---- The App groups page ----

    private void groupsPage() throws Exception {
        Activity page = open(new Intent(context, PerAppAutomationsActivity.class)
                .putExtra(PerAppAutomationsActivity.EXTRA_GROUPS, true));
        View decor = page.getWindow().getDecorView();
        try {
            check(findText(decor, PerAppAutomationsActivity.GROUPS_TITLE) != null, "The page is titled App groups");
            check(text(decor, "automation-groups-intro").equals(PerAppAutomationsActivity.GROUPS_INTRO),
                    "It says what groups do");
            check(text(decor, "automation-groups-count").equals("1 group"), "It counts the groups");
            check(find(decor, "automation-new-group") != null && find(decor, "automation-new-group").isShown(),
                    "+ New group is at the top");
            check(find(decor, "automation-group-card-g1") != null && find(decor, "automation-group-card-g1").isShown(),
                    "The group's card is listed");
            // The app cards' columns: 1 in portrait, 2 in landscape, 3 in widescreen.
            int[] widths = new int[2];
            inst.runOnMainSync(() -> {
                widths[0] = find(decor, "automation-group-card-g1").getWidth();
                widths[1] = find(decor, "automation-groups").getWidth();
            });
            int screen = context.getResources().getDisplayMetrics().widthPixels;
            int columns = Math.round((float) (widths[1] + PodUi.dp(context, 10)) / (widths[0] + PodUi.dp(context, 10)));
            check(columns == (screen >= 1920 ? 3 : screen >= 1440 ? 2 : 1),
                    "Group cards use the app cards' columns: " + columns + " at " + screen);
            check(text(decor, "automation-groups-empty-title").isEmpty(), "No empty message with a group");
            View tabs = find(decor, "automation-list-tabs");
            check(find(decor, "automation-connect-card") == null && (tabs == null || !tabs.isShown()),
                    "No display cards or automation tabs on this page");
            capture("groups-953-page");
            click(decor, "automation-group-card-g1");
            check(text(decor, "automation-group-title").equals("Video apps"), "A card opens the group editor");
            inst.runOnMainSync(page::onBackPressed);
            inst.waitForIdleSync();
            check(find(decor, "automation-group-card-g1") != null && find(decor, "automation-group-card-g1").isShown()
                            && !page.isFinishing(), "Back from the editor returns to the App groups page");
        } finally {
            close(page);
        }
    }

    // ---- The search result ----

    private void search() throws Exception {
        Instrumentation.ActivityMonitor monitor = inst.addMonitor(PerAppAutomationsActivity.class.getName(), null, false);
        Activity main = null;
        try {
            main = inst.startActivitySync(new Intent(context, PerAppAutomationsActivity.class)
                    .putExtra(SettingsSearch.EXTRA_FIND, "App groups").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            Activity first = inst.waitForMonitorWithTimeout(monitor, 2000);
            Activity groups = first != null && first.getIntent().getBooleanExtra(PerAppAutomationsActivity.EXTRA_GROUPS, false)
                    ? first : inst.waitForMonitorWithTimeout(monitor, 5000);
            check(groups != null && groups.getIntent().getBooleanExtra(PerAppAutomationsActivity.EXTRA_GROUPS, false),
                    "The App groups search result opens the App groups page");
            if (groups != null) close(groups);
        } finally {
            inst.removeMonitor(monitor);
            if (main != null) close(main);
        }
    }

    // ---- Helpers ----

    private Activity open(Intent intent) {
        Activity page = inst.startActivitySync(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        inst.waitForIdleSync();
        return page;
    }

    private void close(Activity page) {
        inst.runOnMainSync(page::finish);
        inst.waitForIdleSync();
    }

    private static View find(View decor, String tag) {
        return decor.findViewWithTag(tag);
    }

    private static View findText(View root, String value) {
        if (root instanceof TextView text && text.isShown()
                && text.getText().toString().replace(' ', ' ').equals(value)) return root;
        if (root instanceof android.view.ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = findText(group.getChildAt(i), value);
                if (found != null) return found;
            }
        return null;
    }

    private String text(View decor, String tag) {
        String[] out = new String[1];
        inst.runOnMainSync(() -> {
            View view = decor.findViewWithTag(tag);
            out[0] = view instanceof TextView text && view.isShown()
                    ? text.getText().toString().replace(' ', ' ') : "";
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
