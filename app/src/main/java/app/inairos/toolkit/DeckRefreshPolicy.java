package app.inairos.toolkit;

/**
 * What a Widget Deck refresh draws. The periodic refresh draws only the page on screen. The whole sheet
 * (every page, used while swiping) is drawn when an event asked for a refresh (a page change, the deck shown, a
 * setting or media change) and once the clock's minute changes, so the other pages' header clocks never lag. Nothing
 * is drawn while the Pod's screen is off; turning it on asks for a refresh.
 */
final class DeckRefreshPolicy {
    static final int SKIP = 0, PAGE = 1, SHEET = 2;

    private DeckRefreshPolicy() {}

    static int decide(boolean screenOn, boolean sheetWanted, long minute, long sheetMinute) {
        if (!screenOn) return SKIP;
        return sheetWanted || minute != sheetMinute ? SHEET : PAGE;
    }

    /** The wall-clock minute the header clocks show. */
    static long minute(long wallClockMs) {
        return Math.floorDiv(wallClockMs, 60_000L);
    }
}
