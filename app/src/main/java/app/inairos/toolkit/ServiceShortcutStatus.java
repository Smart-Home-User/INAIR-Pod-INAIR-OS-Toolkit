package app.inairos.toolkit;

/**
 * The live status beside the Service shortcut title: can the shortcut work right now? A reason
 * line is given only when it can't. Pure.
 */
final class ServiceShortcutStatus {
    enum Tone { READY, WARNING, MUTED }

    /** {@code label} sits beside the title; {@code reason} is null unless something must change. */
    record Line(String label, Tone tone, String reason) { }

    /**
     * @param connectedName backend actually connected ("Shizuku", "Sui", "Root"), or null
     * @param selectedName backend chosen in Toolkit ("Shizuku" or "Root"), named when it isn't connected
     */
    static Line of(boolean shortcutOn, String connectedName, String selectedName) {
        if (!shortcutOn) return new Line("○ Off", Tone.MUTED, null);
        if (connectedName != null) return new Line("● Ready", Tone.READY, null);
        return new Line("● Not available", Tone.WARNING,
                (selectedName == null ? "Shizuku or root" : selectedName) + " isn't connected");
    }

    private ServiceShortcutStatus() { }
}
