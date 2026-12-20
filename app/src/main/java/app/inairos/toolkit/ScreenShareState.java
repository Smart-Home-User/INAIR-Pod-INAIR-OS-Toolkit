package app.inairos.toolkit;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Whether an app is sharing its screen right now, from Android's own record of the active screen
 * capture ({@code dumpsys media_projection}, which both the Shizuku shell helper and the root helper
 * may read; the direct API needs MANAGE_MEDIA_PROJECTION, which shell doesn't have). Read before a
 * screen-share toggle is pressed, so a press never turns off a share that is already running, and
 * after it, to confirm that sharing really started. Helper-side; only the package name is compared.
 */
final class ScreenShareState {
    private static final String HEADER = "Media Projection:";
    private static final int MAX_BYTES = 16_384;
    private static final long POLL_MS = 15L;
    /** Android 14: "(package, uid=N): TYPE_SCREEN_CAPTURE" (or the type as a number). */
    private static final Pattern RECORD = Pattern.compile(
            "\\(([A-Za-z][A-Za-z0-9_]*(?:\\.[A-Za-z0-9_]+)+), uid=(\\d{1,10})\\): ([A-Z0-9_]+)");

    /**
     * TRUE or FALSE, or null when the state couldn't be read within {@code timeoutMs}. Never blocks
     * on the pipe: output is read only when available, and the process is killed at the deadline.
     */
    static Boolean sharing(String packageName, long timeoutMs) throws InterruptedException {
        long deadline = System.nanoTime() + Math.max(0L, timeoutMs) * 1_000_000L;
        Process dump = null;
        try {
            dump = new ProcessBuilder("/system/bin/dumpsys", "-t", "2", "media_projection")
                    .redirectErrorStream(true).start();
            InputStream in = dump.getInputStream();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[2048];
            while (true) {
                int ready = in.available();
                if (ready > 0) {
                    int read = in.read(buffer, 0, Math.min(buffer.length, ready));
                    if (read < 0) break;
                    if (out.size() + read > MAX_BYTES) return null;
                    out.write(buffer, 0, read);
                    continue;
                }
                if (!dump.isAlive()) {
                    // The writer has exited, so these reads end at EOF instead of waiting.
                    int read;
                    while ((read = in.read(buffer)) > 0) {
                        if (out.size() + read > MAX_BYTES) return null;
                        out.write(buffer, 0, read);
                    }
                    break;
                }
                if (System.nanoTime() >= deadline) return null;
                Thread.sleep(POLL_MS);
            }
            if (dump.exitValue() != 0) return null;
            return parse(new String(out.toByteArray(), StandardCharsets.UTF_8), packageName);
        } catch (IOException | RuntimeException failure) {
            return null;
        } finally {
            if (dump != null) dump.destroyForcibly();
        }
    }

    /**
     * Pure. Exactly one {@code Media Projection:} header followed by exactly one line: {@code null}
     * (nothing shared) or one complete record. Anything else, including extra lines, is unknown.
     */
    static Boolean parse(String dump, String packageName) {
        if (dump == null || packageName == null || packageName.isEmpty()) return null;
        int at = dump.indexOf(HEADER);
        if (at < 0 || dump.indexOf(HEADER, at + HEADER.length()) >= 0) return null;
        Boolean result = null;
        for (String raw : dump.substring(at + HEADER.length()).split("\n")) {
            String line = raw.trim();
            if (line.isEmpty()) continue;
            if (result != null) return null;
            if (line.equals("null")) { result = false; continue; }
            Matcher record = RECORD.matcher(line);
            if (!record.matches()) return null;
            result = record.group(1).equals(packageName);
        }
        return result;
    }

    private ScreenShareState() { }
}
