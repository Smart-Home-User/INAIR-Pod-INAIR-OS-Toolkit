package app.inairos.toolkit;

import android.content.Context;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/** Visible-page Samsung YouTube sources. Discovery itself never obtains cloud authorization. */
final class YouTubeTvMedia {
    private static final Object LOCK = new Object();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ThreadPoolExecutor DISCOVERY = worker(1), CONNECTION = worker(2);
    private static final Map<String, YouTubeTvWire.Device> DEVICES = new LinkedHashMap<>();
    private static final Map<String, Integer> MISSES = new HashMap<>();
    private static final Set<String> FRESH = new HashSet<>();
    private static final Map<String, Long> NEXT_PROBE = new HashMap<>();
    private static final Map<String, Integer> PROBE_FAILURES = new HashMap<>();
    private static final long PROBE_WINDOW_MS = 30000, IDLE_COOLDOWN_MS = 5000;
    // Permission is scoped to this endpoint and this process, outside portable backups.
    private static final Map<String, ScreenApproval> approvals = new HashMap<>();
    private static final class ScreenApproval {
        final String host;
        ScreenApproval(String host) { this.host = host; }
        byte[] fingerprint;
        boolean needsApproval;
    }
    private static boolean active;
    private static boolean autoEnabled, autoSearching, automaticSelection;
    private static int visibilityEpoch, autoEpoch, nextSession;
    private static long nextObservation;
    private static String selected = "", approvedEndpoint = "";
    private static String lastProbe = "";
    private static String status = "YouTube · Tap to connect";
    private static ManualMediaAddress manual;
    private static Scan scan;
    private static Run running;
    private static Run observer;
    private static final Runnable AUTO_TICK = new Runnable() {
        public void run() {
            startObserver();
            synchronized (LOCK) { if (autoWanted()) MAIN.postDelayed(this, 1000); }
        }
    };
    private static final Runnable SCAN_TICK = new Runnable() {
        public void run() {
            startScan();
            synchronized (LOCK) { if (active) MAIN.postDelayed(this, 30000); }
        }
    };

    private static ThreadPoolExecutor worker(int threads) {
        return new ThreadPoolExecutor(threads, threads, 0L, TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(1), new ThreadPoolExecutor.AbortPolicy());
    }
    private static void changed() { MAIN.post(RemoteCastNotificationService::notifyStatusChanged); }

    static void visible(Context context, boolean visible) {
        boolean enabled = AppPreferences.areRemoteCastControlsEnabled(context);
        boolean wanted = visible && enabled;
        Run old, oldObserver; Scan oldScan;
        synchronized (LOCK) {
            if (!enabled) { approvals.clear(); approvedEndpoint = ""; }
            if (active == wanted) return;
            active = wanted; manual = ManualMediaAddress.read(context,ManualMediaAddress.Kind.SAMSUNG); visibilityEpoch++; FRESH.clear();
            autoEpoch++; NEXT_PROBE.clear(); PROBE_FAILURES.clear(); lastProbe = "";
            old = running; running = null; oldScan = scan; scan = null;
            oldObserver = observer; observer = null;
            status = wanted ? approvedEndpoint.isEmpty() ? "YouTube · Tap to connect" : "Checking device…"
                    : "Open the media widget to connect";
        }
        if (old != null) old.cancel();
        if (oldObserver != null) oldObserver.cancel();
        if (oldScan != null) oldScan.cancel();
        MAIN.removeCallbacks(SCAN_TICK);
        MAIN.removeCallbacks(AUTO_TICK);
        // Resume only after a successful scan in this visibility epoch matches the approved identity.
        if (wanted) MAIN.post(SCAN_TICK);
        synchronized (LOCK) { if (autoWanted()) MAIN.post(AUTO_TICK); }
        changed();
    }

    static void manualChanged(Context context) {
        synchronized (LOCK) {
            if (manual != null) {
                String key = "yt:" + manual.host();
                approvals.values().removeIf(approval -> approval.host.equals(manual.host()));
                DEVICES.remove(key);
                FRESH.remove(key);
                if (selected.equals(key)) { approvedEndpoint = ""; selected = ""; }
            }
            manual = ManualMediaAddress.read(context, ManualMediaAddress.Kind.SAMSUNG);
            if (!active) return;
        }
        visible(context, false);
        visible(context, true);
    }

