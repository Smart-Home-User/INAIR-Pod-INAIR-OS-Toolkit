package app.inairos.toolkit;

import android.content.Context;
import android.content.pm.ApplicationInfo;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/** Fixed, bounded battery commands in the selected Shizuku or Root UserService. */
final class BatteryAppCommand {
    private static final Pattern PACKAGE = Pattern.compile(
            "[A-Za-z_][A-Za-z0-9_]*(\\.[A-Za-z_][A-Za-z0-9_]*)+");
    private static final int MAX_OUTPUT = 64 * 1024;

    private BatteryAppCommand() {}

    static boolean validPackage(String name) {
        return name != null && name.length() <= 223 && PACKAGE.matcher(name).matches();
    }

    private static boolean editable(Context context, String name) {
        if (!validPackage(name)) return false;
        try {
            ApplicationInfo info = context.getPackageManager().getApplicationInfo(name, 0);
            // Privileged platform processes cannot be safely managed from a user app.
            return info.uid >= 10_000 && (info.flags & ApplicationInfo.FLAG_PERSISTENT) == 0;
        } catch (Exception unavailable) {
            return false;
        }
    }

    /** Lines are mode TAB package. Missing packages have Android's default mode. */
    static String backgroundModes() {
        StringBuilder modes = new StringBuilder();
        for (String mode : new String[] {"allow", "ignore", "deny", "default"}) {
            String output = run("appops", "query-op", "RUN_ANY_IN_BACKGROUND", mode);
            if (output == null) return "unknown";
            for (String line : output.split("\\R")) {
                String name = line.trim();
                if (!validPackage(name)) continue;
                if (modes.length() + name.length() + mode.length() + 2 > MAX_OUTPUT)
                    return "unknown";
                modes.append(mode).append('\t').append(name).append('\n');
            }
        }
        return modes.toString();
    }

    static String backgroundMode(String name) {
        if (!validPackage(name)) return "unknown";
        String output = run("appops", "get", name, "RUN_ANY_IN_BACKGROUND");
        if (output == null) return "unknown";
        for (String line : output.split("\\R")) {
            String value = line.trim();
            if (!value.startsWith("RUN_ANY_IN_BACKGROUND:")) continue;
            value = value.substring("RUN_ANY_IN_BACKGROUND:".length()).trim();
            int space = value.indexOf(' ');
            if (space >= 0) value = value.substring(0, space);
            if (mode(value)) return value;
        }
        return output.contains("Default mode: allow") ? "default" : "unknown";
    }

    static String setBackgroundMode(Context context, String name, String mode) {
        if (!editable(context, name) || !mode(mode)) return "unavailable";
        String before = backgroundMode(name);
        if ("unknown".equals(before)) return "unknown";
        if (mode.equals(before)) return mode;
        if (run("appops", "set", name, "RUN_ANY_IN_BACKGROUND", mode) == null)
            return "unknown";
        String after = backgroundMode(name);
        return mode.equals(after) ? after : "unknown";
    }

    static String setExemption(Context context, String name, boolean exempt) {
        if (!editable(context, name)) return "unavailable";
        String before = run("deviceidle", "whitelist", "=" + name);
        if (!bool(before)) return "unknown";
        if (Boolean.parseBoolean(before) == exempt) return before;
        if (run("deviceidle", "whitelist", (exempt ? "+" : "-") + name) == null)
            return "unknown";
        String after = run("deviceidle", "whitelist", "=" + name);
        return bool(after) && Boolean.parseBoolean(after) == exempt ? after : "unknown";
    }

    private static boolean mode(String value) {
        return "allow".equals(value) || "ignore".equals(value)
                || "deny".equals(value) || "default".equals(value);
    }

    private static boolean bool(String value) {
        return "true".equals(value) || "false".equals(value);
    }

    /** One bounded /system/bin/cmd call (5 s, 64 KB, exit 0). Also used by RestrictedSettingsCommand. */
    static String run(String... args) {
        Process process = null;
        Reader reader = null;
        try {
            String[] command = new String[args.length + 1];
            command[0] = "/system/bin/cmd";
            System.arraycopy(args, 0, command, 1, args.length);
            process = new ProcessBuilder(command).redirectErrorStream(true).start();
            reader = new Reader(process.getInputStream());
            reader.start();
            if (!process.waitFor(5, TimeUnit.SECONDS)) return null;
            reader.join(1_000);
            if (reader.isAlive() || reader.overflow || reader.failed || process.exitValue() != 0)
                return null;
            return new String(reader.output.toByteArray(), StandardCharsets.UTF_8).trim();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return null;
        } catch (Exception unavailable) {
            return null;
        } finally {
            if (process != null) process.destroyForcibly();
        }
    }

    private static final class Reader extends Thread {
        final InputStream input;
        final ByteArrayOutputStream output = new ByteArrayOutputStream();
        volatile boolean overflow, failed;

        Reader(InputStream input) {
            super("battery-command-output");
            setDaemon(true);
            this.input = input;
        }

        @Override public void run() {
            try (InputStream stream = input) {
                byte[] buffer = new byte[1024];
                int count;
                while ((count = stream.read(buffer)) != -1) {
                    if (output.size() + count > MAX_OUTPUT) { overflow = true; return; }
                    output.write(buffer, 0, count);
                }
            } catch (Exception unavailable) { failed = true; }
        }
    }
}
