package app.inairos.toolkit;

import android.content.ComponentName;
import android.view.Display;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.List;

final class Close998Checks {
    public static class Root {
        public int displayId, taskId, userId;
        public int[] childTaskIds, childTaskUserIds = {0};
        public String[] childTaskNames;
        public ComponentName topActivity;
        Root(int display, int task, String pkg) {
            displayId = display;
            taskId = task;
            topActivity = new ComponentName(pkg, pkg + ".Main");
            childTaskIds = new int[]{task};
            childTaskNames = new String[]{topActivity.flattenToShortString()};
        }
    }

    public static class Surface {
        public String name = "vitual_display_main", ownerPackageName = "com.duoping.launcher";
        public int type = 5, ownerUid = 1000, state = Display.STATE_ON;
    }

    public static class Platform {
        int displayCalls, taskCalls;
        boolean interrupt;
        public void removeDisplayTask(int id) {
            check(id == 9, "exact display");
            displayCalls++;
            if (interrupt) throw new IllegalStateException("synthetic lost response");
        }
        public boolean removeTask(int id) { check(id == 21, "exact task"); taskCalls++; return true; }
    }

    private static void check(boolean condition, String reason) {
        if (!condition) throw new AssertionError(reason);
    }

    static void run() throws ReflectiveOperationException {
        HomeArrival home = new HomeArrival();
        home.observe(1);
        home.observe(0);
        check(!home.ready(false, true, true) && home.pending(), "Closing must wait for late Home focus");
        check(home.waitAgain() && home.ready(true, true, true), "Late arrival selects Native Air Mouse");
        home.done();
        check(!home.ready(true, true, true), "Choosing a custom mode on idle Home stays put");
        home.appDisplayClosed();
        home.observe(1);
        check(home.ready(true, true, true), "A background window can remain when focus returns Home");
        check(!home.ready(true, true, false) && !home.pending(), "Sleep cancels the pending change");
        home.appDisplayClosed();
        check(!home.ready(true, false, true) && !home.pending(), "Native already active");
        home.appDisplayClosed();
        for (int i = 0; i < HomeArrival.MAX_WAITS; i++) check(home.waitAgain(), "Bounded settlement");
        check(!home.waitAgain() && !home.pending(), "Stop waiting if Home never appears");

        String pkg = "test.selected";
        var target = new DisplayModePanel.WindowTarget(9, 21, pkg, "", "", 100, 100, true, false);
        Root match = new Root(9, 21, pkg);
        Root other = new Root(11, 22, "test.second");
        check(PrivilegedUserService.soleCloseTarget(target, List.of(match, other)), "One selected task");
        check(!PrivilegedUserService.soleCloseTarget(target, List.of(match, match)), "Shared display");
        check(!PrivilegedUserService.soleCloseTarget(target, List.of(other)), "Stale selection");
        other.childTaskNames[0] = pkg + "/.Child";
        check(!PrivilegedUserService.soleCloseTarget(target, List.of(match, other)), "Another display contains this package");
        other.childTaskNames[0] = "unknown";
        check(!PrivilegedUserService.soleCloseTarget(target, List.of(match, other)), "Unreadable sibling");
        match.childTaskUserIds[0] = 10;
        check(!PrivilegedUserService.soleCloseTarget(target, List.of(match)), "Different Android profile");
        match.childTaskUserIds[0] = 0;
        match.childTaskNames[0] = "test.different/.Main";
        check(!PrivilegedUserService.soleCloseTarget(target, List.of(match)), "Mismatched leaf identity");

        Surface surface = new Surface();
        check(PrivilegedUserService.stockAppDisplay(surface), "Stock app slot");
        surface.ownerUid = 10001;
        check(!PrivilegedUserService.stockAppDisplay(surface), "Untrusted owner");
        surface.ownerUid = 1000; surface.type = 2;
        check(!PrivilegedUserService.stockAppDisplay(surface), "Physical display");
        surface.type = 5; surface.name = "vitual_display_launcher";
        check(!PrivilegedUserService.stockAppDisplay(surface), "Launcher display");

        Platform api = new Platform();
        Method close = Platform.class.getMethod("removeDisplayTask", int.class);
        check(PrivilegedUserService.dispatchClose(api, api, close, target, () -> true, () -> true, () -> true)
                && api.displayCalls == 1 && api.taskCalls == 0, "Exclusive native route");
        check(PrivilegedUserService.dispatchClose(api, api, close, target, () -> false, () -> true, () -> true)
                && api.taskCalls == 1, "Shared display only removes selected task");
        check(PrivilegedUserService.dispatchClose(api, null, null, target, () -> true, () -> true, () -> true)
                && api.taskCalls == 2, "Vanilla Android fallback");
        check(!PrivilegedUserService.dispatchClose(api, api, close, target, () -> false, () -> true, () -> false)
                && api.taskCalls == 2, "Replaced task receives no close");
        check(!PrivilegedUserService.dispatchClose(api, api, close, target, () -> true, () -> false, () -> true)
                && api.displayCalls == 1, "Stopped controller");
        api.interrupt = true;
        try {
            PrivilegedUserService.dispatchClose(api, api, close, target, () -> true, () -> true, () -> true);
            throw new AssertionError("Expected an uncertain delivery");
        } catch (InvocationTargetException expected) {
            check(api.displayCalls == 2 && api.taskCalls == 2, "Lost response cannot trigger another destructive request");
        }
    }
}
