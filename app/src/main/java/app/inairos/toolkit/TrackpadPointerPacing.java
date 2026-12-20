package app.inairos.toolkit;

import java.util.function.BooleanSupplier;

/** Finite pointer-only pacing. All calls and scheduled ticks belong to one owner thread. */
final class TrackpadPointerPacing {
    // Keep saved values and the pre-766 IPC meanings of 0/1/2 unchanged.
    static final int OFF = 0, LOW = 1, BALANCED = 2, HIGH = 1024;
    static final int SLIDER_MAX = 21;
    private static final int FINE_BASE = 1000, MIN_WINDOW_MS = 4, MAX_WINDOW_MS = 24;
    private static final int CAPACITY = 8, MAX_COUNTS = 512;
    static final long TICK_MS = 4;
    interface Scheduler {
        long now();
        boolean post(Runnable task, long when);
        void remove(Runnable task);
    }
    interface Output { boolean move(int x, int y); }
    private final Scheduler scheduler;
    private final Output output;
    private final BooleanSupplier eligible;
    private final long[] started = new long[CAPACITY];
    private final int[] xs = new int[CAPACITY], ys = new int[CAPACITY];
    private final int[] sentX = new int[CAPACITY], sentY = new int[CAPACITY];
    private int head, size, level = OFF;
    private long lastTime = -1;
    private Pump pump;

    TrackpadPointerPacing(Scheduler scheduler, Output output, BooleanSupplier eligible) {
        this.scheduler = scheduler; this.output = output; this.eligible = eligible;
    }
    static boolean isValidSetting(int value) {
        return value >= OFF && value <= BALANCED
                || value >= FINE_BASE + MIN_WINDOW_MS && value <= FINE_BASE + MAX_WINDOW_MS;
    }
    static int normalize(int value) {
        if (!isValidSetting(value)) return OFF;
        return value == FINE_BASE + 12 ? LOW : value == FINE_BASE + 16 ? BALANCED : value;
    }
    static int windowMs(int value) {
        int normalized = normalize(value);
        return normalized == OFF ? 0 : normalized == LOW ? 12
                : normalized == BALANCED ? 16 : normalized - FINE_BASE;
    }
    /** Off, then 4..24 ms. Avoid sub-tick positions that cannot spread motion. */
    static int fromSliderProgress(int progress) {
        if (progress <= 0 || progress > SLIDER_MAX) return OFF;
        return normalize(FINE_BASE + MIN_WINDOW_MS + progress - 1);
    }
    static int sliderProgress(int setting) {
        int window = windowMs(setting);
        return window == 0 ? 0 : window - MIN_WINDOW_MS + 1;
    }
    static int forHelperVersion(int setting, int version) {
        if (version < 747) return OFF;
        int normalized = normalize(setting);
        if (version >= 766) return normalized;
        int window = windowMs(normalized);
        // Older helpers have only the two nonzero presets; a tie selects Low.
        return window == 0 ? OFF : window <= 14 ? LOW : BALANCED;
    }
    static String label(int level) {
        return switch (normalize(level)) {
            case OFF -> "Off"; case LOW -> "Low"; case BALANCED -> "Balanced";
            case HIGH -> "High"; default -> "Custom";
        };
    }
    void configure(int value) { cancel(); level = normalize(value); }
    int pendingSegments() { return size; }
    boolean hasScheduledTick() { return pump != null; }

    void move(int x, int y) {
        if (!eligible.getAsBoolean() || !valid(x, y)) { cancel(); return; }
        long now = clock();
        if (now < 0 || x == 0 && y == 0) return;
        if (level == OFF) { emit(x, y); return; }
        int remainingX = 0, remainingY = 0, absoluteX = 0, absoluteY = 0;
        for (int i = 0; i < size; i++) {
            int slot = (head + i) % CAPACITY;
            int dx = xs[slot] - sentX[slot], dy = ys[slot] - sentY[slot];
            remainingX += dx; remainingY += dy;
            absoluteX += Math.abs(dx); absoluteY += Math.abs(dy);
        }
        // Opposite motion must not erase the previous path. Finish it at the actual delivery
        // time. Capacity/size bounds also prevent a delayed tick from producing an oversized report.
        if ((long) x * remainingX < 0 || (long) y * remainingY < 0 || size == CAPACITY
                || absoluteX + Math.abs(x) > MAX_COUNTS || absoluteY + Math.abs(y) > MAX_COUNTS) {
            finish();
            if (!eligible.getAsBoolean()) return;
            now = clock();
            if (now < 0) return;
        }
        int slot = (head + size++) % CAPACITY;
        started[slot] = now; xs[slot] = x; ys[slot] = y; sentX[slot] = sentY[slot] = 0;
        if (pump == null) {
            pump = new Pump();
            post(pump, now);
        }
    }

    /** Natural lift: deliver the remaining distance before a subsequent click, with no tail. */
    void finish() {
        if (!eligible.getAsBoolean() || clock() < 0) { cancel(); return; }
        int x = 0, y = 0;
        for (int i = 0; i < size; i++) {
            int slot = (head + i) % CAPACITY;
            x += xs[slot] - sentX[slot]; y += ys[slot] - sentY[slot];
        }
        // Detach state before output: native failure may synchronously close this owner.
        cancel();
        emit(x, y);
    }

    /** Ownership, mode, button, contact rejection, close or failure: no old motion may escape. */
    void cancel() {
        Pump old = pump;
        pump = null; head = size = 0; lastTime = -1;
        if (old != null) scheduler.remove(old);
    }
    private long clock() {
        long now = scheduler.now();
        if (now < 0 || lastTime >= 0 && now < lastTime) { cancel(); return -1; }
        lastTime = now;
        return now;
    }
    private static boolean valid(int x, int y) {
        return Math.abs((long) x) <= MAX_COUNTS && Math.abs((long) y) <= MAX_COUNTS;
    }
    private boolean emit(int x, int y) {
        if (!valid(x, y) || !eligible.getAsBoolean()) { cancel(); return false; }
        if ((x != 0 || y != 0) && !output.move(x, y)) { cancel(); return false; }
        return true;
    }
    private void post(Pump owner, long now) {
        if (pump != owner) return;
        // Schedule from actual time; never replay expired timer slots in a catch-up loop.
        if (!scheduler.post(owner, now + TICK_MS)) cancel();
    }
    private final class Pump implements Runnable {
        @Override public void run() {
            // A removed callback may already have been dequeued. Its object identifies its generation.
            if (pump != this) return;
            if (!eligible.getAsBoolean()) { cancel(); return; }
            long now = clock();
            if (now < 0) return;
            int window = windowMs(level), x = 0, y = 0, finished = 0;
            for (int i = 0; i < size; i++) {
                int slot = (head + i) % CAPACITY;
                long elapsed = Math.min(window, now - started[slot]);
                int targetX = (int) (xs[slot] * elapsed / window);
                int targetY = (int) (ys[slot] * elapsed / window);
                x += targetX - sentX[slot]; y += targetY - sentY[slot];
                sentX[slot] = targetX; sentY[slot] = targetY;
                if (elapsed == window) finished++;
            }
            head = (head + finished) % CAPACITY; size -= finished;
            if (!emit(x, y) || pump != this) return;
            if (size == 0) pump = null;
            else post(this, now);
        }
    }
}