    static List<String> keys() { synchronized (LOCK) { return new ArrayList<>(DEVICES.keySet()); } }
    static YouTubeTvWire.Device device(String key) { synchronized (LOCK) { return DEVICES.get(key); } }

    static boolean allowed(YouTubeTvWire.Device device) {
        synchronized (LOCK) {
            ScreenApproval entry = device == null ? null : approvals.get(device.endpointIdentity);
            return entry != null && !entry.needsApproval;
        }
    }

    static boolean screenChanged(YouTubeTvWire.Device device) {
        synchronized (LOCK) {
            ScreenApproval entry = device == null ? null : approvals.get(device.endpointIdentity);
            return entry != null && entry.needsApproval && device == DEVICES.get(device.key);
        }
    }

    static boolean allow(YouTubeTvWire.Device shown) {
        synchronized (LOCK) {
            if (!active || shown == null || DEVICES.get(shown.key) != shown || !FRESH.contains(shown.key)) return false;
            Set<String> present = new HashSet<>();
            for (YouTubeTvWire.Device device : DEVICES.values()) present.add(device.endpointIdentity);
            approvals.keySet().retainAll(present);
            approvals.computeIfAbsent(shown.endpointIdentity, key -> new ScreenApproval(shown.host)).needsApproval = false;
            return true;
        }
    }

    private static boolean autoWanted() { return active && autoEnabled && autoSearching; }
    static void configureAuto(boolean enabled, boolean searching) {
        Run old = null;
        synchronized (LOCK) {
            searching = enabled && searching;
            if (autoEnabled == enabled && autoSearching == searching) return;
            autoEnabled = enabled; autoSearching = searching; autoEpoch++;
            old = observer; observer = null;
            if (old != null) NEXT_PROBE.put(old.device.key, SystemClock.elapsedRealtime() + IDLE_COOLDOWN_MS);
        }
        if (old != null) old.cancel();
        MAIN.removeCallbacks(AUTO_TICK);
        synchronized (LOCK) { if (autoWanted()) MAIN.post(AUTO_TICK); }
        if (enabled) startSelected();
    }
    static List<MediaAutoPolicy.Observation> autoObservations() {
        synchronized (LOCK) {
            List<MediaAutoPolicy.Observation> result = new ArrayList<>();
            if (!active || !autoEnabled) return result;
            if (running != null && running.valid() && running.evidence != null) result.add(running.evidence);
            if (observer != null && observer.valid() && observer.evidence != null) result.add(observer.evidence);
            return result;
        }
    }
    static MediaAutoPolicy.Presence presence(String key) {
        synchronized (LOCK) {
            Run r = running;
            // Auto can look for another approved source once this TV is explicitly blocked.
            if (key.equals(selected) && screenChanged(DEVICES.get(key))) return MediaAutoPolicy.Presence.ABSENT;
            if (r == null || !key.equals(selected) || !r.valid() || !r.freshStatus())
                return MediaAutoPolicy.Presence.UNKNOWN;
            int state = r.statusSnapshot.rawState;
            if (state == 0) return MediaAutoPolicy.Presence.ABSENT;
            return state == 1 || state == 2 || state == 3 ? MediaAutoPolicy.Presence.PRESENT
                    : MediaAutoPolicy.Presence.UNKNOWN;
        }
    }
    static boolean selectAuto(String key, String expectedObservationIdentity) {
        Run old;
        synchronized (LOCK) {
            Run r = observer;
            if (!autoWanted() || r == null || !r.valid() || !r.device.key.equals(key)
                    || r.evidence == null || !r.evidence.playing || !r.freshStatus()
                    || !r.evidence.identity.equals(expectedObservationIdentity)) return false;
            if (!selected.isEmpty() && !selected.equals(key) && presence(selected) != MediaAutoPolicy.Presence.ABSENT)
                return false; // The previous TV may have resumed since the coordinator's last read.
            old = running;
            selected = key; approvedEndpoint = r.device.endpointIdentity; automaticSelection = true;
            running = r; observer = null;
            status = "YouTube · Connected";
        }
        if (old != null) old.cancel();
        changed();
        return true;
    }
    private static void startObserver() {
        Run next = null;
        synchronized (LOCK) {
            if (!autoWanted() || observer != null) return;
            long now = SystemClock.elapsedRealtime();
            List<String> keys = new ArrayList<>(DEVICES.keySet()); java.util.Collections.sort(keys);
            int first = (keys.indexOf(lastProbe) + 1) % Math.max(1, keys.size());
            for (int offset = 0; offset < keys.size(); offset++) {
                String key = keys.get((first + offset) % keys.size());
                if (key.equals(selected) || !FRESH.contains(key) || !allowed(DEVICES.get(key))
                        || NEXT_PROBE.getOrDefault(key, 0L) > now) continue;
                next = new Run(DEVICES.get(key), ++nextSession, autoEpoch, now + PROBE_WINDOW_MS);
                observer = next; lastProbe = key; break;
            }
        }
        if (next == null) return;
        Run owner = next;
        try { CONNECTION.execute(owner); }
        catch (RejectedExecutionException busy) { owner.cancel(); owner.ended = true; finishObserver(owner); }
    }
    private static void finishObserver(Run owner) {
        synchronized (LOCK) {
            if (observer != owner) return;
            observer = null;
            int failed = owner.successfulPoll && !owner.probeFailed ? 0
                    : Math.min(5, PROBE_FAILURES.getOrDefault(owner.device.key, 0) + 1);
            if (failed == 0) PROBE_FAILURES.remove(owner.device.key); else PROBE_FAILURES.put(owner.device.key, failed);
            long delay = failed == 0 ? IDLE_COOLDOWN_MS : Math.min(60000, 5000L << (failed - 1));
            NEXT_PROBE.put(owner.device.key, SystemClock.elapsedRealtime() + delay);
        }
        changed();
    }

