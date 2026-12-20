package app.inairos.toolkit;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Positive evidence for the initial, vendor-configured 2D startup chooser only.
 * This does not infer stereo packing, general Unity visibility, or rendered output.
 * All caller times are wall-clock epoch milliseconds, matching logcat's epoch format.
 */
final class StartupChooserPolicy {
    private static final long MAX_AGE_MS = 300_000L;
    private static final long CONFIG_TO_ENTRY_US = 30_000_000L;
    private static final long FUTURE_TOLERANCE_MS = 1_000L;
    private static final String CONFIG_PREFIX = "Config params :";
    private static final String ENTRY_PREFIX = "Provision OnEnable Language:";
    private static final Pattern LOG_LINE = Pattern.compile(
            "^\\s*(\\d+)\\.(\\d{1,6})\\s+(\\d+)\\s+(\\d+)\\s+[VDIWEFA]\\s+Unity\\s*:\\s*(.*)$");

    private final long bootCutoffEpochMillis;
    private long latestAtMicros = -1;
    // A consumed/cleared session cannot be recreated by tied or older log records.
    private long sealedAtMicros = -1;
    private int processPid;
    private long configAtMicros = -1;
    private int configWidth, configHeight;
    private boolean configMono;
    private boolean entrySeenForConfig;
    private long entryAtMicros = -1;

    StartupChooserPolicy(long bootCutoffEpochMillis) {
        if (bootCutoffEpochMillis < 0) throw new IllegalArgumentException("Invalid boot cutoff");
        this.bootCutoffEpochMillis = bootCutoffEpochMillis;
    }

    /** Returns whether candidate/configuration state changed, not merely the replay watermark. */
    synchronized boolean accept(String line, long nowEpochMillis) {
        Record record = parse(line);
        if (record == null || nowEpochMillis < 0
                || record.atMicros / 1000 < bootCutoffEpochMillis
                || isTooFarAhead(record.atMicros / 1000, nowEpochMillis)
                || record.atMicros < latestAtMicros) return false;

        int oldPid = processPid, oldWidth = configWidth, oldHeight = configHeight;
        long oldConfigAt = configAtMicros, oldEntryAt = entryAtMicros;
        boolean oldMono = configMono, oldEntrySeen = entrySeenForConfig;
        if (record.pid != processPid) {
            sealedAtMicros = Math.max(sealedAtMicros, latestAtMicros);
            clearEvidence();
            processPid = record.pid;
        }
        latestAtMicros = record.atMicros;
        String message = record.message;
        if (message.startsWith(CONFIG_PREFIX)) {
            clearEvidence();
            // Replayed Config+OnEnable at an exit/reset timestamp must not resurrect visibility.
            if (record.atMicros > sealedAtMicros) {
                Configuration config = parseConfiguration(message);
                if (config != null) {
                    configAtMicros = record.atMicros;
                    configWidth = config.width;
                    configHeight = config.height;
                    configMono = config.mono;
                }
            }
        } else if (message.startsWith(ENTRY_PREFIX)) {
            if (!entrySeenForConfig && configAtMicros >= 0 && configMono
                    && record.atMicros >= configAtMicros
                    && record.atMicros - configAtMicros <= CONFIG_TO_ENTRY_US
                    && fresh(configAtMicros, nowEpochMillis)
                    && fresh(record.atMicros, nowEpochMillis)) {
                entryAtMicros = record.atMicros;
            }
            entrySeenForConfig = true;
            sealedAtMicros = Math.max(sealedAtMicros, record.atMicros);
        } else if (isExit(message)) {
            entryAtMicros = -1;
            entrySeenForConfig = true;
            sealedAtMicros = Math.max(sealedAtMicros, record.atMicros);
        }
        return oldPid != processPid || oldConfigAt != configAtMicros || oldEntryAt != entryAtMicros
                || oldWidth != configWidth || oldHeight != configHeight || oldMono != configMono
                || oldEntrySeen != entrySeenForConfig;
    }

    /** Raw positive evidence only; callers must still check freshness and live snapshots. */
    synchronized boolean hasCandidate() {
        return processPid > 0 && configAtMicros >= 0 && configMono && entryAtMicros >= 0;
    }

