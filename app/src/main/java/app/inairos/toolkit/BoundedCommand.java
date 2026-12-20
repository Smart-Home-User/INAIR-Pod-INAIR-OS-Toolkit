package app.inairos.toolkit;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.concurrent.TimeUnit;

/**
 * Runs a fixed command (an argument array, never a shell string) with one overall deadline. The
 * output is read on its own thread, so a command that keeps its output open can't hold the caller past the deadline;
 * on expiry the process is killed. Output is capped. Used by the helper's watchdog and Magisk commands.
 */
final class BoundedCommand {
    private BoundedCommand() {}

    static final int MAX_OUTPUT = 4096;

    /** The command's output (capped at MAX_OUTPUT bytes) when it exits 0 within timeoutMs, otherwise null. */
    static String run(long timeoutMs, String... command) {
        Process process = null;
        Thread reader = null;
        try {
            process = new ProcessBuilder(command).redirectErrorStream(true).start();
            process.getOutputStream().close();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            InputStream in = process.getInputStream();
            reader = new Thread(() -> {
                byte[] buffer = new byte[512];
                try {
                    int read;
                    while ((read = in.read(buffer)) > 0) {
                        synchronized (out) {
                            int room = MAX_OUTPUT - out.size();
                            if (room > 0) out.write(buffer, 0, Math.min(read, room));
                        }
                    }
                } catch (Exception closed) {
                    // The process was killed or its output closed: keep what was read.
                }
            }, "ToolkitBoundedCommand");
            reader.setDaemon(true);
            reader.start();
            if (!process.waitFor(timeoutMs, TimeUnit.MILLISECONDS)) return null;
            reader.join(500);
            if (process.exitValue() != 0) return null;
            synchronized (out) { return out.toString("UTF-8"); }
        } catch (Exception failed) {
            if (failed instanceof InterruptedException) Thread.currentThread().interrupt();
            return null;
        } finally {
            if (process != null) process.destroyForcibly();
            if (reader != null) reader.interrupt();
        }
    }
}
