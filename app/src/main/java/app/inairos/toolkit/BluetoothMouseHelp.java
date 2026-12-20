package app.inairos.toolkit;

/** Shared guide for the app dialog and physical Pod popup. */
final class BluetoothMouseHelp {
    private BluetoothMouseHelp() {}
    /**
     * A line starting with this is a requirement of the gesture above it, shown directly under it in amber with
     * the label bold (the main Toolkit guide also labels these "Requires").
     */
    static final String REQUIRES_PREFIX = "Requires: ";
    // No "choose your device again" line: opening this guide keeps a connected device connected (input pauses).
    static final String GESTURES =
            "Move: Slide one finger\n\n"
            + "Click: Tap once\n\n"
            + "Right-click: Tap two fingers, or hold one until the Pod vibrates, then lift\n\n"
            + "Scroll: Slide two fingers up or down\n\n"
            + "Drag: Hold until the Pod vibrates, then move. Lift to release.\n"
            + REQUIRES_PREFIX + "Hold to drag setting";
    /**
     * Air mouse. The Pod's turns and tilts move the cursor (gyroscope, any grip); the screen clicks and scrolls.
     * The old long TEXT guide was unused and out of date, so it's gone.
     */
    static final String AIR_GESTURES =
            "Point: Move the Pod. With Move only while touching on, rest a finger on the screen first.\n\n"
            + "Click: Tap once\n\n"
            + "Right-click: Tap two fingers\n\n"
            + "Scroll: Slide two fingers up or down\n\n"
            + "Drag: Switch to Trackpad, then hold and move";
    /**
     * The key modes, with the Pod's own gestures for its D-pad, Media, Volume and Reader modes (the same slops,
     * timings and center hold). They send keys (a center tap acts at once).
     */
    // Keys are always offered, and a device paired before 965 is offered its one
    // Re-pair on the mode's own screen, so the guides no longer carry a requirement line.
    static final String DPAD_GESTURES =
            "Navigate: Swipe up, down, left or right\n\n"
            + "Keep moving: Swipe and hold\n\n"
            + "OK: Tap the center\n\n"
            + "Back: Hold the center, release, then hold it again\n\n"
            + "More options: Tap with two fingers (Menu key)";
    static final String MEDIA_GESTURES =
            "Play or pause: Tap the center\n\n"
            + "Stop: Hold the center, release, then hold it again\n\n"
            + "Next track: Swipe down\n\n"
            + "Previous track: Swipe up\n\n"
            + "Fast forward or rewind: Swipe right or left and hold";
    static final String VOLUME_GESTURES =
            "Louder: Swipe up. Hold to keep going.\n\n"
            + "Quieter: Swipe down. Hold to keep going.\n\n"
            + "Mute or unmute: Tap the center";
    static final String READER_GESTURES =
            "Next page: Swipe left\n\n"
            + "Previous page: Swipe right\n\n"
            + "Keep turning: Swipe and hold\n\n"
            + "Scroll: Swipe up or down\n\n"
            + "Tap the page: Tap the center (clicks where the cursor is)\n\n"
            + "Back: Hold the center, release, then hold it again";
    static final String VOICE_GESTURES =
            "Type a phrase: Tap the mic and speak. It stops when you pause.\n\n"
            + "Keep listening: Hold the mic while you speak\n\n"
            + "Delete a letter: Tap Delete. Hold it to keep deleting\n\n"
            + "New line or send: Tap Enter\n\n"
            + "Words are typed as on a US keyboard. If an older pairing still shows Re-pair, refresh it once. "
            + "A phone may hide its on-screen keyboard while it’s connected.";
}