    static void select(String key) { select(key, false, ""); }
    /** expectedEndpoint binds a picker click to the device identity rendered in that row. */
    static void select(String key, boolean explicit, String expectedEndpoint) {
        String next = key != null && key.startsWith("yt:") ? key : "";
        Run old = null, oldObserver = null; boolean start = false, needsScan = false;
        synchronized (LOCK) {
            if (!explicit && next.equals(selected)) return;
            YouTubeTvWire.Device d = DEVICES.get(next);
            boolean grant = explicit && allowed(d) && expectedEndpoint != null && !expectedEndpoint.isEmpty()
                    && expectedEndpoint.equals(d.endpointIdentity);
            if (next.equals(selected) && grant && running != null && !running.ended
                    && running.device == d && approvedEndpoint.equals(d.endpointIdentity)) { automaticSelection = false; return; }
            if (observer != null && next.equals(observer.device.key)) { oldObserver = observer; observer = null; }
            if (!next.equals(selected)) {
                selected = next; approvedEndpoint = ""; old = running; running = null;
                automaticSelection = false;
                status = "YouTube · Tap to connect";
            }
            if (grant) {
                automaticSelection = false;
                approvedEndpoint = d.endpointIdentity;
                needsScan = !FRESH.contains(next);
                if (needsScan) status = "Checking device…";
                if (running == null || running.ended || running.device != d) {
                    if (old == null) old = running;
                    running = null; start = true;
                }
            }
        }
        if (old != null) old.cancel();
        if (oldObserver != null) oldObserver.cancel();
        if (needsScan) startScan();
        if (start) startSelected();
        changed();
    }

    static void refresh() {
        Run old = null, current, currentObserver;
        synchronized (LOCK) {
            if (!active) return;
            current = running;
            currentObserver = observer; NEXT_PROBE.clear(); PROBE_FAILURES.clear();
            if (current != null && current.ended) { old = current; running = null; }
        }
        if (old != null) old.cancel();
        startScan();
        if (current != null && !current.ended) current.wake(true);
        else startSelected(); // Does not approve a changed endpoint.
        if (currentObserver != null) currentObserver.wake(true);
    }

    private static void startSelected() {
        Run next;
        synchronized (LOCK) {
            YouTubeTvWire.Device d = DEVICES.get(selected);
            if (!active || running != null || !allowed(d) || !FRESH.contains(selected) || approvedEndpoint.isEmpty()
                    || automaticSelection && !autoEnabled
                    || !approvedEndpoint.equals(d.endpointIdentity)) return;
            next = new Run(d, ++nextSession); running = next; status = "Connecting to YouTube…";
        }
        try { CONNECTION.execute(next); }
        catch (RejectedExecutionException busy) {
            synchronized (LOCK) {
                if (running == next) { next.ended = true; status = "Connection busy · Refresh to retry"; }
            }
        }
        changed();
    }

