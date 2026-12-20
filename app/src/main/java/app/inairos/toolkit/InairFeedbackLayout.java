package app.inairos.toolkit;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Automatic packing for verified physical INAIR outputs. Saved mode/category
 * reads are disagreement guards: the running renderer supplies the 2D/3D evidence.
 * Unknown evidence refuses a physical overlay rather than guessing its packing.
 * No settings, device identities, raw messages or input state are retained.
 */
final class InairFeedbackLayout {
    private static final Pattern RECORD = Pattern.compile(
            "^\\s*(\\d+)\\.(\\d{1,6})\\s+(\\d+)\\s+(\\d+)\\s+[VDIWEFA]\\s+(Unity|Unity-ServicesManager|UnityStartParamsController)\\s*:\\s*(.*)$");
    private static final String CONFIG = "Config params :";
    private static final Pattern XR_MONO_REQUEST = Pattern.compile(
            "^switchDisplayModeForXrealOne is0Dof = (True|False),is3d = False,isSingle = (True|False)$");
    private static final Pattern XR_MONO_CONFIRMATION = Pattern.compile(
            "^switchDisplayMode\\(XREAL One\\): targetDof=(0|3), isSingle=(true|false), deviceId=[0-9]{1,10}$");
    private final long bootEpochMillis;
    private long watermarkMicros = -1, sealedMicros = -1;
    private long monoRequestMicros = -1;
    private boolean monoResolutionMatched;
    private long xrMonoRequestMicros = -1;
    private int xrExpectedDof = -1;
    private boolean xrExpectedSingle;
    private Configuration current;
    enum EventKind { NONE, CONFIGURATION, MONO_REVALIDATION, TRANSITION }
    private EventKind acceptedKind = EventKind.NONE;
    // Diagnostic receipts only; never consulted by acceptance or layout policy.
    enum Receipt { NONE, EMPTY_OR_OVERSIZED, UNRECOGNIZED_RECORD, INVALID_RECORD_NUMBER,
        INVALID_RECORD_ID, BEFORE_BOOT, OUT_OF_ORDER, FUTURE_RECORD, NOT_LAYOUT_EVENT,
        MONO_REVALIDATION, XR_MONO_PENDING, XR_MONO_CONFIRMED, TRANSITION, CONFIG_ACCEPTED, CONFIG_UNCHANGED,
        CONFIG_INVALID, CONFIG_CONFLICT, CONFIG_SEALED, RESET }
    enum ConfigProblem { NONE, MALFORMED_FIELD, DUPLICATE_FIELD, INVALID_NUMBER,
        INVALID_STEREO, MISSING_FIELD, GEOMETRY_RANGE, UNSUPPORTED_CATEGORY }
    enum Resolution { NOT_CHECKED, NO_CONFIGURATION, RENDERER_IDENTITY, PROCESS_CLOCK,
        GEOMETRY, TRANSPORT, CATEGORY_UNSUPPORTED, CATEGORY_CHANGED, PREFERENCE_CHANGED,
        BOOT_CLOCK_CHANGED, CONFIG_PREDATES_PROCESS, CONFIG_IN_FUTURE,
        UNSUPPORTED_STEREO_GEOMETRY, TRANSITION_UNCONFIRMED, READY }
    private Receipt receipt = Receipt.NONE;
    private ConfigProblem configProblem = ConfigProblem.NONE;
    private Resolution resolution = Resolution.NOT_CHECKED;

    record Configuration(long atMicros, int pid, int width, int height, int vendorCategory,
            boolean stereo) { }

    // Helper-restart handoff. A previous observer vouches that this exact Config was
    // still current at validThroughMicros. A new observer accepts it only when the
    // retained logs it replays start well before that moment, so every later switch
    // record is still seen. Same boot only; all live resolve() checks still apply.
    // The coverage start is measured after the replay began (later than what was replayed), so the margin only covers
    // log ordering; a missed 2D/3D, resolution, category or renderer change still fails resolve()'s live checks.
    static final long HANDOFF_MARGIN_MS = 3_000L, HANDOFF_COVERAGE_MARGIN_MS = 10_000L;
    static final int HANDOFF_FIELDS = 9;
    enum HandoffResult { ACCEPTED, INVALID, BOOT_CHANGED, ALREADY_KNOWN, SEALED, NOT_COVERED }

    record Handoff(long bootEpochMillis, Configuration configuration, long validThroughMicros) {
        long[] toArray() {
            Configuration c = configuration;
            return new long[] {1, bootEpochMillis, c.atMicros(), c.pid(), c.width(), c.height(),
                    c.vendorCategory(), c.stereo() ? 1 : 0, validThroughMicros};
        }

