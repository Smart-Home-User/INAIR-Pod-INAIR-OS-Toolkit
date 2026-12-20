package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * A section that stays closed until tapped ("How entering the
 * code works"), so the background explanation doesn't push the steps down. Its row: the label and a chevron that turns
 * down when open; its content below.
 */
@android.annotation.SuppressLint("ViewConstructor")  // made in code with its label, never from XML
final class Disclosure extends LinearLayout {
    final LinearLayout content;
    private final TextView header;
    private final Drawable chevron;
    private boolean open;

    Disclosure(Context context, String label, String tag) {
        super(context);
        setOrientation(VERTICAL);
        setTag(tag);
        // Cyan with a cyan chevron, like Toolkit's other tappable text links.
        header = PodUi.readingText(context, label, 13.5f, PodUi.CYAN);
        header.setTag(tag + "-header");
        header.setTextColor(PodUi.iconFeedbackTint(PodUi.CYAN));
        header.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        header.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        header.setClickable(true);
        header.setFocusable(true);
        PodUi.linkHover(header);  // Hover
        header.setDefaultFocusHighlightEnabled(false);
        Drawable icon = context.getDrawable(R.drawable.ic_link_chevron);
        chevron = icon == null ? null : new android.graphics.drawable.RotateDrawable();
        if (chevron != null) {
            android.graphics.drawable.RotateDrawable rotate = (android.graphics.drawable.RotateDrawable) chevron;
            rotate.setDrawable(icon.mutate());
            rotate.setFromDegrees(0f);
            rotate.setToDegrees(90f);
            rotate.setPivotXRelative(true);
            rotate.setPivotX(0.5f);
            rotate.setPivotYRelative(true);
            rotate.setPivotY(0.5f);
            rotate.setTintList(header.getTextColors());
            rotate.setBounds(0, 0, dp(12), dp(12));
            header.setCompoundDrawablesRelative(null, null, rotate, null);
            header.setCompoundDrawablePadding(dp(8));
        }
        header.setOnClickListener(view -> {
            view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            setOpen(!open);
        });
        addView(header, new LayoutParams(-2, dp(40)));
        content = new LinearLayout(context);
        content.setOrientation(VERTICAL);
        content.setTag(tag + "-content");
        content.setVisibility(GONE);
        addView(content, new LayoutParams(-1, -2));
        setOpen(false);
    }

    void setOpen(boolean value) {
        open = value;
        content.setVisibility(open ? VISIBLE : GONE);
        if (chevron != null) chevron.setLevel(open ? 10000 : 0);
        header.setContentDescription(header.getText() + (open ? ", open" : ", closed"));
    }

    boolean isOpen() { return open; }

    /** A paragraph of the hidden explanation. */
    TextView addText(CharSequence text) {
        TextView line = PodUi.readingText(getContext(), "", 12.5f, PodUi.SECONDARY);
        line.setText(text);
        line.setLineSpacing(0f, 1.08f);
        LayoutParams params = new LayoutParams(-1, -2);
        params.topMargin = dp(content.getChildCount() == 0 ? 0 : 6);
        content.addView(line, params);
        return line;
    }

    private int dp(float value) { return PodUi.dp(getContext(), value); }
}
