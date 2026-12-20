package app.inairos.toolkit;

import java.util.List;

/** Runs once on the existing capacity worker. Each decision uses the windows open for that launch. */
final class ConnectAppSequence {
    interface Host {
        boolean current();
        boolean extraAllowed();
        default boolean startAllowsExtras() { return extraAllowed(); }
        List<WindowCapacity.Slot> windows();
        String open(String pkg, boolean additional);
        default String runShortcut(LaunchTarget target) { return "shortcut_unavailable"; }
        boolean awaitWindow(String pkg) throws InterruptedException;
    }

    record Result(int outcome, int reason, int opened) {}

    static boolean contains(List<WindowCapacity.Slot> windows, String pkg) {
        if (windows == null) return false;
        for (WindowCapacity.Slot slot : windows) if (pkg.equals(slot.pkg())) return true;
        return false;
    }

    static Result run(List<String> apps, boolean skipOpen, Host host) throws InterruptedException {
        return run(apps, skipOpen, false, host);
    }

    static Result run(List<String> apps, boolean skipOpen, boolean companions, Host host) throws InterruptedException {
        int opened = 0;
        int reason = AutomationResults.APP_OPEN;
        if (!host.current() || !(companions ? ConnectAutomation.validSelection(apps) : ConnectAutomation.validLaunchList(apps)) || apps.isEmpty())
            return new Result(AutomationResults.FAILED, AutomationResults.NOT_CONFIRMED, 0);
        try {
            boolean startIn2d = (companions || apps.size() > 1) && host.startAllowsExtras();
            for (int i = 0; i < apps.size(); i++) {
                if (!host.current()) break;
                if ((companions || i > 0) && (!startIn2d || !host.extraAllowed())) {
                    reason = AutomationResults.EXTRA_APPS_2D;
                    break;
                }
                String pkg = apps.get(i);
                if (ConnectAutomation.shortcut(pkg)) {
                    String result = host.runShortcut(LaunchTarget.parse(pkg));
                    if ("accepted".equals(result)) { opened++; continue; }
                    if ("permission_needed".equals(result)) reason = AutomationResults.SHORTCUT_BACKGROUND;
                    else if ("shortcut_unavailable".equals(result) || "app_unavailable".equals(result))
                        reason = AutomationResults.SHORTCUT_UNAVAILABLE;
                    else return new Result(AutomationResults.FAILED, AutomationResults.NOT_CONFIRMED, opened);
                    continue;
                }
                List<WindowCapacity.Slot> windows = host.windows();
                if (windows == null) return new Result(AutomationResults.FAILED, AutomationResults.NOT_CONFIRMED, opened);
                if (skipOpen && contains(windows, pkg)) continue;
                String outcome = host.open(pkg, companions || i > 0);
                if ("already_open".equals(outcome)) continue;
                if ("unavailable".equals(outcome)) {
                    reason = AutomationResults.APP_UNAVAILABLE;
                    continue;
                }
                if (WindowCapacity.SKIPPED.equals(outcome)) {
                    reason = AutomationResults.WINDOW_CAPACITY;
                    continue;
                }
                if (!"accepted".equals(outcome)) {
                    int failure = WindowCapacity.CLOSE_SENT.equals(outcome) ? AutomationResults.CLOSE_SENT
                            : "busy".equals(outcome) ? AutomationResults.POPUP_BUSY : AutomationResults.NOT_CONFIRMED;
                    return new Result(AutomationResults.FAILED, failure, opened);
                }
                opened++;
                if (startIn2d && (companions || i + 1 < apps.size()) && !host.awaitWindow(pkg))
                    return new Result(AutomationResults.FAILED, AutomationResults.NOT_CONFIRMED, opened);
            }
        } catch (RuntimeException unavailable) {
            return new Result(AutomationResults.FAILED, AutomationResults.NOT_CONFIRMED, opened);
        }
        if (opened == 0) return new Result(AutomationResults.SKIPPED, reason, 0);
        return new Result(AutomationResults.APPLIED, reason == AutomationResults.APP_OPEN ? AutomationResults.NONE : reason, opened);
    }

    private ConnectAppSequence() {}
}