    private static void startScan() {
        Scan next;
        synchronized (LOCK) {
            if (!active || scan != null) return;
            next = new Scan(visibilityEpoch, manual); scan = next;
        }
        DISCOVERY.getQueue().clear();
        try { DISCOVERY.execute(next); }
        catch (RejectedExecutionException busy) { synchronized (LOCK) { if (scan == next) scan = null; } }
    }

    private static final class Scan implements Runnable {
        final int epoch;
        volatile YouTubeTvWire.Call call;
        volatile boolean canceled;
        final ManualMediaAddress target;
        Scan(int epoch, ManualMediaAddress target) { this.epoch = epoch; this.target = target; }
        boolean valid() { synchronized (LOCK) { return !canceled && active && scan == this && epoch == visibilityEpoch; } }
        void cancel() { canceled = true; YouTubeTvWire.Call c = call; if (c != null) c.close(); }
        public void run() {
            List<YouTubeTvWire.Device> found = null;
            try (YouTubeTvWire.Call c = new YouTubeTvWire.Call(12000, this::valid)) {
                call = c; if (valid()) found = YouTubeTvWire.discover(c);
            } catch (Exception unavailable) { /* No peer strings, credentials or exception text in logs. */ }
            finally { call = null; }
            if (target != null && valid() && (found == null || found.stream().noneMatch(d -> d.host.equals(target.host())))) {
                try (YouTubeTvWire.Call direct = new YouTubeTvWire.Call(6500, this::valid)) {
                    call = direct;
                    List<YouTubeTvWire.Device> manualDevices = YouTubeTvWire.discover(direct, target);
                    if (!manualDevices.isEmpty()) {
                        if (found == null) found = new ArrayList<>();
                        found.addAll(0, manualDevices);
                    }
                } catch (Exception unavailable) { /* Preserve the independent multicast result. */ }
                finally { call = null; }
            }
            List<YouTubeTvWire.Device> result = found;
            MAIN.post(() -> finish(result));
        }
        void finish(List<YouTubeTvWire.Device> result) {
            Run old = null, oldObserver = null;
            synchronized (LOCK) {
                if (!valid()) return;
                scan = null;
                if (result == null) {
                    // An incomplete scan cannot revoke known devices or authorize a resume.
                    if (!approvedEndpoint.isEmpty() && (running == null || running.ended))
                        status = "Discovery unavailable · Refresh to retry";
                } else {
                    FRESH.clear();
                    Map<String, YouTubeTvWire.Device> next = new LinkedHashMap<>();
                    for (YouTubeTvWire.Device d : result) {
                        if (next.size() >= 8) break;
                        YouTubeTvWire.Device previous = DEVICES.get(d.key);
                        if (previous != null && !previous.endpointIdentity.equals(d.endpointIdentity)) {
                            NEXT_PROBE.remove(d.key); PROBE_FAILURES.remove(d.key);
                        }
                        next.put(d.key, previous != null && previous.endpointIdentity.equals(d.endpointIdentity) ? previous : d);
                        FRESH.add(d.key);
                        MISSES.remove(d.key);
                    }
                    for (YouTubeTvWire.Device previous : DEVICES.values()) {
                        if (next.containsKey(previous.key)) continue;
                        int missed = MISSES.getOrDefault(previous.key, 0) + 1;
                        MISSES.put(previous.key, missed);
                        if (missed < 2 && next.size() < 8) next.put(previous.key, previous);
                    }
                    DEVICES.clear(); DEVICES.putAll(next);
                    MISSES.keySet().retainAll(next.keySet());
                    NEXT_PROBE.keySet().retainAll(next.keySet()); PROBE_FAILURES.keySet().retainAll(next.keySet());
                    if (observer != null && (observer.device != DEVICES.get(observer.device.key)
                            || !FRESH.contains(observer.device.key))) { oldObserver = observer; observer = null; }
                    YouTubeTvWire.Device chosen = DEVICES.get(selected);
                    if (running != null && chosen != running.device
                            || !approvedEndpoint.isEmpty() && (chosen == null || !approvedEndpoint.equals(chosen.endpointIdentity))) {
                        old = running; running = null;
                        approvedEndpoint = ""; status = "Device changed or unavailable · Select again";
                    } else if (!approvedEndpoint.isEmpty() && !FRESH.contains(selected)
                            && (running == null || running.ended)) {
                        status = "Device not found · Refresh to retry";
                    }
                }
            }
            if (old != null) old.cancel();
            if (oldObserver != null) oldObserver.cancel();
            if (result != null) startSelected();
            changed();
        }
    }

