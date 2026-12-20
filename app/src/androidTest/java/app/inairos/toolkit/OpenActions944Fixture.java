package app.inairos.toolkit;

import android.app.Instrumentation;
import android.os.Handler;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Map;

/**
 * The helper's new-window check, which
 * also runs the "when it opens" actions, starts on window events when only those actions are set. In 932..943 it
 * started only with a Window position rule, so open actions alone never ran. Drives the real scheduling code on a
 * helper with no device access; nothing it schedules runs.
 */
final class OpenActions944Fixture {
    private int checks;

    private void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        checks++;
    }

    static int run(Instrumentation inst) throws Exception {
        OpenActions944Fixture fixture = new OpenActions944Fixture();
        PrivilegedUserService helper = new PrivilegedUserService(null);
        inst.waitForIdleSync();
        Throwable[] failure = new Throwable[1];
        inst.runOnMainSync(() -> {
            try {
                fixture.schedule(helper);
            } catch (Throwable error) {
                failure[0] = error;
            }
        });
        if (failure[0] instanceof Error error) throw error;
        if (failure[0] instanceof Exception exception) throw exception;
        return fixture.checks;
    }

    /** Main thread, so nothing posted here can run before it is cleared. */
    private void schedule(PrivilegedUserService helper) throws Exception {
        Handler main = (Handler) read(helper, "main");
        Runnable check = (Runnable) read(helper, "enforceWindowPositionAction");
        try {
            set(helper, "controllerEnabled", true);
            main.removeCallbacksAndMessages(null);

            started(helper);
            check(!main.hasCallbacks(check), "No new-window check without any rule");
            main.removeCallbacksAndMessages(null);

            set(helper, "openActionRules", Map.of("qa.open.app", PerAppAutomationSettings.OPEN_FULLSCREEN));
            started(helper);
            check(main.hasCallbacks(check),
                    "The new-window check starts with only \"when it opens\" actions (no Window position rule)");
            main.removeCallbacksAndMessages(null);

            set(helper, "openActionRules", Map.of("qa.open.app", PerAppAutomationSettings.OPEN_RECENTER));
            started(helper);
            check(main.hasCallbacks(check), "Recenter alone starts it too");
            main.removeCallbacksAndMessages(null);

            set(helper, "openActionRules", Map.of());
            set(helper, "windowPositionRules", Map.of("qa.position.app", WindowPositionRules.CENTER));
            started(helper);
            check(main.hasCallbacks(check), "Window position rules still start it");
            main.removeCallbacksAndMessages(null);

            set(helper, "openActionRules", Map.of("qa.open.app", PerAppAutomationSettings.OPEN_FULLSCREEN));
            set(helper, "controllerEnabled", false);
            started(helper);
            check(!main.hasCallbacks(check), "Nothing starts while Toolkit's controls are stopped");
        } finally {
            main.removeCallbacksAndMessages(null);
            set(helper, "controllerEnabled", false);
            set(helper, "openActionRules", Map.of());
            set(helper, "windowPositionRules", Map.of());
        }
    }

    private static void started(PrivilegedUserService helper) throws Exception {
        Method method = PrivilegedUserService.class.getDeclaredMethod("scheduleWindowLayoutEnforcement");
        method.setAccessible(true);
        method.invoke(helper);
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