        /** Null unless every field is in the range a real Config/observer could produce. */
        static Handoff fromArray(long[] v) {
            if (v == null || v.length != HANDOFF_FIELDS || v[0] != 1 || v[1] < 0 || v[2] <= 0
                    || v[3] <= 0 || v[3] > Integer.MAX_VALUE || v[4] < 320 || v[4] > 8192
                    || v[5] < 320 || v[5] > 8192 || (v[6] != 1 && v[6] != 2)
                    || (v[7] != 0 && v[7] != 1) || v[8] < v[2]) return null;
            return new Handoff(v[1], new Configuration(v[2], (int) v[3], (int) v[4], (int) v[5],
                    (int) v[6], v[7] == 1), v[8]);
        }
    }

    InairFeedbackLayout(long bootEpochMillis) {
        if (bootEpochMillis < 0) throw new IllegalArgumentException("Invalid boot time");
        this.bootEpochMillis = bootEpochMillis;
    }

    /** The caller passes only the existing, filtered Unity stream; no raw line is saved. */
    synchronized boolean accept(String line, long nowEpochMillis) {
        acceptedKind = EventKind.NONE;
        configProblem = ConfigProblem.NONE;
        if (line == null || line.length() > 4096 || nowEpochMillis < 0)
            return rejected(Receipt.EMPTY_OR_OVERSIZED);
        Matcher match = RECORD.matcher(line);
        if (!match.matches()) return rejected(Receipt.UNRECOGNIZED_RECORD);
        final long at;
        final int pid;
        try {
            String fraction = match.group(2);
            long micros = Long.parseLong(fraction);
            for (int i = fraction.length(); i < 6; i++) micros *= 10;
            at = Math.addExact(Math.multiplyExact(Long.parseLong(match.group(1)), 1_000_000L), micros);
            pid = Integer.parseInt(match.group(3));
            if (Integer.parseInt(match.group(4)) <= 0) return rejected(Receipt.INVALID_RECORD_ID);
        } catch (ArithmeticException | NumberFormatException invalid) { return rejected(Receipt.INVALID_RECORD_NUMBER); }
        if (pid <= 0) return rejected(Receipt.INVALID_RECORD_ID);
        if (at / 1000 < bootEpochMillis) return rejected(Receipt.BEFORE_BOOT);
        if (at < watermarkMicros) return rejected(Receipt.OUT_OF_ORDER);
        if (at / 1000 > nowEpochMillis && at / 1000 - nowEpochMillis > 1000)
            return rejected(Receipt.FUTURE_RECORD);
        String tag = match.group(5), message = match.group(6);
        boolean unity = tag.equals("Unity");
        boolean configuration = unity && message.startsWith(CONFIG);
        // Requests never supply evidence. Only the exact reviewed, unchanged mono
        // sequence may retain existing facts, subject to a NEW live snapshot.
        boolean transition = unity && (message.startsWith("switchDisplayMode")
                || message.startsWith("ExitApplication 3D/DoF"))
                || tag.equals("Unity-ServicesManager") && message.startsWith("switchDisplayMode is3d : ")
                || tag.equals("UnityStartParamsController") && (message.startsWith("switchDisplayMode is3d = ")
                        || message.startsWith("switchDisplayMode(XREAL One): targetDof="));
        if (!configuration && !transition) return rejected(Receipt.NOT_LAYOUT_EVENT);
        Configuration old = current;
        boolean awaitingXr = xrMonoRequestMicros >= 0;
        boolean revalidate = transition && unchangedMonoRequest(tag, message, at, pid);
        acceptedKind = revalidate ? EventKind.MONO_REVALIDATION
                : transition ? EventKind.TRANSITION : EventKind.CONFIGURATION;
        watermarkMicros = at;
        if (revalidate) return rejected(xrMonoRequestMicros >= 0 ? Receipt.XR_MONO_PENDING
                : awaitingXr ? Receipt.XR_MONO_CONFIRMED : Receipt.MONO_REVALIDATION); // Facts are not renewed.
        monoRequestMicros = -1;
        monoResolutionMatched = false;
        xrMonoRequestMicros = -1;
        xrExpectedDof = -1;
        xrExpectedSingle = false;
        if (transition) {
            receipt = Receipt.TRANSITION;
            current = null;
            sealedMicros = Math.max(sealedMicros, at);
        } else if (at > sealedMicros) {
            Configuration next = parseConfiguration(message, at, pid);
            // Conflicting tied records cannot decide a layout, or resurrect it later.
            if (old != null && old.atMicros() == at && !old.equals(next)) {
                receipt = Receipt.CONFIG_CONFLICT;
                current = null;
                sealedMicros = at;
            } else {
                current = next;
                receipt = next == null ? Receipt.CONFIG_INVALID
                        : next.equals(old) ? Receipt.CONFIG_UNCHANGED : Receipt.CONFIG_ACCEPTED;
                if (next == null) sealedMicros = Math.max(sealedMicros, at);
            }
        } else receipt = Receipt.CONFIG_SEALED;
        return !java.util.Objects.equals(old, current);
    }

