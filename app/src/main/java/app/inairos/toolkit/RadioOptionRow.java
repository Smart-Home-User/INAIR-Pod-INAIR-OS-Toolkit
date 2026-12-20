package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.StateListDrawable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.AbsoluteSizeSpan;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * One choice of a single-choice list, the look of the Settings pages'
 * option rows (SettingsHubActivity.optionRow): a radio ring with a blue dot when chosen, the name in bold with an
 * optional small grey "Default", a short grey line under it, and a blue tint and outline on the chosen row. The whole row
 * is the target (56 units or taller); hover, press and focus as the Settings rows. Screen readers hear a radio button.
 */
@android.annotation.SuppressLint("ViewConstructor")  // made in code with its label, never from XML
final class RadioOptionRow extends LinearLayout {
    private final RadioMark radio;
    private final String title, detail;

    RadioOptionRow(Context context, String title, String detail, boolean isDefault) {
        super(context);
        this.title = title;
        this.detail = detail;
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setMinimumHeight(PodUi.dp(context, 56));
        // 8 at the start: with the card's 8-unit outset (DrawSettingsActivity.rowParams) the ring lines up with the
        // card's text and the highlight keeps 8 units from the card's edge.
        setPadding(PodUi.dp(context, 8), PodUi.dp(context, 9), PodUi.dp(context, 12), PodUi.dp(context, 9));
        setClickable(true);
        setFocusable(true);
        setDefaultFocusHighlightEnabled(false);
        radio = new RadioMark(context);
        LayoutParams radioParams = new LayoutParams(PodUi.dp(context, 24), PodUi.dp(context, 24));
        radioParams.setMarginEnd(PodUi.dp(context, 12));
        addView(radio, radioParams);
        LinearLayout labels = new LinearLayout(context);
        labels.setOrientation(VERTICAL);
        labels.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        TextView name = PodUi.readingText(context, title, 14.5f, PodUi.TEXT);
        name.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        if (isDefault) {
            String shown = title + "  Default";
            SpannableString styled = new SpannableString(shown);
            int start = title.length() + 2;
            styled.setSpan(new AbsoluteSizeSpan(Math.round(11.5f * PodUi.scale(context)), false), start, shown.length(),
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            styled.setSpan(new ForegroundColorSpan(PodUi.SECONDARY), start, shown.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            name.setText(styled);
        }
        labels.addView(name, new LayoutParams(-1, -2));
        TextView line = PodUi.readingText(context, detail, 12.5f, PodUi.SECONDARY);
        LayoutParams lineParams = new LayoutParams(-1, -2);
        lineParams.topMargin = PodUi.dp(context, 2);
        labels.addView(line, lineParams);
        addView(labels, new LayoutParams(0, -2, 1f));
        setChecked(false);
    }

    void setChecked(boolean checked) {
        setSelected(checked);
        radio.setChecked(checked);
        setBackground(background(checked));
        setContentDescription(title + ". " + detail);
    }

    boolean isChecked() { return isSelected(); }

    @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        info.setClassName(android.widget.RadioButton.class.getName());
        info.setCheckable(true);
        info.setChecked(isSelected());
    }

    /** Invisible at rest; the chosen row tinted and outlined; blue focus and press, neutral hover (Settings rows). */
    private StateListDrawable background(boolean selected) {
        return GlassSurface.optionRow(getContext(), 12, selected);  // See-through, the shared blue
    }
}
