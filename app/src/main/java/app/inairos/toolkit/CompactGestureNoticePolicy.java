package app.inairos.toolkit;

import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Pure bounds for the compact, shared INAIR notification surface. Not a native lease. */
final class CompactGestureNoticePolicy {
    static final long FRESH_MS = 250L;
    static final long MAX_VISIBLE_MS = 3500L;
    // Only a live, physically owned release instruction may use this sentinel.
    static final long UNTIL_RELEASE = -1L;
    // Observed INAIR cursor notices can occupy the host for about four seconds.
    // This is only a waiting deadline; attachment still requires fresh vacancy.
    static final long MAX_PENDING_MS = 6000L;
    static final long BUSY_PROOF_MS = 1000L;
    enum WaitReason {
        NOT_SAMPLED, READY, DISPLAY_CHANGED, METADATA_UNAVAILABLE, INVENTORY_INVALID,
        METADATA_STALE, HOST_UNAVAILABLE, NATIVE_NOTICE_BUSY, WINDOWS_BUSY
    }
    static final int MAX_INVENTORY = 262144;
    static final int MAX_PNG = 524288;
    // Diagnostic bits only. The retained() admission/ownership decision stays independent.
    static final int ORIGINAL_UNUSABLE = 1, CURRENT_UNUSABLE = 2, NOTICE_NOT_ON = 4,
            OUTPUT_MISMATCH = 8, MODAL_MISMATCH = 16, NOTICE_IDENTITY_MISMATCH = 32,
            INVENTORY_INVALID = 64, NOTICE_WINDOW_COUNT = 128, MODAL_WINDOW_COUNT = 256,
            OWN_WINDOW_COUNT = 512;
    private static final Pattern DISPLAY = Pattern.compile("display:([0-9]{1,10})");
    private static final Pattern OWNER = Pattern.compile("owner:([0-9]{1,10})");
    private static final Pattern SESSION = Pattern.compile("session:([0-9]{1,10}):([0-9]{1,10})");
    record Host(int id, String identity, int width, int height, int stack, int state) { }
    record Output(int id, String identity, int type, int width, int height, int stack,
            int modeWidth, int modeHeight, int refresh) { }
    record Snapshot(Host notice, Host modal, Output output, boolean awake, boolean unlocked) { }
    record Inventory(int notices, int modals, int owned) {
        boolean vacant() { return notices == 0 && modals == 0 && owned == 0; }
        boolean exclusive() { return notices == 1 && modals == 0 && owned == 1; }
    }

    private CompactGestureNoticePolicy() { }

    // Observed normal-size host geometries, NOT an output-resolution/SBS inference or maximum.
    static int factor(int width, int height) {
        return width == 800 && height == 110 ? 1 : width == 1600 && height == 220 ? 2 : 0;
    }
    static boolean fresh(long startedAt, long now) {
        return startedAt >= 0L && now >= startedAt && now - startedAt <= FRESH_MS;
    }
    static boolean pending(long createdAt, long now) {
        return createdAt >= 0L && now >= createdAt && now - createdAt < MAX_PENDING_MS;
    }
    static boolean waiting(long createdAt, long now, WaitReason reason) {
        long limit = reason == WaitReason.NATIVE_NOTICE_BUSY || reason == WaitReason.WINDOWS_BUSY
                ? MAX_PENDING_MS : FeedbackNoticeRetry.WINDOW_MS;
        return createdAt >= 0L && now >= createdAt && now - createdAt < limit;
    }
    static WaitReason waitBudget(WaitReason reason, long sampledAt, boolean sameEpoch, long now) {
        if (reason != WaitReason.NATIVE_NOTICE_BUSY && reason != WaitReason.WINDOWS_BUSY) return reason;
        if (!sameEpoch) return WaitReason.DISPLAY_CHANGED;
        return sampledAt >= 0L && now >= sampledAt && now - sampledAt <= BUSY_PROOF_MS
                ? reason : WaitReason.METADATA_STALE;
    }
    /** Classify only existing reads. A busy reason permits waiting, never attachment. */
    static WaitReason waitReason(Snapshot snapshot, Inventory inventory, boolean sameEpoch, long sampledAt, long now) {
        if (!sameEpoch) return WaitReason.DISPLAY_CHANGED;
        if (snapshot == null) return WaitReason.METADATA_UNAVAILABLE;
        if (!fresh(sampledAt, now)) return WaitReason.METADATA_STALE;
        if (!usable(snapshot)) return WaitReason.HOST_UNAVAILABLE;
        // A positively observed active host can justify WAITING even when the
        // window inventory is incomplete. It never proves vacancy or ownership.
        if (snapshot.notice().state() == 2) return WaitReason.NATIVE_NOTICE_BUSY;
        if (inventory == null) return WaitReason.INVENTORY_INVALID;
        if (snapshot.notice().state() != 1) return WaitReason.HOST_UNAVAILABLE;
        return inventory.vacant() ? WaitReason.READY : WaitReason.WINDOWS_BUSY;
    }

