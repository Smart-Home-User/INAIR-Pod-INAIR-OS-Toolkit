package app.inairos.toolkit;

/**
 * The wide button beside the round Bluetooth button on the Bluetooth Mouse page, while the trackpad is not
 * available. Pure, so it can be tested. "Connect" for the chosen device when it is not connected (the same action
 * as Connect in the device list), "Cancel" while it waits, connects or pairs, "Choose device" (opens the device
 * list) when none is chosen, a greyed "Connect" while Bluetooth can't connect. Nothing while the Pod's pairing
 * prompt is up, while another device is connected, or before the page is ready. A connected chosen device shows
 * "Use trackpad" instead.
 * "Re-pair" when the chosen device linked again but no longer takes the Pod's input (it forgot it; only pairing
 * again restores it).
 */
final class BluetoothMainButtonPolicy {
    enum Kind { NONE, CONNECT, CANCEL, CHOOSE, CONNECT_DISABLED, REPAIR }

    private BluetoothMainButtonPolicy() {}

    /**
     * @param available  permission granted, Bluetooth mouse started, device list closed
     * @param chosen     a device is chosen
     * @param busy       pairing is preparing, running or showing a prompt
     * @param otherReady another device is connected
     * @param connecting the transport is starting, waiting, connecting or releasing
     * @param idle       the transport is stopped or its last connection ended
     * @param radioUsable Bluetooth is on (or its state is not known)
     */
    static Kind decide(boolean available, boolean chosen, boolean busy, boolean otherReady,
            boolean connecting, boolean idle, boolean radioUsable) {
        return decide(available, chosen, busy, otherReady, connecting, idle, radioUsable, false);
    }
    /** @param inputLost the chosen device's last Connect ended because it no longer takes the Pod's input */
    static Kind decide(boolean available, boolean chosen, boolean busy, boolean otherReady,
            boolean connecting, boolean idle, boolean radioUsable, boolean inputLost) {
        return decide(available, chosen, busy, otherReady, connecting, idle, radioUsable, inputLost, false);
    }
    /**
     * While pairing (preparing, waiting with its countdown, or pending) the wide button is Cancel, so the page can
     * be left without waiting the countdown out; nothing while the Pod's own pairing prompt is up (it has its own
     * Reject).
     * @param prompt the Pod's pairing confirmation is shown
     */
    static Kind decide(boolean available, boolean chosen, boolean busy, boolean otherReady,
            boolean connecting, boolean idle, boolean radioUsable, boolean inputLost, boolean prompt) {
        if (!available) return Kind.NONE;
        if (busy) return prompt ? Kind.NONE : Kind.CANCEL;
        if (otherReady) return Kind.NONE;
        if (inputLost && chosen && idle && radioUsable) return Kind.REPAIR;
        if (connecting) return chosen ? Kind.CANCEL : Kind.NONE;
        if (!chosen) return radioUsable && idle ? Kind.CHOOSE : Kind.NONE;
        return radioUsable && idle ? Kind.CONNECT : Kind.CONNECT_DISABLED;
    }

    static String label(Kind kind) {
        switch (kind) {
            case CONNECT: case CONNECT_DISABLED: return "Connect";
            case CANCEL: return "Cancel";
            case CHOOSE: return "Choose device";
            case REPAIR: return "Re-pair";
            default: return "";
        }
    }
}
