package app.inairos.toolkit;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/**
 * Helper-side (shell/root) check of whether a widget's app is running. INAIR's process lock
 * lets widget broadcasts (APPWIDGET_ENABLED, UPDATE, …) start or reach an app only when a
 * process named exactly like its package is alive; otherwise a newly added widget can stay on
 * its loading layout. Read-only: one fixed pidof call for a validated package, with bounded
 * time and output. The ordinary app can't see other apps' processes, so this needs the helper.
 */
final class WidgetAppProcess {
    static final int RUNNING = 1, NOT_RUNNING = 0, UNKNOWN = -1;

    static int state(String packageName) {
        if (!LaunchTarget.validPackage(packageName)) return UNKNOWN;
        java.lang.Process process = null;
        try {
            process = new ProcessBuilder("/system/bin/pidof", packageName)
                    .redirectErrorStream(true).start();
            if (!process.waitFor(3L, TimeUnit.SECONDS)) return UNKNOWN;
            String output = read(process.getInputStream()).trim();
            int exit = process.exitValue();
            // toybox pidof: prints the matching pids and exits 0, or prints nothing and exits 1.
            if (exit == 0 && output.matches("\\d+( \\d+)*")) return RUNNING;
            if (exit == 1 && output.isEmpty()) return NOT_RUNNING;
            return UNKNOWN;
        } catch (IOException failure) {
            return UNKNOWN;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return UNKNOWN;
        } finally {
            if (process != null) process.destroyForcibly();
        }
    }

    /** The command has finished; its few bytes of output are still readable. */
    private static String read(InputStream in) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try (in) {
            byte[] buffer = new byte[256];
            int read;
            while (output.size() < 1024 && (read = in.read(buffer)) > 0) output.write(buffer, 0, read);
        }
        return output.toString(StandardCharsets.UTF_8.name());
    }

    private WidgetAppProcess() {}
}