    /** Short-lived positive contention proof; never grants acquisition/retention. */
    static final class BusyProof {
        private Snapshot snapshot;
        private long sampledAt = -1L;
        private int epoch = -1;
        private WaitReason reason = WaitReason.NOT_SAMPLED;

        void clear() { snapshot = null; sampledAt = -1L; epoch = -1; reason = WaitReason.NOT_SAMPLED; }

        void observe(Snapshot next, Inventory inventory, int readEpoch, int currentEpoch,
                long startedAt, long now) {
            if (readEpoch != currentEpoch || snapshot != null && epoch != currentEpoch) { clear(); return; }
            if (next != null && (!usable(next) || snapshot != null
                    && (!snapshot.output().equals(next.output()) || !snapshot.modal().equals(next.modal())
                        || !sameHost(snapshot.notice(), next.notice())))) clear();
            WaitReason observed = waitReason(next, inventory, true, startedAt, now);
            if (observed == WaitReason.NATIVE_NOTICE_BUSY || observed == WaitReason.WINDOWS_BUSY) {
                snapshot = next; sampledAt = startedAt; epoch = currentEpoch; reason = observed;
            }
            // An unavailable/invalid read cannot renew proof. A subsequent vacant
            // read may use the remaining grace only with separate acquisition checks.
        }

        WaitReason budget(int currentEpoch, long now) {
            return waitBudget(reason, sampledAt, epoch == currentEpoch, now);
        }
    }
    static long duration(long configured) {
        return configured == 0L ? 0L : configured < 0L ? MAX_VISIBLE_MS : Math.min(configured, MAX_VISIBLE_MS);
    }
    static long duration(long configured, boolean held) {
        return configured == 0L ? 0L : held ? UNTIL_RELEASE : duration(configured);
    }
    static boolean usable(Snapshot value) {
        if (value == null || !value.awake() || !value.unlocked()) return false;
        Host n = value.notice(), m = value.modal(); Output o = value.output();
        return n != null && m != null && o != null && n.id() > 2 && m.id() > 2 && n.id() != m.id()
                && n.id() != o.id() && m.id() != o.id() && o.id() > 0
                && identity(n.identity()) && identity(m.identity()) && identity(o.identity())
                && n.stack() >= 0 && m.stack() >= 0 && o.stack() >= 0
                && factor(n.width(), n.height()) != 0 && m.width() > 0 && m.height() > 0
                && (o.type() == 2 || o.type() == 3) && o.width() >= 1920 && o.width() <= 7680
                && o.height() >= 1080 && o.height() <= 4320 && o.modeWidth() > 0 && o.modeHeight() > 0
                && o.refresh() > 0 && m.state() == 1; // Display.STATE_OFF, no Android dependency.
    }
    static boolean acquisition(Snapshot s, Inventory inventory, long sampledAt, long now) {
        return usable(s) && s.notice().state() == 1 && inventory != null && inventory.vacant()
                && fresh(sampledAt, now);
    }
    static boolean retained(Snapshot original, Snapshot current, Inventory inventory) {
        return usable(original) && usable(current) && current.notice().state() == 2
                && original.output().equals(current.output()) && original.modal().equals(current.modal())
                && sameHost(original.notice(), current.notice()) && inventory != null && inventory.exclusive();
    }
    /** Classify already-read values only, after refusal; never grants or extends a lease. */
    static int retentionFailures(Snapshot original, Snapshot current, Inventory inventory) {
        int flags = 0;
        if (!usable(original)) flags |= ORIGINAL_UNUSABLE;
        if (!usable(current)) flags |= CURRENT_UNUSABLE;
        if (current == null || current.notice() == null || current.notice().state() != 2) flags |= NOTICE_NOT_ON;
        if (original == null || current == null || !Objects.equals(original.output(), current.output())) flags |= OUTPUT_MISMATCH;
        if (original == null || current == null || !Objects.equals(original.modal(), current.modal())) flags |= MODAL_MISMATCH;
        if (original == null || current == null || original.notice() == null || current.notice() == null
                || !sameHost(original.notice(), current.notice())) flags |= NOTICE_IDENTITY_MISMATCH;
        if (inventory == null) flags |= INVENTORY_INVALID;
        else {
            if (inventory.notices() != 1) flags |= NOTICE_WINDOW_COUNT;
            if (inventory.modals() != 0) flags |= MODAL_WINDOW_COUNT;
            if (inventory.owned() != 1) flags |= OWN_WINDOW_COUNT;
        }
        return flags;
    }
    private static boolean identity(String value) { return value != null && !value.isBlank(); }
    private static boolean sameHost(Host a, Host b) {
        return a.id() == b.id() && a.stack() == b.stack() && Objects.equals(a.identity(), b.identity());
    }

