package app.inairos.toolkit;

/** Separate popup geometry/ownership from the application an action addresses. */
final class NativePopupSession {
    /** Fixed diagnostic codes only: never expose app titles, input or identifiers. */
    enum StopReason {
        NONE, CLOSED, METADATA_UNAVAILABLE, ASLEEP, LOCKED,
        HOST_CHANGED, OUTPUT_CHANGED, SOURCE_CHANGED, FOCUS_CHANGED,
        PERMISSION_LOST, SURFACE_UNAVAILABLE, ATTACH_FAILED, REQUESTED, DESTROYED,
        SOURCE_TASK_CHANGED, SOURCE_TASK_UNAVAILABLE, CLOSE_NO_VERIFIED_SUCCESSOR, CLOSE_TRANSFER_TIMEOUT
    }
    /** Fixed, non-sensitive reason for an opening snapshot refused by canOpen. */
    enum OpenFailure {
        NONE, SNAPSHOT_MISSING, ASLEEP, LOCKED, HOST_NOT_EMPTY,
        HOST_UNVERIFIED, OUTPUT_UNVERIFIED, SOURCE_UNVERIFIED, DISPLAY_IDS_COLLIDE
    }
    record Surface(int id, String name, int type, int width, int height, int state) {}
    record Snapshot(Surface host, Surface output, Surface source, int focused,
            boolean awake, boolean unlocked, boolean empty) {}
    record LiveSurfaces(Surface host, Surface output, Surface source) {}
    record OverlayFocus(Surface surface, boolean vendorOwned) {}
    @FunctionalInterface interface SurfaceReader { Surface read(int id) throws Exception; }

    private final Snapshot opening;
    record Binding(Surface source, NativePopupTask.Identity task) {}
    private volatile Binding binding;
    private volatile boolean closed;

    NativePopupSession(Snapshot snapshot) {
        this(snapshot, null);
    }

    NativePopupSession(Snapshot snapshot, NativePopupTask.Identity task) {
        if (!canOpen(snapshot)) throw new IllegalArgumentException("Unverified popup surfaces");
        if (task != null && task.display() != snapshot.source.id)
            throw new IllegalArgumentException("Unverified popup task display");
        opening = snapshot;
        binding = new Binding(snapshot.source, task);
    }

    static boolean canOpen(Snapshot s) {
        return s != null && s.awake && s.unlocked && s.empty
                && host(s.host) && output(s.output) && source(s.source, s.focused)
                && s.host.id != s.output.id && s.host.id != s.source.id
                && s.output.id != s.source.id;
    }

    /** Diagnostic mirror only; canOpen remains the sole opening policy. */
    static OpenFailure openingFailure(Snapshot s) {
        if (s == null) return OpenFailure.SNAPSHOT_MISSING;
        if (!s.awake) return OpenFailure.ASLEEP;
        if (!s.unlocked) return OpenFailure.LOCKED;
        if (!s.empty) return OpenFailure.HOST_NOT_EMPTY;
        if (!host(s.host)) return OpenFailure.HOST_UNVERIFIED;
        if (!output(s.output)) return OpenFailure.OUTPUT_UNVERIFIED;
        if (!source(s.source, s.focused)) return OpenFailure.SOURCE_UNVERIFIED;
        if (s.host.id == s.output.id || s.host.id == s.source.id
                || s.output.id == s.source.id) return OpenFailure.DISPLAY_IDS_COLLIDE;
        return OpenFailure.NONE;
    }

    private static boolean dimensions(Surface s) {
        return s != null && s.width >= 320 && s.height >= 320
                && s.width <= 8192 && s.height <= 8192;
    }

    private static boolean geometry(Surface s) {
        return dimensions(s) && s.id > 2;
    }

    private static boolean host(Surface s) {
        return geometry(s) && s.type == 5
                && InairDisplaySurface.canonicalName(s.name)
                        .equals("virtual_display_system_window")
                && (s.state == 1 || s.state == 2);
    }

    private static boolean output(Surface s) {
        // Android may assign a physical HDMI/Wi-Fi output ID 1 or 2 after boot.
        // Keep the stricter >2 rule for INAIR's virtual host/source surfaces.
        return dimensions(s) && s.id > 0
                && (s.type == 2 || s.type == 3) && s.state == 2;
    }

    private static boolean source(Surface s, int focused) {
        return geometry(s) && s.type == 5 && s.id == focused
                && InairDisplaySurface.pointerEligible(s.id, s.name,
                        s.state == 2, s.state == 1, focused);
    }

    private static boolean same(Surface before, Surface now) {
        return before != null && now != null && before.id == now.id
                && before.type == now.type && before.width == now.width
                && before.height == now.height
                && InairDisplaySurface.canonicalName(before.name)
                        .equals(InairDisplaySurface.canonicalName(now.name));
    }

    boolean current(Snapshot s) {
        return stopReason(s) == StopReason.NONE;
    }

    /** Re-read only acquired IDs; never adopt another equally named display. */
    LiveSurfaces readPinned(SurfaceReader reader) throws Exception {
        if (closed) return null;
        return new LiveSurfaces(reader.read(opening.host.id), reader.read(opening.output.id),
                reader.read(binding.source.id));
    }

    StopReason stopReason(Snapshot s) {
        return stopReason(s, null, null);
    }

