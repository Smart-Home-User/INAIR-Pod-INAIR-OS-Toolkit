package app.inairos.toolkit;

import android.util.Size;
import android.view.Display;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

/** Read-only presentation of the modes on one wired display connection. */
final class HdmiModes {
    record Line(String resolution, String rates) {}

    static List<Line> lines(Display.Mode[] advertised, Display.Mode active, DisplayModePanel panel) {
        Map<Size, TreeSet<Integer>> groups = new TreeMap<>(Comparator.comparingInt(Size::getWidth)
                .thenComparingInt(Size::getHeight).reversed());
        for (Display.Mode mode : advertised) add(groups, mode);
        if (groups.isEmpty()) return Collections.emptyList();
        // Some sinks omit their active timing from an otherwise valid list during negotiation.
        add(groups, active);
        List<Line> lines = wrap(groups, panel, HdmiResolutionPopup.ratesWidth(false));
        if (lines.size() > HdmiResolutionPopup.VISIBLE_ROWS)
            lines = wrap(groups, panel, HdmiResolutionPopup.ratesWidth(true));
        return Collections.unmodifiableList(lines);
    }

    /** Whether a Full SBS or 32:9 ultrawide size (at least 3840 wide and three times its height) is in the list. */
    static boolean listsExtraWide(List<Line> lines) {
        for (Line line : lines) {
            String[] size = line.resolution().split(" x ");
            int width = Integer.parseInt(size[0]), height = Integer.parseInt(size[1]);
            if (width >= 3840 && width >= height * 3L) return true;
        }
        return false;
    }

    private static List<Line> wrap(Map<Size, TreeSet<Integer>> groups, DisplayModePanel panel, float width) {
        List<Line> lines = new ArrayList<>();
        for (Map.Entry<Size, TreeSet<Integer>> entry : groups.entrySet()) {
            Size size = entry.getKey();
            String resolution = size.getWidth() + " x " + size.getHeight();
            String rates = "";
            for (int rate : entry.getValue()) {
                String label = rateLabel(rate);
                String joined = rates.isEmpty() ? label : rates + " / " + label;
                if (!rates.isEmpty() && panel.measureTextWidth(joined, HdmiResolutionPopup.RATES_SIZE, false) > width) {
                    lines.add(new Line(resolution, rates));
                    rates = label;
                } else {
                    rates = joined;
                }
            }
            lines.add(new Line(resolution, rates));
        }
        return lines;
    }

    static String liveTiming(Display.Mode active) {
        if (active == null || active.getPhysicalWidth() <= 0 || active.getPhysicalHeight() <= 0)
            return "No active signal";
        String size = active.getPhysicalWidth() + " x " + active.getPhysicalHeight();
        return Float.isFinite(active.getRefreshRate()) && milliHz(active) > 0
                ? size + " @ " + rateLabel(milliHz(active)) : size;
    }

    private static String rateLabel(int rate) {
        return BigDecimal.valueOf(rate, 3).stripTrailingZeros().toPlainString() + " Hz";
    }

    private static int milliHz(Display.Mode mode) {
        return Math.round(mode.getRefreshRate() * 1000f);
    }

    private static void add(Map<Size, TreeSet<Integer>> groups, Display.Mode mode) {
        if (mode == null || mode.getPhysicalWidth() <= 0 || mode.getPhysicalHeight() <= 0
                || !Float.isFinite(mode.getRefreshRate()) || milliHz(mode) <= 0) return;
        Size size = new Size(mode.getPhysicalWidth(), mode.getPhysicalHeight());
        groups.computeIfAbsent(size, ignored -> new TreeSet<>()).add(milliHz(mode));
    }
}