    static String pickerStatus(String key) {
        synchronized (LOCK) {
            if (!DEVICES.containsKey(key)) return "Unavailable · Refresh to discover";
            if (screenChanged(DEVICES.get(key))) return "Screen changed · Select to allow";
            if (!key.equals(selected)) return "YouTube · Tap to connect";
            return running != null && running.display != null && fresh(running.display)
                    ? "YouTube · " + running.display.title : status;
        }
    }

    static String[] state(String key) {
        synchronized (LOCK) {
            YouTubeTvWire.Device d = DEVICES.get(key);
            Run r = key.equals(selected) ? running : null;
            if (d == null) return new String[]{"cast:disconnected", "Source disconnected",
                    "Tap above to choose another", "0", "0", "0", "0", ""};
            if (!active || r == null || !r.valid() || r.display == null)
                return new String[]{"cast:" + d.name, d.name,
                        key.equals(selected) ? status : "YouTube · Tap to connect", "0", String.valueOf(MediaWidgetLayout.NO_TRACKS), "0", "0", ""};
            return render(r, r.display, SystemClock.elapsedRealtime());
        }
    }
    private static boolean fresh(Display d) { return SystemClock.elapsedRealtime() - d.received <= 10000; }
    private static boolean validVideo(YouTubeTvWire.Snapshot s) {
        return s != null && s.videoId != null && s.videoId.matches("[A-Za-z0-9_-]{11}");
    }
    private static long actions(YouTubeTvWire.Snapshot s, boolean fresh) {
        if (!fresh || !validVideo(s) || !s.videoConfirmed || !(s.rawState == 1 || s.rawState == 2)) return MediaWidgetLayout.NO_TRACKS;
        long actions = MediaWidgetLayout.NO_TRACKS | PlaybackState.ACTION_PLAY_PAUSE | PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE;
        if (s.durationMs > 0 && s.positionMs >= 0 && s.positionMs <= s.durationMs)
            actions |= PlaybackState.ACTION_SEEK_TO | PlaybackState.ACTION_REWIND | PlaybackState.ACTION_FAST_FORWARD;
        return actions;
    }
    private static int playback(int raw) {
        return raw == 1 ? PlaybackState.STATE_PLAYING : raw == 2 ? PlaybackState.STATE_PAUSED
                : raw == 3 ? PlaybackState.STATE_BUFFERING : raw == 0 ? PlaybackState.STATE_STOPPED : PlaybackState.STATE_NONE;
    }
    private static String[] render(Run r, Display d, long now) {
        YouTubeTvWire.Snapshot s = d.snapshot;
        boolean fresh = now - d.received <= 10000;
        long position = s.positionMs;
        if (fresh && s.rawState == 1 && position >= 0) position += Math.max(0, now - d.received);
        if (s.durationMs > 0) position = Math.min(position, s.durationMs);
        return new String[]{"cast:" + r.device.name, d.title, d.channel + " · " + r.device.name,
                String.valueOf(fresh ? playback(s.rawState) : PlaybackState.STATE_NONE),
                String.valueOf(actions(s, fresh)), String.valueOf(position), String.valueOf(Math.max(0, s.durationMs)),
                validVideo(s) ? r.device.key + "|" + r.serial + "|" + s.videoId : ""};
    }

    static boolean control(String key, int action) {
        if (!(action == 1 || action == 4 || action == 5)) return false;
        return enqueue(key, action, "", -1);
    }
    static boolean seek(String key, String identity, int fraction) {
        if (identity == null || identity.isEmpty() || fraction < 0 || fraction > 1000) return false;
        return enqueue(key, 0, identity, fraction);
    }
    private static boolean enqueue(String key, int action, String identity, int fraction) {
        Run r; Command command;
        synchronized (LOCK) {
            r = running;
            if (!active || r == null || !r.valid() || !key.equals(selected) || r.display == null) return false;
            String[] state = render(r, r.display, SystemClock.elapsedRealtime());
            long bits = Long.parseLong(state[4]);
            if (action == 1 && (bits & PlaybackState.ACTION_PLAY_PAUSE) == 0) return false;
            if (action != 1 && (bits & PlaybackState.ACTION_SEEK_TO) == 0) return false;
            if (action == 0 && !identity.equals(MediaSeek.identity(state))) return false;
            if (!r.commandOutstanding.compareAndSet(false, true)) return false;
            command = new Command(action, r.display.snapshot.videoId, identity, fraction,
                    r.display.snapshot.durationMs, r.display.snapshot.rawState, SystemClock.elapsedRealtime());
            r.pending.set(command);
        }
        r.wake(true);
        return true; // Queued, not an assertion that the TV applied it.
    }

