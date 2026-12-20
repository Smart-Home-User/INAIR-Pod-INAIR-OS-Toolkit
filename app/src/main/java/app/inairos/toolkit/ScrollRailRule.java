package app.inairos.toolkit;

/**
 * Where a scroll bar at the far right of a window sits. With G the gap between the window's left edge
 * and the content, a scrolling page reads
 *
 * <pre>   G | content | G | bar | G   </pre>
 *
 * so the gap right of the bar matches the gap at the far left and the bar is centred between the content and the
 * edge. Content that fills the width keeps its own left gap; content that is capped and centred shares the spare
 * width between the three gaps. Pure arithmetic in pixels; the views supply the numbers.
 */
final class ScrollRailRule {
    /** Bar thickness in dp: ScrollRailArtwork draws the thumb 3 dp either side of its centre. */
    static final int BAR_DP = 6;
    /** Smallest left gap (dp) the rule mirrors. Below it there is no page inset; the fixed gutter is used. */
    static final int MIN_GAP_DP = 8;
    /** Half the widest touch band around the bar (dp); the band never reaches over the content. */
    static final int HIT_HALF_DP = 27;

    /**
     * Right padding of the scroll area while the bar shows and the content fills the width.
     *
     * @param start gap from the window's left edge to the content
     * @param end the content's own inset on the right, inside the scroll area
     * @param bar bar thickness
     */
    static int gutter(int start, int end, int bar) {
        return Math.max(bar, 2 * start + bar - end);
    }

    /**
     * The same for content narrower than the room it has (capped and centred): the spare width is shared so the
     * three gaps stay equal.
     *
     * @param span width from where the content may start (after the scroll area's own left padding) to its right edge
     * @param contentWidth the content's outer width, with its own insets
     */
    static int cappedGutter(int span, int contentWidth, int start, int end, int bar) {
        int fill = gutter(start, end, bar);
        if (span - fill <= contentWidth) return fill;
        return Math.round((2f * fill + span - contentWidth) / 3f);
    }

    /** The gap left of the content that results: its own start plus half of any spare width. */
    static float gap(int span, int contentWidth, int gutter, int start) {
        return start + Math.max(0, span - gutter - contentWidth) / 2f;
    }

    /** Distance of the bar's centre line from the right edge: the gap plus half the bar. */
    static float centre(float gap, int bar) {
        return gap + bar / 2f;
    }

    /** Width of the strip right of the content: gap, bar, gap. */
    static float band(float gap, int bar) {
        return 2f * gap + bar;
    }

    private ScrollRailRule() { }
}