    /** Only fixed Window: delimiters and numeric WM fields, never titles or app text. */
    static Inventory inventory(String value, int notice, int modal, int pid, int uid) {
        if (value == null || value.isEmpty() || value.length() >= MAX_INVENTORY || notice <= 2
                || modal <= 2 || notice == modal || pid <= 2 || uid != 0 && uid != 2000) return null;
        // The marker includes dumpsys's exit status, not the pipeline filter's.
        // Missing/nonzero/duplicate/interior footer or timeout markers all fail closed.
        if (!value.endsWith("\nend:0\n")) return null;
        String body = value.substring(0, value.length() - "end:0\n".length());
        String[] records = body.split("(?m)^Window:\\r?\\n", -1);
        if (records.length < 2 || records.length > 2049 || !records[0].isBlank()) return null;
        int notices = 0, modals = 0, owned = 0;
        try {
            for (int i = 1; i < records.length; i++) {
                Integer id = null, owner = null, sessionPid = null, sessionUid = null;
                String record = records[i];
                if (!record.endsWith("\n")) return null;
                for (String line : record.stripTrailing().split("\\r?\\n", -1)) {
                    Matcher d = DISPLAY.matcher(line), o = OWNER.matcher(line), s = SESSION.matcher(line);
                    if (d.matches()) { if (id != null) return null; id = Integer.parseInt(d.group(1)); }
                    else if (o.matches()) { if (owner != null) return null; owner = Integer.parseInt(o.group(1)); }
                    else if (s.matches()) {
                        if (sessionPid != null) return null;
                        sessionPid = Integer.parseInt(s.group(1)); sessionUid = Integer.parseInt(s.group(2));
                    } else return null;
                }
                if (id == null || owner == null || sessionPid != null && sessionPid <= 0) return null;
                if (id == modal) ++modals;
                if (id != notice) continue;
                // Ordinary app sessions may use Android's u0aNNN UID notation and
                // are deliberately omitted by the numeric-only filter. Only the
                // privileged notification window requires a numeric session proof.
                if (sessionPid == null || sessionUid == null) return null;
                ++notices;
                if (owner == uid && sessionPid == pid && sessionUid == uid) ++owned;
            }
        } catch (NumberFormatException malformed) { return null; }
        return new Inventory(notices, modals, owned);
    }
}
