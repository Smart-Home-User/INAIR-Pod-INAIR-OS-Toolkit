package app.inairos.toolkit;

import android.content.ComponentName;
import android.os.IBinder;
import java.lang.reflect.Executable;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import org.lsposed.hiddenapibypass.HiddenApiBypass;

/** Read-only, Binder-only task getter. No provider, Intent, UI or API-exemption changes. */
final class NativePopupTaskReader {
    private record Readers(Method service, Method tasks, Method binder) {}
    private static volatile Readers cached;
    private NativePopupTaskReader() {}

    private static Method method(Class<?> owner, String name, boolean isStatic, Class<?>... args)
            throws ReflectiveOperationException {
        for (Executable member : HiddenApiBypass.getDeclaredMethods(owner)) {
            if (member instanceof Method method && method.getDeclaringClass() == owner
                    && method.getName().equals(name)
                    && Modifier.isStatic(method.getModifiers()) == isStatic
                    && java.util.Arrays.equals(method.getParameterTypes(), args)) {
                method.setAccessible(true); return method;
            }
        }
        throw new NoSuchMethodException("Fixed task getter unavailable");
    }
    private static Readers readers() throws ReflectiveOperationException {
        Readers result = cached;
        if (result != null) return result;
        synchronized (NativePopupTaskReader.class) {
            result = cached;
            if (result == null) {
                result = new Readers(method(Class.forName("android.app.ActivityTaskManager"),"getService",true),
                        method(Class.forName("android.app.IActivityTaskManager"),"getAllRootTaskInfosOnDisplay",false,int.class),
                        method(Class.forName("android.window.WindowContainerToken"),"asBinder",false));
                cached = result;
            }
        }
        return result;
    }
    static NativePopupTask.Observation read(int display) {
        if (display < 3) return refused(NativePopupTask.ReadStatus.OUT_OF_SCOPE);
        try {
            Readers readers = readers();
            Object service = readers.service().invoke(null);
            if (service == null) return refused(NativePopupTask.ReadStatus.API_UNAVAILABLE);
            Object result = readers.tasks().invoke(service, display);
            if (!(result instanceof java.util.List<?> list)) return refused(NativePopupTask.ReadStatus.MALFORMED_RESULT);
            if (list.isEmpty()) return refused(NativePopupTask.ReadStatus.NO_ROOT);
            if (list.size() != 1) return refused(NativePopupTask.ReadStatus.MULTIPLE_ROOTS);
            Object task = list.get(0);
            return decode(display,task,readers.binder());
        } catch (IllegalArgumentException invalid) {
            return refused(NativePopupTask.ReadStatus.INVALID_TASK);
        } catch (Exception unavailable) {
            return refused(NativePopupTask.ReadStatus.API_UNAVAILABLE);
        }
    }
    static NativePopupTask.Observation decode(int display,Object task,Method binderMethod)
            throws ReflectiveOperationException {
        if (task == null) return refused(NativePopupTask.ReadStatus.INVALID_TASK);
        Class<?> type = task.getClass();
        if (type.getField("displayId").getInt(task) != display)
            return refused(NativePopupTask.ReadStatus.INVALID_TASK);
        Object container = type.getField("token").get(task);
        Object binder = container == null ? null : binderMethod.invoke(container);
        Object top = type.getField("topActivity").get(task);
        Object children = type.getField("childTaskIds").get(task);
        if (!(binder instanceof IBinder token) || !token.isBinderAlive()
                || !(top instanceof ComponentName) || !(children instanceof int[] ids))
            return refused(NativePopupTask.ReadStatus.INVALID_TASK);
        return new NativePopupTask.Observation(new NativePopupTask.Identity(token, display,
                type.getField("taskId").getInt(task), top, ids), NativePopupTask.ReadStatus.READY);
    }
    private static NativePopupTask.Observation refused(NativePopupTask.ReadStatus status) {
        return new NativePopupTask.Observation(null, status);
    }
}