    synchronized boolean hasConfiguration() { return current != null && xrMonoRequestMicros < 0; }
    /** Whether the current renderer Config draws side by side; null without one. */
    synchronized Boolean currentStereo() { return current == null ? null : current.stereo(); }
    /** Facts are held, even while a request is still being correlated. */
    synchronized boolean hasFacts() { return current != null; }

    /** What this observer can vouch for, given that every record logged before
     *  readThroughEpochMillis has been processed; null while nothing is settled. */
    synchronized Handoff handoff(long readThroughEpochMillis) {
        Configuration value = current;
        if (value == null || xrMonoRequestMicros >= 0) return null;
        long through;
        try { through = Math.multiplyExact(readThroughEpochMillis - HANDOFF_MARGIN_MS, 1000L); }
        catch (ArithmeticException invalid) { return null; }
        // A mono request sequence still inside its correlation window is not settled.
        if (monoRequestMicros >= 0 && through < monoRequestMicros + 1_000_000L) return null;
        through = Math.max(through, value.atMicros());
        return new Handoff(bootEpochMillis, value, through);
    }

    /**
     * Seeds a fresh observer from a previous helper's Handoff. coverageStartMicros is
     * the newest of the oldest retained main/system records, measured after this
     * observer's replay started. Records older than validThrough were already seen
     * by the previous observer and are skipped; newer ones are processed normally.
     */
    synchronized HandoffResult acceptHandoff(Handoff seed, long coverageStartMicros, long nowEpochMillis) {
        if (seed == null || coverageStartMicros < 0 || nowEpochMillis < 0) return HandoffResult.INVALID;
        if (Math.abs(seed.bootEpochMillis() - bootEpochMillis) > 1000) return HandoffResult.BOOT_CHANGED;
        long through = seed.validThroughMicros();
        if (through / 1000 > nowEpochMillis + 1000 || seed.configuration().atMicros() / 1000 < bootEpochMillis)
            return HandoffResult.INVALID;
        if (current != null) return HandoffResult.ALREADY_KNOWN;
        if (sealedMicros >= through) return HandoffResult.SEALED;
        if (coverageStartMicros / 1000 + HANDOFF_COVERAGE_MARGIN_MS > through / 1000)
            return HandoffResult.NOT_COVERED;
        current = seed.configuration();
        watermarkMicros = Math.max(watermarkMicros, through);
        monoRequestMicros = -1;
        monoResolutionMatched = false;
        xrMonoRequestMicros = -1;
        xrExpectedDof = -1;
        xrExpectedSingle = false;
        resolution = Resolution.NOT_CHECKED;
        return HandoffResult.ACCEPTED;
    }
    synchronized EventKind acceptedKind() { return acceptedKind; }
    synchronized Receipt receipt() { return receipt; }
    synchronized ConfigProblem configProblem() { return configProblem; }
    synchronized Resolution resolution() { return resolution; }
    private boolean rejected(Receipt reason) { receipt = reason; return false; }
    private PhysicalFeedbackPlacement.Layout unresolved(Resolution reason) { resolution = reason; return null; }

