package app.inairos.toolkit;

import android.view.Display;
import java.lang.reflect.Executable;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import org.lsposed.hiddenapibypass.HiddenApiBypass;

/** Fixed read-only getters; never replaces the process-wide hidden API exemption list. */
final class NativeDisplayMetadata {
    private record Readers(Method type, Method ownerPackage, Method ownerUid) {}
    private static volatile Readers cached;
    private record IdentityReaders(Method uniqueId, Method layerStack) { }
    private static volatile IdentityReaders identityCached;

    private NativeDisplayMetadata() {}

    static void prepare() throws ReflectiveOperationException { readers(); }

    private static Readers readers() throws ReflectiveOperationException {
        Readers result = cached;
        if (result != null) return result;
        synchronized (NativeDisplayMetadata.class) {
            result = cached;
            if (result == null) {
                Method type = null, ownerPackage = null, ownerUid = null;
                for (Executable member : HiddenApiBypass.getDeclaredMethods(Display.class)) {
                    if (!(member instanceof Method method)
                            || method.getDeclaringClass() != Display.class
                            || method.getParameterCount() != 0
                            || Modifier.isStatic(method.getModifiers())) continue;
                    if (method.getName().equals("getType") && method.getReturnType() == int.class)
                        type = method;
                    if (method.getName().equals("getOwnerPackageName")
                            && method.getReturnType() == String.class) ownerPackage = method;
                    if (method.getName().equals("getOwnerUid") && method.getReturnType() == int.class)
                        ownerUid = method;
                }
                if (type == null || ownerPackage == null || ownerUid == null)
                    throw new NoSuchMethodException("Fixed display getters unavailable");
                type.setAccessible(true); ownerPackage.setAccessible(true); ownerUid.setAccessible(true);
                result = new Readers(type, ownerPackage, ownerUid);
                cached = result;
            }
        }
        return result;
    }

    static int type(Display display) throws ReflectiveOperationException {
        return ((Number) readers().type.invoke(display)).intValue();
    }

    static String ownerPackage(Display display) throws ReflectiveOperationException {
        return (String) readers().ownerPackage.invoke(display);
    }

    static int ownerUid(Display display) throws ReflectiveOperationException {
        return ((Number) readers().ownerUid.invoke(display)).intValue();
    }

    // Lazy and separate: existing modal readers do not gain a new API requirement.
    private static IdentityReaders identities() throws ReflectiveOperationException {
        IdentityReaders result = identityCached;
        if (result != null) return result;
        synchronized (NativeDisplayMetadata.class) {
            result = identityCached;
            if (result == null) {
                Method unique = null, stack = null;
                for (Executable member : HiddenApiBypass.getDeclaredMethods(Display.class)) {
                    if (!(member instanceof Method method) || method.getDeclaringClass() != Display.class
                            || method.getParameterCount() != 0 || Modifier.isStatic(method.getModifiers())) continue;
                    if (method.getName().equals("getUniqueId") && method.getReturnType() == String.class) unique = method;
                    if (method.getName().equals("getLayerStack") && method.getReturnType() == int.class) stack = method;
                }
                if (unique == null || stack == null) throw new NoSuchMethodException("Display identity unavailable");
                unique.setAccessible(true); stack.setAccessible(true);
                result = new IdentityReaders(unique, stack); identityCached = result;
            }
        }
        return result;
    }
    static String uniqueId(Display display) throws ReflectiveOperationException {
        return (String) identities().uniqueId.invoke(display);
    }
    static int layerStack(Display display) throws ReflectiveOperationException {
        return ((Number) identities().layerStack.invoke(display)).intValue();
    }
}
