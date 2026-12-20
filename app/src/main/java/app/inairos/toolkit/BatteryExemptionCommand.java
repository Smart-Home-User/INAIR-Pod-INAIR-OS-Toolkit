package app.inairos.toolkit;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/** Narrow deviceidle operation for the Toolkit package only. Runs in the selected privileged helper. */
final class BatteryExemptionCommand {
    private static final String PACKAGE = "app.inairos.toolkit";

    private BatteryExemptionCommand() {}

    static String apply(boolean exempt) {
        String before = command("=" + PACKAGE);
        if (!known(before)) return "unknown";
        if (Boolean.parseBoolean(before) == exempt) return exempt ? "enabled" : "disabled";
        if (command((exempt ? "+" : "-") + PACKAGE) == null) return "unknown";
        String after = command("=" + PACKAGE);
        if (!known(after)) return "unknown";
        return Boolean.parseBoolean(after) == exempt
                ? (exempt ? "enabled" : "disabled") : "unchanged";
    }

    private static boolean known(String value) {
        return "true".equals(value) || "false".equals(value);
    }

    private static String command(String argument) {
        Process process = null;
        try {
            process = new ProcessBuilder("/system/bin/cmd", "deviceidle", "whitelist", argument)
                    .redirectErrorStream(true).start();
            if (!process.waitFor(4, TimeUnit.SECONDS) || process.exitValue() != 0) return null;
            java.io.ByteArrayOutputStream output = new java.io.ByteArrayOutputStream();
            byte[] buffer = new byte[256];
            int count;
            while ((count = process.getInputStream().read(buffer)) != -1) {
                if (output.size() + count > 1024) return null;
                output.write(buffer, 0, count);
            }
            return new String(output.toByteArray(), StandardCharsets.UTF_8).trim();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return null;
        } catch (Exception unavailable) {
            return null;
        } finally {
            if (process != null) process.destroyForcibly();
        }
    }
}
