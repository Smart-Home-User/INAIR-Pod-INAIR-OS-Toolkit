package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.text.Editable;
import android.text.Html;
import android.text.Layout;
import android.text.Spannable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.method.LinkMovementMethod;
import android.text.style.BackgroundColorSpan;
import android.text.style.BulletSpan;
import android.text.style.ClickableSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.LeadingMarginSpan;
import android.text.style.LineBackgroundSpan;
import android.text.style.QuoteSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.text.style.TabStopSpan;
import android.text.style.TypefaceSpan;
import android.text.style.URLSpan;
import android.view.View;
import android.widget.TextView;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.IntConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.xml.sax.XMLReader;

/**
 * GitHub release notes as GitHub shows them, from the release's own rendering (body_html), in
 * native text: headings, bulleted, numbered and task lists, tables, quotes, bold/italic, links, inline code and code
 * blocks, divider lines, and collapsed sections that open with a tap. No web view and no images (an image becomes its
 * alt text). Shared by Toolkit's update page and the Shizuku build chooser. Links open only http(s) addresses.
 */
final class ReleaseNotesRenderer {
    private static final int CODE_FILL = 0x33FFFFFF;
    private static final Pattern PRE = Pattern.compile("(?is)<pre[^>]*>(.*?)</pre>");
    private static final Pattern IMG_ALT = Pattern.compile("(?is)<img[^>]*?alt=\"([^\"]*)\"[^>]*>");

    private ReleaseNotesRenderer() {}

    /** Renders into the view; plain Markdown text is shown as is when GitHub sent no rendering. */
    static void show(TextView view, String html, String fallbackText) {
        show(view, html, fallbackText, new HashSet<>());
    }

    /** {@code changed}: the sections (in document order) whose open state differs from GitHub's. */
    private static void show(TextView view, String html, String fallbackText, Set<Integer> changed) {
        CharSequence text = render(view.getResources().getDisplayMetrics().density, html, fallbackText, changed,
                view.getPaint(), section -> {
                    if (!changed.remove(section)) changed.add(section);
                    show(view, html, fallbackText, changed);
                });
        view.setText(text);
        view.setLinkTextColor(PodUi.CYAN);
        view.setMovementMethod(text instanceof Spanned && ((Spanned) text).getSpans(0, text.length(),
                ClickableSpan.class).length > 0 ? LinkMovementMethod.getInstance() : null);
        view.setHighlightColor(android.graphics.Color.TRANSPARENT);
    }

    static CharSequence render(float density, String html, String fallbackText) {
        return render(density, html, fallbackText, Set.of(), new Paint(), section -> {});
    }

