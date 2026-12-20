package app.inairos.toolkit;

/**
 * Pod control fills and edges only. Glyphs and text keep their opaque semantic colors.
 * Strengths are tuned for the charcoal page backdrop (PodWidgetBackground, roughly rgb 8..25):
 * resting controls ~60% so the page shows through, pressed/selected stronger and tinted (blue when selected),
 * disabled weakest. Edges carry most of the state difference: grey at rest, blue when
 * selected, bright cyan when pressed, dim grey when disabled. Menus stay ~95% opaque.
 */
final class PodWidgetControlPalette {
    static final int FILL = 0x99303C46;
    static final int PRESSED_FILL = 0xCC2B5A6C;
    static final int SELECTED_FILL = 0xBB1C2E4E;
    static final int DISABLED_FILL = 0x4D1E252C;
    static final int BORDER = 0xB0647C8A;
    static final int PRESSED_BORDER = 0xFF65E6FF;
    static final int SELECTED_BORDER = 0xFF78B2FF;
    static final int DISABLED_BORDER = 0x77566069;
    static final int MENU_FILL = 0xF21B222B;
    /** Quieter resting fill/edge for long lists of rows, so many rows do not read as a wall of boxes. */
    static final int ROW_FILL = 0x7A2A353E;
    static final int ROW_BORDER = 0x66647C8A;
    /** Default alpha for semantic (green/red/violet/blue) tinted fills; edges stay opaque or near-opaque. */
    static final int SEMANTIC_ALPHA = 0xB8;
    private PodWidgetControlPalette() {}

    /** Paint-only helper: an opaque RGB colour with its own alpha, for semantic tinted fills. */
    static int tint(int rgb, int alpha) {
        return (alpha & 0xFF) << 24 | (rgb & 0xFFFFFF);
    }
}
