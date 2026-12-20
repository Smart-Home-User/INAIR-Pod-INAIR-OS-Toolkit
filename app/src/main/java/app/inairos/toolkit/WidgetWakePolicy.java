package app.inairos.toolkit;

/** Genuine sleep/wake edges only. Never authorizes starting a stopped service. */
final class WidgetWakePolicy {
    private boolean asleep, pending;

    void sleep() { asleep = true; pending = false; }
    boolean sleeping() { return asleep; }

    void wake(boolean allowed) {
        boolean wasAsleep = asleep;
        asleep = false;
        if (wasAsleep) pending = allowed;
        else if (!allowed) pending = false;
    }

    boolean ready(boolean allowed, boolean interactive, boolean unlocked, boolean inputReady) {
        if (!allowed) pending = false;
        return pending && interactive && unlocked && inputReady;
    }

    boolean pending() { return pending; }
    void complete() { pending = false; }
    void reset() { asleep = pending = false; }
}