    private boolean unchangedMonoRequest(String tag, String message, long at, int pid) {
        Configuration value = current;
        if (value == null || value.stereo() || at <= value.atMicros() || at <= sealedMicros)
            return false;
        // The XR tracking/window request supplies no new format. Quarantine ONLY
        // previously verified mono facts until the exact correlated Java receipt.
        // A mismatch/overlap/late receipt becomes the normal sealed transition.
        if (xrMonoRequestMicros >= 0) {
            if (!tag.equals("UnityStartParamsController") || at < xrMonoRequestMicros
                    || at - xrMonoRequestMicros > 1_000_000L) return false;
            Matcher confirmation = XR_MONO_CONFIRMATION.matcher(message);
            if (!confirmation.matches() || Integer.parseInt(confirmation.group(1)) != xrExpectedDof
                    || confirmation.group(2).equals("true") != xrExpectedSingle) return false;
            xrMonoRequestMicros = -1;
            xrExpectedDof = -1;
            xrExpectedSingle = false;
            return true;
        }
        if (tag.equals("Unity") && pid == value.pid()) {
            Matcher request = XR_MONO_REQUEST.matcher(message);
            if (request.matches()) {
                xrMonoRequestMicros = at;
                xrExpectedDof = request.group(1).equals("True") ? 0 : 3;
                xrExpectedSingle = request.group(2).equals("True");
                monoRequestMicros = -1;
                monoResolutionMatched = false;
                return true;
            }
        }
        if (tag.equals("Unity") && pid == value.pid()
                && message.equals("switchDisplayMode is3d = False")) {
            monoRequestMicros = at;
            monoResolutionMatched = false;
            return true;
        }
        // Correlate the Java records with this renderer's request. The final
        // system-server record has a different PID; by itself it proves nothing.
        if (monoRequestMicros < 0 || at < monoRequestMicros
                || at - monoRequestMicros > 1_000_000L) return false;
        String size = value.width() + "x" + value.height();
        if (tag.equals("Unity-ServicesManager") && pid == value.pid()
                && message.equals("switchDisplayMode is3d : false, resolution : " + size)) {
            monoResolutionMatched = true;
            return true;
        }
        return tag.equals("UnityStartParamsController") && monoResolutionMatched
                && message.equals("switchDisplayMode is3d = false curResolution = " + size);
    }

    /**
     * Call with a fresh physical-output snapshot, verified vendor PID and that
     * process's /proc start time. The PID/start pairing rejects reused PIDs and
     * retained records from a previous renderer. Preference/category reads must
     * be fresh. Config display_type is INAIR's display_identify, NOT Display.getType.
     */
    synchronized PhysicalFeedbackPlacement.Layout resolve(int pid, long processStartElapsedMillis,
            long nowElapsedMillis, long nowEpochMillis, int width, int height, int physicalType,
            int vendorCategory, int preference3d) {
        Configuration value = current;
        if (value == null) return unresolved(Resolution.NO_CONFIGURATION);
        if (xrMonoRequestMicros >= 0) return unresolved(Resolution.TRANSITION_UNCONFIRMED);
        if (pid <= 0 || value.pid() != pid) return unresolved(Resolution.RENDERER_IDENTITY);
        if (processStartElapsedMillis < 0 || processStartElapsedMillis > nowElapsedMillis
                || nowElapsedMillis < 0 || nowEpochMillis < 0) return unresolved(Resolution.PROCESS_CLOCK);
        if (value.width() != width || value.height() != height) return unresolved(Resolution.GEOMETRY);
        if (physicalType != 2 && physicalType != 3) return unresolved(Resolution.TRANSPORT);
        if (!supportedVendorCategory(vendorCategory)) return unresolved(Resolution.CATEGORY_UNSUPPORTED);
        if (value.vendorCategory() != vendorCategory) return unresolved(Resolution.CATEGORY_CHANGED);
        if (preference3d != (value.stereo() ? 1 : 0)) return unresolved(Resolution.PREFERENCE_CHANGED);
        // Wall-clock jumps make the epoch/process-start comparison uncertain.
        long bootNow = nowEpochMillis - nowElapsedMillis;
        if (bootNow < 0 || Math.abs(bootNow - bootEpochMillis) > 1000) return unresolved(Resolution.BOOT_CLOCK_CHANGED);
        long configuredElapsed = value.atMicros() / 1000 - bootEpochMillis;
        if (configuredElapsed < 0 || configuredElapsed + 1000 < processStartElapsedMillis)
            return unresolved(Resolution.CONFIG_PREDATES_PROCESS);
        if (configuredElapsed > nowElapsedMillis + 1000) return unresolved(Resolution.CONFIG_IN_FUTURE);
        resolution = Resolution.READY;
        if (!value.stereo()) return PhysicalFeedbackPlacement.Layout.TWO_D;
        if (width == 1920 && height == 1080) return PhysicalFeedbackPlacement.Layout.HALF_SBS;
        if (width == 3840 && height == 1080) return PhysicalFeedbackPlacement.Layout.FULL_SBS;
        // INAIR's category-2 4K stereo path uses the full output aspect per eye,
        // like 1080p Half SBS. Keep this exact case behind all live evidence guards;
        // other categories/sizes are not authorized by aspect ratio alone.
        if (vendorCategory == 2 && width == 3840 && height == 2160)
            return PhysicalFeedbackPlacement.Layout.HALF_SBS;
        return unresolved(Resolution.UNSUPPORTED_STEREO_GEOMETRY);
    }

