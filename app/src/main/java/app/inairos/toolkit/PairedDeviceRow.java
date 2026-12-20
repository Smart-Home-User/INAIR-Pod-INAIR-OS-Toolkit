package app.inairos.toolkit;

import android.content.Context;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

/** One accessible target with generous space for both the name and its action. */
final class PairedDeviceRow extends LinearLayout {
    PairedDeviceRow(Context context, String name, boolean saved) {
        this(context,name,saved,saved?"Pairing saved":"Available to pair");
    }
    PairedDeviceRow(Context context,String name,boolean saved,String status) {
        super(context);
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setMinimumHeight(PodUi.dp(context, 80));
        setPadding(PodUi.dp(context, 14), PodUi.dp(context, 14),
                PodUi.dp(context, 14), PodUi.dp(context, 14));
        setBackground(GlassSurface.control(context, 14));
        setClickable(true);
        setFocusable(true);
        setTooltipText(saved ? "Rename, pair again, or forget this device" : "Pair using the code on this device’s display");
        setContentDescription(name + (saved ? ", paired device. Manage" : ", available device. Pair"));
        LinearLayout labels = new LinearLayout(context);
        labels.setOrientation(VERTICAL);
        TextView title = PodUi.readingText(context, name, 16, PodUi.TEXT);
        title.setMaxLines(2);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        labels.addView(title, new LayoutParams(-1, -2));
        TextView subtitle = PodUi.readingText(context,
                status, 13, PodUi.SECONDARY);
        LayoutParams sub = new LayoutParams(-1, -2);
        sub.topMargin = PodUi.dp(context, 5);
        labels.addView(subtitle, sub);
        addView(labels, new LayoutParams(0, -2, 1));
        TextView action = PodUi.text(context, saved ? "Manage ›" : "Pair ›", 13, PodUi.CYAN);
        LayoutParams end = new LayoutParams(-2, -2);
        end.setMarginStart(PodUi.dp(context, 12));
        addView(action, end);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        labels.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        action.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }
}
