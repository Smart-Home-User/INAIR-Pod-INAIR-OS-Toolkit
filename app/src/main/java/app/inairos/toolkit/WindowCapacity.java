package app.inairos.toolkit;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/** One Toolkit launch at a time while a protected policy is in effect. Runs off the UI thread. */
final class WindowCapacity {
    static final int DEFAULT = 0, ASK = 1, KEEP = 2, LIMIT = 6;
    static final String SKIPPED = "capacity_skipped", UNKNOWN = "capacity_unavailable";
    static final String CLOSE_SENT = "capacity_close_unconfirmed";
    static final int DECLINED = -1, UNAVAILABLE = -2;
    record Slot(int display, int task, String pkg) {}
    static boolean selectable(Slot slot) {
        return slot.task() >= 0 && !slot.pkg().isEmpty() && !BuildConfig.APPLICATION_ID.equals(slot.pkg());
    }
    interface Host {
        int mode();
        List<Slot> windows();
        int choose(String incoming, List<Slot> choices, BooleanSupplier valid);
        boolean close(Slot slot);
        boolean focus(Slot slot);
        long now();
        void waitForChange() throws InterruptedException;
    }
    private final AtomicBoolean busy = new AtomicBoolean();
    private String pendingPackage;
    private long pendingUntil;

    String run(int policy, String incoming, Host host, BooleanSupplier valid, Supplier<String> launch) {
        if (!valid.getAsBoolean()) return UNKNOWN;
        if (policy == DEFAULT) return launch.get();
        if (policy != ASK && policy != KEEP) return UNKNOWN;
        if (!busy.compareAndSet(false, true)) return "busy";
        boolean closeAttempted = false;
        try {
            int mode = host.mode();
            if (mode == ExternalShortcutPolicy.SINGLE) return valid.getAsBoolean() ? launch.get() : UNKNOWN;
            if (mode != ExternalShortcutPolicy.MULTI) return UNKNOWN;
            List<Slot> windows = host.windows();
            if (windows == null || !valid.getAsBoolean()) return UNKNOWN;
            if (pendingPackage != null && host.now() < pendingUntil && find(windows, pendingPackage) == null)
                return "busy";
            pendingPackage = null;
            if (windows.size() >= LIMIT) {
                Slot existing = find(windows, incoming);
                if (existing != null) return host.focus(existing) ? "accepted" : UNKNOWN;
                if (policy == KEEP) return SKIPPED;
                List<Slot> choices = new java.util.ArrayList<>(windows);
                if (choices.stream().noneMatch(WindowCapacity::selectable)) return SKIPPED;
                int selected = host.choose(incoming, choices, valid);
                if (!valid.getAsBoolean() || host.mode() != ExternalShortcutPolicy.MULTI) return UNKNOWN;
                if (selected == DECLINED) return SKIPPED;
                if (selected < 0 || selected >= choices.size() || !selectable(choices.get(selected))) return UNKNOWN;
                windows = host.windows();
                if (windows == null || !valid.getAsBoolean()) return UNKNOWN;
                existing = find(windows, incoming);
                if (existing != null) return host.focus(existing) ? "accepted" : UNKNOWN;
                if (windows.size() >= LIMIT) {
                    Slot chosen = choices.get(selected);
                    if (!windows.contains(chosen)) return UNKNOWN;
                    closeAttempted = true;
                    if (!host.close(chosen)) return CLOSE_SENT;
                    long deadline = host.now() + 7500;
                    do {
                        host.waitForChange();
                        if (!valid.getAsBoolean()) return CLOSE_SENT;
                        windows = host.windows();
                        if (windows == null) return CLOSE_SENT;
                        if (windows.size() < LIMIT && !windows.contains(chosen)) break;
                    } while (host.now() < deadline);
                    if (windows.size() >= LIMIT || windows.contains(chosen)) return CLOSE_SENT;
                }
            }
            if (!valid.getAsBoolean() || host.mode() != ExternalShortcutPolicy.MULTI) return closeAttempted ? CLOSE_SENT : UNKNOWN;
            windows = host.windows();
            if (windows == null || !valid.getAsBoolean()) return closeAttempted ? CLOSE_SENT : UNKNOWN;
            if (windows.size() >= LIMIT) {
                Slot existing = find(windows, incoming);
                if (existing != null && host.focus(existing)) return "accepted";
                return closeAttempted ? CLOSE_SENT : UNKNOWN;
            }
            String result = launch.get();
            if ("accepted".equals(result) || "accepted_always".equals(result)) {
                pendingPackage = incoming;
                pendingUntil = host.now() + 3500;
            }
            return result;
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            return closeAttempted ? CLOSE_SENT : UNKNOWN;
        } catch (RuntimeException unavailable) {
            return closeAttempted ? CLOSE_SENT : UNKNOWN;
        } finally {
            busy.set(false);
        }
    }
    private static Slot find(List<Slot> slots, String pkg) {
        for (Slot s : slots) if (s.task() >= 0 && pkg.equals(s.pkg())) return s;
        return null;
    }
}
