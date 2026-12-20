package app.inairos.toolkit;

import android.os.Binder;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Process;
import java.lang.reflect.Executable;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import org.lsposed.hiddenapibypass.HiddenApiBypass;

/**
 * Reads and writes only Android's accessibility service list and its master switch straight through the Settings
 * provider, in the Shizuku / Root helper, with the helper's own identity and balanced provider ownership (the same
 * pattern as {@link WirelessDebuggingSettings}). Replaces separate `cmd settings` processes for Keep running and the
 * page's switches (about 1.7 s for one change on the Pod). Anything else is refused; callers fall back to `cmd`.
 */
final class AccessibilitySettingsAccess {
    static final String SERVICES = AccessibilityAccessCommand.ENABLED_SERVICES;
    static final String MASTER = AccessibilityAccessCommand.ACCESSIBILITY_ENABLED;
    private Object manager;
    private Method acquire, remove, providerCall;

    /** The raw list ("" when unset), or null when it couldn't be read. */
    String readServices() throws Exception {
        Bundle reply = access("GET_secure", SERVICES, null);
        if (reply == null) return null;
        String value = reply.getString("value");
        return value == null || "null".equals(value.trim()) ? "" : value.trim();
    }

    void writeServices(String list) throws Exception {
        if (!validList(list)) throw new IllegalArgumentException("Unsupported service list");
        access("PUT_secure", SERVICES, list);
    }

    void enableMaster() throws Exception { access("PUT_secure", MASTER, "1"); }

    /** Only entries that are valid components, within Android's length limit. */
    static boolean validList(String list) {
        if (list == null || list.length() > AccessServiceList.MAX_LENGTH) return false;
        for (String entry : AccessServiceList.parse(list)) if (AccessServiceList.normalize(entry) == null) return false;
        return true;
    }

    /** Commands and values this class may send (pure; checked again right before each call). */
    static boolean allowed(String command, String name, String value) {
        if ("GET_secure".equals(command)) return SERVICES.equals(name) && value == null;
        if (!"PUT_secure".equals(command)) return false;
        if (MASTER.equals(name)) return "1".equals(value);
        return SERVICES.equals(name) && validList(value);
    }

    private void initialize() throws Exception {
        if (manager != null) return;
        Object binder = HiddenApiBypass.invoke(Class.forName("android.os.ServiceManager"), null, "getService", "activity");
        Object remote = HiddenApiBypass.invoke(Class.forName("android.app.IActivityManager$Stub"), null, "asInterface", binder);
        if (remote == null) throw new IllegalStateException();
        Class<?> api = Class.forName("android.app.IActivityManager");
        Method get = method(api, "getContentProviderExternal"), release = method(api, "removeContentProviderExternal");
        WirelessDebuggingSettings.providerArguments(get, new Binder(), 0);
        WirelessDebuggingSettings.providerArguments(release, new Binder(), 0);
        Method call = method(Class.forName("android.content.IContentProvider"), "call");
        acquire = get; remove = release; providerCall = call; manager = remote;
    }

    private synchronized Bundle access(String command, String name, String value) throws Exception {
        if (!allowed(command, name, value)) throw new IllegalArgumentException("Unsupported accessibility setting");
        int uid = Process.myUid();
        WirelessDebuggingSettings.helperPackage(uid); // shell or root helper only
        int user = uid / 100_000;
        IBinder token = new Binder();
        boolean held = false;
        try {
            initialize();
            Object holder = acquire.invoke(manager, WirelessDebuggingSettings.providerArguments(acquire, token, user));
            held = holder != null;
            if (holder == null) throw new IllegalStateException();
            Object provider = null;
            for (Field field : HiddenApiBypass.getInstanceFields(holder.getClass())) if (field.getName().equals("provider")) {
                field.setAccessible(true);
                provider = field.get(holder);
                break;
            }
            if (provider == null) throw new IllegalStateException();
            Bundle extras = new Bundle();
            extras.putInt("_user", user);
            if (value != null) extras.putString("value", value);
            Object reply = providerCall.invoke(provider, callArguments(providerCall, uid, command, name, extras));
            return reply instanceof Bundle bundle ? bundle : null;
        } finally {
            if (held) remove.invoke(manager, WirelessDebuggingSettings.providerArguments(remove, token, user));
        }
    }

    private static Object[] callArguments(Method method, int uid, String command, String name, Bundle extras) {
        if (!allowed(command, name, extras.getString("value"))) throw new IllegalArgumentException("Unsupported accessibility setting");
        String pkg = WirelessDebuggingSettings.helperPackage(uid);
        Class<?>[] types = method.getParameterTypes();
        if (types.length == 5 && types[0].getName().equals("android.content.AttributionSource") && types[1] == String.class
                && types[2] == String.class && types[3] == String.class && types[4] == Bundle.class
                && android.os.Build.VERSION.SDK_INT >= 31)
            return new Object[]{new android.content.AttributionSource.Builder(uid).setPackageName(pkg).build(), "settings", command, name, extras};
        if (types.length == 5 && types[0] == String.class && types[1] == String.class && types[2] == String.class
                && types[3] == String.class && types[4] == Bundle.class) return new Object[]{pkg, "settings", command, name, extras};
        if (types.length == 6 && types[0] == String.class && types[1] == String.class && types[2] == String.class
                && types[3] == String.class && types[4] == String.class && types[5] == Bundle.class)
            return new Object[]{pkg, null, "settings", command, name, extras};
        throw new IllegalArgumentException("Unsupported settings API");
    }

    private static Method method(Class<?> type, String name) throws Exception {
        for (Executable item : HiddenApiBypass.getDeclaredMethods(type)) if (item instanceof Method method && method.getName().equals(name)) {
            method.setAccessible(true);
            return method;
        }
        throw new NoSuchMethodException(name);
    }
}