    private static final class Display {
        final YouTubeTvWire.Snapshot snapshot;
        final String title, channel;
        final long received;
        Display(YouTubeTvWire.Snapshot snapshot, String title, String channel, long received) {
            this.snapshot = snapshot; this.title = title; this.channel = channel; this.received = received;
        }
    }
    private static final class Command {
        final int action, fraction, expectedState;
        final String video, identity;
        final long duration, created;
        Command(int action, String video, String identity, int fraction, long duration, int expectedState, long created) {
            this.action = action; this.video = video; this.identity = identity;
            this.fraction = fraction; this.duration = duration; this.expectedState = expectedState; this.created = created;
        }
    }

    private static final class Run implements Runnable {
        final YouTubeTvWire.Device device;
        final int serial;
        final int probeEpoch;
        final long probeDeadline;
        final Object wake = new Object();
        final AtomicReference<Command> pending = new AtomicReference<>();
        final AtomicBoolean commandOutstanding = new AtomicBoolean();
        final AtomicLong wakeRevision = new AtomicLong();
        final Map<String, String[]> titles = new LinkedHashMap<>();
        volatile YouTubeTvWire.Call call;
        volatile boolean canceled, ended;
        volatile boolean successfulPoll, probeFailed;
        private boolean interruptible;
        volatile Display display;
        volatile MediaAutoPolicy.Observation evidence;
        private YouTubeTvWire.Snapshot statusSnapshot, lastObserved;
        private long statusAt;
        private int continuity;
        Run(YouTubeTvWire.Device device, int serial) { this(device, serial, -1, Long.MAX_VALUE); }
        Run(YouTubeTvWire.Device device, int serial, int epoch, long deadline) {
            this.device = device; this.serial = serial; probeEpoch = epoch; probeDeadline = deadline;
        }
        private boolean selectedOwner() { synchronized (LOCK) { return running == this && device.key.equals(selected); } }
        private boolean observationOwner() { synchronized (LOCK) { return observer == this; } }
        private boolean retireObserver() {
            synchronized (LOCK) {
                if (observer != this) return false;
                ended = true; // Promotion and the decision to close its session are mutually exclusive.
                return true;
            }
        }
        boolean valid() {
            synchronized (LOCK) {
                if (canceled || ended || !active || !allowed(device) || device != DEVICES.get(device.key)) return false;
                if (running == this && device.key.equals(selected)) return approvedEndpoint.equals(device.endpointIdentity);
                return observer == this && autoWanted() && probeEpoch == autoEpoch && FRESH.contains(device.key)
                        && !device.key.equals(selected) && SystemClock.elapsedRealtime() < probeDeadline;
            }
        }
        // Runs after local DIAL lookup and before the first request carrying the screen ID.
        private boolean permitsScreen(String screen) {
            byte[] fingerprint;
            try {
                fingerprint = java.security.MessageDigest.getInstance("SHA-256")
                        .digest(screen.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            } catch (java.security.NoSuchAlgorithmException unavailable) { return false; }
            boolean prompt;
            synchronized (LOCK) {
                if (!valid()) return false;
                ScreenApproval entry = approvals.get(device.endpointIdentity);
                if (entry.fingerprint == null) {
                    entry.fingerprint = fingerprint;
                    return true;
                }
                if (java.util.Arrays.equals(entry.fingerprint, fingerprint)) return true;
                entry.fingerprint = fingerprint;
                entry.needsApproval = true;
                ended = true;
                pending.set(null);
                display = null;
                clearEvidence();
                prompt = running == this && !automaticSelection;
                if (running == this) {
                    approvedEndpoint = "";
                    status = "Screen changed · Select to allow";
                }
            }
            if (prompt) MAIN.post(() -> RemoteCastNotificationService.requestChangedScreenConsent(device));
            changed();
            return false;
        }

        private long timeout(long maximum) {
            synchronized (LOCK) {
                return observer == this ? Math.max(1, Math.min(maximum, probeDeadline-SystemClock.elapsedRealtime())) : maximum;
            }
        }
        private boolean freshStatus() {
            long age = SystemClock.elapsedRealtime()-statusAt;
            return statusSnapshot != null && statusSnapshot.videoConfirmed && validVideo(statusSnapshot)
                    && age >= 0 && age <= MediaAutoPolicy.MAX_AGE_MS;
        }
        private void clearEvidence() {
            continuity++; statusSnapshot = null; lastObserved = null; evidence = null;
        }
        void cancel() {
            canceled = true; pending.set(null); commandOutstanding.set(false); wake(false);
            YouTubeTvWire.Call c = call; if (c != null) c.close();
        }
        void wake(boolean interrupt) {
            YouTubeTvWire.Call c;
            synchronized (wake) {
                wakeRevision.incrementAndGet();
                c = interrupt && interruptible ? call : null;
                wake.notifyAll();
            }
            if (c != null) c.interruptObservation();
        }
        private boolean observing(long revision) {
            return valid() && pending.get() == null && wakeRevision.get() == revision;
        }
        private void install(YouTubeTvWire.Call c, boolean observing) throws java.io.IOException {
            synchronized (wake) { call = c; interruptible = observing; }
            // An intent may arrive after the loop checks pending but before this publication.
            c.check();
        }
        private void clearCall() {
            synchronized (wake) { call = null; interruptible = false; }
        }
        void message(String text, boolean clear) {
            synchronized (LOCK) {
                if (!valid()) return;
                if (running == this) status = text;
                if (clear) { display = null; clearEvidence(); }
            }
            changed();
        }
        void publish(YouTubeTvWire.Snapshot snapshot, boolean observed) {
            String[] metadata = titles.get(snapshot.videoId);
            Display previous = display;
            long received = previous != null && (previous.snapshot == snapshot
                    || !snapshot.videoConfirmed && Objects.equals(previous.snapshot.videoId, snapshot.videoId))
                    ? previous.received : SystemClock.elapsedRealtime();
            Display next = new Display(snapshot, metadata == null ? "YouTube" : metadata[0],
                    metadata == null ? "YouTube" : metadata[1], received);
            synchronized (LOCK) {
                if (!valid()) return;
                if (observed && snapshot != lastObserved) {
                    boolean confirmed = snapshot.videoConfirmed && validVideo(snapshot);
                    if (!confirmed || statusSnapshot == null || !snapshot.videoId.equals(statusSnapshot.videoId)
                            || snapshot.rawState != statusSnapshot.rawState) continuity++;
                    lastObserved = snapshot;
                    statusSnapshot = confirmed ? snapshot : null;
                    statusAt = SystemClock.elapsedRealtime();
                    evidence = confirmed ? new MediaAutoPolicy.Observation(device.key,
                            device.key+"|"+serial+"|"+continuity+"|"+snapshot.videoId,
                            ++nextObservation, statusAt, snapshot.rawState == 1) : null;
                }
                display = next;
                if (running == this) status = validVideo(snapshot) ? "YouTube · Connected" : "No current YouTube video";
            }
            changed();
        }
        public void run() {
            try {
                for (int attempt = 0; attempt < (observationOwner() ? 1 : 3) && valid(); attempt++) {
                    YouTubeTvWire.Session session = null;
                    try {
                        message(attempt == 0 ? "Connecting to YouTube…" : "Reconnecting to YouTube…", true);
                        try (YouTubeTvWire.Call c = new YouTubeTvWire.Call(timeout(15000), this::valid)) {
                            install(c, false); session = YouTubeTvWire.connect(device, c, this::permitsScreen);
                        } finally { clearCall(); }
                        loop(session);
                        return;
                    } catch (Exception unavailable) {
                        if (!valid()) return;
                        if (observationOwner()) probeFailed = true;
                        message(attempt < 2 ? "YouTube unavailable · Retrying" : "YouTube unavailable · Refresh to retry", true);
                    } finally {
                        clearCall();
                        if (session != null) session.close();
                        pending.set(null); commandOutstanding.set(false);
                    }
                    if (!observationOwner() && attempt < 2) await(3000L << attempt, wakeRevision.get());
                }
            } finally {
                ended = true;
                pending.set(null); commandOutstanding.set(false); titles.clear();
                synchronized (LOCK) { clearEvidence(); }
                finishObserver(this);
                changed();
            }
        }
        private void loop(YouTubeTvWire.Session session) throws Exception {
            int completedPolls = 0;
            while (valid()) {
                long revision = wakeRevision.get();
                Command cmd = pending.getAndSet(null);
                if (cmd != null) {
                    try { send(session, cmd); }
                    finally { commandOutstanding.set(false); }
                    continue;
                }
                YouTubeTvWire.Snapshot snapshot;
                try (YouTubeTvWire.Call c = new YouTubeTvWire.Call(timeout(8000), this::valid, () -> observing(revision))) {
                    install(c, true); snapshot = YouTubeTvWire.poll(session, c);
                } catch (Exception unavailable) {
                    if (!valid()) return;
                    if (!session.reusable()) throw unavailable;
                    if (pending.get() != null || wakeRevision.get() != revision) continue;
                    throw unavailable;
                } finally { clearCall(); }
                if (!valid()) return;
                successfulPoll = true; completedPolls++;
                publish(snapshot, true);
                if (selectedOwner() && validVideo(snapshot) && !titles.containsKey(snapshot.videoId) && pending.get() == null) {
                    // Each identity gets one optional enrichment attempt per bounded cache lifetime.
                    String[] metadata = new String[]{"YouTube", "YouTube"};
                    try (YouTubeTvWire.Call c = new YouTubeTvWire.Call(3000, this::valid, () -> observing(revision))) {
                        install(c, true); metadata = YouTubeTvWire.metadata(snapshot.videoId, c);
                    } catch (Exception unavailable) { /* Metadata cannot prevent playback status or commands. */ }
                    finally { clearCall(); }
                    if (!valid()) return;
                    if (observing(revision)) {
                        // User interruption is not a failed lookup; a later poll may try enrichment again.
                        if (titles.size() >= 8) titles.remove(titles.keySet().iterator().next());
                        titles.put(snapshot.videoId, metadata);
                        publish(snapshot, false);
                    }
                }
                await(2500, revision);
                if (completedPolls >= 3 && retireObserver()) return;
            }
        }
        private void send(YouTubeTvWire.Session session, Command cmd) throws Exception {
            try {
                long remaining = 3000 - (SystemClock.elapsedRealtime() - cmd.created);
                if (!valid() || remaining <= 0) return;
                YouTubeTvWire.Snapshot fresh;
                try (YouTubeTvWire.Call c = new YouTubeTvWire.Call(Math.min(2000, remaining),
                        () -> valid() && SystemClock.elapsedRealtime() - cmd.created < 3000)) {
                    install(c, false); fresh = YouTubeTvWire.poll(session, c);
                } finally { clearCall(); }
                if (!valid()) return;
                publish(fresh, true);
                if (!fresh.videoConfirmed || !cmd.video.equals(fresh.videoId)
                        || !(fresh.rawState == 1 || fresh.rawState == 2)) return;
                if (cmd.action == 1 && fresh.rawState != cmd.expectedState) return;
                long target = -1;
                if (cmd.action != 1) {
                    if (fresh.durationMs <= 0 || fresh.positionMs < 0 || fresh.positionMs > fresh.durationMs) return;
                    if (cmd.action == 0) {
                        if (fresh.durationMs != cmd.duration || display == null
                                || !cmd.identity.equals(MediaSeek.identity(render(this, display, SystemClock.elapsedRealtime())))) return;
                        target = MediaSeek.target(fresh.durationMs, cmd.fraction);
                    } else target = Math.max(0, Math.min(fresh.durationMs,
                            fresh.positionMs + (cmd.action == 4 ? -10000 : 10000)));
                }
                remaining = 3000 - (SystemClock.elapsedRealtime() - cmd.created);
                if (remaining <= 0) return;
                try (YouTubeTvWire.Call c = new YouTubeTvWire.Call(remaining,
                        () -> valid() && SystemClock.elapsedRealtime() - cmd.created < 3000)) {
                    install(c, false); YouTubeTvWire.command(session, cmd.video, cmd.action == 1 ? 1 : 0, target, c);
                } finally { clearCall(); }
            } catch (Exception uncertain) {
                // Never replay a possibly accepted mutation. The next poll observes actual state.
                message("YouTube · Refreshing playback", false);
                if (!session.reusable()) throw uncertain;
            }
        }
        private void await(long milliseconds, long revision) {
            long end = SystemClock.elapsedRealtime() + milliseconds;
            synchronized (wake) {
                while (valid() && pending.get() == null && wakeRevision.get() == revision) {
                    long remaining = end - SystemClock.elapsedRealtime(); if (remaining <= 0) return;
                    try { wake.wait(remaining); }
                    catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); canceled = true; return; }
                }
            }
        }
    }
}
