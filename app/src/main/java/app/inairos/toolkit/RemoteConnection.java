package app.inairos.toolkit;

import java.util.concurrent.atomic.AtomicReference;

/** An attachment is a distinct session even when the same remote is attached again. */
final class RemoteConnection<T, B> {
    static final class Session<T, B> {
        final T remote;
        final B backend;

        private Session(T remote, B backend) {
            this.remote = remote;
            this.backend = backend;
        }
    }

    private final AtomicReference<Session<T, B>> current = new AtomicReference<>();

    Session<T, B> snapshot() { return current.get(); }

    T remote() {
        Session<T, B> session = snapshot();
        return session == null ? null : session.remote;
    }

    B backend(B disconnected) {
        Session<T, B> session = snapshot();
        return session == null ? disconnected : session.backend;
    }

    void attach(T remote, B backend) {
        if (remote == null) throw new IllegalArgumentException("Missing remote");
        current.set(new Session<>(remote, backend));
    }

    boolean detach(Session<T, B> expected) {
        return expected != null && current.compareAndSet(expected, null);
    }

    void detach() { current.set(null); }
}
