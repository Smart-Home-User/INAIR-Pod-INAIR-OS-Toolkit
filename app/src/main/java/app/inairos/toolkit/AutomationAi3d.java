package app.inairos.toolkit;

import java.util.List;

/** Window identity required by a 3D-start rule after its app launch was accepted. */
final class AutomationAi3d {
    private AutomationAi3d() {}

    static boolean canObserveLaunch(List<WindowCapacity.Slot> before, String app) {
        if (before == null) return false;
        for (WindowCapacity.Slot slot : before) {
            if (slot.task() < 0 || slot.pkg().isEmpty() || app.equals(slot.pkg())) return false;
        }
        return true;
    }

    static WindowCapacity.Slot openedWindow(List<WindowCapacity.Slot> before, List<WindowCapacity.Slot> after,
            String app) {
        if (after == null || !canObserveLaunch(before, app)) return null;
        WindowCapacity.Slot match = null;
        for (WindowCapacity.Slot slot : after) {
            if (!app.equals(slot.pkg())) continue;
            if (match != null || !Ai3dReadPolicy.validTarget(slot.display(), slot.task(), app)) return null;
            for (WindowCapacity.Slot previous : before) if (previous.task() == slot.task()) return null;
            match = slot;
        }
        return match;
    }

    static boolean fullscreenAllows(WindowCapacity.Slot target, int fullscreen) {
        return fullscreen == -1 || fullscreen == target.display();
    }
}
