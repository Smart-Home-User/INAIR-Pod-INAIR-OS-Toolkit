package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.style.ForegroundColorSpan;
import android.text.style.LeadingMarginSpan;
import android.text.style.StyleSpan;

/**
 * The look of the longer Help popups, from plain text: {@code **a name**} is bold, lines starting with a bullet keep
 * their wrapped lines behind it, and a "Requires:" line with the lines below it, up to the next blank line, is amber
 * with a bold label like {@link PodUi#withRequires}.
 */
final class HelpText {
    private HelpText() {}

    static final String REQUIRES = "Requires:";
    private static final String BULLET = "• ";

    static CharSequence of(Context context, String text) {
        SpannableStringBuilder out = new SpannableStringBuilder();
        boolean needs = false;
        String[] lines = text.split("\n", -1);
        for (int at = 0; at < lines.length; at++) {
            String line = LastWords.keep(lines[at]);  // no line ends with one word alone
            if (at > 0) out.append('\n');
            int start = out.length();
            if (line.isEmpty()) needs = false;
            if (line.startsWith(REQUIRES)) {
                needs = true;
                out.append(line);
                out.setSpan(new StyleSpan(Typeface.BOLD), start, start + REQUIRES.length(), 0);
            } else {
                // Every second part between ** marks is bold.
                String[] parts = line.split("\\*\\*", -1);
                for (int i = 0; i < parts.length; i++) {
                    int from = out.length();
                    out.append(parts[i]);
                    if (i % 2 == 1) out.setSpan(new StyleSpan(Typeface.BOLD), from, out.length(), 0);
                }
            }
            if (needs) out.setSpan(new ForegroundColorSpan(PodUi.WARNING), start, out.length(), 0);
            if (line.startsWith(BULLET)) out.setSpan(new LeadingMarginSpan.Standard(0, PodUi.dp(context, 8)), start, out.length(), 0);
        }
        return out;
    }
}
