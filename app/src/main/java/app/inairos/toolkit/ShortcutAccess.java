package app.inairos.toolkit;

import android.content.Context;
import android.content.pm.LauncherApps;
import android.content.pm.ShortcutInfo;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Process;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Launcher app shortcuts (the ones a launcher shows on long-press) through ILauncherApps, as the
 * shell identity. Android accepts these calls only when the caller's package belongs to the
 * calling uid and that uid may read shortcuts (shell holds ACCESS_SHORTCUTS). So the Shizuku
 * helper (uid 2000) calls in-process as "com.android.shell", and a root helper runs main() in a
 * uid-2000 child, because no package has uid 0. A started shortcut runs as the app that
 * published it (Android starts it "as publisher"), not as shell.
 */
final class ShortcutAccess {
    static final String SHELL_PACKAGE = "com.android.shell";
    static final int SHELL_UID = 2000;
    static final int MAX_ITEMS = 400;
    private static final long CHILD_TIMEOUT_MS = 8_000L;
    private static final int CHILD_OUTPUT_LIMIT = 256 * 1024;
    /** Listing size cap (chars), for both the helper's Binder reply and the child's output. */
    static final int REPLY_CHAR_BUDGET = 120_000;

    record Item(String packageName, String id, String label) {}

    /** Enabled dynamic and manifest shortcuts, one app or all apps. Requires uid 2000. */
    static List<Item> list(String onlyPackage) throws ReflectiveOperationException {
        if (Process.myUid() != SHELL_UID) throw new IllegalStateException("Shell identity required");
        if (onlyPackage != null && !LaunchTarget.validPackage(onlyPackage))
            throw new IllegalArgumentException("Invalid package");
        LauncherApps.ShortcutQuery query = new LauncherApps.ShortcutQuery().setQueryFlags(
                LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC
                        | LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST);
        if (onlyPackage != null) query.setPackage(onlyPackage);
        Object wrapper = Class.forName("android.content.pm.ShortcutQueryWrapper")
                .getConstructor(LauncherApps.ShortcutQuery.class).newInstance(query);
        Object service = launcherApps();
        Object slice = invoke(method(service, "getShortcuts", 3), service,
                SHELL_PACKAGE, wrapper, Process.myUserHandle());
        List<Item> items = new ArrayList<>();
        if (slice == null) return items;
        Object raw = slice.getClass().getMethod("getList").invoke(slice);
        if (!(raw instanceof List<?> shortcuts)) return items;
        for (Object entry : shortcuts) {
            if (!(entry instanceof ShortcutInfo info) || !info.isEnabled()) continue;
            String pkg = info.getPackage();
            String id = info.getId();
            if (!LaunchTarget.validPackage(pkg) || !LaunchTarget.validShortcutId(id)) continue;
            if (onlyPackage != null && !onlyPackage.equals(pkg)) continue;
            CharSequence shortLabel = info.getShortLabel();
            CharSequence longLabel = info.getLongLabel();
            String label = LaunchTarget.cleanLabel(shortLabel != null && shortLabel.length() > 0
                    ? shortLabel.toString() : longLabel != null ? longLabel.toString() : "");
            items.add(new Item(pkg, id, label.isEmpty() ? id : label));
            if (items.size() >= MAX_ITEMS) break;
        }
        return items;
    }

    /** Starts one shortcut as its publisher. Requires uid 2000. Returns Android's own result. */
    static boolean start(String packageName, String id, Bundle options)
            throws ReflectiveOperationException {
        if (Process.myUid() != SHELL_UID) throw new IllegalStateException("Shell identity required");
        if (!LaunchTarget.validPackage(packageName) || !LaunchTarget.validShortcutId(id))
            throw new IllegalArgumentException("Invalid shortcut");
        Object service = launcherApps();
        Object result = invoke(method(service, "startShortcut", 7), service,
                SHELL_PACKAGE, packageName, null, id, null, options, 0);
        return Boolean.TRUE.equals(result);
    }

    private static Object launcherApps() throws ReflectiveOperationException {
        IBinder binder = (IBinder) Class.forName("android.os.ServiceManager")
                .getMethod("getService", String.class).invoke(null, Context.LAUNCHER_APPS_SERVICE);
        if (binder == null) throw new IllegalStateException("Launcher service unavailable");
        return Class.forName("android.content.pm.ILauncherApps$Stub")
                .getMethod("asInterface", IBinder.class).invoke(null, binder);
    }

    private static Method method(Object service, String name, int parameters) {
        for (Method m : service.getClass().getMethods())
            if (name.equals(m.getName()) && m.getParameterCount() == parameters) return m;
        throw new IllegalStateException("Launcher method unavailable");
    }

    /** Unwraps the service's own exception (a SecurityException stays a SecurityException). */
    private static Object invoke(Method method, Object target, Object... args)
            throws ReflectiveOperationException {
        try {
            return method.invoke(target, args);
        } catch (InvocationTargetException failure) {
            Throwable cause = failure.getCause();
            if (cause instanceof RuntimeException runtime) throw runtime;
            throw failure;
        }
    }

    // ----- Root helper: the same calls from a uid-2000 child process -----

