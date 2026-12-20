package app.inairos.toolkit;

import java.util.ArrayList;
import java.util.List;
import java.util.function.ToDoubleFunction;

/** Bounded, measured wrapping without invoking helper-process font APIs. */
final class PromptAppName {
    static List<String> lines(String label, double maxWidth, ToDoubleFunction<String> width) {
        String remaining = label == null ? "" : label.trim().replaceAll("\\s+", " ");
        if (remaining.isEmpty()) remaining = "Previous app";
        List<String> result = new ArrayList<>();
        while (!remaining.isEmpty() && result.size() < 2) {
            if (width.applyAsDouble(remaining) <= maxWidth) {
                result.add(remaining); break;
            }
            boolean last = result.size() == 1;
            String suffix = last ? "..." : "";
            int end = remaining.length();
            while (end > 0 && width.applyAsDouble(remaining.substring(0, end) + suffix) > maxWidth)
                end = remaining.offsetByCodePoints(end, -1);
            if (end == 0) { result.add(width.applyAsDouble("...") <= maxWidth ? "..." : ""); break; }
            if (!last) {
                int space = remaining.lastIndexOf(' ', end);
                if (space > 0) end = space;
            }
            result.add(remaining.substring(0, end).trim() + suffix);
            if (last) break;
            remaining = remaining.substring(end).trim();
        }
        return result;
    }
}
