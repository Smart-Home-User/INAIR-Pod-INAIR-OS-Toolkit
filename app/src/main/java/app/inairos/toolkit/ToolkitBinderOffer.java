package app.inairos.toolkit;

import android.annotation.SuppressLint;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Process;

import java.io.InputStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

import moe.shizuku.api.BinderContainer;

/**
 * A backup for Shizuku's own server, which normally gives a restarted Toolkit its connection within a second or two:
 * when that hasn't happened, gives Toolkit the Shizuku connection this helper still holds, exactly the way the server
 * does: a "sendBinder" call to Toolkit's ShizukuProvider (which only apps and system processes holding
 * INTERACT_ACROSS_USERS_FULL, such as this shell or root helper, can reach). Toolkit then connects the
 * normal way: Shizuku's server checks its permission and the running helper is attached again. Toolkit ignores the
 * call when it already has a live connection. Helper process only.
 */
final class ToolkitBinderOffer {
    private ToolkitBinderOffer() {}

    static final String PACKAGE = "app.inairos.toolkit", AUTHORITY = PACKAGE + ".shizuku", METHOD = "sendBinder";
    static final String EXTRA = "moe.shizuku.privileged.api.intent.extra.BINDER";
    /** Nothing was offered because Toolkit isn't up (yet): the helper doesn't count it. */
    static final String NOT_RUNNING = "Toolkit isn't running";
    private static final String TAG = "INAIR OS Toolkit";

    /**
     * Offers {@code source} (Shizuku's server binder) to a running Toolkit; one line for the log. The library keeps
     * BinderContainer to itself, but it is the exact type ShizukuProvider reads, so nothing else can carry the binder.
     */
    @SuppressLint("RestrictedApi")
    static String offer(IBinder source, IBinder token) {
        if (source == null || !source.isBinderAlive()) return "Shizuku's connection has ended";
        if (!toolkitRunning()) return NOT_RUNNING;
        Object holder = null;
        try {
            holder = acquire(token);
            Object provider = holder == null ? null : holder.getClass().getField("provider").get(holder);
            if (provider == null) return "Toolkit's provider is unavailable";
            Bundle extras = new Bundle();
            extras.putParcelable(EXTRA, new BinderContainer(source));
            call(provider, extras);
            return "sent";
        } catch (ReflectiveOperationException | RuntimeException failure) {
            Throwable cause = failure.getCause() != null ? failure.getCause() : failure;
            String message = cause.getMessage() == null ? "" : cause.getMessage().replace('\n', ' ');
            return "failed: " + cause.getClass().getSimpleName() + (message.isEmpty() ? ""
                    : " (" + message.substring(0, Math.min(160, message.length())) + ")");
        } finally {
            if (holder != null) release(token);
        }
    }

    /** Toolkit's own main process runs (exact name: its Shizuku, root and test processes have longer ones). */
    static boolean toolkitRunning() {
        String found = BoundedCommand.run(1500, "/system/bin/pidof", PACKAGE);
        if (found == null) return false;
        for (String pid : found.trim().split("\\s+")) {
            if (pid.matches("\\d{1,9}") && PACKAGE.equals(processName(pid))) return true;
        }
        return false;
    }

    private static String processName(String pid) {
        try (InputStream in = Files.newInputStream(Paths.get("/proc/" + pid + "/cmdline"))) {
            byte[] bytes = new byte[256];
            int length = 0, read;
            while (length < bytes.length && (read = in.read(bytes, length, bytes.length - length)) > 0) length += read;
            int end = 0;
            while (end < length && bytes[end] != 0) end++;
            return new String(bytes, 0, end, StandardCharsets.UTF_8);
        } catch (Exception gone) {
            return "";
        }
    }

    private static Object activityManager() throws ReflectiveOperationException {
        return Class.forName("android.app.ActivityManager").getMethod("getService").invoke(null);
    }

