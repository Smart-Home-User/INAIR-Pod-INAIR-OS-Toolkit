package app.inairos.toolkit;

import java.util.ArrayList;
import java.util.List;

/**
 * Wrapped status text on the Pod's pages, split into lines of about the same width instead of a full first line and a
 * short last one (so a line never holds one word by itself when the words allow otherwise). Pure.
 */
final class BalancedLines {
    private BalancedLines() {}

    /**
     * The same words in the same number of lines, each as close to the same width as the words allow: the narrowest
     * width that still needs no more lines. Lines a wrap had to cut or shorten are left as they were.
     */
    static String[] balance(String[] lines, float maxWidth, MediaWidgetLayout.Width width) {
        if (lines == null || lines.length < 2) return lines;
        List<String> words = new ArrayList<>();
        for (String line : lines) {
            if (line == null) return lines;
            for (String word : line.trim().split("\\s+")) if (!word.isEmpty()) words.add(word);
        }
        if (words.size() <= lines.length) return lines;
        float longest = 0;
        for (String word : words) longest = Math.max(longest, width.measure(word));
        if (longest > maxWidth) return lines;
        List<String> full = greedy(words, maxWidth, width);
        if (full.size() != lines.length) return lines;
        float low = longest, high = maxWidth;
        for (int i = 0; i < 14 && high - low > 0.25f; i++) {
            float middle = (low + high) / 2f;
            if (greedy(words, middle, width).size() <= lines.length) high = middle;
            else low = middle;
        }
        List<String> balanced = greedy(words, high, width);
        return balanced.size() == lines.length ? balanced.toArray(new String[0]) : lines;
    }

    /** Fills each line as far as {@code max} allows. */
    static List<String> greedy(List<String> words, float max, MediaWidgetLayout.Width width) {
        List<String> lines = new ArrayList<>();
        String line = "";
        for (String word : words) {
            String candidate = line.isEmpty() ? word : line + " " + word;
            if (line.isEmpty() || width.measure(candidate) <= max) {
                line = candidate;
            } else {
                lines.add(line);
                line = word;
            }
        }
        if (!line.isEmpty()) lines.add(line);
        return lines;
    }
}
