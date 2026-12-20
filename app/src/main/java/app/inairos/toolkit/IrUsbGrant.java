package app.inairos.toolkit;

import android.content.Context;

/**
 * Helper side: lets Toolkit's own UID use a plugged-in IR blaster without Android's USB prompt, the way the USB
 * Camera does. The grant runs in the camera's short-lived child process ({@link PodCameraHost#grant}): Android
 * won't read USB devices inside the helper itself, which is set up like the system process. Only the blaster
 * family IrCodec supports; nothing else on USB.
 */
final class IrUsbGrant {
    private IrUsbGrant() {}

    static final int GRANTED = 0, FAILED = -1, NOT_FOUND = -3;

    static int grant(Context context, String deviceName, int pid, int uid) {
        if (context == null || deviceName == null || uid <= 0) return FAILED;
        return result(PodCameraHost.grant(context, deviceName, Math.max(0, pid), uid, true));
    }

    /** The camera grant child's code in this call's terms. */
    static int result(int child) {
        if (child == PodCameraHost.GRANT_VERIFIED || child == PodCameraHost.GRANT_UNVERIFIED) return GRANTED;
        if (child == PodCameraHost.GRANT_NO_DEVICE || child == PodCameraHost.GRANT_NOT_VIDEO) return NOT_FOUND;
        return FAILED;
    }
}
