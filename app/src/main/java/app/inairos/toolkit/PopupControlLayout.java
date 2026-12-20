package app.inairos.toolkit;

/**
 * Popup-local geometry shared by drawing and pointer targets; no display/eye scaling.
 *
 * <p>Buttons a little shorter than in 978 (choices 54,
 * Hidden choices 72, footer 56, tabs 52, D-pad row 64, target box 52), every row label 10 units above its track, and a
 * band edge to edge behind the glasses line, which is centred in it. The title row sits 11.5 units higher than in
 * 978 to make room for the band; the X and the Toolkit link moved with it.
 */
final class PopupControlLayout {
    // Open INAIR OS Toolkit is a link in the title row, right-aligned before the close X.
    static final float TITLE_LINK_CENTER_Y = 44f;
    /** The title's baseline, the close X's box, and the centre of the glasses line in its band. */
    static final float TITLE_BASELINE = 58f, CLOSE_TOP = 19f, CLOSE_BOTTOM = 69f, STATUS_CENTER = 99.8f;
    /** The band behind the glasses line: midway between the title's lowest ink and the D-pad row (measured on the
     *  render), the line's ink centred in it. */
    static final float BAND_TOP = 74.25f, BAND_BOTTOM = 119.25f;
    static final float TITLE_LINK_GAP = 22f;
    /** A row label's baseline, below its row's top; the row's track starts at {@link #ROW_TRACK_TOP}. */
    static final float ROW_LABEL = 18f;
    static final float ROW_TRACK_TOP = 28f;
    static final float SYSTEM_TRACK_BOTTOM = 94f;
    static final float HIDDEN_TRACK_BOTTOM = 112f;
    static final float SYSTEM_CARD_HEIGHT = 742f;

    // The D-pad row and the tabs, shared by every tab.
    static final float DPAD_TOP = 138f, DPAD_BOTTOM = 202f, DPAD_TITLE = 163f, DPAD_HINT = 187f, DPAD_SWITCH_INSET = 14f;
    static final float TABS_TOP = 214f, TABS_BOTTOM = 278f;
    /**
     * The tabs' drawn track: 48 units, centred in the tab row (TABS_TOP to TABS_BOTTOM, which stays the tap area);
     * each pill sits 5 units inside it, its label's capitals centred on the pill.
     */
    static final float TABS_TRACK_TOP = 222f, TABS_TRACK_BOTTOM = 270f, TABS_TRACK_RADIUS = 16f;
    static final float TABS_PILL_INSET = 5f, TABS_PILL_RADIUS = 12f, TABS_TEXT_SIZE = 18f;

    // Display tab: three rows, then the status line and the footer.
    static final float SYSTEM_ROW_FIRST = 296f, SYSTEM_ROW_PITCH = 114f;
    static final float SYSTEM_STATUS = 640f, SYSTEM_FOOTER_TOP = 658f, SYSTEM_FOOTER_BOTTOM = 714f;
    /** HDMI output buttons' two lines, below the button's top. */
    static final float OUTPUT_MODE_TEXT = 24f, OUTPUT_RATE_TEXT = 43f;

    // Window tab. Target window and layout first; below a divider, the multi-window distance
    // section (title, slider with its range and value, rule dropdowns), then the footer.
    static final float WINDOW_TARGET_LABEL = 314f;
    /** The Target window bar: the window's name and its own controls (AI 3D, shape, position, close). */
    static final float WINDOW_SELECTOR_TOP = 324f, WINDOW_SELECTOR_BOTTOM = 376f;
    /** Multi-window: the line under the bar naming the shape its icon stands for. */
    static final float WINDOW_WORDS = 402f;
    /** How far everything under the bar sits above the positions below: with the words line (Multi-window) and
     *  without it (Single-window). The divider stays centred between the last line above it and the section title. */
    static final float WINDOW_SHIFT_WORDS = 79f, WINDOW_SHIFT_BARE = 104f;
    static final float WINDOW_CAPTION = 406f;
    static final float WINDOW_TRACK_TOP = 416f, WINDOW_TRACK_BOTTOM = 480f;
    /** The layout buttons' painted inset inside their track. */
    static final float WINDOW_SEGMENT_INSET = 5f;
    /** Midway between the glass track's bottom (the visible edge now) and the section title's letters. */
    static final float WINDOW_DIVIDER = 495f;
    static final float WINDOW_SECTION_TITLE = 527f;
    static final float WINDOW_SECTION_TITLE_SIZE = 20f;
    static final float WINDOW_SLIDER_Y = 560f;
    static final float WINDOW_DISTANCE_TOP = 540f, WINDOW_DISTANCE_BOTTOM = 582f;
    static final float WINDOW_DISTANCE_LABELS = 600f;
    static final float WINDOW_RULE_TOP = 616f, WINDOW_RULE_BOTTOM = 664f;
    static final float WINDOW_RULE_GAP = 14f;
    static final float WINDOW_STATUS = 690f;
    static final float WINDOW_FOOTER_TOP = 704f, WINDOW_FOOTER_BOTTOM = 760f;
    static final float WINDOW_CARD_HEIGHT = 788f;
    /** Single-window: one line under the section title replaces the slider and dropdowns. */
    static final float WINDOW_SINGLE_LINE = 559f;
    static final float WINDOW_DISTANCE_COLLAPSE = WINDOW_STATUS - (WINDOW_SINGLE_LINE + 30f);

    // Hidden tab: status and buttons sit as far below the last row as on the Display tab.
    static final float SECRET_NOTE_TOP = 288f, SECRET_NOTE_BOTTOM = 388f;
    static final float SECRET_ROW_FIRST = 400f, SECRET_ROW_PITCH = 126f;
    /** Hidden mode buttons' two lines, below the button's top. */
    static final float HIDDEN_MODE_TEXT = 33f, HIDDEN_RES_TEXT = 59f;
    static final float HIDDEN_STATUS = 660f;
    static final float HIDDEN_FOOTER_TOP = 678f, HIDDEN_FOOTER_BOTTOM = 734f;
    static final float HIDDEN_CARD_HEIGHT = 762f;

    // The discard question and the window list.
    static final float DISCARD_TOP = 296f, DISCARD_BOTTOM = 554f, DISCARD_BUTTON_TOP = 466f, DISCARD_BUTTON_BOTTOM = 522f;
    /** With Close all under the list (6 windows) the rows are 52 apart 58: each row's Close stays 38 tall (865's
     *  minimum) and six rows still fit above Close all, with or without the D-pad hint line. */
    static final float PICKER_ROW = 58f, PICKER_PITCH = 66f, PICKER_ROW_COMPACT = 52f, PICKER_PITCH_COMPACT = 58f;

    /** The tallest tab; the card's top edge is placed for it so tabs never move. */
    static final float MAX_CARD_HEIGHT = Math.max(SYSTEM_CARD_HEIGHT,
            Math.max(WINDOW_CARD_HEIGHT, HIDDEN_CARD_HEIGHT));
    /** Text keeps 978's size. Sizing fits the popup as if the card were still 978's tallest, so the
     *  shorter card only shrinks the popup, never enlarges its text. */
    static final float SIZING_CARD_HEIGHT = 848f;

    static float systemRowTop(int row) { return SYSTEM_ROW_FIRST + row * SYSTEM_ROW_PITCH; }
    static float secretRowTop(int row) { return SECRET_ROW_FIRST + row * SECRET_ROW_PITCH; }

    private PopupControlLayout() {}
}
