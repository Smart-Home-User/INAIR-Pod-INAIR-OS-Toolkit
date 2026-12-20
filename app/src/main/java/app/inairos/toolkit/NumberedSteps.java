package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * A build's pairing steps ("1. …\n2. …", from
 * ShizukuBuildCatalog.pairingSteps) as rows with a small numbered badge, instead of one block of text.
 */
final class NumberedSteps extends LinearLayout {
    private String shown = "";

    NumberedSteps(Context context) {
        super(context);
        setOrientation(VERTICAL);
        setTag("shizuku-pairing-steps");
    }

    /**
     * The steps in {@code text}: each line "N. step" gives one step (its text without "N. "); a line without a number
     * continues the step before it. Empty when the text has no numbered line (it is then shown as plain text). Pure.
     */
    static List<String> parse(String text) {
        List<String> steps = new ArrayList<>();
        if (text == null) return steps;
        for (String raw : text.split("\n")) {
            String line = raw.trim();
            if (line.isEmpty()) continue;
            int dot = line.indexOf(". ");
            boolean numbered = dot > 0 && dot <= 2;
            for (int i = 0; numbered && i < dot; i++) if (!Character.isDigit(line.charAt(i))) numbered = false;
            if (numbered) steps.add(line.substring(dot + 2).trim());
            else if (!steps.isEmpty()) steps.set(steps.size() - 1, steps.get(steps.size() - 1) + " " + line);
            else return new ArrayList<>();
        }
        return steps;
    }

    /** "**…**" marks a button or menu name in a step, shown bold; this is the step without the marks. Pure. */
    static String plain(String step) {
        return step == null ? "" : step.replace("**", "");
    }

    /**
     * The bold parts of {@code step} as [start, end) pairs in its plain text (see plain). An unclosed "**" makes no
     * bold part. Pure.
     */
    static List<int[]> boldRanges(String step) {
        List<int[]> ranges = new ArrayList<>();
        if (step == null) return ranges;
        int removed = 0, from = 0;
        while (true) {
            int open = step.indexOf("**", from);
            if (open < 0) break;
            int close = step.indexOf("**", open + 2);
            if (close < 0) break;
            int start = open - removed, end = close - removed - 2;
            if (end > start) ranges.add(new int[]{start, end});
            removed += 4;
            from = close + 2;
        }
        return ranges;
    }

    /** A step's text with its marked names in bold. */
    static CharSequence styled(String step) {
        android.text.SpannableString text = new android.text.SpannableString(plain(step));
        for (int[] range : boldRanges(step)) {
            text.setSpan(new android.text.style.StyleSpan(Typeface.BOLD), range[0], range[1],
                    android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return text;
    }

    /** Shows {@code steps}; rebuilds the rows only when they change. */
    void setSteps(List<String> steps) {
        String key = steps.toString();
        if (key.equals(shown)) return;
        shown = key;
        removeAllViews();
        for (int i = 0; i < steps.size(); i++) {
            LinearLayout row = new LinearLayout(getContext());
            row.setOrientation(HORIZONTAL);
            row.setGravity(Gravity.TOP);
            TextView badge = PodUi.text(getContext(), String.valueOf(i + 1), 11.5f, PodUi.TEXT);
            badge.setGravity(Gravity.CENTER);
            badge.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            badge.setIncludeFontPadding(false);
            GradientDrawable circle = new GradientDrawable();
            circle.setShape(GradientDrawable.OVAL);
            circle.setColor(PodUi.CONTROL_FILL);
            circle.setStroke(Math.max(1, dp(1)), PodUi.CONTROL_BORDER);
            badge.setBackground(circle);
            badge.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            LayoutParams badgeParams = new LayoutParams(dp(22), dp(22));
            badgeParams.setMarginEnd(dp(10));
            row.addView(badge, badgeParams);
            TextView text = PodUi.readingText(getContext(), "", 13, PodUi.TEXT);
            text.setText(styled(steps.get(i)));
            text.setIncludeFontPadding(true);  // the last line's descenders were clipped on the emulator
            text.setContentDescription("Step " + (i + 1) + ": " + plain(steps.get(i)));
            LayoutParams textParams = new LayoutParams(0, -2, 1f);
            textParams.topMargin = dp(1);
            row.addView(text, textParams);
            LayoutParams rowParams = new LayoutParams(-1, -2);
            rowParams.topMargin = dp(i == 0 ? 0 : 10);
            addView(row, rowParams);
        }
    }

    private int dp(float value) { return PodUi.dp(getContext(), value); }
}
