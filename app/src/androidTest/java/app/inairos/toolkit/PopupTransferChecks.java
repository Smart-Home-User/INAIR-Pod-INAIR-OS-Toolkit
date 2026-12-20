package app.inairos.toolkit;

final class PopupTransferChecks {
    private static final NativePopupSession.Surface HOST = surface(21, "virtual_display_system_window");
    private static final NativePopupSession.Surface OUTPUT = new NativePopupSession.Surface(2, "HDMI", 2, 1920, 1080, 2);

    private static NativePopupSession.Surface surface(int id, String name) {
        return new NativePopupSession.Surface(id, name, 5, 1920, 1080, 2);
    }

    private static NativePopupTask.Identity task(int display, int task) {
        return new NativePopupTask.Identity(new Object(), display, task, "fixture", new int[]{task});
    }

    private static NativePopupSession.Snapshot live(NativePopupSession.Surface source, int focused) {
        return new NativePopupSession.Snapshot(HOST, OUTPUT, source, focused, true, true, false);
    }

    private static void check(boolean value) { if (!value) throw new AssertionError("Popup transfer contract"); }

    static void run() {
        var app = surface(12, "virtual_display_main");
        var second = surface(13, "virtual_display_second");
        var home = surface(14, "virtual_display_launcher");
        var session = new NativePopupSession(new NativePopupSession.Snapshot(HOST, OUTPUT, app, app.id(),
                true, true, true), task(app.id(), 8));
        var next = new NativePopupSession.Binding(second, task(second.id(), 9));
        var ready = new NativePopupTask.Observation(next.task(), NativePopupTask.ReadStatus.READY);
        var noRoot = new NativePopupTask.Observation(null, NativePopupTask.ReadStatus.NO_ROOT);
        check(session.canTransfer(live(second, app.id()), next, ready, true));
        check(!session.transfer(live(second, app.id()), next, ready));
        check(!session.transfer(live(second, 99), next, ready));
        check(!session.transfer(live(second, second.id()), next, new NativePopupTask.Observation(
                task(second.id(), 9), NativePopupTask.ReadStatus.READY)));
        check(!session.transfer(new NativePopupSession.Snapshot(HOST, OUTPUT, second, HOST.id(), true, false, false), next, ready));
        check(!session.transfer(new NativePopupSession.Snapshot(null, OUTPUT, second, HOST.id(), true, true, false), next, ready));
        check(session.transfer(live(second, HOST.id()), next, ready));
        check(session.closingSourceTask(second.id(), 9) && !session.closingSourceTask(app.id(), 8));
        check(session.stopReason(live(second, second.id()), ready, null) == NativePopupSession.StopReason.NONE);
        var dimmed = new NativePopupSession.Surface(15, "virtual_display_third", 5, 1920, 1080, 1);
        var third = surface(15, "virtual_display_third");
        var sibling = new NativePopupSession.Binding(dimmed, task(15, 10));
        var verified = new NativePopupTask.Observation(sibling.task(), NativePopupTask.ReadStatus.READY);
        check(session.canGuard(live(dimmed, second.id()), sibling, verified));
        check(!session.transfer(live(dimmed, HOST.id()), sibling, verified));
        check(!session.canGuard(live(third, third.id()), sibling,
                new NativePopupTask.Observation(task(15, 10), NativePopupTask.ReadStatus.READY)));
        check(NativePopupHost.successorIndex(HOST.id(), HOST.id(), new int[]{15, 12}) == -1);
        check(NativePopupHost.successorIndex(12, HOST.id(), new int[]{15, 12}) == 1);
        check(NativePopupHost.successorIndex(88, HOST.id(), new int[]{15}) == -1);
        check(NativePopupHost.successorIndex(HOST.id(), HOST.id(), new int[]{15}) == 0);
        check(!session.transfer(live(third, 88), sibling, verified));
        check(session.transfer(live(third, third.id()), sibling, verified));
        var landing = new NativePopupSession.Binding(home, null);
        check(!session.transfer(live(home, home.id()), landing, new NativePopupTask.Observation(null,
                NativePopupTask.ReadStatus.API_UNAVAILABLE)));
        check(session.transfer(live(home, home.id()), landing, noRoot));
        check(session.actionDisplay(HOST.id()) == home.id());
        session.close();
        check(!session.transfer(live(second, second.id()), next, ready));
        int trackpad = GestureModeOrder.ordinalOf("TRACKPAD");
        check(HomeArrival.skipsGesture(true, trackpad));
        check(!HomeArrival.skipsGesture(false, trackpad));
        check(!HomeArrival.skipsGesture(true, GestureModeOrder.NATIVE));
    }
}
