package app.inairos.toolkit;

/**
 * A plain monitor, identified by INAIR's own live settings, for when no renderer Config has been seen (INAIR logs one
 * only when its renderer starts, so a helper started later, or a monitor reconnected without a renderer restart, has
 * none). On a wired connect INAIR's display service publishes, in this order: {@code support_display_3d_mode} (the
 * monitor's EDID 3D support, or 1 while an XR device is connected; skipped for INAIR's own glasses),
 * {@code display_identify} (1 for INAIR's own glasses, 2 for any other wired display) and, unless an XR device is
 * connected, {@code dp_support_xr_device} (1 for the XR glasses it recognizes by name, which get 3D after the EDID value
 * was published; 0 otherwise). A disconnect sets display_identify and support_display_3d_mode back to 0. So 3D support
 * alone proves nothing; only display_identify 2, dp_support_xr_device 0 and no 3D support identify a plain monitor, and
 * with 3D off ({@code dp_preferred_3d_mode} 0) INAIR draws it in 2D. A real Config always decides instead; any doubt
 * refuses (nothing is guessed).
 *
 * <p>The read must belong to the output the card is for (same display, read at least a second after it appeared), and
 * no 2D/3D switch request may be waiting for INAIR's renderer to confirm it with a Config (the saved choice changes
 * before the renderer has switched, and a switch can stall). An output change, a renderer record, a clock change or a reset drops the read, and every card
 * asks for a new one, so it is at most one card behind; it is therefore not held to the two-second limit of the startup
 * chooser's reads, which would leave the first card after a pause without it.
 */
final class MonoDisplayEvidence {
    /** Physical HDMI/DP output in Android's display type namespace (not wireless or virtual). */
    static final int WIRED = 2;
    /** INAIR's display_identify for a wired display that isn't its own glasses. */
    static final int OTHER_DISPLAY = 2;
    /** The output must have been there this long when the settings were read (INAIR writes them as it connects). */
    static final long SETTLE_MS = 1_000L;

    private MonoDisplayEvidence() { }

    /** A settings value that is exactly a plain non-negative number; -1 for anything else (unread, absent, odd). */
    static int exact(String value) {
        if (value == null || value.length() > 9) return -1;
        String trimmed = value.trim();
        return trimmed.matches("[0-9]{1,9}") ? Integer.parseInt(trimmed) : -1;
    }

    /**
     * @param configured  a renderer Config is known (it decides; this never overrides it)
     * @param sameOutput  the card's output is the one the read and {@code outputSince} belong to
     * @param identify    Global display_identify as read (-1: unread or not a plain number)
     * @param xrDevice    Global dp_support_xr_device as read (-1: unread)
     * @param support3d   Global support_display_3d_mode as read (-1: unread)
     * @param mode3d      Global dp_preferred_3d_mode as read (-1: unread)
     * @param phase       Global dp_preferred_3d_guidance_phase as read (-1: unread)
     * @param sampledAt   elapsed time the read started (-1: none)
     * @param outputSince elapsed time the current output appeared or last changed (-1: unknown)
     * @param switchPending a 2D/3D switch request was seen and no Config since (nor a new output)
     */
    static boolean twoD(boolean configured, boolean sameOutput, int physicalType, int identify, int xrDevice,
            int support3d, int mode3d, int phase, long sampledAt, long now, long outputSince, boolean switchPending) {
        if (configured || !sameOutput || switchPending || physicalType != WIRED) return false;
        if (sampledAt < 0 || now < sampledAt) return false;
        if (outputSince < 0 || sampledAt < outputSince + SETTLE_MS) return false;
        return identify == OTHER_DISPLAY && xrDevice == 0 && support3d == 0 && mode3d == 0 && phase >= 0;
    }
}
