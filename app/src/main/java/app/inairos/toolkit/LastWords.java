package app.inairos.toolkit;

/**
 * Reading text keeps its last two words
 * together with a no-break space (PodUi.ReadingText, which also drops it when the pair doesn't fit a line). Pure.
 */
final class LastWords {
    private LastWords() {}

    /** The longest pair of last words kept together (a longer pair could be split mid-word on a narrow line). */
    static final int MAX_PAIR = 24;
    static final char NO_BREAK = ' ';

    /**
     * Where the last two words of {@code text} are: {start of the pair, its end, the space between them}, or null when
     * they shouldn't be kept together: fewer than three words in the last paragraph, a pair longer than MAX_PAIR, or
     * already kept together.
     */
    static int[] pair(CharSequence text) {
        if (text == null) return null;
        int end = text.length();
        while (end > 0 && Character.isWhitespace(text.charAt(end - 1))) end--;
        int lineStart = 0;
        for (int i = end - 1; i >= 0; i--) if (text.charAt(i) == '\n') { lineStart = i + 1; break; }
        int last = -1;
        for (int i = end - 1; i > lineStart; i--) if (text.charAt(i) == ' ') { last = i; break; }
        if (last <= lineStart) return null;
        for (int i = last + 1; i < end; i++) if (text.charAt(i) == NO_BREAK) return null;  // already kept together
        int before = -1;
        for (int i = last - 1; i > lineStart; i--) if (text.charAt(i) == ' ') { before = i; break; }
        if (before <= lineStart || end - before - 1 > MAX_PAIR) return null;
        return new int[]{before + 1, end, last};
    }

    /** A plain string with its last two words kept together (see pair); unchanged when they shouldn't be. */
    static String keep(String text) {
        int[] pair = pair(text);
        return pair == null ? text : text.substring(0, pair[2]) + NO_BREAK + text.substring(pair[2] + 1);
    }
}
