package app.inairos.toolkit;

import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import java.util.function.LongSupplier;

/** One uncached mode read, with its result consumed on the main/input owner.
 *  The deadline bounds evidence age, not an underlying VM call: a blocked read retains its
 *  lease until it returns. The caller supplies the independently bounded settings read. */
final class AsyncWindowModeRead {
    interface Poster { boolean post(Runnable task); }

    static final int UNKNOWN = -1;
    private static final long MAX_AGE_MS = 1500L;
    private final Executor worker;
    private final Poster main;
    private final LongSupplier uptime;
    private final IntSupplier read;
    private Request active;

    private static final class Request {
        final long startedAt;
        final IntConsumer completion;
        boolean invalidated;

        Request(long startedAt, IntConsumer completion) {
            this.startedAt = startedAt;
            this.completion = completion;
        }
    }

    /** The executor must run off-main; the poster must dispatch to the serial main owner. */
    AsyncWindowModeRead(Executor worker, Poster main, LongSupplier uptime, IntSupplier read) {
        this.worker = Objects.requireNonNull(worker);
        this.main = Objects.requireNonNull(main);
        this.uptime = Objects.requireNonNull(uptime);
        this.read = Objects.requireNonNull(read);
    }

    /** False means busy or executor rejection, with no completion for this request. */
    boolean request(IntConsumer completion) {
        Objects.requireNonNull(completion);
        final Request request;
        synchronized (this) {
            if (active != null) return false;
            request = new Request(uptime.getAsLong(), completion);
            active = request;
        }
        try {
            worker.execute(() -> run(request));
            return true;
        } catch (RuntimeException rejected) {
            release(request);
            return false;
        }
    }

    /** Suppresses delivery but keeps the lease until queued/running work has drained. */
    synchronized void invalidate() {
        if (active != null) active.invalidated = true;
    }

    synchronized boolean pending() { return active != null; }

    private void run(Request request) {
        synchronized (this) {
            if (active != request) return;
            if (request.invalidated) {
                active = null;
                return;
            }
        }
        int mode = UNKNOWN;
        try {
            if (fresh(request)) mode = read.getAsInt();
        } catch (RuntimeException unavailable) {
            // Uncertainty never reuses an earlier mode.
        } finally {
            post(request, mode);
        }
    }

    private void post(Request request, int mode) {
        synchronized (this) {
            if (active != request) return;
            if (request.invalidated) {
                active = null;
                return;
            }
        }
        try {
            if (!main.post(() -> complete(request, mode))) release(request);
        } catch (RuntimeException unavailable) {
            release(request);
        }
    }

    private void complete(Request request, int mode) {
        final int result;
        synchronized (this) {
            if (active != request) return;
            active = null;
            if (request.invalidated) return;
            result = fresh(request) ? mode : UNKNOWN;
        }
        request.completion.accept(result);
    }

    private synchronized void release(Request request) {
        if (active == request) active = null;
    }

    private boolean fresh(Request request) {
        long now = uptime.getAsLong();
        return request.startedAt >= 0 && now >= request.startedAt
                && now - request.startedAt < MAX_AGE_MS;
    }
}
