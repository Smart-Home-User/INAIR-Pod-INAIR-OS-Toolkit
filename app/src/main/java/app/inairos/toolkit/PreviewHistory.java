package app.inairos.toolkit;

import android.os.SystemClock;

/** Five local summaries shared by the Pod and settings. Never hold a device, frame, Throwable, worker or view in the results. */
final class PreviewHistory {
    private static final Entry[] RECENT = new Entry[5];
    private static int count;
    private static long sequence;

    private PreviewHistory() {}

    /** Written by exactly one preview worker, then handed to its UI completion callback. */
    static final class Trial {
        final boolean pod, reset;
        private final long start = SystemClock.elapsedRealtime();
        private final long startedAt = System.currentTimeMillis();
        final PreviewProgress progress = new PreviewProgress();
        String configuration = "";
        String stage = "Before setup";
        String resetState;
        long videoBytes;
        long infoWait, infoBudget;
        long prefixMs = -1;
        long greetingAt = -1, openInfoAt = -1;
        boolean infoQueued, openInfoVerified;
        int infoBytes = -1;
        String modelTail;
        String input = "", lensNote = "", lensEvidence = "";
        boolean repeatedInfo, duplicateInfo;
        long infoCloseMs = -1;
        boolean infoCancelAccepted;
        long resetMs, setupMs, greetingMs = -1;
        long writeMs = -1, replyMs, replyBudget;
        int headers, starts, complete, stopReads, lastStopBytes;
        int lateBytes;
        boolean stopCancelled;
        long quietWait;
        private long elapsed;
        private boolean saved;

        Trial(boolean pod, boolean reset) {
            this.pod = pod;
            this.reset = reset;
            resetState = reset ? "Reset not run" : "No reset";
        }

        void ended() {
            elapsed = Math.max(0, SystemClock.elapsedRealtime() - start);
        }

        // Only fixed Toolkit status text. The worker's numeric detail is presented separately.
        void save(String status, int decoded, int shown) {
            if (saved) return;
            saved = true;
            String when = java.time.format.DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss", java.util.Locale.ROOT)
                    .withZone(java.time.ZoneId.systemDefault()).format(java.time.Instant.ofEpochMilli(startedAt));
            String detail = "Build " + BuildConfig.VERSION_CODE + " · " + when
                    + (configuration.isEmpty() ? "" : " | " + configuration)
                    + progress.details(start + elapsed) + (lensEvidence.isEmpty() ? "" : " | " + lensEvidence);
            add(pod, reset, lines(status, decoded, shown), input, detail);
        }

        String lines(String status, int decoded, int shown) {
            String result = status.split("\n", 2)[0];
            String traffic = infoBudget == 0 ? videoBytes + " video bytes"
                    : videoBytes + " B · Info " + infoWait + "/" + infoBudget + " ms";
            String lastStage = stage;
            boolean openInfo = openInfoAt >= 0;
            boolean timely = openInfoVerified && openInfoAt + infoWait <= 4_000L;
            if (greetingAt >= 0 && !openInfoVerified && "Greeting answered".equals(stage))
                lastStage = "Greeting at " + greetingAt + " ms";
            if (timely) traffic = videoBytes + " video bytes";
            if ((reset || (openInfo && !timely)) && infoBudget > 0 && infoBytes >= 0) {
                traffic = videoBytes + " B · Info " + infoBytes + " B · " + infoWait + "/" + infoBudget + " ms";
                if (infoCloseMs >= 0 && infoBytes > 0) {
                    lastStage = (stage.startsWith("Recovery info") ? "Recovery close +" : "Info at close +")
                            + infoCloseMs + " ms";
                }
            }
            if (modelTail != null && openInfoVerified) {
                traffic = videoBytes + " B · Model tail " + modelTail;
                if (!timely) traffic += " · " + infoWait + " ms";
            }
            if (repeatedInfo && openInfoVerified) {
                traffic = videoBytes + " B · Info ×2" + (duplicateInfo ? " · Dup" : "")
                        + " · " + infoWait + " ms";
            }
            if (writeMs >= 0 && videoBytes == 0) {
                traffic = "0 B · Write " + writeMs + " ms";
                if (replyBudget > 0) traffic += " · Wait " + replyMs + "/" + replyBudget + " ms";
            }
            String tail = stopReads == 0 ? "" : " · " + stopReads
                    + (stopReads == 1 ? " read" : " reads") + " · " + lastStopBytes + " B";
            String counts = headers + " headers · " + starts + " JPEG starts" + tail;
            if (greetingAt >= 0 && !openInfo && "Camera info not sent".equals(result)) {
                counts = "No model write · Not queued";
            }
            if (openInfo && !openInfoVerified) {
                counts = (repeatedInfo ? "Info ×2 · " : "Sent at " + openInfoAt + " ms · ")
                        + (infoQueued ? "Read queued" : "Not queued");
                if (prefixMs >= 0) {
                    long remaining = Math.max(0, infoBudget - prefixMs);
                    if (repeatedInfo) lastStage = "Info ×2 · " + lastStage;
                    counts = "512 at " + prefixMs + " ms · Tail "
                            + Math.max(0, infoWait - prefixMs) + "/" + remaining + " ms"
                            + (infoQueued ? " · Queued" : " · Not queued");
                }
            }
            if (reset && greetingMs >= 0 && videoBytes == 0 && headers == 0 && starts == 0) {
                counts = "Reset " + resetMs + " · Setup " + setupMs + " · Hello " + greetingMs + " ms";
            }
            if (lateBytes > 0) {
                traffic = videoBytes + " B · " + lateBytes + " B late";
                counts = headers + " headers · " + starts + " starts · "
                        + (stopCancelled ? "Cancelled" : "Returned") + " · " + quietWait + " ms";
            }
            return result + lensNote + "\n" + resetState + " · " + lastStage
                    + "\n" + elapsed + " ms · " + traffic
                    + "\n" + counts
                    + "\n" + complete + " complete · " + decoded + " decoded · " + shown + " shown"
                    + (input.isEmpty() ? "" : "\nInput " + input);
        }
    }