    StopReason stopReason(Snapshot s, NativePopupTask.Observation currentTask, OverlayFocus overlay) {
        // The popup taking focus is expected, not a new app/action selection.
        if (closed) return StopReason.CLOSED;
        if (s == null) return StopReason.METADATA_UNAVAILABLE;
        if (!s.awake) return StopReason.ASLEEP;
        if (!s.unlocked) return StopReason.LOCKED;
        if (!same(opening.host, s.host) || !host(s.host)) return StopReason.HOST_CHANGED;
        if (!same(opening.output, s.output) || !output(s.output)) return StopReason.OUTPUT_CHANGED;
        if (!same(binding.source, s.source)) return StopReason.SOURCE_CHANGED;
        int logicalFocus = s.focused == opening.host.id ? binding.source.id : s.focused;
        if (!source(s.source, binding.source.id)) return StopReason.SOURCE_CHANGED;
        if (binding.task != null) {
            if (currentTask == null || currentTask.status() != NativePopupTask.ReadStatus.READY)
                return StopReason.SOURCE_TASK_UNAVAILABLE;
            if (!NativePopupTask.same(binding.task, currentTask.identity())) return StopReason.SOURCE_TASK_CHANGED;
        }
        if (source(s.source, logicalFocus)) return StopReason.NONE;
        // Only known Home/window-bar overlays, freshly owned/focused, can borrow focus.
        // Never promote arbitrary INAIR-owned/duplicate native-host displays.
        return binding.task != null && overlayHandoff(s, overlay) ? StopReason.NONE : StopReason.FOCUS_CHANGED;
    }

    static boolean isNavigationBar(String name) {
        return InairDisplaySurface.canonicalName(name).equals("virtual_display_navigation_bar");
    }

    private static boolean handoffGeometry(Surface focus) {
        if (focus == null) return false;
        if (!isNavigationBar(focus.name)) return geometry(focus);
        // INAIR's bar is a short separate surface (observed 1080x186), not a
        // popup/application host. Keep this small-surface allowance role-local.
        return focus.id > 2 && focus.width >= 48 && focus.height >= 48
                && Math.max(focus.width, focus.height) >= 320
                && focus.width <= 8192 && focus.height <= 8192;
    }

    private boolean overlayHandoff(Snapshot s, OverlayFocus overlay) {
        Surface focus = overlay == null ? null : overlay.surface;
        return overlay != null && overlay.vendorOwned && handoffGeometry(focus)
                && focus.id == s.focused && focus.id != opening.host.id
                && focus.id != binding.source.id && focus.id != opening.output.id
                && focus.type == 5 && (InairDisplaySurface.isLauncher(focus.name)
                        || isNavigationBar(focus.name))
                && (focus.state == 1 || focus.state == 2);
    }

    /** A dimmed app slot may be guarded before X completes. Only a live source can receive input. */
    boolean guardSurfacesCurrent(Snapshot s, Binding next) {
        if (closed || s == null || next == null || !s.awake || !s.unlocked
                || !same(opening.host, s.host) || !host(s.host) || !same(opening.output, s.output)
                || !output(s.output) || !same(next.source, s.source) || s.source.id == sourceDisplay()
                || s.source.id == hostDisplay() || s.source.id == outputDisplay()
                || !geometry(s.source) || s.source.type != 5 || (s.source.state != 1 && s.source.state != 2)) return false;
        return InairDisplaySurface.isApp(s.source.name) || InairDisplaySurface.isLauncher(s.source.name);
    }

    boolean canGuard(Snapshot s, Binding next, NativePopupTask.Observation observation) {
        if (!guardSurfacesCurrent(s, next) || observation == null) return false;
        return next.task == null
                ? InairDisplaySurface.isLauncher(s.source.name) && observation.status() == NativePopupTask.ReadStatus.NO_ROOT
                : NativePopupTask.same(next.task, observation.identity());
    }

    /** A dormant stock Home task can become readable after X. Only direct Home focus can bind it. */
    Binding confirmedHome(Snapshot s, Binding parked, NativePopupTask.Observation observed, boolean systemHome) {
        if (!systemHome || !guardSurfacesCurrent(s, parked) || !InairDisplaySurface.isLauncher(s.source.name)
                || s.focused != s.source.id || observed == null || observed.identity() == null
                || observed.identity().display() != s.source.id || observed.identity().homePackage() == null
                || parked.task != null && !NativePopupTask.same(parked.task, observed.identity())) return null;
        return new Binding(parked.source, observed.identity());
    }

    boolean canTransfer(Snapshot s, Binding next, NativePopupTask.Observation observation, boolean preparing) {
        return canGuard(s, next, observation) && source(s.source, s.source.id)
                && (s.focused == s.source.id || s.focused == hostDisplay()
                        || preparing && s.focused == sourceDisplay());
    }

    boolean passiveOverlay(Snapshot s, OverlayFocus overlay) {
        return s != null && overlayHandoff(s, overlay);
    }

    boolean transfer(Snapshot s, Binding next, NativePopupTask.Observation observed) {
        if (!canTransfer(s, next, observed, false)) return false;
        binding = next;
        return true;
    }

    boolean hasTaskIdentity() { return binding.task != null; }
    boolean closingSourceTask(int display, int taskId) {
        return !closed && binding.task != null && sourceDisplay() == display && binding.task.lastTask(taskId);
    }
    boolean taskMatches(NativePopupTask.Observation observed) {
        return binding.task != null && observed != null && NativePopupTask.same(binding.task, observed.identity());
    }

    int actionDisplay(Snapshot observed, NativePopupTask.Observation currentTask, OverlayFocus overlay) {
        return stopReason(observed, currentTask, overlay) == StopReason.NONE ? binding.source.id : -1;
    }

    int actionDisplay(int liveFocused) {
        if (closed) return -1;
        return liveFocused == opening.host.id || liveFocused == binding.source.id
                ? binding.source.id : -1;
    }

    int hostDisplay() { return opening.host.id; }
    int outputDisplay() { return opening.output.id; }
    int sourceDisplay() { return binding.source.id; }
    int width() { return opening.host.width; }
    int height() { return opening.host.height; }
    boolean isClosed() { return closed; }
    void close() { closed = true; }
}