    /** Android's external provider access (ACCESS_CONTENT_PROVIDERS_EXTERNALLY), as for Shizuku's Manager. */
    private static Object acquire(IBinder token) throws ReflectiveOperationException {
        Object manager = activityManager();
        for (Method method : manager.getClass().getMethods()) {
            if (method.getName().equals("getContentProviderExternal")) return invoke(manager, method, token);
        }
        throw new NoSuchMethodException("getContentProviderExternal");
    }

    private static void release(IBinder token) {
        try {
            Object manager = activityManager();
            for (Method method : manager.getClass().getMethods()) {
                if (method.getName().equals("removeContentProviderExternal")) {
                    invoke(manager, method, token);
                    return;
                }
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // Android drops it with the token when this process ends.
        }
    }

    /** Authority, user 0, token and tag by type, as the existing Manager provider access does. */
    private static Object invoke(Object manager, Method method, IBinder token) throws ReflectiveOperationException {
        Class<?>[] types = method.getParameterTypes();
        Object[] args = new Object[types.length];
        int strings = 0;
        for (int i = 0; i < types.length; i++) {
            if (types[i] == String.class) args[i] = strings++ == 0 ? AUTHORITY : TAG;
            else if (types[i] == int.class || types[i] == Integer.class) args[i] = 0;
            else if (IBinder.class.isAssignableFrom(types[i])) args[i] = token;
            else throw new IllegalArgumentException("Unexpected parameter " + types[i]);
        }
        method.setAccessible(true);
        return method.invoke(manager, args);
    }

    /**
     * IContentProvider.call with the target's authority: API 31+ (attribution source first), else API 30 (package, tag
     * first) or 29 (package first). Newer Android also keeps an older call without the authority: never that one.
     * Reflection, because the helper isn't an Android app process, so ContentResolver can't open providers for it.
     */
    @SuppressLint("PrivateApi")
    private static Object call(Object provider, Bundle extras) throws ReflectiveOperationException {
        Class<?> type = Class.forName("android.content.IContentProvider");
        for (boolean attributed : new boolean[]{true, false})
            for (Method method : type.getMethods()) {
                if (!method.getName().equals("call") || hasAttribution(method) != attributed) continue;
                Object result = tryCall(provider, method, extras);
                if (result != NOT_THIS) return result;
            }
        throw new NoSuchMethodException("IContentProvider.call");
    }

    private static final Object NOT_THIS = new Object();

    private static boolean hasAttribution(Method method) {
        for (Class<?> t : method.getParameterTypes())
            if ("android.content.AttributionSource".equals(t.getName())) return true;
        return false;
    }

    /** The reply (null included), or {@link #NOT_THIS} when the method isn't one of the known versions. */
    private static Object tryCall(Object provider, Method method, Bundle extras) throws ReflectiveOperationException {
        Class<?>[] types = method.getParameterTypes();
        int strings = 0;
        for (Class<?> t : types) if (t == String.class) strings++;
        Object[] args = new Object[types.length];
        String caller = Process.myUid() == Process.SHELL_UID ? "com.android.shell" : null;
        boolean attributed = hasAttribution(method);
        String[] texts = attributed && strings == 3 ? new String[]{AUTHORITY, METHOD, null}
                : !attributed && strings == 4 ? new String[]{caller, AUTHORITY, METHOD, null}
                : !attributed && strings == 5 ? new String[]{caller, null, AUTHORITY, METHOD, null} : null;
        if (texts == null) return NOT_THIS;
        int text = 0;
        boolean known = true;
        for (int i = 0; i < types.length && known; i++) {
            if (types[i] == String.class) args[i] = texts[text++];
            else if (types[i] == Bundle.class) args[i] = extras;
            else if ("android.content.AttributionSource".equals(types[i].getName())) args[i] = attribution(caller);
            else known = false;
        }
        if (!known) return NOT_THIS;
        method.setAccessible(true);
        return method.invoke(provider, args);
    }

    private static Object attribution(String caller) throws ReflectiveOperationException {
        Class<?> builderType = Class.forName("android.content.AttributionSource$Builder");
        Object builder = builderType.getConstructor(int.class).newInstance(Process.myUid());
        builderType.getMethod("setPackageName", String.class).invoke(builder, caller);
        return builderType.getMethod("build").invoke(builder);
    }
}