    static CharSequence render(float density, String html, String fallbackText, Set<Integer> changed, Paint paint,
            IntConsumer toggle) {
        if (html == null || html.isBlank()) {
            String text = ReleaseBuildMarker.visibleNotes(fallbackText);
            return text.isEmpty() ? "No release notes were published." : text;
        }
        List<Table> tables = new ArrayList<>();
        String prepared = tables(lists(sections(prepare(html), changed)), tables, density, paint)
                .replaceAll("(?i)<p\\b[^>]*>", "$0" + GAP_HERE);
        Spanned spanned = Html.fromHtml(prepared, Html.FROM_HTML_MODE_COMPACT, null, new Tags(density, tables, toggle));
        SpannableStringBuilder out = new SpannableStringBuilder(spanned);
        for (int at = out.length() - 1; at >= 0; at--) if (out.charAt(at) == CELL) out.replace(at, at + 1, "\t");
        // Headings: Html gives them bold and a size; make them the brighter text colour too.
        java.util.List<Integer> headings = new java.util.ArrayList<>();
        for (RelativeSizeSpan size : out.getSpans(0, out.length(), RelativeSizeSpan.class)) {
            if (size.getSizeChange() > 1f) {
                int start = out.getSpanStart(size), end = out.getSpanEnd(size);
                out.setSpan(new ForegroundColorSpan(PodUi.TEXT), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                // GitHub's h1/h2 are large for a 440-unit popup: keep them a step above the body.
                if (size.getSizeChange() > 1.25f) {
                    out.removeSpan(size);
                    out.setSpan(new RelativeSizeSpan(1.25f), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
                if (start > 0 && out.charAt(start - 1) == '\n') headings.add(start);
            }
        }
        // Some space above each heading after the first (its whole line, as a paragraph style).
        for (int start : headings) {
            int end = start;
            while (end < out.length() && out.charAt(end) != '\n') end++;
            if (end < out.length()) end++;
            out.setSpan(new SpaceAbove(Math.round(9 * density)), start, end, Spanned.SPAN_PARAGRAPH);
        }
        // Paragraphs, lists and tables stand a little apart too.
        for (Gap gap : out.getSpans(0, out.length(), Gap.class)) {
            int start = out.getSpanStart(gap);
            out.removeSpan(gap);
            if (start <= 0 || start >= out.length() || out.charAt(start - 1) != '\n' || headings.contains(start)
                    || spaced(out, start)) continue;
            int end = start;
            while (end < out.length() && out.charAt(end) != '\n') end++;
            if (end < out.length()) end++;
            out.setSpan(new SpaceAbove(Math.round(5 * density)), start, end, Spanned.SPAN_PARAGRAPH);
        }
        // Quotes: a grey bar and quieter words, instead of Android's blue stripe.
        for (QuoteSpan quote : out.getSpans(0, out.length(), QuoteSpan.class)) {
            int start = out.getSpanStart(quote), end = out.getSpanEnd(quote), flags = out.getSpanFlags(quote);
            out.removeSpan(quote);
            out.setSpan(new QuoteSpan(PodUi.CONTROL_BORDER, Math.round(3 * density), Math.round(10 * density)), start, end, flags);
            out.setSpan(new ForegroundColorSpan(PodUi.SECONDARY), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        // List bullets: a visible gap after the dot, in the quieter text colour.
        for (BulletSpan bullet : out.getSpans(0, out.length(), BulletSpan.class)) {
            int start = out.getSpanStart(bullet), end = out.getSpanEnd(bullet), flags = out.getSpanFlags(bullet);
            out.removeSpan(bullet);
            out.setSpan(new BulletSpan(Math.round(9 * density), PodUi.SECONDARY, Math.round(2.5f * density)),
                    start, end, flags);
        }
        // Margins add up in the order they were set: the outer list first, so an inner bullet stands inside it.
        LeadingMarginSpan[] margins = out.getSpans(0, out.length(), LeadingMarginSpan.class);
        List<int[]> places = new ArrayList<>();
        for (int i = 0; i < margins.length; i++)
            places.add(new int[]{i, out.getSpanStart(margins[i]), out.getSpanEnd(margins[i]), out.getSpanFlags(margins[i])});
        places.sort((a, b) -> a[1] != b[1] ? Integer.compare(a[1], b[1]) : Integer.compare(b[2], a[2]));
        for (LeadingMarginSpan margin : margins) out.removeSpan(margin);
        for (int[] place : places) out.setSpan(margins[place[0]], place[1], place[2], place[3]);
        for (URLSpan link : out.getSpans(0, out.length(), URLSpan.class)) {
            String url = link.getURL() == null ? "" : link.getURL().toLowerCase(Locale.ROOT);
            if (!url.startsWith("https://") && !url.startsWith("http://")) out.removeSpan(link);
        }
        int end = out.length();
        while (end > 0 && Character.isWhitespace(out.charAt(end - 1))) end--;
        out.delete(end, out.length());
        return out.length() == 0 ? "No release notes were published." : out;
    }

    private static boolean spaced(Spanned text, int start) {
        for (SpaceAbove space : text.getSpans(start, start, SpaceAbove.class)) if (text.getSpanStart(space) == start) return true;
        return false;
    }

    /** Code blocks keep their lines and spaces; comments and images go; an image leaves its alt text. */
    static String prepare(String html) {
        String text = html.replaceAll("(?s)<!--.*?-->", "");
        Matcher pre = PRE.matcher(text);
        StringBuffer out = new StringBuffer();  // appendReplacement(StringBuilder) needs Android 14
        while (pre.find()) {
            String block = pre.group(1).replaceAll("(?is)</?code[^>]*>", "")
                    .replace("\r\n", "\n").replace(" ", "&nbsp;").replace("\n", "<br>");
            pre.appendReplacement(out, Matcher.quoteReplacement("<p><code>" + block + "</code></p>"));
        }
        pre.appendTail(out);
        Matcher image = IMG_ALT.matcher(out.toString());
        StringBuffer withAlt = new StringBuffer();
        while (image.find()) {
            String alt = image.group(1).trim();
            image.appendReplacement(withAlt, Matcher.quoteReplacement(alt.isEmpty() ? "" : "[" + alt + "]"));
        }
        image.appendTail(withAlt);
        return withAlt.toString().replaceAll("(?is)<img[^>]*>", "")
                .replaceAll("(?is)<p class=\"markdown-alert-title\"[^>]*>(.*?)</p>", "<p><b>$1</b></p>");
    }

    // Tag names for Tags: Android's own reader knows none of these parts of GitHub's page.
    private static final String SECTION = "toolkitsection", NUMBER = "toolkitnumber", TASK = "toolkittask",
            ROW = "toolkitrow", HEAD = "toolkithead", GAP = "toolkitgap";
    private static final String GAP_HERE = "<" + GAP + "></" + GAP + ">";
    /** Stands for the tab between two table cells while the markup is read (the reader turns tabs into spaces). */
    private static final char CELL = '\uE000';
    private static final Pattern DETAILS = Pattern.compile("(?is)<(/?)details\\b([^>]*)>");
    private static final Pattern SUMMARY = Pattern.compile("(?is)\\s*<summary[^>]*>(.*?)</summary>");
    private static final Pattern LIST = Pattern.compile("(?is)<(/?)(ul|ol|li)\\b([^>]*)>");
    private static final Pattern START = Pattern.compile("(?i)\\bstart=\"?(\\d{1,6})");
    private static final Pattern CHECKBOX = Pattern.compile("(?is)<input\\b[^>]*>");
    private static final Pattern TABLE = Pattern.compile("(?is)<table\\b[^>]*>(.*?)</table>");
    private static final Pattern TABLE_ROW = Pattern.compile("(?is)<tr\\b[^>]*>(.*?)</tr>");
    private static final Pattern TABLE_CELL = Pattern.compile("(?is)<t([hd])\\b[^>]*>(.*?)</t[hd]>");

    /** Collapsed sections: the summary with its arrow, and the content only while the section is open. */
    static String sections(String html, Set<Integer> changed) {
        Matcher tag = DETAILS.matcher(html);
        StringBuilder out = new StringBuilder();
        ArrayDeque<Boolean> shown = new ArrayDeque<>();  // whether the text at each depth shows
        boolean visible = true;
        int from = 0, count = 0;
        while (tag.find(from)) {
            if (visible) out.append(html, from, tag.start());
            from = tag.end();
            if (!tag.group(1).isEmpty()) {
                if (!shown.isEmpty()) visible = shown.pop();
                continue;
            }
            int section = count++;
            boolean open = tag.group(2).matches("(?is).*\\bopen\\b.*") != changed.contains(section);
            Matcher summary = SUMMARY.matcher(html);
            String title = "Details";
            if (summary.region(from, html.length()).lookingAt()) {
                title = summary.group(1).trim();
                from = summary.end();
            }
            String name = (open ? SECTION + "open" : SECTION) + section;
            if (visible) out.append("<p><").append(name).append('>').append(open ? "\u25BE " : "\u25B8 ").append(title)
                    .append("</").append(name).append("></p>");
            shown.push(visible);
            visible &= open;
        }
        if (visible) out.append(html, from, html.length());
        return out.toString();
    }

    /** Numbered and task list items get their own tags; a bulleted one stays an ordinary li. */
    static String lists(String html) {
        Matcher tag = LIST.matcher(html);
        StringBuilder out = new StringBuilder();
        ArrayDeque<Integer> next = new ArrayDeque<>();  // the next number, -1 in a bulleted list
        ArrayDeque<String> items = new ArrayDeque<>();
        int from = 0;
        boolean first = false;  // the next item opens a list of its own: some space above it
        while (tag.find(from)) {
            out.append(html, from, tag.start());
            from = tag.end();
            boolean end = !tag.group(1).isEmpty();
            String name = tag.group(2).toLowerCase(Locale.ROOT), attributes = tag.group(3);
            if (!name.equals("li")) {
                if (end) next.poll();
                else {
                    first = next.isEmpty();
                    Matcher start = START.matcher(attributes);
                    next.push(name.equals("ul") ? -1 : start.find() ? Integer.parseInt(start.group(1)) : 1);
                }
                out.append(end ? "</ul>" : "<ul>");
                continue;
            }
            if (end) {
                String open = items.poll();
                out.append("</").append(open == null ? "li" : open).append('>');
                continue;
            }
            String item = "li";
            if (attributes.contains("task-list-item")) {
                Matcher box = CHECKBOX.matcher(html);
                if (box.find(from)) {
                    item = TASK + (box.group().matches("(?is).*\\bchecked\\b.*") ? 1 : 0);
                    out.append('<').append(item).append('>').append(first ? GAP_HERE : "").append(html, from, box.start());
                    first = false;
                    from = box.end();
                    items.push(item);
                    continue;
                }
            } else if (!next.isEmpty() && next.peek() >= 0) {
                int number = next.pop();
                next.push(number + 1);
                item = NUMBER + number;
            }
            items.push(item);
            out.append('<').append(item).append('>').append(first ? GAP_HERE : "");
            first = false;
        }
        return out.append(html, from, html.length()).toString();
    }

    /** Where each column after the first starts, in pixels; null: too wide for columns, the cells follow each other. */
    private record Table(int[] stops) {}

    /** A table's rows as lines whose cells line up (tab stops); the last cell wraps inside its own column. */
    private static String tables(String html, List<Table> tables, float density, Paint paint) {
        Matcher table = TABLE.matcher(html);
        StringBuilder out = new StringBuilder();
        int from = 0;
        while (table.find()) {
            out.append(html, from, table.start());
            from = table.end();
            List<List<String>> rows = new ArrayList<>();
            List<Boolean> heads = new ArrayList<>();
            List<Float> widths = new ArrayList<>();
            Matcher row = TABLE_ROW.matcher(table.group(1));
            while (row.find()) {
                List<String> cells = new ArrayList<>();
                boolean head = false;
                Matcher cell = TABLE_CELL.matcher(row.group(1));
                while (cell.find()) {
                    head |= cell.group(1).equalsIgnoreCase("h");
                    String inner = cell.group(2).replaceAll("(?is)</?(p|div|br)\\b[^>]*>", " ").trim();
                    float width = paint.measureText(Html.fromHtml(inner, Html.FROM_HTML_MODE_COMPACT).toString().trim())
                            * (cell.group(1).equalsIgnoreCase("h") ? 1.1f : 1.04f);  // Bold and code run wider
                    if (cells.size() == widths.size()) widths.add(width);
                    else widths.set(cells.size(), Math.max(widths.get(cells.size()), width));
                    cells.add(inner);
                }
                if (!cells.isEmpty()) {
                    rows.add(cells);
                    heads.add(head);
                }
            }
            int[] stops = new int[Math.max(0, widths.size() - 1)];
            float at = 0;
            for (int i = 0; i < stops.length; i++) stops[i] = Math.round(at += widths.get(i) + 14 * density);
            boolean columns = stops.length == 0 || at <= 250 * density;
            for (int i = 0; i < rows.size(); i++) {
                String name = (heads.get(i) ? HEAD : ROW) + tables.size();
                out.append('<').append(name).append('>').append(i == 0 ? GAP_HERE : "")
                        .append(String.join(columns ? String.valueOf(CELL) : " \u00b7 ", rows.get(i)))
                        .append("</").append(name).append('>');
            }
            tables.add(new Table(columns ? stops : null));
        }
        return out.append(html, from, html.length()).toString();
    }

    /** The parts of GitHub's page Android's own reader leaves out. */
    private static final class Tags implements Html.TagHandler {
        private final float density;
        private final List<Table> tables;
        private final IntConsumer toggle;

        Tags(float density, List<Table> tables, IntConsumer toggle) {
            this.density = density;
            this.tables = tables;
            this.toggle = toggle;
        }

        @Override public void handleTag(boolean opening, String tag, Editable output, XMLReader reader) {
            String name = tag.toLowerCase(Locale.ROOT);
            if (name.equals("code") || name.equals("kbd")) {
                mark(opening, output, new TypefaceSpan("monospace"), new BackgroundColorSpan(CODE_FILL));
            } else if (name.equals("hr")) {
                if (!opening) return;
                newLine(output);
                int start = output.length();
                output.append("\u00a0\n");
                output.setSpan(new Rule(Math.max(1f, density)), start, output.length(),
                        Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
            } else if (name.equals(GAP)) {
                if (opening) output.setSpan(new Gap(), output.length(), output.length(), Spannable.SPAN_MARK_MARK);
            } else if (name.startsWith(SECTION)) {
                int section = number(name);
                mark(opening, output, new StyleSpan(Typeface.BOLD), new Section(() -> toggle.accept(section)));
            } else if (name.startsWith(NUMBER)) {
                line(opening, output, new Marker(Math.round((number(name) < 100 ? 24 : 32) * density), number(name) + ".", -1));
            } else if (name.startsWith(TASK)) {
                line(opening, output, new Marker(Math.round(24 * density), "", number(name)));
            } else if (name.startsWith(ROW) || name.startsWith(HEAD)) {
                int index = number(name);
                int[] stops = index < tables.size() ? tables.get(index).stops() : null;
                List<Object> spans = new ArrayList<>();
                if (name.startsWith(HEAD)) {
                    spans.add(new StyleSpan(Typeface.BOLD));
                    spans.add(new Rule(Math.max(1f, density), true));
                }
                if (stops != null && stops.length > 0) {
                    for (int stop : stops) spans.add(new TabStopSpan.Standard(stop));
                    spans.add(new LeadingMarginSpan.Standard(0, stops[stops.length - 1]));
                }
                line(opening, output, spans.toArray());
            }
        }

        private static int number(String name) {
            String digits = name.replaceAll("\\D", "");
            return digits.isEmpty() || digits.length() > 6 ? 0 : Integer.parseInt(digits);
        }

        private static void newLine(Editable output) {
            if (output.length() > 0 && output.charAt(output.length() - 1) != '\n') output.append('\n');
        }

        /** A whole line of its own. */
        private static void line(boolean opening, Editable output, Object... spans) {
            newLine(output);
            mark(opening, output, spans);
        }

        private static void mark(boolean opening, Editable output, Object... spans) {
            if (opening) {
                output.setSpan(new Mark(), output.length(), output.length(), Spannable.SPAN_MARK_MARK);
                return;
            }
            Mark[] open = output.getSpans(0, output.length(), Mark.class);
            if (open.length == 0) return;
            Mark last = open[open.length - 1];
            int start = output.getSpanStart(last);
            output.removeSpan(last);
            if (start < 0 || start == output.length()) return;
            for (Object span : spans) output.setSpan(span, start, output.length(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
    }

    private static final class Mark {}
    private static final class Gap {}

    /** A collapsed section's heading: a tap opens or closes it. */
    private static final class Section extends ClickableSpan {
        private final Runnable action;

        Section(Runnable action) { this.action = action; }

        @Override public void onClick(View view) { action.run(); }
        @Override public void updateDrawState(TextPaint paint) { paint.setColor(PodUi.CYAN); }
    }

    /** "3." or a checkbox in the margin of a list item. */
    private static final class Marker implements LeadingMarginSpan {
        private final int margin, box;
        private final String text;

        /** {@code box}: -1 for a number, else 0 (open) or 1 (done). */
        Marker(int margin, String text, int box) {
            this.margin = margin;
            this.text = text;
            this.box = box;
        }

        @Override public int getLeadingMargin(boolean first) { return margin; }

        @Override public void drawLeadingMargin(Canvas canvas, Paint paint, int x, int dir, int top, int baseline,
                int bottom, CharSequence content, int start, int end, boolean first, Layout layout) {
            if (!first || !(content instanceof Spanned) || ((Spanned) content).getSpanStart(this) != start) return;
            int color = paint.getColor();
            Paint.Style style = paint.getStyle();
            float stroke = paint.getStrokeWidth(), gap = margin * .3f, end0 = x + dir * (margin - gap);
            paint.setColor(PodUi.SECONDARY);
            if (box < 0) canvas.drawText(text, dir > 0 ? end0 - paint.measureText(text) : end0, baseline, paint);
            else {
                float size = margin * .46f, left = dir > 0 ? end0 - size : end0, high = baseline - size + margin * .04f;
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(margin * .07f);
                canvas.drawRoundRect(left, high, left + size, high + size, size * .2f, size * .2f, paint);
                if (box > 0) {
                    paint.setColor(PodUi.SUCCESS);
                    canvas.drawLine(left + size * .22f, high + size * .52f, left + size * .43f, high + size * .73f, paint);
                    canvas.drawLine(left + size * .43f, high + size * .73f, left + size * .8f, high + size * .27f, paint);
                }
            }
            paint.setColor(color);
            paint.setStyle(style);
            paint.setStrokeWidth(stroke);
        }
    }

    /** A divider line through the middle of its line, or under a table's heading. */
    private static final class Rule implements LineBackgroundSpan {
        private final float width;
        private final boolean under;

        Rule(float width) { this(width, false); }

        Rule(float width, boolean under) {
            this.width = width;
            this.under = under;
        }

        @Override public void drawBackground(Canvas canvas, Paint paint, int left, int right, int top, int baseline,
                int bottom, CharSequence text, int start, int end, int line) {
            int color = paint.getColor();
            paint.setColor(PodUi.CONTROL_BORDER);
            float y = under ? bottom - width : (top + bottom) / 2f;
            canvas.drawRect(left, y - width / 2f, right, y + width / 2f, paint);
            paint.setColor(color);
        }
    }

    /** Extra space above the first line of the paragraph it covers. */
    private static final class SpaceAbove implements android.text.style.LineHeightSpan {
        private final int extra;

        SpaceAbove(int extra) { this.extra = extra; }

        @Override public void chooseHeight(CharSequence text, int start, int end, int spanStartV, int lineHeight,
                android.graphics.Paint.FontMetricsInt metrics) {
            if (text instanceof Spanned && start == ((Spanned) text).getSpanStart(this)) {
                metrics.ascent -= extra;
                metrics.top -= extra;
            }
        }
    }

    /** Text colour and size for notes inside a panel. */
    static TextView view(Context context) {
        TextView view = PodUi.readingText(context, "", 13, android.graphics.Color.rgb(196, 204, 212));
        view.setLineSpacing(0f, 1.15f);
        view.setTextIsSelectable(false);
        return view;
    }
}