    /** Lists shortcuts through a uid-2000 child; null when the child couldn't run. */
    static List<Item> listAsShellChild(Context context, String onlyPackage) {
        String output = runChild(context, onlyPackage == null ? new String[]{"list"}
                : new String[]{"list", hex(onlyPackage)});
        if (output == null) return null;
        List<Item> items = new ArrayList<>();
        boolean ended = false;
        for (String line : output.split("\n")) {
            if (line.equals("END")) { ended = true; break; }
            String[] parts = line.split("\t", -1);
            if (parts.length != 4 || !parts[0].equals("S")) continue;
            String pkg = unhex(parts[1]), id = unhex(parts[2]), label = unhex(parts[3]);
            if (!LaunchTarget.validPackage(pkg) || !LaunchTarget.validShortcutId(id) || label == null)
                continue;
            items.add(new Item(pkg, id, LaunchTarget.cleanLabel(label)));
            if (items.size() >= MAX_ITEMS) break;
        }
        return ended || items.size() >= MAX_ITEMS ? items : null;
    }

    /** Starts one shortcut through a uid-2000 child: "true", "false" or null if unknown. */
    static Boolean startAsShellChild(Context context, String packageName, String id, int displayId) {
        if (!LaunchTarget.validPackage(packageName) || !LaunchTarget.validShortcutId(id)) return false;
        String output = runChild(context, new String[]{"start", hex(packageName), hex(id),
                Integer.toString(displayId)});
        if (output == null) return null;
        for (String line : output.split("\n")) {
            if (line.equals("R\ttrue")) return true;
            if (line.equals("R\tfalse") || line.startsWith("E\t")) return false;
        }
        return null;
    }

    /** Fixed command; every argument is hex or a number, so nothing needs shell quoting. */
    private static String runChild(Context context, String[] args) {
        String apk = context.getApplicationInfo().sourceDir;
        if (Process.myUid() != 0 || apk == null || !apk.matches("/data/app/[A-Za-z0-9/._=~+-]+\\.apk"))
            return null;
        StringBuilder command = new StringBuilder("export CLASSPATH='").append(apk)
                .append("'; exec /system/bin/app_process /system/bin ")
                .append(ShortcutAccess.class.getName());
        for (String arg : args) {
            if (!arg.matches("[0-9a-f]{0,2000}|list|start|-?[0-9]{1,6}")) return null;
            command.append(' ').append(arg);
        }
        java.lang.Process process = null;
        try {
            process = new ProcessBuilder("su", Integer.toString(SHELL_UID), "-c", command.toString())
                    .redirectError(new File("/dev/null")).start();
            process.getOutputStream().close();
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(CHILD_TIMEOUT_MS);
            try (InputStream in = process.getInputStream()) {
                byte[] buffer = new byte[4096];
                while (System.nanoTime() < deadline) {
                    if (in.available() > 0) {
                        int read = in.read(buffer, 0, Math.min(buffer.length, in.available()));
                        if (read < 0) break;
                        output.write(buffer, 0, read);
                        if (output.size() > CHILD_OUTPUT_LIMIT) return null;
                    } else if (!process.isAlive()) {
                        int read = in.read(buffer);
                        if (read <= 0) break;
                        output.write(buffer, 0, read);
                    } else Thread.sleep(25L);
                }
            }
            if (process.isAlive() || process.exitValue() != 0) return null;
            return output.toString(StandardCharsets.UTF_8.name());
        } catch (IOException failure) {
            return null;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return null;
        } finally {
            if (process != null) process.destroyForcibly();
        }
    }

    /** Entry point for the root helper's uid-2000 child. Prints hex-encoded lines only. */
    public static void main(String[] args) {
        try {
            if (Process.myUid() != SHELL_UID) { System.out.println("E\tuid"); return; }
            if (args.length >= 1 && args[0].equals("list") && args.length <= 2) {
                String only = args.length == 2 ? unhex(args[1]) : null;
                int written = 0;
                for (Item item : list(only)) {
                    String line = "S\t" + line(item);
                    if (written + line.length() > REPLY_CHAR_BUDGET) break;
                    System.out.print(line);
                    written += line.length();
                }
                System.out.println("END");
            } else if (args.length == 4 && args[0].equals("start")) {
                String pkg = unhex(args[1]), id = unhex(args[2]);
                int display = Integer.parseInt(args[3]);
                Bundle options = display > 2 ? android.app.ActivityOptions.makeBasic()
                        .setLaunchDisplayId(display).toBundle() : null;
                System.out.println("R\t" + start(pkg, id, options));
            } else System.out.println("E\targs");
        } catch (Throwable failure) {
            System.out.println("E\t" + failure.getClass().getSimpleName());
        }
    }

    /** One listing line: hex package, id and label, tab-separated, ending in a newline. */
    static String line(Item item) {
        return hex(item.packageName()) + "\t" + hex(item.id()) + "\t" + hex(item.label()) + "\n";
    }

    static String hex(String value) {
        StringBuilder out = new StringBuilder();
        for (byte b : value.getBytes(StandardCharsets.UTF_8))
            out.append(Character.forDigit((b >> 4) & 15, 16)).append(Character.forDigit(b & 15, 16));
        return out.toString();
    }

    static String unhex(String value) {
        if (value == null || value.length() % 2 != 0 || value.length() > 2000) return null;
        byte[] bytes = new byte[value.length() / 2];
        for (int i = 0; i < bytes.length; i++) {
            int high = Character.digit(value.charAt(2 * i), 16);
            int low = Character.digit(value.charAt(2 * i + 1), 16);
            if (high < 0 || low < 0) return null;
            bytes[i] = (byte) (high * 16 + low);
        }
        return new String(bytes, StandardCharsets.UTF_8);
    }

    private ShortcutAccess() {}
}
