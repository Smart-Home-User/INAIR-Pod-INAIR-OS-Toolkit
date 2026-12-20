package app.inairos.toolkit;

/** Bounded read-only check. No raw device logs leave the helper or get saved. */
final class WidgetProviderCheck {
    static boolean rejected(String line, String pkg, long since) {
        try {
            double seconds = Double.parseDouble(line.trim().split("\\s+", 2)[0]);
            if (seconds * 1000 < since || seconds * 1000 > System.currentTimeMillis()+1000) return false;
            String marker = "locked startProcess:" + pkg;
            int at = line.indexOf(marker);
            if (at < 0) return false;
            int end = at + marker.length();
            return end < line.length() && (line.charAt(end)==':' || Character.isWhitespace(line.charAt(end)))
                    && line.contains("hostingType:") && line.contains("process not running");
        } catch (RuntimeException ignored) { return false; }
    }
    static String inspect(String pkg, long since) {
        if (pkg == null || !pkg.matches("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+")) return "unverified";
        long cutoff = Math.max(since, System.currentTimeMillis()-120000);
        Process process = null;
        try {
            process = new ProcessBuilder("/system/bin/logcat", "-d", "-t", "2000", "-v", "epoch",
                    "ActivityManager:W", "*:S").redirectErrorStream(true).start();
            final Process query = process;
            java.util.concurrent.atomic.AtomicBoolean found = new java.util.concurrent.atomic.AtomicBoolean();
            java.util.concurrent.atomic.AtomicBoolean readFailed = new java.util.concurrent.atomic.AtomicBoolean();
            Thread reader = new Thread(() -> {
                try (java.io.BufferedReader lines = new java.io.BufferedReader(new java.io.InputStreamReader(query.getInputStream()))) {
                    String line;
                    while ((line=lines.readLine()) != null) if (rejected(line,pkg,cutoff)) found.set(true);
                } catch (java.io.IOException ignored) { readFailed.set(true); }
            }, "WidgetProviderLogCheck");
            reader.setDaemon(true); reader.start();
            if (!process.waitFor(4, java.util.concurrent.TimeUnit.SECONDS)) return "unverified";
            reader.join(500);
            if (reader.isAlive() || readFailed.get() || process.exitValue()!=0) return "unverified";
            return found.get() ? "blocked" : "no_rejection";
        } catch (Exception ignored) { return "unverified"; }
        finally { if (process!=null) process.destroy(); }
    }
}