    synchronized boolean eligible(long nowEpochMillis, int expectedUnityPid, int guidancePhase,
            int liveWidth, int liveHeight) {
        return hasCandidate() && expectedUnityPid > 0 && processPid == expectedUnityPid
                && guidancePhase == 0 && liveWidth > 0 && liveHeight > 0
                && liveWidth == configWidth && liveHeight == configHeight
                && fresh(configAtMicros, nowEpochMillis) && fresh(entryAtMicros, nowEpochMillis);
    }

    /** Earliest evidence expiry; schedule a redraw/reset here even when no further logs arrive. */
    synchronized long candidateExpiryEpochMillis() {
        return hasCandidate() ? Math.min(configAtMicros, entryAtMicros) / 1000 + MAX_AGE_MS : 0;
    }

    /** Clear on stream/display/controller lifecycle loss. A new boot needs a new policy instance. */
    synchronized void reset() {
        sealedAtMicros = Math.max(sealedAtMicros, latestAtMicros);
        clearEvidence();
        processPid = 0;
    }

    private void clearEvidence() {
        configAtMicros = -1;
        configWidth = configHeight = 0;
        configMono = false;
        entrySeenForConfig = false;
        entryAtMicros = -1;
    }

    private static boolean fresh(long atMicros, long nowMillis) {
        if (atMicros < 0 || nowMillis < 0) return false;
        long atMillis = atMicros / 1000;
        return !isTooFarAhead(atMillis, nowMillis)
                && (atMillis > nowMillis || nowMillis - atMillis < MAX_AGE_MS);
    }

    private static boolean isTooFarAhead(long atMillis, long nowMillis) {
        return atMillis > nowMillis && atMillis - nowMillis > FUTURE_TOLERANCE_MS;
    }

    private static boolean isExit(String message) {
        return message.startsWith("Provision:") && message.trim().endsWith("Click")
                || message.startsWith("switchDisplayMode")
                || message.startsWith("onLauncherShow:windeep=");
    }

    private static Record parse(String line) {
        if (line == null) return null;
        Matcher match = LOG_LINE.matcher(line);
        if (!match.matches()) return null;
        try {
            long seconds = Long.parseLong(match.group(1));
            String fraction = match.group(2);
            long micros = Long.parseLong(fraction);
            for (int i = fraction.length(); i < 6; i++) micros *= 10;
            long atMicros = Math.addExact(Math.multiplyExact(seconds, 1_000_000L), micros);
            int pid = Integer.parseInt(match.group(3));
            int tid = Integer.parseInt(match.group(4));
            if (pid <= 0 || tid <= 0) return null;
            return new Record(atMicros, pid, tid, match.group(5));
        } catch (ArithmeticException | NumberFormatException invalid) {
            return null;
        }
    }

    private static Configuration parseConfiguration(String message) {
        Integer width = null, height = null;
        Boolean mono = null;
        try {
            for (String field : message.substring(CONFIG_PREFIX.length()).split(",", -1)) {
                String[] pair = field.trim().split("=", -1);
                String key = pair[0].trim();
                if (!key.equals("ScreenWidth") && !key.equals("ScreenHeight")
                        && !key.equals("Is3dMode")) continue;
                if (pair.length != 2) return null;
                String value = pair[1].trim();
                if (key.equals("ScreenWidth")) {
                    if (width != null) return null;
                    width = Integer.valueOf(value);
                } else if (key.equals("ScreenHeight")) {
                    if (height != null) return null;
                    height = Integer.valueOf(value);
                } else {
                    if (mono != null || !value.equals("False") && !value.equals("True")) return null;
                    mono = value.equals("False");
                }
            }
        } catch (NumberFormatException invalid) {
            return null;
        }
        if (width == null || height == null || mono == null || width <= 0 || height <= 0) return null;
        return new Configuration(width, height, mono);
    }

    private static final class Record {
        final long atMicros;
        final int pid, tid;
        final String message;
        Record(long atMicros, int pid, int tid, String message) {
            this.atMicros = atMicros;
            this.pid = pid;
            this.tid = tid;
            this.message = message;
        }
    }

    private static final class Configuration {
        final int width, height;
        final boolean mono;
        Configuration(int width, int height, boolean mono) {
            this.width = width;
            this.height = height;
            this.mono = mono;
        }
    }
}
