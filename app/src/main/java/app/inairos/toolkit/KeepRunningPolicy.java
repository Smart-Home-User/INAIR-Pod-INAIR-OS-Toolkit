package app.inairos.toolkit;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;

/**
 * Keep running's decisions (pure). 
 * <ul>
 * <li>Switched off (missing from Android's enabled list) for {@link #CONFIRM_MS}: turn it back on, at most
 * {@link #MAX_ENABLES} times in {@link #WINDOW_MS}; after that it is paused until the user changes it.</li>
 * <li>Switched on but not running for {@link #STALL_MS}: {@link #STALLED}. Android (on INAIR, the app was force-stopped
 * and can't be started in the background) won't run it; switching it off and on can't fix that, so nothing is done and
 * no turn-back-on is used up (839 spent all of them on this and paused).</li>
 * </ul>
 * Turn-back-on times survive Toolkit restarts ({@link #times}/{@link #restore}, elapsed-realtime based).
 */
final class KeepRunningPolicy {
    /** 0.5 s only debounces a quick off-on by the user. */
    static final long CONFIRM_MS = 500L, STALL_MS = 6_000L, WINDOW_MS = 10 * 60_000L;
    static final int MAX_ENABLES = 3;
    static final int OK = 0, WAIT = 1, ENABLE = 2, PAUSE = 3, STALLED = 4;

    private final Map<String, Long> offSince = new HashMap<>();
    private final Map<String, Long> idleSince = new HashMap<>();
    private final Map<String, ArrayDeque<Long>> enables = new HashMap<>();

    /** One kept service now: {@code enabled} = in Android's list, {@code running} = Android is running it. */
    synchronized int check(String key, boolean enabled, boolean running, long now) {
        if (running) {
            offSince.remove(key);
            idleSince.remove(key);
            return OK;
        }
        if (enabled) {
            offSince.remove(key);
            Long since = idleSince.get(key);
            if (since == null || now < since) { idleSince.put(key, now); return WAIT; }
            return now - since >= STALL_MS ? STALLED : WAIT;
        }
        idleSince.remove(key);
        Long since = offSince.get(key);
        if (since == null || now < since) { offSince.put(key, now); return WAIT; }
        if (now - since < CONFIRM_MS) return WAIT;
        ArrayDeque<Long> times = enables.computeIfAbsent(key, k -> new ArrayDeque<>());
        prune(times, now);
        if (times.size() >= MAX_ENABLES) return PAUSE;
        times.addLast(now);
        offSince.remove(key);
        return ENABLE;
    }

    private static void prune(ArrayDeque<Long> times, long now) {
        while (!times.isEmpty() && (now - times.peekFirst() > WINDOW_MS || times.peekFirst() > now)) times.pollFirst();
    }

    /** Turn-back-on times still inside the window (for saving across Toolkit restarts). */
    synchronized long[] times(String key, long now) {
        ArrayDeque<Long> times = enables.get(key);
        if (times == null) return new long[0];
        prune(times, now);
        long[] out = new long[times.size()];
        int i = 0;
        for (long t : times) out[i++] = t;
        return out;
    }

    /** Restores saved times; ones from another boot (later than now) or outside the window are dropped. */
    synchronized void restore(String key, long[] saved, long now) {
        if (saved == null || saved.length == 0) return;
        ArrayDeque<Long> times = enables.computeIfAbsent(key, k -> new ArrayDeque<>());
        for (long t : saved) if (t <= now && now - t <= WINDOW_MS && times.size() < MAX_ENABLES) times.addLast(t);
    }

    /** The user changed Keep running or the service: start counting again. */
    synchronized void reset(String key) { offSince.remove(key); idleSince.remove(key); enables.remove(key); }
}
