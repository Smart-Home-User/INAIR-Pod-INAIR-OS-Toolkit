package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.view.View;
import android.widget.TextView;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;

/**
 * A Single-window action runs only in Single-window and a Multi-window one only in Multi-window; the other
 * mode's actions are left alone with no yellow "skipped" line (Run now on an app in Multi-window said "AI 3D: needs
 * Single-window"). And the external display editor's "Open an app" menu checks the chosen app, not Leave unchanged.
 */
final class Mode954 {
    private static final String CHROME = "com.android.chrome";
    private final Instrumentation inst;
    private final Context context;
    private int checks;

    Mode954(Instrumentation inst) {
        this.inst = inst;
        this.context = inst.getTargetContext();
    }

    private void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        checks++;
    }

    int run() throws Exception {
        results();
        appMenu();
        return checks;
    }

    // ---- The helper records no "other window mode" skips ----

    private void results() throws Exception {
        check(AutomationResults.otherWindowMode(AutomationResults.NEEDS_SINGLE)
                        && AutomationResults.otherWindowMode(AutomationResults.NEEDS_MULTI)
                        && AutomationResults.otherWindowMode(AutomationResults.WINDOW_MODE)
                        && !AutomationResults.otherWindowMode(AutomationResults.NEEDS_3D)
                        && !AutomationResults.otherWindowMode(AutomationResults.NOT_CONFIRMED),
                "Only the window-mode reasons count as the other mode's");
        PrivilegedUserService helper = new PrivilegedUserService(null);
        Method record = PrivilegedUserService.class.getDeclaredMethod("recordAutomationResult",
                String.class, int.class, int.class, int.class, int.class);
        record.setAccessible(true);
        Field field = PrivilegedUserService.class.getDeclaredField("automationResults");
        field.setAccessible(true);
        Map<?, ?> stored = (Map<?, ?>) field.get(helper);
        record.invoke(helper, "qa.mode.app", AutomationResults.AI3D, AutomationResults.SKIPPED,
                AutomationResults.NEEDS_SINGLE, 1);
        record.invoke(helper, "qa.mode.app", AutomationResults.LAYOUT, AutomationResults.SKIPPED,
                AutomationResults.NEEDS_MULTI, 1);
        record.invoke(helper, "qa.mode.app", AutomationResults.POSITION, AutomationResults.SKIPPED,
                AutomationResults.NEEDS_MULTI, 1);
        record.invoke(helper, "toolkit.glasses.connect", ConnectAutomation.RESULT_OPEN, AutomationResults.SKIPPED,
                AutomationResults.WINDOW_MODE, 0);
        check(stored.isEmpty(), "The other window mode's actions leave no result: " + stored);
        record.invoke(helper, "qa.mode.app", AutomationResults.AI3D, AutomationResults.SKIPPED,
                AutomationResults.NEEDS_3D, 1);
        check(stored.size() == 1, "A real reason (needs 3D display mode) is still reported");
        check(AutomationResults.TEST_OTHER_MODE != AutomationResults.TEST_RAN
                        && AutomationResults.TEST_OTHER_MODE != AutomationResults.TEST_NOTHING,
                "Run now has its own answer when only the other mode's actions are set");
    }

    // ---- "Open an app" checks the chosen app ----

    private void appMenu() throws Exception {
        ConnectAutomation.Trigger trigger = ConnectAutomation.Trigger.CONNECT;
        ConnectAutomation.Modes before = ConnectAutomation.modes(context, trigger);
        try {
            check(ConnectAutomation.save(context, trigger, ConnectAutomation.DEFAULT.withApp(CHROME)
                    .withOpen(ConnectAutomation.WINDOW_CONTROLS)), "Set an app to open");
            String[] labels = menu(true);
            check(labels.length == 4 && "Choose shortcut…".equals(labels[3])
                            && PerAppAutomationsActivity.CHOOSE_OTHER_APP.equals(labels[2])
                            && "Chrome".equals(labels[1]) && PerAppAutomationsActivity.LEAVE_UNCHANGED.equals(labels[0]),
                    "The menu lists the chosen app, then Choose another app: " + String.join("|", labels));
            check(ConnectAutomation.save(context, trigger, ConnectAutomation.DEFAULT
                    .withOpen(ConnectAutomation.WINDOW_CONTROLS)), "Clear the app");
            labels = menu(false);
            check(labels.length == 3 && labels[1].startsWith("Choose app") && "Choose shortcut…".equals(labels[2]),
                    "With no app: Leave unchanged, Choose app, Choose shortcut");
        } finally {
            ConnectAutomation.save(context, trigger, before);
        }
    }

    /** Opens the external display editor's Single-window tab and reads the "Open an app" menu. */
    private String[] menu(boolean appSet) throws Exception {
        Activity page = inst.startActivitySync(new Intent(context, PerAppAutomationsActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        inst.waitForIdleSync();
        View decor = page.getWindow().getDecorView();
        String[][] out = new String[1][];
        int[] selected = {-1};
        try {
            inst.runOnMainSync(() -> decor.findViewWithTag("automation-connect-card").performClick());
            inst.waitForIdleSync();
            inst.runOnMainSync(() -> {
                View single = decor.findViewWithTag("automation-edit-single");
                if (single != null) single.performClick();
            });
            inst.waitForIdleSync();
            inst.runOnMainSync(() -> {
                PodUi.Selector app = decor.findViewWithTag("automation-connect-app");
                if (app == null) throw new AssertionError("No Open an app menu");
                try {
                    Field options = PodUi.Selector.class.getDeclaredField("options");
                    options.setAccessible(true);
                    List<?> list = (List<?>) options.get(app);
                    out[0] = new String[list.size()];
                    for (int i = 0; i < list.size(); i++) out[0][i] = ((TextView) list.get(i)).getText().toString();
                } catch (ReflectiveOperationException failure) {
                    throw new AssertionError(failure);
                }
                selected[0] = app.selectedIndex();
            });
            check(selected[0] == (appSet ? 1 : 0), appSet ? "The chosen app is checked" : "Leave unchanged is checked");
        } finally {
            inst.runOnMainSync(page::finish);
            inst.waitForIdleSync();
        }
        return out[0];
    }
}