    private record Entry(long number, boolean pod, boolean reset, String lines, String input, String evidence) {}

    interface Store {
        String read();
        void write(String value);
    }

    private static Store store;

    // Fixed fields, bounded text. Load once so both surfaces see exactly the same revision.
    static synchronized void attach(Store local) {
        if (store != null) return;
        store = local;
        if (count != 0) { persist(); return; }
        try {
            String value = local.read();
            if (value == null || value.isEmpty() || value.length() > 8192) return;
            String[] rows = value.split("\n\n", -1);
            if (rows.length > RECENT.length) return;
            Entry[] restored = new Entry[rows.length];
            long previous = Long.MAX_VALUE;
            for (int i = 0; i < rows.length; i++) {
                String[] fields = rows[i].split("\t", -1);
                if (fields.length != 6 || rows[i].length() > 1500
                        || !fields[1].matches("[01]") || !fields[2].matches("[01]")
                        || fields[3].contains("\n") || fields[4].contains("\n")
                        || fields[5].split("\n", -1).length != (fields[3].isEmpty() ? 5 : 6)) return;
                long number = Long.parseLong(fields[0]);
                if (number <= 0 || number >= previous) return;
                restored[i] = new Entry(number, fields[1].equals("1"), fields[2].equals("1"),
                        fields[5], fields[3], fields[4]);
                previous = number;
            }
            count = restored.length;
            System.arraycopy(restored, 0, RECENT, 0, count);
            sequence = RECENT[0].number;
        } catch (RuntimeException unreadable) {
            // An unavailable or incompatible local cache must never block the camera.
        }
    }

    private static void persist() {
        if (store == null) return;
        StringBuilder value = new StringBuilder();
        for (int i = 0; i < count; i++) {
            Entry e = RECENT[i];
            if (i != 0) value.append("\n\n");
            value.append(e.number).append('\t').append(e.pod ? 1 : 0).append('\t')
                    .append(e.reset ? 1 : 0).append('\t').append(e.input).append('\t')
                    .append(e.evidence).append('\t').append(e.lines);
        }
        try { store.write(value.toString()); }
        catch (RuntimeException unavailable) { /* Keep the in-memory list usable. */ }
    }

    private static synchronized void add(boolean pod, boolean reset, String lines, String input, String evidence) {
        if (count < RECENT.length) count++;
        System.arraycopy(RECENT, 0, RECENT, 1, count - 1);
        RECENT[0] = new Entry(++sequence, pod, reset, lines, input, evidence);
        persist();
    }

    static synchronized void clear(long seen) {
        if (count == 0 || seen != sequence) return;
        java.util.Arrays.fill(RECENT, null);
        count = 0;
        persist();
    }

    static synchronized long revision() { return count == 0 ? 0 : sequence; }

    static synchronized String[] details() {
        String[] rows = snapshot();
        for (int i = 0; i < count; i++) {
            rows[i] = rows[i].replace(" · Settings · ", " · External display · ");
            if (RECENT[i].evidence.startsWith("Build ") && !RECENT[i].input.isEmpty())
                rows[i] = rows[i].replace("\nInput ", "\nLast input sample ");
            if (!RECENT[i].evidence.isEmpty()) rows[i] += "\n" + RECENT[i].evidence.replace(" | ", "\n");
        }
        return rows;
    }

    static synchronized String lastInput() {
        for (int i = 0; i < count; i++) if (!RECENT[i].input.isEmpty()) return RECENT[i].input;
        return "";
    }

    static synchronized String[] snapshot() {
        String[] copy = new String[count];
        for (int i = 0; i < count; i++) {
            Entry item = RECENT[i];
            copy[i] = "#" + item.number + (count > 1 ? " · " + (i + 1) + "/" + count : "")
                    + (item.pod ? " · Pod" : " · Settings")
                    + (item.reset ? " · Reset & test" : " · Test preview") + "\n" + item.lines;
        }
        return copy;
    }
}