    /** A renderer transition or reader/service loss seals replay; only newer evidence reopens. */
    synchronized void reset() {
        sealedMicros = Math.max(sealedMicros, watermarkMicros);
        current = null;
        monoRequestMicros = -1;
        monoResolutionMatched = false;
        xrMonoRequestMicros = -1;
        xrExpectedDof = -1;
        xrExpectedSingle = false;
        acceptedKind = EventKind.NONE;
        receipt = Receipt.RESET;
        configProblem = ConfigProblem.NONE;
        resolution = Resolution.NOT_CHECKED;
    }

    /**
     * Called only after a successful bounded read of global display_identify.
     * ServicesManager.getDisplayType defaults an absent setting to category 2.
     * Failure (null), malformed/unsupported values never acquire that default.
     */
    static int vendorCategorySetting(String value) {
        if (value == null || value.length() > 64) return -1;
        value = value.trim();
        if (value.equals("null")) return 2;
        if (!value.matches("[0-9]+")) return -1;
        try {
            int category = Integer.parseInt(value);
            return supportedVendorCategory(category) ? category : -1;
        } catch (NumberFormatException invalid) { return -1; }
    }

    private static boolean supportedVendorCategory(int category) {
        // Reviewed INAIR renderer categories. They are independent of HDMI=2,
        // wireless=3 and virtual=5 in Android's physical transport namespace.
        return category == 1 || category == 2;
    }

    /** Strict numeric-only extraction from the exact vendor process stat, not a process scan. */
    static long processStartMillis(String stat, int expectedPid, long ticksPerSecond) {
        if (stat == null || stat.length() > 4096 || expectedPid <= 0 || ticksPerSecond <= 0) return -1;
        int open = stat.indexOf('('), close = stat.lastIndexOf(')');
        if (open < 1 || close <= open || close + 2 >= stat.length()) return -1;
        try {
            if (Integer.parseInt(stat.substring(0, open).trim()) != expectedPid) return -1;
            String[] tail = stat.substring(close + 1).trim().split("\\s+");
            // tail[0] is field 3 (state); field 22 is process start ticks.
            if (tail.length < 20 || !tail[19].matches("[0-9]+")) return -1;
            long ticks = Long.parseLong(tail[19]);
            return Math.addExact(Math.multiplyExact(ticks / ticksPerSecond, 1000),
                    Math.multiplyExact(ticks % ticksPerSecond, 1000) / ticksPerSecond);
        } catch (ArithmeticException | NumberFormatException invalid) { return -1; }
    }

    private Configuration invalidConfiguration(ConfigProblem reason) { configProblem = reason; return null; }

    private Configuration parseConfiguration(String message, long at, int pid) {
        Integer width = null, height = null, category = null;
        Boolean stereo = null;
        try {
            for (String field : message.substring(CONFIG.length()).split(",", -1)) {
                String[] pair = field.trim().split("=", -1);
                String key = pair[0].trim();
                if (!key.equals("ScreenWidth") && !key.equals("ScreenHeight")
                        && !key.equals("display_type") && !key.equals("Is3dMode")) continue;
                if (pair.length != 2) return invalidConfiguration(ConfigProblem.MALFORMED_FIELD);
                String value = pair[1].trim();
                switch (key) {
                    case "ScreenWidth" -> { if (width != null) return invalidConfiguration(ConfigProblem.DUPLICATE_FIELD); width = Integer.valueOf(value); }
                    case "ScreenHeight" -> { if (height != null) return invalidConfiguration(ConfigProblem.DUPLICATE_FIELD); height = Integer.valueOf(value); }
                    case "display_type" -> { if (category != null) return invalidConfiguration(ConfigProblem.DUPLICATE_FIELD); category = Integer.valueOf(value); }
                    case "Is3dMode" -> {
                        if (stereo != null) return invalidConfiguration(ConfigProblem.DUPLICATE_FIELD);
                        if (!value.equals("True") && !value.equals("False")) return invalidConfiguration(ConfigProblem.INVALID_STEREO);
                        stereo = value.equals("True");
                    }
                    default -> { }
                }
            }
        } catch (NumberFormatException invalid) { return invalidConfiguration(ConfigProblem.INVALID_NUMBER); }
        if (width == null || height == null || category == null || stereo == null)
            return invalidConfiguration(ConfigProblem.MISSING_FIELD);
        if (width < 320 || height < 320 || width > 8192 || height > 8192)
            return invalidConfiguration(ConfigProblem.GEOMETRY_RANGE);
        if (!supportedVendorCategory(category)) return invalidConfiguration(ConfigProblem.UNSUPPORTED_CATEGORY);
        return new Configuration(at, pid, width, height, category, stereo);
    }
}
