package app.inairos.toolkit;

/** Main-thread focus events publish immutable tokens; workers never retarget a queued press. */
final class Ai3dToggleFocus {
    record Target(int task, int display) {}
    private volatile Target target;
    synchronized void update(int task, int display) {
        if (task < 0 || display <= 2) { target = null; return; }
        Target old = target;
        if (old == null || old.task != task || old.display != display) target = new Target(task, display);
    }
    Target capture() { return target; }
    boolean current(Target expected) { return expected != null && target == expected; }
    void clear() { target = null; }
}
