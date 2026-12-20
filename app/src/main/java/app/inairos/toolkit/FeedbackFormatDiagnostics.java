package app.inairos.toolkit;

/** Bounded in-memory counters/fixed reason codes only. Never stores a vendor log line. */
final class FeedbackFormatDiagnostics {
    enum Lifecycle { NONE, OBSERVER_START_RESET, OBSERVER_STARTED, START_FAILED,
        READER_EOF, READER_IO_ERROR, EXPLICIT_RESET, SERVICE_STOP, OUTPUT_CHANGED, OUTPUT_REMOVED }
    enum Snapshot { NONE, STALE_COMPLETION, PHASE_UNAVAILABLE, MODE_UNAVAILABLE,
        CATEGORY_UNAVAILABLE, FIELDS_AVAILABLE }
    enum ReaderStatus { NONE, BUFFER_HEADER, PERMISSION_DENIED, ARGUMENT_ERROR, OTHER_LOGCAT_STATUS }
    private static final int LIMIT = 1_000_000;
    private int lines, configs, accepted, rejected, stale, starts, resets, cleared;
    private InairFeedbackLayout.Receipt receipt = InairFeedbackLayout.Receipt.NONE;
    private InairFeedbackLayout.ConfigProblem problem = InairFeedbackLayout.ConfigProblem.NONE;
    private Lifecycle lifecycle = Lifecycle.NONE;
    private Lifecycle lastReset = Lifecycle.NONE, lastClear = Lifecycle.NONE;
    private InairFeedbackLayout.Receipt lastConfigReceipt = InairFeedbackLayout.Receipt.NONE;
    private InairFeedbackLayout.ConfigProblem lastConfigProblem = InairFeedbackLayout.ConfigProblem.NONE;
    private Snapshot snapshot = Snapshot.NONE;
    private ReaderStatus readerStatus = ReaderStatus.NONE;
    private int snapshots, snapshotDrops, snapshotCancels;
    private long windowAt = -1, lastEventLogAt = -1;
    private int emitted;

    synchronized void lifecycle(Lifecycle reason, boolean hadEvidence) {
        lifecycle = reason;
        if (reason == Lifecycle.OBSERVER_STARTED) starts = increment(starts);
        if (reason == Lifecycle.OBSERVER_START_RESET || reason == Lifecycle.START_FAILED
                || reason == Lifecycle.READER_EOF || reason == Lifecycle.READER_IO_ERROR
                || reason == Lifecycle.EXPLICIT_RESET || reason == Lifecycle.SERVICE_STOP) {
            resets = increment(resets);
            lastReset = reason;
            if (hadEvidence) { cleared = increment(cleared); lastClear = reason; }
        }
    }

    synchronized boolean event(boolean configCandidate, InairFeedbackLayout.Receipt result,
            InairFeedbackLayout.ConfigProblem configProblem, boolean changedEvidence, long now) {
        lines = increment(lines);
        boolean newReason = result != receipt || configProblem != problem;
        receipt = result; problem = configProblem;
        if (configCandidate) {
            lastConfigReceipt = result; lastConfigProblem = configProblem;
            configs = increment(configs);
            if (result == InairFeedbackLayout.Receipt.CONFIG_ACCEPTED
                    || result == InairFeedbackLayout.Receipt.CONFIG_UNCHANGED) accepted = increment(accepted);
            else rejected = increment(rejected);
        }
        // Aggregate every receipt, log only relevant changes/rejections, <=4/sec.
        return (configCandidate || changedEvidence || newReason && result != InairFeedbackLayout.Receipt.NOT_LAYOUT_EVENT)
                && allow(now);
    }

    synchronized void staleEvent() { stale = increment(stale); }

    synchronized void readerStatus(String line) {
        if(line==null||line.length()>4096)return;
        if(line.startsWith("--------- beginning of ")) { readerStatus=ReaderStatus.BUFFER_HEADER; return; }
        if(!line.startsWith("logcat:"))return;
        // Classify the owned reader's status, retaining none of its arbitrary text.
        readerStatus=line.contains("Permission denied")||line.contains("Operation not permitted")
                ?ReaderStatus.PERMISSION_DENIED:line.contains("Invalid argument")||line.contains("unknown option")
                ?ReaderStatus.ARGUMENT_ERROR:ReaderStatus.OTHER_LOGCAT_STATUS;
    }

    synchronized void snapshotStarted() { snapshots = increment(snapshots); }
    synchronized void snapshotsCancelled() { snapshotCancels = increment(snapshotCancels); }
    synchronized boolean snapshotFinished(Snapshot result, long now) {
        if (result == Snapshot.STALE_COMPLETION) snapshotDrops = increment(snapshotDrops);
        boolean changed = snapshot != result;
        snapshot = result;
        return changed && allow(now);
    }

    private boolean allow(long now) {
        if (now < 0) return false;
        if (windowAt < 0 || now < windowAt || now - windowAt >= 1000L) {
            windowAt = now; emitted = 0;
        }
        if (emitted >= 4 || lastEventLogAt >= 0 && now >= lastEventLogAt && now - lastEventLogAt < 100L) return false;
        ++emitted; lastEventLogAt = now; return true;
    }

    synchronized String summary() {
        return "streams="+starts+" resets="+resets+" cleared="+cleared+" lines="+lines
                +" configCandidates="+configs+" accepted="+accepted+" rejected="+rejected
                +" stale="+stale+" lastReceipt="+receipt+" configProblem="+problem+" lifecycle="+lifecycle
                +" lastReset="+lastReset+" lastClear="+lastClear
                +" lastConfigReceipt="+lastConfigReceipt+" lastConfigProblem="+lastConfigProblem
                +" snapshots="+snapshots+" snapshotDrops="+snapshotDrops+" snapshotCancels="+snapshotCancels
                +" lastSnapshot="+snapshot+" readerStatus="+readerStatus;
    }

    private static int increment(int value) { return value >= LIMIT ? LIMIT : value + 1; }
}
