package app.inairos.toolkit;

/** Visual insets never consume the separate interactive rail or adjacent content. */
final class ScrollRailMetrics {
    static final int GUTTER=40,HIT_WIDTH=34,CENTER=15;
    static final int PAGE_RAIL=38,PAGE_OUTER=2,PAGE_CONTENT_GAP=8;
    static final int PAGE_GUTTER=PAGE_RAIL+PAGE_OUTER+PAGE_CONTENT_GAP;
    private ScrollRailMetrics(){}
}
