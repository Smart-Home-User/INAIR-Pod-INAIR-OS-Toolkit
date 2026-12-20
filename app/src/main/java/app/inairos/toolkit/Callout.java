package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * A callout box for a shortcut or a warning: a faint tint of its
 * accent colour, an accent bar on the leading edge and a short bold title, then its text. One style for every such note
 * in the setup guide (the TCP mode shortcut in cyan, Android's restriction in amber).
 */
@android.annotation.SuppressLint("ViewConstructor")  // made in code with its accent and title, never from XML
final class Callout extends LinearLayout {
    final LinearLayout body;
    final TextView title;
    private final int accent;

    Callout(Context context, int accent, String titleText, String tag) {
        super(context);
        this.accent = accent;
        setOrientation(HORIZONTAL);
        setTag(tag);
        setPadding(dp(12), dp(10), dp(14), dp(12));
        setBackground(PodUi.roundRect(withAlpha(accent, 20), withAlpha(accent, 70), 12, context));
        View bar = new View(context);
        bar.setBackground(PodUi.roundRect(accent, accent, 2, context));
        bar.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        LayoutParams barParams = new LayoutParams(dp(3), LayoutParams.MATCH_PARENT);
        barParams.setMarginEnd(dp(12));
        addView(bar, barParams);
        body = new LinearLayout(context);
        body.setOrientation(VERTICAL);
        addView(body, new LayoutParams(0, -2, 1f));
        title = PodUi.readingText(context, titleText, 13.5f, PodUi.TEXT);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        body.addView(title, new LayoutParams(-1, -2));
    }

    private View header, folded;
    private TextView summary;
    private PodUi.DisclosureChevron chevron;

    /**
     * Folds the callout to one line: its title, what opens with it and a chevron. A tap shows {@code content} under
     * them; {@link #setOpen} folds it again. While the pointer is on that line the whole callout gets brighter in its own
     * colour, and the D-pad's focus line goes around all of it.
     */
    void fold(String opens, View content) {
        Context context = getContext();
        setPadding(dp(12), 0, dp(4), 0);
        View bar = getChildAt(0);
        LayoutParams barParams = (LayoutParams) bar.getLayoutParams();
        barParams.setMargins(0, dp(9), 0, dp(9));
        barParams.setMarginEnd(dp(4));
        body.removeView(title);
        summary = PodUi.readingText(context, opens, 12.5f, PodUi.SECONDARY);
        summary.setTextColor(PodUi.iconFeedbackTint(PodUi.SECONDARY));
        summary.setDuplicateParentStateEnabled(true);
        android.graphics.drawable.StateListDrawable states = new android.graphics.drawable.StateListDrawable();
        states.addState(new int[]{android.R.attr.state_pressed}, PodUi.roundRect(withAlpha(accent, 56), accent, 12, context));
        states.addState(new int[]{android.R.attr.state_hovered}, PodUi.roundRect(withAlpha(accent, 44), withAlpha(accent, 184), 12, context));
        states.addState(new int[]{android.R.attr.state_focused}, PodUi.roundRect(withAlpha(accent, 30), PodUi.SELECTED_FOCUS, 12, context, 2));
        states.addState(new int[]{}, getBackground());
        setBackground(states);
        // Only the line reacts (the text below it isn't tappable), through both of its parents.
        body.setAddStatesFromChildren(true);
        setAddStatesFromChildren(true);
        LinearLayout row = new LinearLayout(context);
        row.setTag(getTag() + "-header");
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(34));
        row.setPaddingRelative(dp(8), 0, dp(8), 0);
        row.setClickable(true);
        row.setFocusable(true);
        row.setDefaultFocusHighlightEnabled(false);
        row.setBackground(null);
        ShizukuControlsView.PairedLine line = new ShizukuControlsView.PairedLine(context, title, summary);
        line.setDuplicateParentStateEnabled(true);
        row.addView(line, new LayoutParams(0, -2, 1));
        chevron = new PodUi.DisclosureChevron(context);
        android.widget.ImageView arrow = new android.widget.ImageView(context);
        arrow.setImageDrawable(chevron);
        arrow.setDuplicateParentStateEnabled(true);
        arrow.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        LayoutParams arrowParams = new LayoutParams(dp(16), dp(16));
        arrowParams.setMarginStart(dp(8));
        row.addView(arrow, arrowParams);
        row.setOnClickListener(view -> {
            view.performHapticFeedback(android.view.HapticFeedbackConstants.CONTEXT_CLICK);
            setOpen(folded.getVisibility() != VISIBLE);
        });
        header = row;
        folded = content;
        LayoutParams rowParams = new LayoutParams(-1, -2);
        rowParams.setMargins(0, dp(4), 0, dp(4));
        body.addView(row, rowParams);
        LayoutParams contentParams = new LayoutParams(-1, -2);
        contentParams.setMargins(0, 0, 0, dp(8));
        contentParams.setMarginStart(dp(8));
        contentParams.setMarginEnd(dp(8));
        body.addView(content, contentParams);
        setOpen(false);
    }

    void setOpen(boolean open) {
        if (!open && folded.hasFocus()) header.requestFocus();
        folded.setVisibility(open ? VISIBLE : GONE);
        chevron.setExpanded(open);
        describe();
    }

    /** The title of a folded callout, also read with whether it's open. */
    void setTitle(String text) {
        if (text.contentEquals(title.getText())) return;
        title.setText(text);
        describe();
    }

    private void describe() {
        header.setContentDescription(title.getText() + ", " + summary.getText() + ", "
                + (folded.getVisibility() == VISIBLE ? "expanded" : "collapsed"));
    }

    /** A line of the callout's text under its title (or under the line before). */
    TextView addText(String text, int color) {
        TextView line = PodUi.readingText(getContext(), text, 12.5f, color);
        line.setLineSpacing(0f, 1.08f);
        LayoutParams params = new LayoutParams(-1, -2);
        params.topMargin = dp(4);
        body.addView(line, params);
        return line;
    }

    /** Any other view (a link, a command box) in the callout's column. */
    void addBody(View view, LayoutParams params) { body.addView(view, params); }

    static int withAlpha(int color, int alpha) {
        return Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color));
    }

    private int dp(float value) { return PodUi.dp(getContext(), value); }
}
