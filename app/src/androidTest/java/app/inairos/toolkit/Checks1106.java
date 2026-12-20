package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

final class Checks1106 {
    static String run(Instrumentation test) throws Exception {
        ConnectAutomation.Rule plain = ConnectAutomation.DEFAULT;
        ConnectAutomation.Rule start = plain.withApp("example.cinema").withAi3d(true);
        ConnectAutomation.Modes modes = new ConnectAutomation.Modes(plain, start);
        require(PerAppAutomationsActivity.triggerMatches(modes, 4, false, true, false),
                "AI 3D filter misses the configured 3D Starts action");
        require(!PerAppAutomationsActivity.triggerMatches(modes, 4, true, false, false),
                "AI 3D from the other mode leaked into Single-window");
        require(!PerAppAutomationsActivity.triggerMatches(new ConnectAutomation.Modes(plain, start.withAi3d(false)),
                4, true, true, false), "A 3D rule without the action matched AI 3D");
        orders();
        for (String name : new String[]{"Filter automations", "Sort automations"}) {
            require(SettingsSearch.search(name).stream().anyMatch(e -> e.title().equals(name)
                    && e.page() == PerAppAutomationsActivity.class), "Settings search " + name);
            require(AllSettingsCatalog.rows().stream().anyMatch(row -> row.name().equals(name)
                    && !row.description().isBlank()), "All settings " + name);
        }
        Context context = test.getTargetContext();
        ConnectAutomation.Trigger trigger = ConnectAutomation.Trigger.MODE3D_START;
        ConnectAutomation.Modes saved = ConnectAutomation.modes(context, trigger);
        Activity activity = null;
        try {
            require(ConnectAutomation.save(context, trigger, modes.withOn(false)), "Seed 3D Starts");
            activity = test.startActivitySync(new Intent(context, PerAppAutomationsActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            test.waitForIdleSync();
            View decor = activity.getWindow().getDecorView();
            test.runOnMainSync(() -> {
                View tab = decor.findViewWithTag("automation-tab-all");
                require(tab != null && tab.performClick(), "Select All window modes");
                PodUi.Selector filter = decor.findViewWithTag("automation-filter-menu");
                PodUi.Selector sort = decor.findViewWithTag("automation-sort-menu");
                require(filter.isShown() && sort.isShown(), "Header for display-only rules");
                open(filter);
                pressInMenu(decor, "AI 3D");
                require(filter.isOpen() && label(filter).equals("AI 3D"), "Selected AI 3D label");
                require(decor.findViewWithTag("automation-mode3d-card").isShown()
                        && !decor.findViewWithTag("automation-connect-card").isShown(), "AI 3D results");
                pressInMenu(decor, "Turned off");
                require(label(filter).contains("Turned off") && !label(filter).equals("All rules")
                        && decor.findViewWithTag("automation-mode3d-card").isShown(), "Both filters apply");
                pressInMenu(decor, "Done");
                open(sort);
                pressInMenu(decor, "Name Z to A");
                require(label(sort).equals("Name Z to A") && !sort.isOpen(), "Active Z to A order");
                open(sort);
                pressInMenu(decor, "Last triggered");
                require(label(sort).equals("Last triggered"), "Active last-triggered order");
                open(filter);
                pressInMenu(decor, "Gesture mode");
                require(!decor.findViewWithTag("automation-mode3d-card").isShown(), "No cross-filter false positive");
                pressInMenu(decor, "Clear filters");
                require(label(filter).equals("All rules") && label(sort).equals("Last triggered"), "Independent clear");
                pressInMenu(decor, "Done");
                View single = decor.findViewWithTag("automation-tab-single");
                View multi = decor.findViewWithTag("automation-tab-multi");
                require(single.performClick() && single.isSelected(), "Select Single-window");
                open(filter);
                require(menuAction(decor, "Window position").isEnabled(), "Multi-window filter remains available");
                pressInMenu(decor, "Window position");
                require(multi.isSelected() && label(filter).equals("Window position"),
                        "Selecting Window position opens the Multi-window list");
                pressInMenu(decor, "Done");
                require(single.performClick() && label(filter).equals("All rules"),
                        "Single-window pauses the multi-window filter");
                require(multi.performClick() && label(filter).equals("Window position"),
                        "Multi-window restores the selection");
                require(tab.performClick(), "Return to All");
                open(filter);
                pressInMenu(decor, "Clear filters");
                pressInMenu(decor, "AI 3D");
            });
            test.waitForIdleSync();
            test.runOnMainSync(() -> {
                View clear = menuAction(decor, "Clear filters");
                View done = menuAction(decor, "Done");
                int touchHeight = PodUi.dp(context, 48);
                require(clear.getHeight() >= touchHeight && done.getHeight() >= touchHeight,
                        "Checklist footer has full touch targets");
                int gap = Math.max(done.getLeft() - clear.getRight(), clear.getLeft() - done.getRight());
                require(gap >= PodUi.dp(context, 12), "Checklist footer actions have a visible gap");
                done.requestRectangleOnScreen(new android.graphics.Rect(0, 0, done.getWidth(), done.getHeight()), true);
            });
            test.waitForIdleSync();
            android.graphics.Bitmap shot = test.getUiAutomation().takeScreenshot();
            java.io.File dir = new java.io.File(context.getExternalFilesDir(null), "audit/checks1106");
            require(dir.isDirectory() || dir.mkdirs(), "Create preview directory");
            try (java.io.FileOutputStream out = new java.io.FileOutputStream(new java.io.File(dir, "filter.png"))) {
                require(shot.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out), "Save filter preview");
            } finally { shot.recycle(); }
        } finally {
            if (activity != null) test.runOnMainSync(activity::finish);
            ConnectAutomation.save(context, trigger, saved);
        }
        return "AI 3D, checklist selection and spacing, Multi-window navigation, combined results, clear, sort and both searches";
    }

    private static void orders() {
        var renamed = new AutomationRuleList.Item("a", "Zulu", "", true, "", false, "Alpha");
        var recent = new AutomationRuleList.Item("b", "Beta", "");
        var never = new AutomationRuleList.Item("c", "Charlie", "");
        var dim = new AutomationRuleList.Item("d", "Delta", "", true, "", false, "", true);
        var rows = new java.util.ArrayList<>(java.util.List.of(never, dim, recent, renamed));
        var times = java.util.Map.of("b", 200L, "a", 100L, "d", 300L);
        PerAppAutomationsActivity.sortAppCards(rows, 0, times);
        require(rows.equals(java.util.List.of(renamed, recent, never, dim)), "Sort by displayed name");
        PerAppAutomationsActivity.sortAppCards(rows, 1, times);
        require(rows.equals(java.util.List.of(never, recent, renamed, dim)), "Descending order keeps dimmed last");
        PerAppAutomationsActivity.sortAppCards(rows, 2, times);
        require(rows.equals(java.util.List.of(recent, renamed, never, dim)), "Numeric trigger time and never triggered");
    }

    private static void open(PodUi.Selector selector) {
        require(selector.getChildAt(0).performClick() && selector.isOpen(), "Open selector");
    }

    private static String label(PodUi.Selector selector) {
        return ((TextView) selector.getChildAt(0)).getText().toString();
    }

    private static void pressInMenu(View decor, String label) {
        require(menuAction(decor, label).performClick(), "Tap menu item " + label);
    }

    private static View menuAction(View decor, String label) {
        ViewGroup content = decor.findViewById(android.R.id.content);
        View target = find(content.getChildAt(content.getChildCount()-1), label);
        require(target != null, "Find menu item " + label);
        return target;
    }

    private static View find(View node, String label) {
        if (node instanceof TextView text && label.contentEquals(text.getText()) && node.isClickable()) return node;
        if (node instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) {
            View found = find(group.getChildAt(i), label);
            if (found != null) return found;
        }
        return null;
    }

    static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
