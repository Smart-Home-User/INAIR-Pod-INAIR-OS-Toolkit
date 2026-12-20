package app.inairos.toolkit;

import java.lang.reflect.Method;

/** Read-only INAIR foreground display query, distinct from stale root-task focus. */
final class LiveDisplayFocus {
    /** Fixed outcomes only; no exception details, identifiers or stale-focus fallback. */
    enum ReadStatus {
        NOT_READ, READ, NEGATIVE_RESULT, UNSUPPORTED_API, NO_SERVICE,
        MALFORMED_RESULT, REFLECTION_FAILURE, SECURITY_FAILURE, RUNTIME_FAILURE
    }
    record Observation(int display, ReadStatus status) {}
    private static volatile Method serviceGetter;
    private static volatile Method focusGetter;
    private static volatile boolean unsupported;

    static int read() {
        return observe().display();
    }

    static Observation observe() {
        if (unsupported) return unavailable(ReadStatus.UNSUPPORTED_API);
        try {
            Method service = serviceGetter;
            if (service == null) {
                service = Class.forName("android.app.ActivityTaskManager").getMethod("getService");
                serviceGetter = service;
            }
            Object manager = service.invoke(null);
            if (manager == null) return unavailable(ReadStatus.NO_SERVICE);
            Method focus = focusGetter;
            if (focus == null) {
                // Vendor getter reads RootWindowContainer's top focused display;
                // getFocusedRootTaskInfo can retain a hidden Home task instead.
                focus = manager.getClass().getMethod("getTopFocusDisplayId");
                focus.setAccessible(true);
                focusGetter = focus;
            }
            Object result = focus.invoke(manager);
            if (!(result instanceof Number number)) return unavailable(ReadStatus.MALFORMED_RESULT);
            int display = number.intValue();
            return new Observation(display, display < 0 ? ReadStatus.NEGATIVE_RESULT : ReadStatus.READ);
        } catch (ClassNotFoundException | NoSuchMethodException missing) {
            unsupported = true;
            return unavailable(ReadStatus.UNSUPPORTED_API);
        } catch (ReflectiveOperationException | RuntimeException unavailable) {
            // A transient service failure must not disable a later retry. Unknown
            // is safer than falling back to potentially stale task focus.
            Throwable cause = unavailable instanceof java.lang.reflect.InvocationTargetException
                    ? unavailable.getCause() : unavailable;
            return unavailable(cause instanceof SecurityException ? ReadStatus.SECURITY_FAILURE
                    : cause instanceof RuntimeException ? ReadStatus.RUNTIME_FAILURE
                    : ReadStatus.REFLECTION_FAILURE);
        }
    }

    private static Observation unavailable(ReadStatus status) {
        return new Observation(-1, status);
    }
}
