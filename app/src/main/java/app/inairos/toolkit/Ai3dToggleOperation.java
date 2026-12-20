package app.inairos.toolkit;

/** One observed inversion. The owner serializes this entire operation with native read/set work. */
final class Ai3dToggleOperation {
    interface Port {
        boolean current();
        int read();
        boolean verified3d();
        int write(boolean enabled);
    }

    static int run(Port port) {
        if (!port.current()) return Ai3dReadPolicy.UNAVAILABLE;
        int before = port.read();
        if (!port.current()) return Ai3dReadPolicy.TARGET_CHANGED;
        if (before != Ai3dReadPolicy.ON && before != Ai3dReadPolicy.OFF) return before;
        boolean enable = before == Ai3dReadPolicy.OFF;
        if (enable && !port.verified3d()) return Ai3dReadPolicy.REQUIRES_3D;
        if (!port.current()) return Ai3dReadPolicy.TARGET_CHANGED;
        int observed = port.write(enable);
        return port.current() ? observed : Ai3dReadPolicy.UNKNOWN;
    }

    private Ai3dToggleOperation() {}
}
