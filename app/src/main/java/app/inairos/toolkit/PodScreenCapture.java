package app.inairos.toolkit;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.TimeUnit;

/**
 * One bounded capture of the Pod's own display through the system screencap tool, run by
 * the shell/root helper only. Without -d, screencap captures the built-in display.
 */
final class PodScreenCapture {
    static final int MAX_BYTES = 8 << 20;
    static final long TIMEOUT_MS = 4000L;

    /** PNG bytes, or null on any failure, timeout or oversized output. Never logs pixels. */
    static byte[] capture() {
        Process process = null;
        Thread watchdog = null;
        try {
            process = new ProcessBuilder("/system/bin/screencap", "-p")
                    .redirectError(ProcessBuilder.Redirect.to(new java.io.File("/dev/null"))).start();
            process.getOutputStream().close();
            Process owned = process;
            watchdog = new Thread(() -> {
                try {
                    if (!owned.waitFor(TIMEOUT_MS, TimeUnit.MILLISECONDS)) owned.destroyForcibly();
                } catch (InterruptedException finished) {
                    // The capture finished first.
                }
            }, "PodScreenCaptureWatchdog");
            watchdog.setDaemon(true);
            watchdog.start();
            ByteArrayOutputStream output = new ByteArrayOutputStream(512 * 1024);
            byte[] buffer = new byte[64 * 1024];
            try (InputStream input = process.getInputStream()) {
                int read;
                while ((read = input.read(buffer)) >= 0) {
                    if (output.size() + read > MAX_BYTES) return null;
                    output.write(buffer, 0, read);
                }
            }
            if (!process.waitFor(500L, TimeUnit.MILLISECONDS) || process.exitValue() != 0) return null;
            byte[] png = output.toByteArray();
            return png.length >= 8 && png[0] == (byte) 0x89 && png[1] == 'P' && png[2] == 'N'
                    && png[3] == 'G' ? png : null;
        } catch (IOException | RuntimeException failure) {
            return null;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return null;
        } finally {
            if (watchdog != null) watchdog.interrupt();
            if (process != null && process.isAlive()) process.destroyForcibly();
        }
    }

    private PodScreenCapture() {}
}
